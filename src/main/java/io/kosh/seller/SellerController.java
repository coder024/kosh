package io.kosh.seller;

import io.kosh.auth.CurrentUser;
import io.kosh.common.PageResponse;
import io.kosh.ledger.LedgerAccountRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/v1/sellers")
public class SellerController {

    private final SellerService service;
    private final SellerRepository sellers;
    private final LedgerAccountRepository accounts;
    private final CurrentUser currentUser;

    public SellerController(SellerService service, SellerRepository sellers,
                            LedgerAccountRepository accounts, CurrentUser currentUser) {
        this.service = service;
        this.sellers = sellers;
        this.accounts = accounts;
        this.currentUser = currentUser;
    }

    public record CreateSellerRequest(
            @NotBlank @Size(max = 200) String name,
            @Email @Size(max = 320) String email,
            @Size(max = 100) String externalRef) {}

    public record SellerView(UUID id, String name, String email, String externalRef, Instant createdAt) {
        static SellerView of(Seller s) {
            return new SellerView(s.getId(), s.getName(), s.getEmail(), s.getExternalRef(), s.getCreatedAt());
        }
    }

    public record Balance(String currency, long available, UUID accountId) {}

    public record SellerDetail(SellerView seller, List<Balance> balances) {}

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public SellerView create(@Valid @RequestBody CreateSellerRequest req) {
        return SellerView.of(service.create(currentUser.merchantId(), req.name(), req.email(), req.externalRef()));
    }

    @GetMapping
    public PageResponse<SellerView> list(@RequestParam(defaultValue = "0") @Min(0) int page,
                                         @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        return PageResponse.of(sellers.findByMerchantIdOrderByCreatedAtDesc(currentUser.merchantId(),
                PageRequest.of(page, size)), SellerView::of);
    }

    @GetMapping("/{id}")
    public SellerDetail get(@PathVariable UUID id) {
        Seller seller = service.get(currentUser.merchantId(), id);
        List<Balance> balances = accounts.findBySellerIdAndTypeOrderByCurrency(seller.getId(), io.kosh.ledger.AccountType.SELLER_PAYABLE).stream()
                .map(a -> new Balance(a.getCurrency(), a.getBalance(), a.getId()))
                .toList();
        return new SellerDetail(SellerView.of(seller), balances);
    }
}
