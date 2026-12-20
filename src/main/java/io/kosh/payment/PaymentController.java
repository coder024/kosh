package io.kosh.payment;

import io.kosh.auth.CurrentUser;
import io.kosh.common.ApiException;
import io.kosh.common.PageResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.UUID;

@RestController
@RequestMapping("/v1/payments")
public class PaymentController {

    public static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    public static final String REPLAYED = "Idempotent-Replayed";

    private final PaymentService service;
    private final RefundService refundService;
    private final PaymentRepository payments;
    private final RefundRepository refunds;
    private final CurrentUser currentUser;

    public PaymentController(PaymentService service, RefundService refundService, PaymentRepository payments,
                             RefundRepository refunds, CurrentUser currentUser) {
        this.service = service;
        this.refundService = refundService;
        this.payments = payments;
        this.refunds = refunds;
        this.currentUser = currentUser;
    }

    public record PaymentView(UUID id, UUID sellerId, long amount, String currency, String settlementCurrency,
                              long settledAmount, Long fxRateMicros, long commissionAmount, long sellerAmount,
                              long refundedAmount, PaymentStatus status, String description, String idempotencyKey,
                              UUID journalEntryId, Instant createdAt) {
        public static PaymentView of(Payment p) {
            return new PaymentView(p.getId(), p.getSellerId(), p.getAmount(), p.getCurrency(), p.getSettlementCurrency(),
                    p.getSettledAmount(), p.getFxRateMicros(), p.getCommissionAmount(), p.getSellerAmount(),
                    p.getRefundedAmount(), p.getStatus(), p.getDescription(), p.getIdempotencyKey(),
                    p.getJournalEntryId(), p.getCreatedAt());
        }
    }

    public record RefundView(UUID id, UUID paymentId, long amount, String currency, long settledAmount,
                             long sellerReversal, long commissionReversal, String reason, Instant createdAt) {
        public static RefundView of(Refund r) {
            return new RefundView(r.getId(), r.getPaymentId(), r.getAmount(), r.getCurrency(), r.getSettledAmount(),
                    r.getSellerReversal(), r.getCommissionReversal(), r.getReason(), r.getCreatedAt());
        }
    }

    public record RefundRequest(@jakarta.validation.constraints.Positive Long amount,
                                @jakarta.validation.constraints.Size(max = 500) String reason) {}

    public record RefundResult(RefundView refund, PaymentView payment) {}

    @PostMapping
    public ResponseEntity<PaymentView> create(@RequestHeader(IDEMPOTENCY_KEY) String idempotencyKey,
                                              @Valid @RequestBody CreatePaymentRequest req) {
        checkKey(idempotencyKey);
        PaymentService.Result result = service.create(currentUser.merchantId(), idempotencyKey, req);
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(REPLAYED, String.valueOf(result.replayed()))
                .body(PaymentView.of(result.payment()));
    }

    /** Refund all (no amount) or part of a payment. Requires an Idempotency-Key, like payments. */
    @PostMapping("/{id}/refunds")
    public ResponseEntity<RefundResult> refund(@PathVariable UUID id, @RequestHeader(IDEMPOTENCY_KEY) String idempotencyKey,
                                               @Valid @RequestBody(required = false) RefundRequest req) {
        checkKey(idempotencyKey);
        RefundRequest body = req == null ? new RefundRequest(null, null) : req;
        RefundService.Result r = refundService.create(currentUser.merchantId(), id, idempotencyKey, body.amount(), body.reason());
        return ResponseEntity.status(HttpStatus.CREATED)
                .header(REPLAYED, String.valueOf(r.replayed()))
                .body(new RefundResult(RefundView.of(r.refund()), PaymentView.of(r.payment())));
    }

    @GetMapping("/{id}/refunds")
    public java.util.List<RefundView> refundsFor(@PathVariable UUID id) {
        Payment p = service.get(currentUser.merchantId(), id);
        return refunds.findByPaymentIdOrderByCreatedAt(p.getId()).stream().map(RefundView::of).toList();
    }

    private static void checkKey(String key) {
        if (key.isBlank() || key.length() > 255) {
            throw ApiException.badRequest("INVALID_IDEMPOTENCY_KEY", "Idempotency-Key must be 1 to 255 characters");
        }
    }

    @GetMapping("/{id}")
    public PaymentView get(@PathVariable UUID id) {
        return PaymentView.of(service.get(currentUser.merchantId(), id));
    }

    @GetMapping
    public PageResponse<PaymentView> list(@RequestParam(required = false) UUID sellerId,
                                          @RequestParam(defaultValue = "0") @Min(0) int page,
                                          @RequestParam(defaultValue = "50") @Min(1) @Max(200) int size) {
        UUID merchantId = currentUser.merchantId();
        PageRequest pageable = PageRequest.of(page, size);
        var result = sellerId == null
                ? payments.findByMerchantIdOrderByCreatedAtDesc(merchantId, pageable)
                : payments.findByMerchantIdAndSellerIdOrderByCreatedAtDesc(merchantId, sellerId, pageable);
        return PageResponse.of(result, PaymentView::of);
    }
}
