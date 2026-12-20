package io.kosh.payment;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * @param amount              in minor units: 50000 = ₹500.00
 * @param commissionBps       optional override of the merchant's default commission (1500 = 15%)
 * @param settlementCurrency  optional: split and owe the seller in this currency instead (e.g. a
 *                            USD payment settled to an Indian tutor in INR)
 */
public record CreatePaymentRequest(
        @NotNull UUID sellerId,
        @NotNull @Positive Long amount,
        @NotNull @Pattern(regexp = "[A-Z]{3}", message = "must be an ISO 4217 code like INR") String currency,
        @Size(max = 500) String description,
        @Min(0) @Max(10_000) Integer commissionBps,
        @Pattern(regexp = "[A-Z]{3}", message = "must be an ISO 4217 code like INR") String settlementCurrency) {

    public String settlementOrDefault() {
        return settlementCurrency == null ? currency : settlementCurrency;
    }

    /** Stable fingerprint of the request, used to detect an Idempotency-Key reused with a different body. */
    String fingerprint() {
        return String.join("|", "payment", sellerId.toString(), amount.toString(), currency,
                description == null ? "" : description,
                commissionBps == null ? "" : commissionBps.toString(),
                settlementOrDefault());
    }
}
