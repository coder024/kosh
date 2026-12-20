package io.kosh.payout;

import io.kosh.advance.Advance;
import io.kosh.advance.AdvanceRepository;
import io.kosh.bank.SimulatedBank;
import io.kosh.common.ApiException;
import io.kosh.common.KoshProperties;
import io.kosh.events.Events;
import io.kosh.ledger.AccountType;
import io.kosh.ledger.LedgerAccount;
import io.kosh.ledger.LedgerAccountRepository;
import io.kosh.ledger.LedgerService;
import io.kosh.ledger.PostingLine;
import io.kosh.seller.Seller;
import io.kosh.seller.SellerRepository;
import io.kosh.seller.SellerService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Pays sellers what they are owed.
 *
 * A payout always pays the seller's CURRENT payable balance (read under a row lock), never a
 * list computed earlier. That makes every payout run safe to repeat: a second run right after
 * the first finds nothing left to pay. See docs/decisions/0009-payouts.md.
 *
 * Sending (one journal entry):
 *   DEBIT  SELLER_PAYABLE      gross      (we no longer owe this)
 *   CREDIT SELLER_ADVANCE      repayment  (part of it repays the seller's advance)
 *   CREDIT PAYOUTS_IN_TRANSIT  net        (sent to the bank, not yet confirmed)
 * Bank confirms:  DEBIT PAYOUTS_IN_TRANSIT / CREDIT CUSTOMER_FUNDS   (cash left the account)
 * Bank rejects:   DEBIT PAYOUTS_IN_TRANSIT / CREDIT SELLER_PAYABLE   (we owe the seller again)
 */
@Service
public class PayoutService {

    private static final Logger log = LoggerFactory.getLogger(PayoutService.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final String REF_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";

    private final PayoutRepository payouts;
    private final AdvanceRepository advances;
    private final LedgerService ledger;
    private final LedgerAccountRepository accounts;
    private final SellerService sellerService;
    private final SellerRepository sellers;
    private final Events events;
    private final SimulatedBank bank;
    private final JdbcTemplate jdbc;
    private final KoshProperties props;
    private final TransactionTemplate tx;
    private io.kosh.metrics.KoshMetrics metrics;
    private io.kosh.flags.FeatureFlags flags;

    @org.springframework.beans.factory.annotation.Autowired
    void setObservability(io.kosh.metrics.KoshMetrics metrics, io.kosh.flags.FeatureFlags flags) {
        this.metrics = metrics;
        this.flags = flags;
    }

    public PayoutService(PayoutRepository payouts, AdvanceRepository advances, LedgerService ledger,
                         LedgerAccountRepository accounts, SellerService sellerService, SellerRepository sellers,
                         Events events, SimulatedBank bank, JdbcTemplate jdbc, KoshProperties props,
                         PlatformTransactionManager txManager) {
        this.payouts = payouts;
        this.advances = advances;
        this.ledger = ledger;
        this.accounts = accounts;
        this.sellerService = sellerService;
        this.sellers = sellers;
        this.events = events;
        this.bank = bank;
        this.jdbc = jdbc;
        this.props = props;
        this.tx = new TransactionTemplate(txManager);
    }

    /** Pays out one seller's full balance now. */
    public Payout payOutSeller(UUID merchantId, UUID sellerId, String currency) {
        flags.require("manual_payouts", merchantId);
        Seller seller = sellerService.get(merchantId, sellerId);
        return tx.execute(s -> create(merchantId, seller.getId(), currency, "MANUAL", 1))
                .orElseThrow(() -> ApiException.unprocessable("NOTHING_TO_PAY_OUT", "This seller has no balance to pay out"));
    }

    /** Pays every seller of a merchant whose balance is at least the minimum. Each seller in its own transaction. */
    public List<Payout> runForMerchant(UUID merchantId, String trigger) {
        long min = minimumFor(merchantId);
        List<Payout> created = new ArrayList<>();
        for (LedgerAccount acct : accounts.findWithBalanceAtLeast(merchantId, AccountType.SELLER_PAYABLE, min)) {
            try {
                tx.execute(s -> create(merchantId, acct.getSellerId(), acct.getCurrency(), trigger, min)).ifPresent(created::add);
            } catch (RuntimeException e) {
                log.error("Payout for seller {} failed to start", acct.getSellerId(), e);
            }
        }
        return created;
    }

    private Optional<Payout> create(UUID merchantId, UUID sellerId, String ccy, String trigger, long minimum) {
        UUID payable = ledger.sellerAccountId(sellerId, ccy);
        UUID advanceAcct = ledger.sellerAccountId(sellerId, AccountType.SELLER_ADVANCE, ccy);
        UUID transit = ledger.houseAccountId(merchantId, AccountType.PAYOUTS_IN_TRANSIT, ccy);
        long gross = ledger.lockBalances(List.of(payable, advanceAcct, transit)).get(payable);
        if (gross < minimum || gross <= 0) return Optional.empty();

        Optional<Advance> advance = advances.lockActive(sellerId, ccy);
        long repayment = advance.map(a -> a.repaymentFrom(gross)).orElse(0L);
        Payout p = new Payout(merchantId, sellerId, ccy, gross, repayment, trigger, newReference(),
                advance.map(Advance::getId).orElse(null));

        List<PostingLine> lines = new ArrayList<>(3);
        lines.add(PostingLine.debit(payable, gross, ccy));
        if (repayment > 0) lines.add(PostingLine.credit(advanceAcct, repayment, ccy));
        if (p.getNetAmount() > 0) lines.add(PostingLine.credit(transit, p.getNetAmount(), ccy));
        ledger.post(merchantId, "PAYOUT", p.getId(), "Payout to seller", lines);
        payouts.save(p);

        events.record(merchantId, "payout.created", p.getId(), payoutData(p));
        advance.ifPresent(a -> {
            if (repayment > 0 && a.repay(repayment)) {
                events.record(merchantId, "advance.repaid", a.getId(), Map.of("advanceId", a.getId().toString(),
                        "sellerId", sellerId.toString()));
            }
        });
        if (p.getStatus() == PayoutStatus.PAID) {
            events.record(merchantId, "payout.paid", p.getId(), payoutData(p));
        }
        return Optional.of(p);
    }

    /**
     * The simulated bank answers for payouts sent more than settle-delay seconds ago.
     * Sellers whose externalRef starts with "fail-" have a closed bank account, so their payouts
     * bounce: handy for demos and tests of the failure path.
     */
    public int settleDue() {
        Instant cutoff = Instant.now().minusSeconds(props.bank().settleDelaySeconds());
        List<UUID> due = jdbc.queryForList("""
                SELECT id FROM payouts WHERE status = 'PROCESSING' AND created_at <= ? ORDER BY created_at LIMIT 100
                """, UUID.class, java.sql.Timestamp.from(cutoff));
        int settled = 0;
        for (UUID id : due) {
            try {
                String outcome = tx.execute(s -> settle(id));
                if (outcome != null) {
                    settled++;
                    metrics.payoutSettled(outcome);
                }
            } catch (RuntimeException e) {
                log.error("Settling payout {} failed", id, e);
            }
        }
        return settled;
    }

    private String settle(UUID payoutId) {
        // Claim the row; SKIP LOCKED means another instance settling the same payout just moves on.
        List<UUID> claimed = jdbc.queryForList(
                "SELECT id FROM payouts WHERE id = ? AND status = 'PROCESSING' FOR UPDATE SKIP LOCKED", UUID.class, payoutId);
        if (claimed.isEmpty()) return null;
        Payout p = payouts.findById(payoutId).orElseThrow();
        Seller seller = sellers.findById(p.getSellerId()).orElseThrow();
        String ccy = p.getCurrency();
        UUID transit = ledger.houseAccountId(p.getMerchantId(), AccountType.PAYOUTS_IN_TRANSIT, ccy);

        if (seller.getExternalRef() != null && seller.getExternalRef().startsWith("fail-")) {
            p.markFailed("Beneficiary bank account is closed");
            ledger.post(p.getMerchantId(), "PAYOUT_FAILED", p.getId(), "Payout bounced", List.of(
                    PostingLine.debit(transit, p.getNetAmount(), ccy),
                    PostingLine.credit(ledger.sellerAccountId(p.getSellerId(), ccy), p.getNetAmount(), ccy)));
            events.record(p.getMerchantId(), "payout.failed", p.getId(), payoutData(p));
        } else {
            p.markPaid();
            ledger.post(p.getMerchantId(), "PAYOUT_SETTLED", p.getId(), "Payout confirmed by bank", List.of(
                    PostingLine.debit(transit, p.getNetAmount(), ccy),
                    PostingLine.credit(ledger.houseAccountId(p.getMerchantId(), AccountType.CUSTOMER_FUNDS, ccy), p.getNetAmount(), ccy)));
            bank.debit(p.getMerchantId(), p.getNetAmount(), ccy, p.getBankReference(), "Payout to " + seller.getName());
            events.record(p.getMerchantId(), "payout.paid", p.getId(), payoutData(p));
        }
        return p.getStatus().name();
    }

    // ------------------------------------------------------------------ schedules

    public record Schedule(String frequency, long minimumAmount, Instant nextRunAt, Instant lastRunAt) {}

    public Schedule schedule(UUID merchantId) {
        ensureSchedule(merchantId);
        return jdbc.queryForObject("""
                SELECT frequency, minimum_amount, next_run_at, last_run_at FROM payout_schedules WHERE merchant_id = ?
                """, (rs, i) -> new Schedule(rs.getString(1), rs.getLong(2), ts(rs.getTimestamp(3)), ts(rs.getTimestamp(4))),
                merchantId);
    }

    public Schedule updateSchedule(UUID merchantId, String frequency, long minimum) {
        ensureSchedule(merchantId);
        jdbc.update("""
                UPDATE payout_schedules SET frequency = ?, minimum_amount = ?, next_run_at = ?, updated_at = now()
                 WHERE merchant_id = ?
                """, frequency, minimum, nextRun(frequency, Instant.now()).map(java.sql.Timestamp::from).orElse(null), merchantId);
        return schedule(merchantId);
    }

    /**
     * Runs schedules that are due. Claiming the schedule row and moving next_run_at forward
     * happen in one transaction with SKIP LOCKED, so two instances never run the same schedule.
     * If the app dies after claiming, the payout is simply picked up by the next run: balances
     * stay in SELLER_PAYABLE until they are paid.
     */
    public int runDueSchedules() {
        List<UUID> merchants = tx.execute(s -> {
            List<Map<String, Object>> rows = jdbc.queryForList("""
                    SELECT merchant_id, frequency FROM payout_schedules
                     WHERE frequency <> 'MANUAL' AND next_run_at <= now()
                     LIMIT 20 FOR UPDATE SKIP LOCKED
                    """);
            List<UUID> ids = new ArrayList<>();
            for (Map<String, Object> r : rows) {
                UUID id = (UUID) r.get("merchant_id");
                jdbc.update("UPDATE payout_schedules SET last_run_at = now(), next_run_at = ? WHERE merchant_id = ?",
                        nextRun((String) r.get("frequency"), Instant.now()).map(java.sql.Timestamp::from).orElse(null), id);
                ids.add(id);
            }
            return ids;
        });
        int count = 0;
        for (UUID m : merchants) count += runForMerchant(m, "SCHEDULED").size();
        return count;
    }

    @Scheduled(fixedDelay = 60_000, initialDelay = 10_000)
    void scheduledRuns() {
        if (props.jobs().enabled()) runDueSchedules();
    }

    @Scheduled(fixedDelay = 2_000, initialDelay = 5_000)
    void scheduledSettlement() {
        if (props.jobs().enabled()) settleDue();
    }

    private void ensureSchedule(UUID merchantId) {
        jdbc.update("""
                INSERT INTO payout_schedules (merchant_id, frequency, next_run_at) VALUES (?, 'DAILY', ?)
                ON CONFLICT (merchant_id) DO NOTHING
                """, merchantId, java.sql.Timestamp.from(nextRun("DAILY", Instant.now()).orElseThrow()));
    }

    private long minimumFor(UUID merchantId) {
        return schedule(merchantId).minimumAmount();
    }

    /** Daily payouts run at 04:30 UTC (10:00 in India); weekly ones on the same time every Monday. */
    static Optional<Instant> nextRun(String frequency, Instant from) {
        java.time.ZonedDateTime t = from.atZone(java.time.ZoneOffset.UTC).withHour(4).withMinute(30).withSecond(0).withNano(0);
        return switch (frequency) {
            case "DAILY" -> Optional.of((t.toInstant().isAfter(from) ? t : t.plusDays(1)).toInstant());
            case "WEEKLY" -> {
                java.time.ZonedDateTime w = t.with(java.time.temporal.TemporalAdjusters.nextOrSame(java.time.DayOfWeek.MONDAY));
                yield Optional.of((w.toInstant().isAfter(from) ? w : w.plusWeeks(1)).toInstant());
            }
            default -> Optional.empty();
        };
    }

    private static Instant ts(java.sql.Timestamp t) {
        return t == null ? null : t.toInstant();
    }

    private static Map<String, Object> payoutData(Payout p) {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("payoutId", p.getId().toString());
        d.put("sellerId", p.getSellerId().toString());
        d.put("currency", p.getCurrency());
        d.put("grossAmount", p.getGrossAmount());
        d.put("advanceRepayment", p.getAdvanceRepayment());
        d.put("netAmount", p.getNetAmount());
        d.put("status", p.getStatus().name());
        if (p.getFailureReason() != null) d.put("failureReason", p.getFailureReason());
        return d;
    }

    private static String newReference() {
        StringBuilder sb = new StringBuilder("KOSH");
        for (int i = 0; i < 12; i++) sb.append(REF_CHARS.charAt(RANDOM.nextInt(REF_CHARS.length())));
        return sb.toString();
    }

    public Payout get(UUID merchantId, UUID id) {
        return payouts.findByIdAndMerchantId(id, merchantId).orElseThrow(() -> ApiException.notFound("Payout"));
    }
}
