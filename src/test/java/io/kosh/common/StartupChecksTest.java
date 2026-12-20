package io.kosh.common;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StartupChecksTest {

    private static KoshProperties props(String secret, boolean logToken, boolean publicMetrics) {
        return new KoshProperties(null, 0, new KoshProperties.Jwt(secret, 60), new KoshProperties.PasswordReset(15, logToken),
                null, null, null, null, null, null, null, null, new KoshProperties.Metrics(publicMetrics), new KoshProperties.Munim(""));
    }

    private static final String STRONG = "f3a9c1e07b5d4a2e9c8b7a6d5e4f3a2b1c0d9e8f";

    @Test
    void productionRefusesDevelopmentSettings() {
        var checks = new StartupChecks(props("dev-only-secret-change-me-0123456789abcdef", true, true), "production", "kosh");
        assertThat(checks.problems()).hasSize(4);
        assertThatThrownBy(checks::check).isInstanceOf(IllegalStateException.class).hasMessageContaining("KOSH_JWT_SECRET");
    }

    @Test
    void productionStartsWithSafeSettings() {
        new StartupChecks(props(STRONG, false, false), "production", "a-real-password").check();
    }

    @Test
    void developmentOnlyWarns() {
        new StartupChecks(props("dev-only-secret-change-me-0123456789abcdef", true, true), "development", "kosh").check();
    }

    @Test
    void shortSecretsAreRejected() {
        assertThat(new StartupChecks(props("too-short", false, false), "production", "x").problems()).hasSize(1);
    }
}
