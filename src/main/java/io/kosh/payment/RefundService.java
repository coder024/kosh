package io.kosh.payment;

import io.kosh.bank.SimulatedBank;
import io.kosh.common.ApiException;
import io.kosh.common.Hashing;
import io.kosh.events.Events;
import io.kosh.idempotency.IdempotencyService;
import io.kosh.ledger.AccountType;
import io.kosh.ledger.JournalEntry;
import io.kosh.ledger.LedgerService;
import io.kosh.ledger.PostingLine;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class RefundService {

    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final LedgerService ledger;
    private final IdempotencyService idempotency;
    private final Events events;
    private final SimulatedBank bank;
    private final TransactionTemplate tx;
    private final io.kosh.metrics.KoshMetrics metrics;

    public RefundService(PaymentRepository payments, RefundRepository refunds, LedgerService ledger,
                         IdempotencyService idempotency, Events events, SimulatedBank bank,
                         PlatformTransactionManager txManager, io.kosh.metrics.KoshMetrics metrics) {
        this.metrics = metrics;
        this.payments = payments;
        this.refunds = refunds;
        this.ledger = ledger;
        this.idempotency = idempotency;
        this.events = events;
        this.bank = bank;
        this.tx = new TransactionTemplate(txManager);
    }

    public record Result(Refund refund, Payment payment, boolean replayed) {}

    /**
     * Refunds all or part of a payment. The reverse of the payment entry, in proportion:
     *   DEBIT  SELLER_PAYABLE    seller's part   (we owe the seller less)
     *   DEBIT  PLATFORM_REVENUE  commission part (the marketplace gives back its cut)
     *   CREDIT CUSTOMER_FUNDS    refund amount   (money goes back to the customer)
     * If the seller was already paid out and their balance can't cover their part, the refund
     * is refused rather than pushing the seller negative.
     */
    public Result create(UUID merchantId, UUID paymentId, String idempotencyKey, Long amount, String reason) {
        String hash = Hashing.sha256Hex(String.join("|", "refund", paymentId.toString(),
                amount == null ? "full" : amount.toString(), reason == null ? "" : reason));
        IdempotencyService.Claim claim = idempotency.claim(merchantId, idempotencyKey, hash);
        if (claim instanceof IdempotencyService.Claim.Replay replay) {
            Refund r = refunds.findByIdAndMerchantId(replay.resourceId(), merchantId).orElseThrow();
            return new Result(r, payments.findById(r.getPaymentId()).orElseThrow(), true);
        }
        try {
            Result result = tx.execute(status -> {
                Result r = record(merchantId, paymentId, idempotencyKey, amount, reason);
                idempotency.complete(merchantId, idempotencyKey, r.refund().getId());
                return r;
            });
            metrics.refundCreated(result.refund().getCurrency());
            return result;
        } catch (RuntimeException e) {
            idempotency.release(merchantId, idempotencyKey);
            throw e;
        }
    }

    private Result record(UUID merchantId, UUID paymentId, String key, Long requested, String reason) {
        Payment p = payments.lockForMerchant(paymentId, merchantId).orElseThrow(() -> ApiException.notFound("Payment"));
        long remaining = p.refundable();
        if (remaining == 0) {
            throw ApiException.unprocessable("ALREADY_REFUNDED", "This payment has already been fully refunded");
        }
        long amount = requested == null ? remaining : requested;
        if (amount <= 0 || amount > remaining) {
            throw ApiException.unprocessable("REFUND_EXCEEDS_PAYMENT", "At most " + io.kosh.common.Money.format(remaining, p.getCurrency()) + " can still be refunded");
        }

        RefundMath m = RefundMath.of(p, amount);
        String ccy = p.getCurrency();
        String settleCcy = p.getSettlementCurrency();
        boolean converted = !ccy.equals(settleCcy);

        List<PostingLine> lines = new ArrayList<>(5);
        if (m.seller() > 0) lines.add(PostingLine.debit(ledger.sellerAccountId(p.getSellerId(), settleCcy), m.seller(), settleCcy));
        if (m.commission() > 0) lines.add(PostingLine.debit(ledger.houseAccountId(merchantId, AccountType.PLATFORM_REVENUE, settleCcy), m.commission(), settleCcy));
        if (converted) {
            if (m.settled() > 0) lines.add(PostingLine.credit(ledger.houseAccountId(merchantId, AccountType.FX_CLEARING, settleCcy), m.settled(), settleCcy));
            lines.add(PostingLine.debit(ledger.houseAccountId(merchantId, AccountType.FX_CLEARING, ccy), amount, ccy));
        }
        lines.add(PostingLine.credit(ledger.houseAccountId(merchantId, AccountType.CUSTOMER_FUNDS, ccy), amount, ccy));

        UUID refundId = UUID.randomUUID();
        JournalEntry entry;
        try {
            entry = ledger.post(merchantId, "REFUND", refundId, reason, lines);
        } catch (ApiException e) {
            if ("INSUFFICIENT_FUNDS".equals(e.code())) {
                throw ApiException.unprocessable("REFUND_EXCEEDS_SELLER_BALANCE",
                        "The seller's balance can't cover their share of this refund; they may already have been paid out");
            }
            throw e;
        }
        p.recordRefund(amount);
        Refund refund = refunds.save(new Refund(refundId, p, amount, m.settled(), m.seller(), m.commission(), reason, key, entry.getId()));

        bank.debit(merchantId, amount, ccy, "RFD_" + refundId, "Refund to customer");
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("refundId", refundId.toString());
        data.put("paymentId", paymentId.toString());
        data.put("amount", amount);
        data.put("currency", ccy);
        data.put("paymentStatus", p.getStatus().name());
        events.record(merchantId, "refund.created", refundId, data);
        return new Result(refund, p, false);
    }
}
