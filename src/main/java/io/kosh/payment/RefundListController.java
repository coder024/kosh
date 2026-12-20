package io.kosh.payment;

import io.kosh.auth.CurrentUser;
import io.kosh.common.PageResponse;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class RefundListController {

    private final RefundRepository refunds;
    private final CurrentUser currentUser;

    public RefundListController(RefundRepository refunds, CurrentUser currentUser) {
        this.refunds = refunds;
        this.currentUser = currentUser;
    }

    @GetMapping("/v1/refunds")
    public PageResponse<PaymentController.RefundView> list(@RequestParam(defaultValue = "0") @Min(0) int page,
                                                           @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        return PageResponse.of(refunds.findByMerchantIdOrderByCreatedAtDesc(currentUser.merchantId(), PageRequest.of(page, size)),
                PaymentController.RefundView::of);
    }
}
