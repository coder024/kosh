package io.kosh.assistant;

import io.kosh.common.KoshProperties;
import io.kosh.common.Money;
import io.kosh.payout.PayoutService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The dashboard's assistant ("Munim, in the sidebar").
 *
 * It answers everyday questions straight from the merchant's own data (balances, recent payments,
 * payouts, advances, reconciliation, how to do things) with no language model, so answers are
 * exact, instant and free. Anything that needs an investigation (a disputed charge, a bank
 * statement, an incident) is handed to the full Munim console, with the question pre-filled.
 *
 * Read-only by design: it never creates, changes or moves anything.
 */
@Service
public class AssistantService {

    private static final ZoneId IST = ZoneId.of("Asia/Kolkata");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH).withZone(IST);

    private final JdbcTemplate jdbc;
    private final PayoutService payouts;
    private final KoshProperties props;

    public AssistantService(JdbcTemplate jdbc, PayoutService payouts, KoshProperties props) {
        this.jdbc = jdbc;
        this.payouts = payouts;
        this.props = props;
    }

    public record Fact(String label, String value) {}

    /** A link inside the dashboard. */
    public record Action(String label, String path) {}

    /** Send the question to the full Munim console. */
    public record Handoff(String label, String url, String desk) {}

    public record Reply(String intent, String text, List<Fact> facts, List<Action> actions, Handoff handoff) {}

    // ------------------------------------------------------------------ intent patterns
    private static Pattern p(String regex) { return Pattern.compile(regex, Pattern.CASE_INSENSITIVE); }

    private static final Pattern HOW_TO = p("\\b(how (do|can|to)|where (do|can)|can i|steps to)\\b");
    private static final Pattern GREETING = p("^\\s*(hi|hello|hey|namaste|help|what can you do|who are you)\\b");
    private static final Pattern ONCALL = p("\\b(incident|outage|error|errors|exception|logs?|5\\d\\d|down|failing|latency|slow)\\b");
    private static final Pattern CREDIT = p("\\b(bank statement|statement pdf|credit (check|review)|documents?|kyc|underwrit)");
    private static final Pattern SUPPORT = p("\\b(charged twice|double[- ]?charg|duplicate|dispute|chargeback|fraud|why (was|did|is)|investigate|complain|wrong amount|didn'?t (get|receive)|not received|missing)\\b");
    private static final Pattern BALANCE = p("\\b(balance|how much|revenue|commission|earn(ed|ings)?|money|funds|owe|owed|in transit|bank)\\b");
    private static final Pattern PAYMENTS = p("\\b(payments?|sales|transactions?|volume|charges?)\\b");
    private static final Pattern PAYOUT = p("\\b(payouts?|settle(ment)?s?|schedule|paid out)\\b");
    private static final Pattern ADVANCE = p("\\b(advances?|loans?|lending|borrow)\\b");
    private static final Pattern RECON = p("\\b(reconcil\\w*|books|discrepanc\\w*|match(es)? the bank|trial balance)\\b");

    public Reply answer(UUID merchantId, String raw) {
        String q = raw == null ? "" : raw.strip();
        if (q.isEmpty() || GREETING.matcher(q).find() && q.length() < 40) return help();
        if (HOW_TO.matcher(q).find()) {
            Reply r = howTo(q);
            if (r != null) return r;
        }
        if (ONCALL.matcher(q).find() && !PAYMENTS.matcher(q).find()) return handoff(q, "oncall",
                "That sounds like a technical incident. Munim's on-call desk groups the errors and lines them up against recent deploys and flag changes.");
        if (CREDIT.matcher(q).find()) return handoff(q, "credit",
                "Reviewing documents is a job for Munim's credit desk: it reads the bank statement and checks it against Kosh's own records.");
        if (SUPPORT.matcher(q).find()) return handoff(q, "support",
                "That needs an investigation into specific payments. Munim's support desk can look it up, explain what happened and, if a refund is due, propose one for you to approve.");

        Seller seller = findSeller(merchantId, q);
        if (seller != null) return sellerSummary(merchantId, seller);
        if (ADVANCE.matcher(q).find()) return advances(merchantId);
        if (RECON.matcher(q).find()) return reconciliation(merchantId);
        if (PAYOUT.matcher(q).find()) return payoutStatus(merchantId);
        if (PAYMENTS.matcher(q).find()) return paymentStats(merchantId, q);
        if (BALANCE.matcher(q).find()) return balances(merchantId);
        return handoff(q, "support", "I can answer quick questions about your balances, payments, payouts, advances and reconciliation. "
                + "For anything else, ask Munim.");
    }

    // ------------------------------------------------------------------ answers
    private Reply help() {
        return new Reply("help", "Hi, I'm Munim. Ask me about your account, for example:", List.of(), List.of(
                new Action("How much money is at the bank?", "?ask=How much money is at the bank?"),
                new Action("Payments this week", "?ask=How many payments this week?"),
                new Action("When is the next payout?", "?ask=When is the next payout?"),
                new Action("How do I refund a payment?", "?ask=How do I refund a payment?")),
                munimLink("", "support", "Open Munim for investigations"));
    }

    private Reply balances(UUID m) {
        Map<String, Long> b = houseBalances(m, "INR");
        long owed = sum("SELECT coalesce(sum(balance),0) FROM ledger_accounts WHERE merchant_id = ? AND currency = 'INR' AND type = 'SELLER_PAYABLE'", m);
        long free = b.getOrDefault("CUSTOMER_FUNDS", 0L) - owed - b.getOrDefault("PAYOUTS_IN_TRANSIT", 0L);
        return new Reply("balances", "Here's where your money stands right now (INR):", List.of(
                new Fact("Money at the bank", inr(b.getOrDefault("CUSTOMER_FUNDS", 0L))),
                new Fact("Owed to sellers", inr(owed)),
                new Fact("Payouts in transit", inr(b.getOrDefault("PAYOUTS_IN_TRANSIT", 0L))),
                new Fact("Your commission earned", inr(b.getOrDefault("PLATFORM_REVENUE", 0L) + b.getOrDefault("ADVANCE_FEE_REVENUE", 0L))),
                new Fact("Yours to use", inr(Math.max(free, 0)))),
                List.of(new Action("Open the ledger", "/dashboard/ledger")), null);
    }

    private Reply paymentStats(UUID m, String q) {
        String lower = q.toLowerCase(Locale.ROOT);
        Instant since;
        String period;
        if (lower.contains("today")) {
            since = LocalDate.now(IST).atStartOfDay(IST).toInstant();
            period = "today";
        } else if (lower.contains("month")) {
            since = LocalDate.now(IST).withDayOfMonth(1).atStartOfDay(IST).toInstant();
            period = "this month";
        } else {
            since = Instant.now().minusSeconds(7 * 86400);
            period = "in the last 7 days";
        }
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT count(*) AS n, coalesce(sum(amount), 0) AS total, coalesce(sum(refunded_amount), 0) AS refunded
                  FROM payments WHERE merchant_id = ? AND currency = 'INR' AND created_at >= ?
                """, m, java.sql.Timestamp.from(since));
        long n = ((Number) row.get("n")).longValue();
        List<Fact> facts = new ArrayList<>(List.of(
                new Fact("Payments " + period, String.valueOf(n)),
                new Fact("Total collected", inr(((Number) row.get("total")).longValue())),
                new Fact("Refunded", inr(((Number) row.get("refunded")).longValue()))));
        jdbc.query("SELECT amount, currency, created_at FROM payments WHERE merchant_id = ? ORDER BY created_at DESC LIMIT 1",
                rs -> { facts.add(new Fact("Latest payment", Money.display(rs.getLong(1), rs.getString(2)) + ", " + WHEN.format(rs.getTimestamp(3).toInstant()))); }, m);
        String text = n == 0 ? "No payments " + period + " yet." : "Your payments " + period + ":";
        return new Reply("payments", text, facts, List.of(new Action("See all payments", "/dashboard/payments")), null);
    }

    private Reply payoutStatus(UUID m) {
        PayoutService.Schedule s = payouts.schedule(m);
        List<Fact> facts = new ArrayList<>();
        facts.add(new Fact("Schedule", switch (s.frequency()) {
            case "DAILY" -> "Every day at 10:00 IST";
            case "WEEKLY" -> "Every Monday at 10:00 IST";
            default -> "Only when you start one";
        }));
        if (s.nextRunAt() != null) facts.add(new Fact("Next run", WHEN.format(s.nextRunAt())));
        facts.add(new Fact("Minimum payout", inr(s.minimumAmount())));
        long processing = sum("SELECT count(*) FROM payouts WHERE merchant_id = ? AND status = 'PROCESSING'", m);
        long failed = sum("SELECT count(*) FROM payouts WHERE merchant_id = ? AND status = 'FAILED' AND created_at > now() - interval '30 days'", m);
        facts.add(new Fact("With the bank now", String.valueOf(processing)));
        facts.add(new Fact("Bounced in 30 days", String.valueOf(failed)));
        String text = failed > 0
                ? failed + (failed == 1 ? " payout" : " payouts") + " bounced in the last 30 days. The money went back to those sellers' balances; they need to update their bank details."
                : "Payouts are running normally.";
        return new Reply("payouts", text, facts, List.of(new Action("Open payouts", "/dashboard/payouts")), null);
    }

    private Reply advances(UUID m) {
        long applied = sum("SELECT count(*) FROM advances WHERE merchant_id = ? AND status = 'APPLIED'", m);
        long approved = sum("SELECT count(*) FROM advances WHERE merchant_id = ? AND status = 'APPROVED'", m);
        long outstanding = sum("SELECT coalesce(sum(outstanding),0) FROM advances WHERE merchant_id = ? AND status = 'DISBURSED' AND currency = 'INR'", m);
        String text = applied > 0
                ? applied + (applied == 1 ? " application is" : " applications are") + " waiting for your decision. Munim's credit desk can check the seller's bank statement first."
                : "No applications are waiting.";
        return new Reply("advances", text, List.of(new Fact("Waiting for a decision", String.valueOf(applied)),
                new Fact("Approved, not yet sent", String.valueOf(approved)), new Fact("Still being repaid", inr(outstanding))),
                List.of(new Action("Open advances", "/dashboard/advances")),
                applied > 0 ? munimLink("", "credit", "Review in Munim's credit desk") : null);
    }

    private Reply reconciliation(UUID m) {
        List<Reply> out = jdbc.query("""
                SELECT status, matched, amount_mismatches + missing_in_bank + unexpected_in_bank, period_from, period_to, created_at
                  FROM reconciliation_runs WHERE merchant_id = ? ORDER BY created_at DESC LIMIT 1
                """, (rs, i) -> {
            boolean clean = "CLEAN".equals(rs.getString(1));
            int problems = rs.getInt(3);
            return new Reply("reconciliation",
                    clean ? "Your books matched the bank in the last check."
                            : problems + (problems == 1 ? " line doesn't" : " lines don't") + " match the bank. Open the run to see which, and why.",
                    List.of(new Fact("Last check", WHEN.format(rs.getTimestamp(6).toInstant())),
                            new Fact("Period", rs.getDate(4) + " to " + rs.getDate(5)),
                            new Fact("Matched", String.valueOf(rs.getInt(2))),
                            new Fact("Discrepancies", String.valueOf(problems))),
                    List.of(new Action("Open reconciliation", "/dashboard/reconciliation")), null);
        }, m);
        if (out.isEmpty()) {
            return new Reply("reconciliation", "You haven't reconciled yet. Kosh also checks every night against your bank feed.",
                    List.of(), List.of(new Action("Reconcile now", "/dashboard/reconciliation")), null);
        }
        return out.getFirst();
    }

    private record Seller(UUID id, String name) {}

    private Seller findSeller(UUID m, String q) {
        String lower = q.toLowerCase(Locale.ROOT);
        List<Seller> all = jdbc.query("SELECT id, name FROM sellers WHERE merchant_id = ? ORDER BY created_at LIMIT 500",
                (rs, i) -> new Seller(rs.getObject(1, UUID.class), rs.getString(2)), m);
        for (Seller s : all) if (lower.contains(s.name().toLowerCase(Locale.ROOT))) return s;
        for (Seller s : all) {
            String first = s.name().split("\\s+")[0].toLowerCase(Locale.ROOT);
            if (first.length() >= 3 && Pattern.compile("\\b" + Pattern.quote(first) + "\\b").matcher(lower).find()) return s;
        }
        return null;
    }

    private Reply sellerSummary(UUID m, Seller s) {
        long owed = sum("SELECT coalesce(sum(balance),0) FROM ledger_accounts WHERE seller_id = ? AND type = 'SELLER_PAYABLE' AND currency = 'INR'", s.id());
        long earned30 = sum("SELECT coalesce(sum(seller_amount),0) FROM payments WHERE seller_id = ? AND settlement_currency = 'INR' AND created_at > now() - interval '30 days'", s.id());
        List<Fact> facts = new ArrayList<>(List.of(new Fact("Owed now", inr(owed)), new Fact("Earned in 30 days", inr(earned30))));
        jdbc.query("SELECT status, net_amount, created_at, failure_reason FROM payouts WHERE seller_id = ? ORDER BY created_at DESC LIMIT 1", rs -> {
            String status = switch (rs.getString(1)) { case "PAID" -> "paid"; case "PROCESSING" -> "with the bank"; default -> "bounced"; };
            facts.add(new Fact("Last payout", inr(rs.getLong(2)) + ", " + status + ", " + WHEN.format(rs.getTimestamp(3).toInstant())));
            if (rs.getString(4) != null) facts.add(new Fact("Why it bounced", rs.getString(4)));
        }, s.id());
        jdbc.query("SELECT status, outstanding FROM advances WHERE seller_id = ? AND status IN ('APPLIED','APPROVED','DISBURSED') LIMIT 1", rs -> {
            facts.add(new Fact("Advance", "DISBURSED".equals(rs.getString(1)) ? inr(rs.getLong(2)) + " still to repay" : rs.getString(1).toLowerCase(Locale.ROOT)));
        }, s.id());
        return new Reply("seller", s.name() + " at a glance:", facts, List.of(new Action("Open sellers", "/dashboard/sellers")),
                munimLink("Look into " + s.name() + "'s account", "support", "Investigate in Munim"));
    }

    private static final List<Map.Entry<Pattern, Reply>> HOW_TOS = List.of(
            Map.entry(p("refund"), new Reply("how-to", "To refund a payment: open Payments, click Refund on the payment, choose the amount (all of it by default) and a reason. "
                    + "The seller's share and your commission are reversed in proportion. A refund can't be undone.", List.of(),
                    List.of(new Action("Open payments", "/dashboard/payments")), null)),
            Map.entry(p("api key|key"), new Reply("how-to", "Create an API key under Developers. It's shown once, so store it in your server's secrets. "
                    + "Send it as Authorization: Bearer sk_test_… If one leaks, revoke it there and create a new one.", List.of(),
                    List.of(new Action("Open developers", "/dashboard/developers")), null)),
            Map.entry(p("schedule|payout"), new Reply("how-to", "Open Payouts to choose daily, weekly or manual payouts and the minimum amount. "
                    + "To pay everyone now, use Pay out everyone now on the same page.", List.of(),
                    List.of(new Action("Open payouts", "/dashboard/payouts")), null)),
            Map.entry(p("advance|loan"), new Reply("how-to", "Open Advances, pick the seller and amount, and apply. Then approve and send the money. "
                    + "Each payout holds back a share until it's repaid. Advances come from your own revenue, never from money owed to sellers.", List.of(),
                    List.of(new Action("Open advances", "/dashboard/advances")), null)),
            Map.entry(p("reconcil"), new Reply("how-to", "Open Reconciliation and click Reconcile with bank feed, or upload your bank statement as a CSV. "
                    + "Kosh lists anything missing, unexpected or with a different amount.", List.of(),
                    List.of(new Action("Open reconciliation", "/dashboard/reconciliation")), null)),
            Map.entry(p("seller|tutor|onboard"), new Reply("how-to", "Add a seller on the Sellers page, or with POST /v1/sellers from your backend. "
                    + "Use your own id for them as the reference, so you can find them later.", List.of(),
                    List.of(new Action("Open sellers", "/dashboard/sellers")), null)));

    private Reply howTo(String q) {
        for (var e : HOW_TOS) {   // in order: the first topic that matches wins
            if (e.getKey().matcher(q).find()) return e.getValue();
        }
        return null;
    }

    // ------------------------------------------------------------------ helpers
    private Reply handoff(String question, String desk, String why) {
        Handoff h = munimLink(question, desk, switch (desk) {
            case "credit" -> "Open in Munim's credit desk";
            case "oncall" -> "Open in Munim's on-call desk";
            default -> "Ask Munim to investigate";
        });
        String text = h != null ? why : why + " Munim isn't connected to this Kosh account yet; ask your administrator to set it up.";
        return new Reply("handoff", text, List.of(), List.of(), h);
    }

    private Handoff munimLink(String question, String desk, String label) {
        if (!props.munim().configured()) return null;
        String base = props.munim().url().replaceAll("/+$", "");
        String url = base + "/?desk=" + desk + (question.isBlank() ? "" : "&ticket=" + URLEncoder.encode(question, StandardCharsets.UTF_8));
        return new Handoff(label, url, desk);
    }

    private Map<String, Long> houseBalances(UUID m, String ccy) {
        Map<String, Long> out = new java.util.HashMap<>();
        jdbc.query("SELECT type, balance FROM ledger_accounts WHERE merchant_id = ? AND currency = ? AND seller_id IS NULL",
                rs -> { out.put(rs.getString(1), rs.getLong(2)); }, m, ccy);
        return out;
    }

    private long sum(String sql, Object... args) {
        Long v = jdbc.queryForObject(sql, Long.class, args);
        return v == null ? 0 : v;
    }

    private static String inr(long minor) {
        return Money.display(minor, "INR");
    }
}
