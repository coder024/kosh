package io.kosh.ledger;

import io.kosh.support.Api;
import io.kosh.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Even code that bypasses the app (a bad migration, a manual SQL fix) cannot break the books. */
class LedgerInvariantIT extends IntegrationTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    @Test
    void databaseRejectsUnbalancedEntry() {
        MerchantSession m = signupMerchant();
        UUID funds = accountId(m, "CUSTOMER_FUNDS");
        UUID revenue = accountId(m, "PLATFORM_REVENUE");
        UUID entry = UUID.randomUUID();

        assertThatThrownBy(() -> tx.executeWithoutResult(s -> {
            jdbc.update("INSERT INTO journal_entries (id, merchant_id, reference_type, reference_id) VALUES (?, ?, 'TEST', ?)",
                    entry, m.merchantId(), UUID.randomUUID());
            jdbc.update("INSERT INTO postings (entry_id, account_id, direction, amount, currency, balance_after) VALUES (?, ?, 'DEBIT', 1000, 'INR', 0)",
                    entry, funds);
            jdbc.update("INSERT INTO postings (entry_id, account_id, direction, amount, currency, balance_after) VALUES (?, ?, 'CREDIT', 999, 'INR', 0)",
                    entry, revenue);
        })).hasStackTraceContaining("unbalanced");
    }

    @Test
    void postingsCannotBeEditedOrDeleted() {
        MerchantSession m = signupMerchant();
        UUID seller = createSeller(m, "Immutable");
        pay(m, "immutable-1", Map.of("sellerId", seller.toString(), "amount", 1000, "currency", "INR"));

        assertThatThrownBy(() -> jdbc.update("UPDATE postings SET amount = 1 WHERE account_id = ?", accountId(m, "CUSTOMER_FUNDS")))
                .hasStackTraceContaining("append-only");
        assertThatThrownBy(() -> jdbc.update("DELETE FROM postings WHERE account_id = ?", accountId(m, "CUSTOMER_FUNDS")))
                .hasStackTraceContaining("append-only");
    }

    private UUID accountId(MerchantSession m, String type) {
        Api.Response r = api.get("/v1/accounts", m.token());
        for (var a : r.body()) {
            if (a.get("type").asString().equals(type) && a.get("currency").asString().equals("INR")) {
                return UUID.fromString(a.get("id").asString());
            }
        }
        throw new AssertionError();
    }
}
