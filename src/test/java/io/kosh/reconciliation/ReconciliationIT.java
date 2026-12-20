package io.kosh.reconciliation;

import io.kosh.payout.PayoutService;
import io.kosh.support.Api;
import io.kosh.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ReconciliationIT extends IntegrationTest {

    @Autowired PayoutService payouts;
    @org.springframework.boot.test.web.server.LocalServerPort int port;

    private MerchantSession busyMerchant() {
        MerchantSession m = signupMerchant();
        UUID a = createSeller(m, "A");
        UUID p = payOk(m, a, 100_000);
        payOk(m, a, 50_000);
        refund(m, p, "rec-r", 10_000);
        api.post("/v1/payouts", m.token(), Map.of("sellerId", a.toString()));
        payouts.settleDue();
        return m;
    }

    @Test
    void cleanBooksReconcileWithNoDiscrepancies() {
        MerchantSession m = busyMerchant();
        Api.Response r = api.post("/v1/reconciliations", m.token(), Map.of());
        assertThat(r.status()).isEqualTo(201);
        assertThat(r.body().get("status").asString()).isEqualTo("CLEAN");
        assertThat(r.body().get("matched").asInt()).isEqualTo(4);  // 2 payments, 1 refund, 1 payout
    }

    @Test
    void tamperedFeedShowsEachKindOfDiscrepancy() {
        MerchantSession m = busyMerchant();
        var r = api.post("/v1/reconciliations", m.token(), Map.of("simulateErrors", true)).body();
        assertThat(r.get("status").asString()).isEqualTo("DISCREPANCIES");
        assertThat(r.get("missingInBank").asInt()).isEqualTo(1);
        assertThat(r.get("amountMismatches").asInt()).isEqualTo(1);
        assertThat(r.get("unexpectedInBank").asInt()).isEqualTo(1);
        assertThat(r.get("discrepancies").size()).isEqualTo(3);
        assertThat(api.get("/v1/reconciliations", m.token()).body().size()).isEqualTo(1);
    }

    @Test
    void uploadedCsvStatementIsReconciled() throws Exception {
        MerchantSession m = busyMerchant();
        HttpClient http = HttpClient.newHttpClient();
        String csv = http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/bank/statement.csv"))
                .header("Authorization", "Bearer " + m.token()).build(), HttpResponse.BodyHandlers.ofString()).body();
        assertThat(csv).startsWith("date,reference,direction,amount,currency,description");

        // Clean statement: everything matches
        assertThat(upload(http, m, csv)).contains("\"status\":\"CLEAN\"");

        // Someone edited the refund amount in the file
        String edited = csv.replace(",DEBIT,100.00,INR", ",DEBIT,1000.00,INR");
        assertThat(upload(http, m, edited)).contains("AMOUNT_MISMATCH");
    }

    private String upload(HttpClient http, MerchantSession m, String csv) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/v1/reconciliations/upload"))
                .header("Authorization", "Bearer " + m.token()).header("Content-Type", "text/csv")
                .POST(HttpRequest.BodyPublishers.ofString(csv)).build(), HttpResponse.BodyHandlers.ofString()).body();
    }
}
