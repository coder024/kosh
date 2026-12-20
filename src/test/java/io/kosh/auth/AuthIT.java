package io.kosh.auth;

import io.kosh.support.Api;
import io.kosh.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AuthIT extends IntegrationTest {

    @Test
    void signupCreatesMerchantWithLedgerAccounts() {
        MerchantSession m = signupMerchant();
        Api.Response accounts = api.get("/v1/accounts", m.token());
        assertThat(accounts.status()).isEqualTo(200);
        // 5 house account types, for INR and USD
        assertThat(accounts.body().size()).isEqualTo(10);
    }

    @Test
    void duplicateEmailIsRejected() {
        String email = "dup-" + UUID.randomUUID() + "@example.com";
        Map<String, String> body = Map.of("businessName", "A", "email", email, "password", "correct-horse-battery");
        assertThat(api.post("/v1/auth/signup", null, body).status()).isEqualTo(201);
        Api.Response again = api.post("/v1/auth/signup", null, body);
        assertThat(again.status()).isEqualTo(409);
        assertThat(again.body().get("code").asString()).isEqualTo("EMAIL_TAKEN");
    }

    @Test
    void loginWithWrongPasswordFails() {
        String email = "login-" + UUID.randomUUID() + "@example.com";
        api.post("/v1/auth/signup", null, Map.of("businessName", "A", "email", email, "password", "correct-horse-battery"));

        assertThat(api.post("/v1/auth/login", null, Map.of("email", email, "password", "correct-horse-battery")).status())
                .isEqualTo(200);
        assertThat(api.post("/v1/auth/login", null, Map.of("email", email, "password", "wrong-password-123")).status())
                .isEqualTo(401);
        assertThat(api.post("/v1/auth/login", null, Map.of("email", "nobody@example.com", "password", "whatever-123")).status())
                .isEqualTo(401);
    }

    @Test
    void weakPasswordIsRejected() {
        Api.Response r = api.post("/v1/auth/signup", null,
                Map.of("businessName", "A", "email", "weak-" + UUID.randomUUID() + "@example.com", "password", "short"));
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.body().get("fields").has("password")).isTrue();
    }

    @Test
    void protectedEndpointsNeedAToken() {
        assertThat(api.get("/v1/accounts", null).status()).isEqualTo(401);
        assertThat(api.get("/v1/accounts", "not-a-jwt").status()).isEqualTo(401);
    }

    @Test
    void merchantCannotReachOpsEndpoints() {
        MerchantSession m = signupMerchant();
        assertThat(api.get("/v1/ops/trial-balance", m.token()).status()).isEqualTo(403);
    }

    @Test
    void adminCanReachOpsButNotMerchantEndpoints() {
        String token = api.post("/v1/auth/login", null, Map.of("email", ADMIN_EMAIL, "password", ADMIN_PASSWORD))
                .body().get("accessToken").asString();
        assertThat(api.get("/v1/ops/trial-balance", token).status()).isEqualTo(200);
        assertThat(api.get("/v1/accounts", token).status()).isEqualTo(403);
    }

    @Test
    void passwordResetRequestDoesNotRevealWhetherEmailExists() {
        assertThat(api.post("/v1/auth/password-reset/request", null, Map.of("email", "ghost@example.com")).status())
                .isEqualTo(202);
    }

    @Test
    void invalidResetTokenIsRejected() {
        Api.Response r = api.post("/v1/auth/password-reset/confirm", null,
                Map.of("token", "made-up-token", "newPassword", "another-long-password"));
        assertThat(r.status()).isEqualTo(400);
        assertThat(r.body().get("code").asString()).isEqualTo("INVALID_RESET_TOKEN");
    }
}
