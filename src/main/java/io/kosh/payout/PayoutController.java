package io.kosh.payout;

import io.kosh.auth.CurrentUser;
import io.kosh.common.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@RestController
public class PayoutController {

    private final PayoutService service;
    private final PayoutRepository payouts;
    private final CurrentUser currentUser;

    public PayoutController(PayoutService service, PayoutRepository payouts, CurrentUser currentUser) {
        this.service = service;
        this.payouts = payouts;
        this.currentUser = currentUser;
    }

    public record PayoutView(UUID id, UUID sellerId, String currency, long grossAmount, long advanceRepayment,
                             long netAmount, PayoutStatus status, String trigger, String bankReference,
                             String failureReason, UUID advanceId, Instant createdAt, Instant settledAt) {
        public static PayoutView of(Payout p) {
            return new PayoutView(p.getId(), p.getSellerId(), p.getCurrency(), p.getGrossAmount(), p.getAdvanceRepayment(),
                    p.getNetAmount(), p.getStatus(), p.getTrigger(), p.getBankReference(), p.getFailureReason(),
                    p.getAdvanceId(), p.getCreatedAt(), p.getSettledAt());
        }
    }

    public record PayOutRequest(@NotNull UUID sellerId, @Pattern(regexp = "[A-Z]{3}") String currency) {}

    public record ScheduleRequest(@NotNull @Pattern(regexp = "DAILY|WEEKLY|MANUAL") String frequency,
                                  @NotNull @Positive Long minimumAmount) {}

    /** Pay one seller their whole balance now. Safe to retry: a second call finds nothing left to pay. */
    @PostMapping("/v1/payouts")
    @ResponseStatus(HttpStatus.CREATED)
    public PayoutView payOut(@Valid @RequestBody PayOutRequest r) {
        return PayoutView.of(service.payOutSeller(currentUser.merchantId(), r.sellerId(), r.currency() == null ? "INR" : r.currency()));
    }

    /** Pay every seller above the minimum now, without waiting for the schedule. */
    @PostMapping("/v1/payouts/run")
    public List<PayoutView> runNow() {
        return service.runForMerchant(currentUser.merchantId(), "MANUAL").stream().map(PayoutView::of).toList();
    }

    @GetMapping("/v1/payouts")
    public PageResponse<PayoutView> list(@RequestParam(required = false) UUID sellerId,
                                         @RequestParam(required = false) PayoutStatus status,
                                         @RequestParam(defaultValue = "0") @Min(0) int page,
                                         @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        UUID m = currentUser.merchantId();
        PageRequest p = PageRequest.of(page, size);
        var result = sellerId != null ? payouts.findByMerchantIdAndSellerIdOrderByCreatedAtDesc(m, sellerId, p)
                : status != null ? payouts.findByMerchantIdAndStatusOrderByCreatedAtDesc(m, status, p)
                : payouts.findByMerchantIdOrderByCreatedAtDesc(m, p);
        return PageResponse.of(result, PayoutView::of);
    }

    @GetMapping("/v1/payouts/{id}")
    public PayoutView get(@PathVariable UUID id) {
        return PayoutView.of(service.get(currentUser.merchantId(), id));
    }

    @GetMapping("/v1/payout-schedule")
    public PayoutService.Schedule schedule() {
        return service.schedule(currentUser.merchantId());
    }

    @PutMapping("/v1/payout-schedule")
    public PayoutService.Schedule updateSchedule(@Valid @RequestBody ScheduleRequest r) {
        return service.updateSchedule(currentUser.merchantId(), r.frequency(), r.minimumAmount());
    }
}
