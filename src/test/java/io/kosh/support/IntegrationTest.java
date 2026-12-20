package io.kosh.support;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Boots the whole app on a random port against a real Postgres.
 * By default Postgres runs in Docker via Testcontainers. Set KOSH_TEST_DB_URL to use an
 * existing database instead (handy when Docker is not available).
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
// Generous limits: every test signs up from 127.0.0.1. Rate-limit tests override these.
@TestPropertySource(properties = {"kosh.rate-limits.api-per-minute=1000000", "kosh.rate-limits.auth-per-minute=1000000",
        "kosh.munim.url=https://munim.example.com/"})
public abstract class IntegrationTest {

    public static final String ADMIN_EMAIL = "admin@kosh.test";
    public static final String ADMIN_PASSWORD = "admin-password-for-tests";

    private static PostgreSQLContainer postgres;

    @DynamicPropertySource
    static void database(DynamicPropertyRegistry registry) {
        String externalUrl = System.getenv("KOSH_TEST_DB_URL");
        if (externalUrl != null) {
            registry.add("spring.datasource.url", () -> externalUrl);
            registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("KOSH_TEST_DB_USER", "kosh"));
            registry.add("spring.datasource.password", () -> System.getenv().getOrDefault("KOSH_TEST_DB_PASSWORD", "kosh"));
        } else {
            synchronized (IntegrationTest.class) {
                if (postgres == null) {
                    postgres = new PostgreSQLContainer("postgres:16-alpine");
                    postgres.start();
                }
            }
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", postgres::getUsername);
            registry.add("spring.datasource.password", postgres::getPassword);
        }
        registry.add("kosh.bootstrap.admin-email", () -> ADMIN_EMAIL);
        registry.add("kosh.bootstrap.admin-password", () -> ADMIN_PASSWORD);
        registry.add("kosh.password-reset.log-token", () -> "false");
        // Background jobs off: tests call them directly, so results are deterministic
        registry.add("kosh.jobs.enabled", () -> "false");
        registry.add("kosh.bank.settle-delay-seconds", () -> "0");
    }

    @LocalServerPort
    int port;

    protected Api api;

    @BeforeEach
    void setUpApi() {
        api = new Api(port);
    }

    public record MerchantSession(String token, UUID merchantId) {}

    protected MerchantSession signupMerchant() {
        String email = "owner-" + UUID.randomUUID() + "@example.com";
        Api.Response r = api.post("/v1/auth/signup", null, Map.of(
                "businessName", "TutorHub " + email.substring(6, 14),
                "email", email,
                "password", "correct-horse-battery"));
        assertThat(r.status()).isEqualTo(201);
        return new MerchantSession(r.body().get("token").get("accessToken").asString(),
                UUID.fromString(r.body().get("merchantId").asString()));
    }

    protected UUID createSeller(MerchantSession m, String name) {
        Api.Response r = api.post("/v1/sellers", m.token(), Map.of("name", name));
        assertThat(r.status()).isEqualTo(201);
        return UUID.fromString(r.body().get("id").asString());
    }

    protected Api.Response pay(MerchantSession m, String idempotencyKey, Map<String, Object> body) {
        return api.post("/v1/payments", m.token(), body, Map.of("Idempotency-Key", idempotencyKey));
    }

    protected long balance(MerchantSession m, String type, String currency) {
        Api.Response r = api.get("/v1/accounts", m.token());
        for (var a : r.body()) {
            if (a.get("type").asString().equals(type) && a.get("currency").asString().equals(currency)
                    && a.get("sellerId").isNull()) {
                return a.get("balance").asLong();
            }
        }
        throw new AssertionError("No " + type + " " + currency + " account");
    }

    protected UUID createSeller(MerchantSession m, String name, String externalRef) {
        Api.Response r = api.post("/v1/sellers", m.token(), Map.of("name", name, "externalRef", externalRef));
        assertThat(r.status()).isEqualTo(201);
        return UUID.fromString(r.body().get("id").asString());
    }

    protected UUID payOk(MerchantSession m, UUID sellerId, long amount) {
        Api.Response r = pay(m, UUID.randomUUID().toString(), Map.of("sellerId", sellerId.toString(), "amount", amount, "currency", "INR"));
        assertThat(r.status()).isEqualTo(201);
        return UUID.fromString(r.body().get("id").asString());
    }

    protected Api.Response refund(MerchantSession m, UUID paymentId, String key, Integer amount) {
        Map<String, Object> body = new java.util.HashMap<>();
        if (amount != null) body.put("amount", amount);
        return api.post("/v1/payments/" + paymentId + "/refunds", m.token(), body, Map.of("Idempotency-Key", key));
    }

    /** Balance of any account type, house or seller-level. */
    protected long accountBalance(MerchantSession m, String type, String currency, UUID sellerIdOrNull) {
        for (var a : api.get("/v1/accounts", m.token()).body()) {
            boolean sellerMatches = sellerIdOrNull == null ? a.get("sellerId").isNull()
                    : !a.get("sellerId").isNull() && a.get("sellerId").asString().equals(sellerIdOrNull.toString());
            if (a.get("type").asString().equals(type) && a.get("currency").asString().equals(currency) && sellerMatches) {
                return a.get("balance").asLong();
            }
        }
        throw new AssertionError("No " + type + " " + currency + " account");
    }

    protected void assertBooksBalance(MerchantSession m) {
        for (var line : api.get("/v1/ledger/trial-balance", m.token()).body()) {
            assertThat(line.get("balanced").asBoolean()).as("trial balance " + line).isTrue();
        }
    }

    protected long sellerBalance(MerchantSession m, UUID sellerId, String currency) {
        Api.Response r = api.get("/v1/sellers/" + sellerId, m.token());
        for (var b : r.body().get("balances")) {
            if (b.get("currency").asString().equals(currency)) return b.get("available").asLong();
        }
        throw new AssertionError("No balance in " + currency);
    }
}
