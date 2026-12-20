package io.kosh.ledger;

import io.kosh.common.ApiException;
import io.kosh.common.KoshProperties;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * The only class allowed to move money. Everything else describes what should happen
 * as PostingLines and hands them here.
 */
@Service
public class LedgerService {

    private final LedgerAccountRepository accounts;
    private final JournalEntryRepository entries;
    private final PostingRepository postings;
    private final KoshProperties props;

    public LedgerService(LedgerAccountRepository accounts, JournalEntryRepository entries,
                         PostingRepository postings, KoshProperties props) {
        this.accounts = accounts;
        this.entries = entries;
        this.postings = postings;
        this.props = props;
    }

    /** Creates the merchant's house accounts for every supported currency. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void openMerchantAccounts(UUID merchantId) {
        for (String currency : props.supportedCurrencies()) {
            for (AccountType type : AccountType.values()) {
                if (!type.perSeller()) accounts.save(LedgerAccount.house(merchantId, type, currency));
            }
        }
    }

    /** Creates a seller's payable account for every supported currency. */
    @Transactional(propagation = Propagation.MANDATORY)
    public void openSellerAccounts(UUID merchantId, UUID sellerId) {
        for (String currency : props.supportedCurrencies()) {
            for (AccountType type : AccountType.values()) {
                if (type.perSeller()) accounts.save(LedgerAccount.forSeller(merchantId, sellerId, type, currency));
            }
        }
    }

    public UUID houseAccountId(UUID merchantId, AccountType type, String currency) {
        return accounts.findHouseAccountId(merchantId, type, currency)
                .orElseThrow(() -> new IllegalStateException(
                        "Missing " + type + " " + currency + " account for merchant " + merchantId));
    }

    public UUID sellerAccountId(UUID sellerId, String currency) {
        return sellerAccountId(sellerId, AccountType.SELLER_PAYABLE, currency);
    }

    public UUID sellerAccountId(UUID sellerId, AccountType type, String currency) {
        return accounts.findSellerAccountId(sellerId, type, currency)
                .orElseThrow(() -> new IllegalStateException(
                        "Missing " + type + " account in " + currency + " for seller " + sellerId));
    }

    /**
     * Locks one account and returns its current balance. For decisions that depend on a
     * balance (how much to pay out), so the balance cannot change before the posting.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public long lockedBalance(UUID accountId) {
        return accounts.lockAllInIdOrder(List.of(accountId)).getFirst().getBalance();
    }

    /**
     * Locks every account a later post() will touch, in id order, and returns their balances.
     * Use it when a decision depends on a balance: taking all the locks up front, in the same
     * order every writer uses, is what keeps concurrent writers from deadlocking.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<UUID, Long> lockBalances(java.util.Collection<UUID> accountIds) {
        Map<UUID, Long> out = new HashMap<>();
        for (LedgerAccount a : accounts.lockAllInIdOrder(new TreeSet<>(accountIds))) out.put(a.getId(), a.getBalance());
        return out;
    }

    /**
     * Records one balanced journal entry. Must run inside the caller's transaction so the
     * ledger write and the business record (payment, payout, ...) commit or roll back together.
     *
     * 1. Check the lines balance per currency (the database checks again at commit).
     * 2. Lock every touched account, always in id order, so concurrent writers cannot deadlock.
     * 3. Apply each line to its account and append a posting with the resulting balance.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public JournalEntry post(UUID merchantId, String referenceType, UUID referenceId,
                             String description, List<PostingLine> lines) {
        validate(lines);

        Set<UUID> accountIds = lines.stream().map(PostingLine::accountId)
                .collect(Collectors.toCollection(TreeSet::new));
        Map<UUID, LedgerAccount> locked = accounts.lockAllInIdOrder(accountIds).stream()
                .collect(Collectors.toMap(LedgerAccount::getId, Function.identity()));
        if (locked.size() != accountIds.size()) {
            throw new IllegalStateException("Unknown ledger account in " + accountIds);
        }

        JournalEntry entry = entries.save(new JournalEntry(merchantId, referenceType, referenceId, description));

        List<Posting> rows = new ArrayList<>(lines.size());
        for (PostingLine line : lines) {
            LedgerAccount account = locked.get(line.accountId());
            if (!account.getMerchantId().equals(merchantId)) {
                throw new IllegalStateException("Account " + account.getId() + " belongs to another merchant");
            }
            if (!account.getCurrency().equals(line.currency())) {
                throw new IllegalStateException("Currency mismatch on account " + account.getId());
            }
            long balanceAfter = account.apply(line.direction(), line.amount());
            rows.add(new Posting(entry.getId(), account.getId(), line.direction(), line.amount(),
                    line.currency(), balanceAfter));
        }
        postings.saveAll(rows);
        return entry;
    }

    static void validate(List<PostingLine> lines) {
        if (lines == null || lines.size() < 2) {
            throw new IllegalArgumentException("A journal entry needs at least two lines");
        }
        Map<String, Long> net = new HashMap<>();
        for (PostingLine line : lines) {
            if (line.amount() <= 0) {
                throw new IllegalArgumentException("Posting amounts must be positive");
            }
            long signed = line.direction() == Direction.DEBIT ? line.amount() : -line.amount();
            net.merge(line.currency(), signed, Math::addExact);
        }
        net.forEach((currency, diff) -> {
            if (diff != 0) {
                throw new IllegalArgumentException("Entry unbalanced in " + currency + " by " + diff);
            }
        });
    }

    public record TrialBalanceLine(String currency, long totalDebits, long totalCredits, boolean balanced) {}

    /** Sum of all debits and credits per currency. If the ledger is healthy they are equal. */
    public List<TrialBalanceLine> trialBalance(UUID merchantIdOrNull) {
        List<PostingRepository.CurrencyTotals> totals = merchantIdOrNull == null
                ? postings.totalsByCurrency()
                : postings.totalsByCurrencyForMerchant(merchantIdOrNull);
        return totals.stream()
                .map(t -> new TrialBalanceLine(t.getCurrency(), t.getTotalDebits(), t.getTotalCredits(),
                        t.getTotalDebits() == t.getTotalCredits()))
                .toList();
    }

    public LedgerAccount accountForMerchant(UUID accountId, UUID merchantId) {
        return accounts.findByIdAndMerchantId(accountId, merchantId)
                .orElseThrow(() -> ApiException.notFound("Account"));
    }
}
