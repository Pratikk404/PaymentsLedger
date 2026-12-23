package com.paymentsledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;

import com.fasterxml.jackson.databind.JsonNode;
import com.paymentsledger.service.IdempotencyService;
import com.paymentsledger.support.AbstractIntegrationTest;
import com.paymentsledger.support.ApiResponse;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

class KeyAndEntriesCommitAtomicallyTest extends AbstractIntegrationTest {

    @MockitoSpyBean
    private IdempotencyService idempotencyService;

    @Test
    void failureAfterEntriesRollsBackKeyAndLedgerWrites() {
        long source = createAccount("Atomic Source " + newKey(), "USD", false);
        long destination = createAccount("Atomic Dest " + newKey(), "USD", false);
        fund(source, 1000);
        long intentId = approvedIntent(source, destination, 300, "USD");
        long transfersBefore = jdbc.queryForObject("SELECT count(*) FROM transfers", Long.class);
        String key = newKey();

        doThrow(new IllegalStateException("simulated crash before commit"))
                .when(idempotencyService)
                .store(anyString(), anyString(), any(byte[].class), anyInt(), any(JsonNode.class));

        ApiResponse response = executeIntent(key, intentId);

        assertThat(response.status()).isEqualTo(500);
        assertThat(client.get("/api/payment-intents/" + intentId).text("status")).isEqualTo("APPROVED");
        Long storedKeys = jdbc.queryForObject(
                "SELECT count(*) FROM idempotency_keys WHERE idempotency_key = ?", Long.class, key);
        assertThat(storedKeys).isZero();
        Long destinationEntries = jdbc.queryForObject(
                "SELECT count(*) FROM entries WHERE account_id = ?", Long.class, destination);
        assertThat(destinationEntries).isZero();
        Long transfersAfter = jdbc.queryForObject("SELECT count(*) FROM transfers", Long.class);
        assertThat(transfersAfter).isEqualTo(transfersBefore);
        assertThat(balance(destination)).isZero();
        assertThat(balance(source)).isEqualTo(1000);
    }
}
