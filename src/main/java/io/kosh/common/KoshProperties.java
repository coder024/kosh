package io.kosh.common;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Set;

@ConfigurationProperties(prefix = "kosh")
public record KoshProperties(
        Set<String> supportedCurrencies,
        long maxPaymentAmount,
        Jwt jwt,
        PasswordReset passwordReset,
        Bootstrap bootstrap,
        Jobs jobs,
        Outbox outbox,
        Kafka kafka,
        Bank bank,
        Advances advances,
        Redis redis,
        RateLimits rateLimits,
        Metrics metrics,
        Munim munim) {

    public record Munim(String url) {
        public boolean configured() { return url != null && !url.isBlank(); }
    }

    public record Redis(boolean enabled) {}

    public record RateLimits(int apiPerMinute, int authPerMinute) {}

    public record Metrics(boolean publicEndpoint) {}

    public record Jobs(boolean enabled) {}

    public record Outbox(long pollMs, int batchSize) {}

    public record Kafka(boolean enabled, String topic) {}

    public record Bank(long settleDelaySeconds) {}

    public record Advances(int feeBps, int repaymentRateBps, int limitMultiplier) {}

    public record Jwt(String secret, long ttlMinutes) {}

    public record PasswordReset(long ttlMinutes, boolean logToken) {}

    /** Optional first ADMIN user, created on startup when both values are set. */
    public record Bootstrap(String adminEmail, String adminPassword) {}

    public boolean supportsCurrency(String currency) {
        return supportedCurrencies.contains(currency);
    }
}
