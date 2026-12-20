package io.kosh.advance;

import io.kosh.bank.SimulatedBank;
import io.kosh.common.ApiException;
import io.kosh.common.KoshProperties;
import io.kosh.events.Events;
import io.kosh.ledger.AccountType;
import io.kosh.ledger.LedgerService;
import io.kosh.ledger.PostingLine;
import io.kosh.seller.Seller;
import io.kosh.seller.SellerService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AdvanceService {

    private final AdvanceRepository advances;
    private final SellerService sellers;
    private final LedgerService ledger;
    private final Events events;
    private final SimulatedBank bank;
    private final JdbcTemplate jdbc;
    private final KoshProperties props;
    private final io.kosh.flags.FeatureFlags flags;
    private final io.kosh.metrics.KoshMetrics metrics;

    public AdvanceService(AdvanceRepository advances, SellerService sellers, LedgerService ledger, Events events,
                          SimulatedBank bank, JdbcTemplate jdbc, KoshProperties props, io.kosh.flags.FeatureFlags flags,
                          io.kosh.metrics.KoshMetrics metrics) {
        this.flags = flags;
        this.metrics = metrics;
        this.advances = advances;
        this.sellers = sellers;
        this.ledger = ledger;
        this.events = events;
        this.bank = bank;
        this.jdbc = jdbc;
        this.props = props;
    }

    /**
     * @param earnings90Days   seller's net earnings on the platform over the last 90 days
     * @param limit            the most this seller can borrow now
     * @param reason           why the limit is zero, if it is
     */
    public record Eligibility(UUID sellerId, String currency, long earnings90Days, long averageMonthly,
                              long limit, int feeBps, int repaymentRateBps, String reason) {}

    /**
     * Rule, not a model: a seller can borrow up to {@code limit-multiplier} times their average
     * monthly earnings over the last 90 days (net of refunds), if they have no open advance.
     */
    public Eligibility eligibility(UUID merchantId, UUID sellerId, String currency) {
        Seller seller = sellers.get(merchantId, sellerId);
        Long earned = jdbc.queryForObject("""
                SELECT coalesce(sum(p.seller_amount), 0)
                     - coalesce((SELECT sum(r.seller_reversal) FROM refunds r JOIN payments p2 ON p2.id = r.payment_id
                                  WHERE p2.seller_id = ? AND p2.settlement_currency = ? AND r.created_at >= now() - interval '90 days'), 0)
                  FROM payments p
                 WHERE p.seller_id = ? AND p.settlement_currency = ? AND p.created_at >= now() - interval '90 days'
                """, Long.class, seller.getId(), currency, seller.getId(), currency);
        long earnings = Math.max(0, earned == null ? 0 : earned);
        long monthly = earnings / 3;
        long limit = monthly * props.advances().limitMultiplier();
        String reason = null;
        if (advances.hasOpenAdvance(seller.getId())) {
            limit = 0;
            reason = "Seller already has an open advance";
        } else if (limit == 0) {
            reason = "No earnings on the platform in the last 90 days";
        }
        return new Eligibility(seller.getId(), currency, earnings, monthly, limit, props.advances().feeBps(),
                props.advances().repaymentRateBps(), reason);
    }

    @Transactional
    public Advance apply(UUID merchantId, UUID sellerId, long amount, String currency, Long declaredMonthlyRevenue,
                         String purpose) {
        flags.require("seller_advances", merchantId);
        if (!props.supportsCurrency(currency)) {
            throw ApiException.unprocessable("UNSUPPORTED_CURRENCY", "Supported currencies: " + props.supportedCurrencies());
        }
        Eligibility e = eligibility(merchantId, sellerId, currency);
        if (e.limit() == 0) {
            throw ApiException.unprocessable("NOT_ELIGIBLE", e.reason());
        }
        if (amount > e.limit()) {
            throw ApiException.unprocessable("AMOUNT_ABOVE_LIMIT", "This seller can borrow at most " + io.kosh.common.Money.format(e.limit(), currency));
        }
        long fee = Math.multiplyExact(amount, (long) props.advances().feeBps()) / 10_000;
        Advance a = advances.save(new Advance(merchantId, sellerId, currency, amount, fee,
                props.advances().repaymentRateBps(), e.limit(), declaredMonthlyRevenue, purpose));
        events.record(merchantId, "advance.applied", a.getId(), Map.of(
                "advanceId", a.getId().toString(), "sellerId", sellerId.toString(), "amount", amount, "currency", currency));
        return a;
    }

    @Transactional
    public Advance decide(UUID merchantId, UUID advanceId, boolean approve, String note) {
        Advance a = advances.lockForMerchant(advanceId, merchantId).orElseThrow(() -> ApiException.notFound("Advance"));
        if (approve) a.approve(note); else a.reject(note);
        events.record(merchantId, approve ? "advance.approved" : "advance.rejected", a.getId(),
                Map.of("advanceId", a.getId().toString(), "note", note == null ? "" : note));
        return a;
    }

    /**
     * Sends the money. Advances are funded from the marketplace's OWN money, never from funds
     * it is holding for sellers:
     *   free cash = CUSTOMER_FUNDS - everything owed to sellers - payouts in transit
     *
     *   DEBIT  SELLER_ADVANCE       amount + fee  (the seller now owes this)
     *   CREDIT CUSTOMER_FUNDS       amount        (cash leaves the bank)
     *   CREDIT ADVANCE_FEE_REVENUE  fee           (the marketplace earns the fee)
     */
    @Transactional
    public Advance disburse(UUID merchantId, UUID advanceId) {
        Advance a = advances.lockForMerchant(advanceId, merchantId).orElseThrow(() -> ApiException.notFound("Advance"));
        a.markDisbursed();
        String ccy = a.getCurrency();
        UUID funds = ledger.houseAccountId(merchantId, AccountType.CUSTOMER_FUNDS, ccy);
        UUID receivable = ledger.sellerAccountId(a.getSellerId(), AccountType.SELLER_ADVANCE, ccy);
        UUID feeRevenue = ledger.houseAccountId(merchantId, AccountType.ADVANCE_FEE_REVENUE, ccy);
        long free = freeCash(merchantId, ccy, ledger.lockBalances(List.of(funds, receivable, feeRevenue)).get(funds));
        if (free < a.getAmount()) {
            throw ApiException.unprocessable("INSUFFICIENT_PLATFORM_FUNDS",
                    "Advances are paid from your own revenue, not sellers' money. Available: " + io.kosh.common.Money.format(free, ccy));
        }
        List<PostingLine> lines = new ArrayList<>(3);
        lines.add(PostingLine.debit(receivable, a.getAmount() + a.getFee(), ccy));
        lines.add(PostingLine.credit(funds, a.getAmount(), ccy));
        if (a.getFee() > 0) lines.add(PostingLine.credit(feeRevenue, a.getFee(), ccy));
        ledger.post(merchantId, "ADVANCE", a.getId(), "Advance disbursed", lines);
        bank.debit(merchantId, a.getAmount(), ccy, "ADV_" + a.getId(), "Seller advance");
        metrics.advanceDisbursed(ccy);
        events.record(merchantId, "advance.disbursed", a.getId(), Map.of(
                "advanceId", a.getId().toString(), "sellerId", a.getSellerId().toString(),
                "amount", a.getAmount(), "fee", a.getFee(), "currency", ccy));
        return a;
    }

    private long freeCash(UUID merchantId, String ccy, long funds) {
        Long owed = jdbc.queryForObject("""
                SELECT coalesce(sum(balance), 0) FROM ledger_accounts
                 WHERE merchant_id = ? AND currency = ? AND type IN ('SELLER_PAYABLE', 'PAYOUTS_IN_TRANSIT')
                """, Long.class, merchantId, ccy);
        return funds - (owed == null ? 0 : owed);
    }

    public Advance get(UUID merchantId, UUID id) {
        return advances.findByIdAndMerchantId(id, merchantId).orElseThrow(() -> ApiException.notFound("Advance"));
    }
}
