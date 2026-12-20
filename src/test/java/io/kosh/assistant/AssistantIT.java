package io.kosh.assistant;

import io.kosh.support.Api;
import io.kosh.support.IntegrationTest;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** The shared test configuration sets kosh.munim.url=https://munim.example.com/. */
class AssistantIT extends IntegrationTest {

    private Api.Response ask(MerchantSession m, String q) {
        return api.post("/v1/assistant/messages", m.token(), Map.of("message", q));
    }

    private String fact(Api.Response r, String label) {
        for (var f : r.body().get("facts")) if (f.get("label").asString().equals(label)) return f.get("value").asString();
        throw new AssertionError("no fact " + label + " in " + r.body());
    }

    @Test
    void answersBalancesFromTheLedger() {
        MerchantSession m = signupMerchant();
        payOk(m, createSeller(m, "Asha Verma"), 100_000);
        Api.Response r = ask(m, "How much money is at the bank?");
        assertThat(r.body().get("intent").asString()).isEqualTo("balances");
        assertThat(fact(r, "Money at the bank")).isEqualTo("₹1,000.00");
        assertThat(fact(r, "Owed to sellers")).isEqualTo("₹850.00");
        assertThat(fact(r, "Yours to use")).isEqualTo("₹150.00");
    }

    @Test
    void knowsSellersByFirstName() {
        MerchantSession m = signupMerchant();
        payOk(m, createSeller(m, "Imran Qureshi"), 60_000);
        Api.Response r = ask(m, "how much do we owe imran?");
        assertThat(r.body().get("intent").asString()).isEqualTo("seller");
        assertThat(fact(r, "Owed now")).isEqualTo("₹510.00");
        assertThat(r.body().get("handoff").get("url").asString()).contains("desk=support");
    }

    @Test
    void countsPaymentsForAPeriod() {
        MerchantSession m = signupMerchant();
        UUID s = createSeller(m, "Lakshmi Iyer");
        payOk(m, s, 10_000);
        payOk(m, s, 20_000);
        Api.Response r = ask(m, "how many payments today?");
        assertThat(fact(r, "Payments today")).isEqualTo("2");
        assertThat(fact(r, "Total collected")).isEqualTo("₹300.00");
    }

    @Test
    void explainsPayoutsAndAdvances() {
        MerchantSession m = signupMerchant();
        assertThat(fact(ask(m, "When is the next payout?"), "Schedule")).isEqualTo("Every day at 10:00 IST");
        assertThat(fact(ask(m, "any advance applications?"), "Waiting for a decision")).isEqualTo("0");
    }

    @Test
    void howToQuestionsLinkToThePage() {
        MerchantSession m = signupMerchant();
        Api.Response r = ask(m, "How do I refund a payment?");
        assertThat(r.body().get("intent").asString()).isEqualTo("how-to");
        assertThat(r.body().get("actions").get(0).get("path").asString()).isEqualTo("/dashboard/payments");
        assertThat(ask(m, "how can I give an advance to a seller").body().get("actions").get(0).get("path").asString())
                .isEqualTo("/dashboard/advances");
    }

    @Test
    void investigationsAreHandedToMunimWithTheQuestion() {
        MerchantSession m = signupMerchant();
        Api.Response r = ask(m, "Kabir was charged twice for his maths class");
        assertThat(r.body().get("intent").asString()).isEqualTo("handoff");
        String url = r.body().get("handoff").get("url").asString();
        assertThat(url).startsWith("https://munim.example.com/?desk=support&ticket=").contains("charged+twice");
        assertThat(ask(m, "we are seeing 500 errors on payouts").body().get("handoff").get("desk").asString()).isEqualTo("oncall");
        assertThat(ask(m, "check this seller's bank statement").body().get("handoff").get("desk").asString()).isEqualTo("credit");
    }

    @Test
    void neverSeesAnotherMerchantsSellers() {
        MerchantSession a = signupMerchant();
        MerchantSession b = signupMerchant();
        payOk(b, createSeller(b, "Zubair Ansari"), 50_000);
        assertThat(ask(a, "how much do we owe Zubair").body().get("intent").asString()).isNotEqualTo("seller");
    }

    @Test
    void configTellsTheDashboardWhereMunimIs() {
        var c = api.get("/v1/assistant/config", signupMerchant().token()).body();
        assertThat(c.get("munimConnected").asBoolean()).isTrue();
    }
}
