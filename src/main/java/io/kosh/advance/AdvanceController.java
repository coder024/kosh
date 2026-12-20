package io.kosh.advance;

import io.kosh.auth.CurrentUser;
import io.kosh.common.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
public class AdvanceController {

    private final AdvanceService service;
    private final AdvanceRepository advances;
    private final CurrentUser currentUser;

    public AdvanceController(AdvanceService service, AdvanceRepository advances, CurrentUser currentUser) {
        this.service = service;
        this.advances = advances;
        this.currentUser = currentUser;
    }

    public record AdvanceView(UUID id, UUID sellerId, String currency, long amount, long fee, int repaymentRateBps,
                              long outstanding, long eligibleLimit, Long declaredMonthlyRevenue, String purpose,
                              AdvanceStatus status, String decisionNote, Instant createdAt, Instant decidedAt,
                              Instant disbursedAt, Instant repaidAt) {
        public static AdvanceView of(Advance a) {
            return new AdvanceView(a.getId(), a.getSellerId(), a.getCurrency(), a.getAmount(), a.getFee(),
                    a.getRepaymentRateBps(), a.getOutstanding(), a.getEligibleLimit(), a.getDeclaredMonthlyRevenue(),
                    a.getPurpose(), a.getStatus(), a.getDecisionNote(), a.getCreatedAt(), a.getDecidedAt(),
                    a.getDisbursedAt(), a.getRepaidAt());
        }
    }

    public record ApplyRequest(@NotNull UUID sellerId, @NotNull @Positive Long amount,
                               @NotNull @Pattern(regexp = "[A-Z]{3}") String currency,
                               @PositiveOrZero Long declaredMonthlyRevenue, @Size(max = 500) String purpose) {}

    public record Decision(@Size(max = 500) String note) {}

    @GetMapping("/v1/sellers/{sellerId}/advance-eligibility")
    public AdvanceService.Eligibility eligibility(@PathVariable UUID sellerId, @RequestParam(defaultValue = "INR") String currency) {
        return service.eligibility(currentUser.merchantId(), sellerId, currency);
    }

    @PostMapping("/v1/advances")
    @ResponseStatus(HttpStatus.CREATED)
    public AdvanceView apply(@Valid @RequestBody ApplyRequest r) {
        return AdvanceView.of(service.apply(currentUser.merchantId(), r.sellerId(), r.amount(), r.currency(),
                r.declaredMonthlyRevenue(), r.purpose()));
    }

    @GetMapping("/v1/advances")
    public PageResponse<AdvanceView> list(@RequestParam(required = false) UUID sellerId,
                                          @RequestParam(defaultValue = "0") @Min(0) int page,
                                          @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        UUID m = currentUser.merchantId();
        PageRequest p = PageRequest.of(page, size);
        return PageResponse.of(sellerId == null ? advances.findByMerchantIdOrderByCreatedAtDesc(m, p)
                : advances.findByMerchantIdAndSellerIdOrderByCreatedAtDesc(m, sellerId, p), AdvanceView::of);
    }

    @GetMapping("/v1/advances/{id}")
    public AdvanceView get(@PathVariable UUID id) {
        return AdvanceView.of(service.get(currentUser.merchantId(), id));
    }

    @PostMapping("/v1/advances/{id}/approve")
    public AdvanceView approve(@PathVariable UUID id, @Valid @RequestBody(required = false) Decision d) {
        return AdvanceView.of(service.decide(currentUser.merchantId(), id, true, d == null ? null : d.note()));
    }

    @PostMapping("/v1/advances/{id}/reject")
    public AdvanceView reject(@PathVariable UUID id, @Valid @RequestBody(required = false) Decision d) {
        return AdvanceView.of(service.decide(currentUser.merchantId(), id, false, d == null ? null : d.note()));
    }

    @PostMapping("/v1/advances/{id}/disburse")
    public AdvanceView disburse(@PathVariable UUID id) {
        return AdvanceView.of(service.disburse(currentUser.merchantId(), id));
    }
}
