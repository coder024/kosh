package io.kosh.ledger;

import io.kosh.auth.CurrentUser;
import io.kosh.common.PageResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/v1")
public class AccountController {

    private final LedgerService ledger;
    private final LedgerAccountRepository accounts;
    private final PostingRepository postings;
    private final CurrentUser currentUser;

    public AccountController(LedgerService ledger, LedgerAccountRepository accounts,
                             PostingRepository postings, CurrentUser currentUser) {
        this.ledger = ledger;
        this.accounts = accounts;
        this.postings = postings;
        this.currentUser = currentUser;
    }

    public record AccountView(UUID id, AccountType type, UUID sellerId, String currency,
                              Direction normalSide, long balance) {
        static AccountView of(LedgerAccount a) {
            return new AccountView(a.getId(), a.getType(), a.getSellerId(), a.getCurrency(),
                    a.getNormalSide(), a.getBalance());
        }
    }

    public record PostingView(long id, UUID entryId, Direction direction, long amount,
                              String currency, long balanceAfter, Instant createdAt) {
        static PostingView of(Posting p) {
            return new PostingView(p.getId(), p.getEntryId(), p.getDirection(), p.getAmount(),
                    p.getCurrency(), p.getBalanceAfter(), p.getCreatedAt());
        }
    }

    @GetMapping("/accounts")
    public List<AccountView> list() {
        return accounts.findByMerchantIdOrderByTypeAscCurrencyAsc(currentUser.merchantId())
                .stream().map(AccountView::of).toList();
    }

    @GetMapping("/accounts/{id}")
    public AccountView get(@PathVariable UUID id) {
        return AccountView.of(ledger.accountForMerchant(id, currentUser.merchantId()));
    }

    /** Account statement, newest first. */
    @GetMapping("/accounts/{id}/postings")
    public PageResponse<PostingView> postings(@PathVariable UUID id,
                                              @RequestParam(defaultValue = "0") @Min(0) int page,
                                              @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        LedgerAccount account = ledger.accountForMerchant(id, currentUser.merchantId());
        return PageResponse.of(postings.findByAccountIdOrderByIdDesc(account.getId(), PageRequest.of(page, size)),
                PostingView::of);
    }

    @GetMapping("/ledger/trial-balance")
    public List<LedgerService.TrialBalanceLine> trialBalance() {
        return ledger.trialBalance(currentUser.merchantId());
    }
}
