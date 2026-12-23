package com.paymentsledger;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

import com.paymentsledger.service.IdempotencyService;
import com.paymentsledger.support.AbstractIntegrationTest;
import com.paymentsledger.support.ApiResponse;

import org.junit.jupiter.api.Test;

class IdempotencyApiTest extends AbstractIntegrationTest {

    @Test
    void sameKeyAndPayloadReplaysOriginalResponseAndMovesMoneyOnce() {
        long source = createAccount("Replay Source " + newKey(), "USD", true);
        long destination = createAccount("Replay Dest " + newKey(), "USD", false);
        String key = newKey();

        ApiResponse first = postTransfer(key, source, destination, 500, "USD");
        ApiResponse second = postTransfer(key, source, destination, 500, "USD");

        assertThat(first.status()).isEqualTo(201);
        assertThat(second.status()).isEqualTo(201);
        assertThat(second.json()).isEqualTo(first.json());
        assertThat(balance(destination)).isEqualTo(500);
        Long entries = jdbc.queryForObject(
                "SELECT count(*) FROM entries WHERE transfer_id = ?", Long.class, first.longValue("id"));
        assertThat(entries).isEqualTo(2L);
    }

    @Test
    void sameKeyWithDifferentPayloadIsRejectedWith422() {
        long source = createAccount("Reuse Source " + newKey(), "USD", true);
        long destination = createAccount("Reuse Dest " + newKey(), "USD", false);
        String key = newKey();

        ApiResponse first = postTransfer(key, source, destination, 500, "USD");
        ApiResponse second = postTransfer(key, source, destination, 501, "USD");

        assertThat(first.status()).isEqualTo(201);
        assertThat(second.status()).isEqualTo(422);
        assertThat(second.text("title")).isEqualTo("Idempotency-Key is already used");
        assertThat(second.text("type")).contains("docs/idempotency.md");
        assertThat(balance(destination)).isEqualTo(500);
        Long destinationEntries = jdbc.queryForObject(
                "SELECT count(*) FROM entries WHERE account_id = ?", Long.class, destination);
        assertThat(destinationEntries).isEqualTo(1L);
    }

    @Test
    void sameKeyOnDifferentOperationIsRejectedWith422() {
        String key = newKey();
        ApiResponse first = postAccount("Operation One " + newKey(), "USD", false, key);
        ApiResponse second = postAccount("Operation Two " + newKey(), "USD", false, key);

        assertThat(first.status()).isEqualTo(201);
        assertThat(second.status()).isEqualTo(422);
        assertThat(second.text("title")).isEqualTo("Idempotency-Key is already used");
    }

    @Test
    void retryWhileOriginalIsInProgressReturns409() throws Exception {
        long source = createAccount("InFlight Source " + newKey(), "USD", true);
        long destination = createAccount("InFlight Dest " + newKey(), "USD", false);
        String key = newKey();

        try (Connection lockConnection = dataSource.getConnection()) {
            lockConnection.setAutoCommit(false);
            try (PreparedStatement statement =
                         lockConnection.prepareStatement("SELECT pg_try_advisory_xact_lock(?)")) {
                statement.setLong(1, IdempotencyService.advisoryLockKey(key));
                try (ResultSet resultSet = statement.executeQuery()) {
                    resultSet.next();
                    assertThat(resultSet.getBoolean(1)).isTrue();
                }
            }

            ApiResponse inFlight = postTransfer(key, source, destination, 250, "USD");
            assertThat(inFlight.status()).isEqualTo(409);
            assertThat(inFlight.text("title")).isEqualTo("A request is outstanding for this Idempotency-Key");
            assertThat(inFlight.text("type")).contains("docs/idempotency.md");
            assertThat(balance(destination)).isZero();

            lockConnection.rollback();
        }

        ApiResponse afterRelease = postTransfer(key, source, destination, 250, "USD");
        assertThat(afterRelease.status()).isEqualTo(201);
        assertThat(balance(destination)).isEqualTo(250);
    }

    @Test
    void failedRequestDoesNotStoreKeySoSamePayloadCanRunAfterFunding() {
        long source = createAccount("Failed Source " + newKey(), "USD", false);
        long destination = createAccount("Failed Dest " + newKey(), "USD", false);
        long intentId = approvedIntent(source, destination, 100, "USD");
        String key = newKey();

        ApiResponse failed = executeIntent(key, intentId);
        assertThat(failed.status()).isEqualTo(422);
        assertThat(failed.text("title")).isEqualTo("Insufficient funds");
        assertThat(client.get("/api/payment-intents/" + intentId).text("status")).isEqualTo("APPROVED");

        Long stored = jdbc.queryForObject(
                "SELECT count(*) FROM idempotency_keys WHERE idempotency_key = ?", Long.class, key);
        assertThat(stored).isZero();

        fund(source, 100);

        ApiResponse afterFunding = executeIntent(key, intentId);
        assertThat(afterFunding.status()).isEqualTo(201);
        assertThat(afterFunding.json().get("paymentIntentId").asLong()).isEqualTo(intentId);
        assertThat(balance(destination)).isEqualTo(100);
    }

    @Test
    void rawStoredFingerprintIs32Bytes() {
        String key = newKey();
        ApiResponse created = postAccount("Fingerprint " + newKey(), "USD", false, key);
        assertThat(created.status()).isEqualTo(201);

        byte[] fingerprint = jdbc.queryForObject(
                "SELECT request_fingerprint FROM idempotency_keys WHERE idempotency_key = ?",
                byte[].class, key);
        assertThat(fingerprint).hasSize(32);
    }
}
