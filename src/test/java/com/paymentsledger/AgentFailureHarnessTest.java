package com.paymentsledger;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.paymentsledger.harness.FakeAgentClient;
import com.paymentsledger.support.AbstractIntegrationTest;
import com.paymentsledger.support.ApiResponse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AgentFailureHarnessTest extends AbstractIntegrationTest {

    private FakeAgentClient agent;

    @BeforeEach
    void createAgent() {
        agent = new FakeAgentClient(client);
    }

    private long[] fundedAccounts(long amount) {
        long funding = createAccount("Harness Funding " + newKey(), "USD", true);
        long source = createAccount("Harness Source " + newKey(), "USD", false);
        long destination = createAccount("Harness Dest " + newKey(), "USD", false);
        assertThat(postTransfer(newKey(), funding, source, amount, "USD").status()).isEqualTo(201);
        return new long[]{source, destination};
    }

    @Test
    void identicalRetryMovesMoneyOnceAndReplaysResponse() {
        long[] accounts = fundedAccounts(1000);

        FakeAgentClient.TransferRetry retry =
                agent.identicalRetry(newKey(), accounts[0], accounts[1], 500);

        assertThat(retry.first().status()).isEqualTo(201);
        assertThat(retry.second().status()).isEqualTo(201);
        assertThat(retry.second().json()).isEqualTo(retry.first().json());
        assertThat(balance(accounts[1])).isEqualTo(500);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM entries WHERE transfer_id = ?", Long.class, retry.first().longValue("id")))
                .isEqualTo(2L);
    }

    @Test
    void sameKeyWithChangedAmountIsRejected() {
        long[] accounts = fundedAccounts(1000);

        FakeAgentClient.TransferRetry retry =
                agent.sameKeyChangedAmount(newKey(), accounts[0], accounts[1], 500);

        assertThat(retry.first().status()).isEqualTo(201);
        assertThat(retry.second().status()).isEqualTo(422);
        assertThat(retry.second().text("title")).isEqualTo("Idempotency-Key is already used");
        assertThat(balance(accounts[1])).isZero();
        Long intents = jdbc.queryForObject(
                "SELECT count(*) FROM payment_intents WHERE source_account_id = ? AND destination_account_id = ?",
                Long.class, accounts[0], accounts[1]);
        assertThat(intents).isEqualTo(1L);
    }

    @Test
    void newKeyForSameIntentIsRejected() {
        long[] accounts = fundedAccounts(1000);
        ApiResponse intent = postIntent(newKey(), accounts[0], accounts[1], 300, "USD");
        long intentId = intent.longValue("id");
        assertThat(client.post("/api/payment-intents/" + intentId + "/approve", newKey(), null).status())
                .isEqualTo(200);

        FakeAgentClient.TransferRetry retry =
                agent.newKeyForSameIntent(intentId, newKey(), newKey());

        assertThat(retry.first().status()).isEqualTo(201);
        assertThat(retry.second().status()).isEqualTo(409);
        assertThat(retry.second().text("title")).isEqualTo("Payment intent already executed");
        Long transfers = jdbc.queryForObject(
                "SELECT count(*) FROM transfers WHERE payment_intent_id = ?", Long.class, intentId);
        assertThat(transfers).isEqualTo(1L);
        assertThat(balance(accounts[1])).isEqualTo(300);
    }

    @Test
    void parallelDuplicatesMoveMoneyOnce() throws Exception {
        long[] accounts = fundedAccounts(1000);

        List<ApiResponse> responses = agent.parallelDuplicates(
                newKey(), accounts[0], accounts[1], 300, 4);

        assertThat(responses).allMatch(r -> r.status() == 201 || r.status() == 409);
        List<JsonNode> successes = responses.stream()
                .filter(r -> r.status() == 201)
                .map(ApiResponse::json)
                .toList();
        assertThat(successes).isNotEmpty();
        assertThat(successes).allMatch(node -> node.equals(successes.get(0)));
        assertThat(balance(accounts[1])).isEqualTo(300);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM entries WHERE account_id = ?", Long.class, accounts[1]))
                .isEqualTo(1L);
    }

    @Test
    void lostResponseAfterCommitReplaysOriginalResult() {
        long[] accounts = fundedAccounts(1000);
        long intentId = approvedIntent(accounts[0], accounts[1], 250, "USD");
        String key = newKey();

        ApiResponse lost = agent.executeIntent(key, intentId);
        assertThat(lost.status()).isEqualTo(201);
        // The client lost the response and retries the same execute request.
        ApiResponse replay = agent.executeIntent(key, intentId);

        assertThat(replay.status()).isEqualTo(201);
        assertThat(replay.json()).isEqualTo(lost.json());
        assertThat(balance(accounts[1])).isEqualTo(250);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM entries WHERE account_id = ?", Long.class, accounts[1]))
                .isEqualTo(1L);

        ApiResponse third = agent.executeIntent(key, intentId);
        assertThat(third.status()).isEqualTo(201);
        assertThat(third.json()).isEqualTo(replay.json());
    }
}
