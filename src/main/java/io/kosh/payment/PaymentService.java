package io.kosh.payment;

import io.kosh.bank.SimulatedBank;
import io.kosh.common.ApiException;
import io.kosh.common.Hashing;
import io.kosh.common.KoshProperties;
import io.kosh.events.Events;
import io.kosh.fx.FxService;
import io.kosh.idempotency.IdempotencyService;
import io.kosh.ledger.AccountType;
import io.kosh.ledger.JournalEntry;
import io.kosh.ledger.LedgerService;
import io.kosh.ledger.PostingLine;
import io.kosh.merchant.Merchant;
import io.kosh.merchant.MerchantRepository;
import io.kosh.seller.Seller;
import io.kosh.seller.SellerService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class PaymentService {

    private final PaymentRepository payments;
    private final MerchantRepository merchants;
    private final SellerService sellers;
    private final LedgerService ledger;
    private final IdempotencyService idempotency;
    private final FxService fx;
    private final Events events;
    private final SimulatedBank bank;
    private final KoshProperties props;
    private final TransactionTemplate tx;
    private final io.kosh.flags.FeatureFlags flags;
    private final io.kosh.metrics.KoshMetrics metrics;

    public PaymentService(PaymentRepository payments, MerchantRepository merchants, SellerService sellers,
                          LedgerService ledger, IdempotencyService idempotency, FxService fx, Events events,
                          SimulatedBank bank, KoshProperties props, PlatformTransactionManager txManager,
                          io.kosh.flags.FeatureFlags flags, io.kosh.metrics.KoshMetrics metrics) {
        this.flags = flags;
        this.metrics = metrics;
        this.payments = payments;
        this.merchants = merchants;
        this.sellers = sellers;
        this.ledger = ledger;
        this.idempotency = idempotency;
        this.fx = fx;
        this.events = events;
        this.bank = bank;
        this.props = props;
        this.tx = new TransactionTemplate(txManager);
    }

    public record Result(Payment payment, boolean replayed) {}

    /**
     * Records a customer payment and splits it between the seller and the platform.
     *
     * Same currency:
     *   DEBIT  CUSTOMER_FUNDS    amount        (money came in)
     *   CREDIT SELLER_PAYABLE    seller share  (we now owe the seller)
     *   CREDIT PLATFORM_REVENUE  commission    (the marketplace earned this)
     *
     * Paid in USD, settled in INR: the USD side and the INR side each balance on their own,
     * joined through FX_CLEARING:
     *   USD: DEBIT CUSTOMER_FUNDS  /  CREDIT FX_CLEARING
     *   INR: DEBIT FX_CLEARING     /  CREDIT SELLER_PAYABLE + PLATFORM_REVENUE
     */
    public Result create(UUID merchantId, String idempotencyKey, CreatePaymentRequest req) {
        String requestHash = Hashing.sha256Hex(req.fingerprint());
        IdempotencyService.Claim claim = idempotency.claim(merchantId, idempotencyKey, requestHash);
        if (claim instanceof IdempotencyService.Claim.Replay replay) {
            metrics.paymentReplayed();
            return new Result(get(merchantId, replay.resourceId()), true);
        }
        try {
            Payment payment = tx.execute(status -> {
                Payment p = record(merchantId, idempotencyKey, req);
                idempotency.complete(merchantId, idempotencyKey, p.getId());
                return p;
            });
            metrics.paymentCreated(payment.getCurrency(), !payment.getCurrency().equals(payment.getSettlementCurrency()));
            return new Result(payment, false);
        } catch (RuntimeException e) {
            idempotency.release(merchantId, idempotencyKey);
            throw e;
        }
    }

    private Payment record(UUID merchantId, String idempotencyKey, CreatePaymentRequest req) {
        String ccy = req.currency();
        String settleCcy = req.settlementOrDefault();
        for (String c : List.of(ccy, settleCcy)) {
            if (!props.supportsCurrency(c)) {
                throw ApiException.unprocessable("UNSUPPORTED_CURRENCY", "Supported currencies: " + props.supportedCurrencies());
            }
        }
        if (req.amount() > props.maxPaymentAmount()) {
            throw ApiException.unprocessable("AMOUNT_TOO_LARGE",
                    "Amount exceeds the per-payment limit of " + io.kosh.common.Money.format(props.maxPaymentAmount(), ccy));
        }
        Seller seller = sellers.get(merchantId, req.sellerId());
        Merchant merchant = merchants.findById(merchantId).orElseThrow();
        int bps = req.commissionBps() != null ? req.commissionBps() : merchant.getCommissionBps();

        boolean converts = !ccy.equals(settleCcy);
        if (converts) flags.require("fx_settlement", merchantId);
        Long rate = converts ? fx.rateMicros(ccy, settleCcy) : null;
        long settled = converts ? FxService.convert(req.amount(), rate) : req.amount();
        if (settled <= 0) {
            throw ApiException.unprocessable("AMOUNT_TOO_SMALL", "Amount is too small to convert to " + settleCcy);
        }
        Split split = Split.of(settled, bps);

        UUID payable = ledger.sellerAccountId(seller.getId(), settleCcy);
        UUID revenue = ledger.houseAccountId(merchantId, AccountType.PLATFORM_REVENUE, settleCcy);
        List<PostingLine> lines = new ArrayList<>(5);
        lines.add(PostingLine.debit(ledger.houseAccountId(merchantId, AccountType.CUSTOMER_FUNDS, ccy), req.amount(), ccy));
        if (converts) {
            lines.add(PostingLine.credit(ledger.houseAccountId(merchantId, AccountType.FX_CLEARING, ccy), req.amount(), ccy));
            lines.add(PostingLine.debit(ledger.houseAccountId(merchantId, AccountType.FX_CLEARING, settleCcy), settled, settleCcy));
        }
        if (split.sellerShare() > 0) lines.add(PostingLine.credit(payable, split.sellerShare(), settleCcy));
        if (split.commission() > 0) lines.add(PostingLine.credit(revenue, split.commission(), settleCcy));

        UUID paymentId = UUID.randomUUID();
        JournalEntry entry = ledger.post(merchantId, "PAYMENT", paymentId, req.description(), lines);
        Payment payment = payments.save(new Payment(paymentId, merchantId, seller.getId(), req.amount(), ccy,
                settleCcy, settled, rate, split, req.description(), idempotencyKey, entry.getId()));

        bank.credit(merchantId, req.amount(), ccy, bankReference(paymentId), "Card payment");
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("paymentId", paymentId.toString());
        data.put("sellerId", seller.getId().toString());
        data.put("amount", req.amount());
        data.put("currency", ccy);
        data.put("settlementCurrency", settleCcy);
        data.put("sellerAmount", split.sellerShare());
        data.put("commissionAmount", split.commission());
        events.record(merchantId, "payment.succeeded", paymentId, data);
        return payment;
    }

    public static String bankReference(UUID paymentId) {
        return "PAY_" + paymentId;
    }

    public Payment get(UUID merchantId, UUID paymentId) {
        return payments.findByIdAndMerchantId(paymentId, merchantId)
                .orElseThrow(() -> ApiException.notFound("Payment"));
    }
}
