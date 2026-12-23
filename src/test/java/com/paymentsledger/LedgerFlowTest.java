package com.paymentsledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.paymentsledger.support.AbstractIntegrationTest;
import com.paymentsledger.support.ApiResponse;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class LedgerFlowTest extends AbstractIntegrationTest {

    @Test
    void overdraftIsPreventedUnderConcurrentTransfers() throws Exception {
        long funding = createAccount("Concurrent Funding " + newKey(), "USD", true);
        long source = createAccount("Concurrent Source " + newKey(), "USD", false);
        long destination = createAccount("Concurrent Dest " + newKey(), "USD", false);
        assertThat(postTransfer(newKey(), funding, source, 1000, "USD").status()).isEqualTo(201);

        int threads = 20;
        List<Long> intentIds = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            intentIds.add(approvedIntent(source, destination, 100, "USD"));
        }

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CyclicBarrier barrier = new CyclicBarrier(threads);
        List<Callable<ApiResponse>> tasks = new ArrayList<>();
        for (long intentId : intentIds) {
            tasks.add(() -> {
                barrier.await(30, TimeUnit.SECONDS);
                return executeIntent(newKey(), intentId);
            });
        }

        List<ApiResponse> responses = new ArrayList<>();
        for (Future<ApiResponse> future : pool.invokeAll(tasks, 90, TimeUnit.SECONDS)) {
            responses.add(future.get(5, TimeUnit.SECONDS));
        }
        pool.shutdown();

        long successes = responses.stream().filter(r -> r.status() == 201).count();
        long insufficient = responses.stream()
                .filter(r -> r.status() == 422 && "Insufficient funds".equals(r.text("title")))
                .count();

        assertThat(successes).isEqualTo(10);
        assertThat(insufficient).isEqualTo(10);
        assertThat(balance(source)).isZero();
        assertThat(balance(destination)).isEqualTo(1000);
    }

    @Test
    void oppositeTransfersDoNotDeadlock() throws Exception {
        long funding = createAccount("Deadlock Funding " + newKey(), "USD", true);
        long a = createAccount("Deadlock A " + newKey(), "USD", false);
        long b = createAccount("Deadlock B " + newKey(), "USD", false);
        assertThat(postTransfer(newKey(), funding, a, 1000, "USD").status()).isEqualTo(201);
        assertThat(postTransfer(newKey(), funding, b, 1000, "USD").status()).isEqualTo(201);

        int threads = 20;
        List<Long> intentIds = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            intentIds.add(i % 2 == 0
                    ? approvedIntent(a, b, 10, "USD")
                    : approvedIntent(b, a, 10, "USD"));
        }

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CyclicBarrier barrier = new CyclicBarrier(threads);
        List<Callable<ApiResponse>> tasks = new ArrayList<>();
        for (long intentId : intentIds) {
            tasks.add(() -> {
                barrier.await(30, TimeUnit.SECONDS);
                return executeIntent(newKey(), intentId);
            });
        }

        List<ApiResponse> responses = new ArrayList<>();
        for (Future<ApiResponse> future : pool.invokeAll(tasks, 90, TimeUnit.SECONDS)) {
            responses.add(future.get(5, TimeUnit.SECONDS));
        }
        pool.shutdown();

        assertThat(responses).allMatch(r -> r.status() == 201);
        assertThat(balance(a)).isEqualTo(1000);
        assertThat(balance(b)).isEqualTo(1000);
    }

    @Test
    void reversalRestoresBalancesAndCannotRunTwice() {
        long funding = createAccount("Reversal Funding " + newKey(), "USD", true);
        long a = createAccount("Reversal A " + newKey(), "USD", false);
        long b = createAccount("Reversal B " + newKey(), "USD", false);
        assertThat(postTransfer(newKey(), funding, a, 1000, "USD").status()).isEqualTo(201);

        ApiResponse transfer = transferViaIntent(a, b, 300, "USD");
        assertThat(transfer.status()).isEqualTo(201);
        long transferId = transfer.longValue("id");
        assertThat(balance(a)).isEqualTo(700);
        assertThat(balance(b)).isEqualTo(300);

        String reversalKey = newKey();
        ApiResponse reversal = client.post("/api/transfers/" + transferId + "/reverse", reversalKey, null);
        assertThat(reversal.status()).isEqualTo(201);
        assertThat(reversal.json().get("reversesTransferId").asLong()).isEqualTo(transferId);
        assertThat(reversal.json().get("entries")).hasSize(2);
        assertThat(balance(a)).isEqualTo(1000);
        assertThat(balance(b)).isZero();

        ApiResponse replay = client.post("/api/transfers/" + transferId + "/reverse", reversalKey, null);
        assertThat(replay.status()).isEqualTo(201);
        assertThat(replay.json()).isEqualTo(reversal.json());

        ApiResponse second = client.post("/api/transfers/" + transferId + "/reverse", newKey(), null);
        assertThat(second.status()).isEqualTo(409);
        assertThat(second.text("title")).isEqualTo("Transfer already reversed");

        Long reversalCount = jdbc.queryForObject(
                "SELECT count(*) FROM transfers WHERE reverses_transfer_id = ?", Long.class, transferId);
        assertThat(reversalCount).isEqualTo(1L);
    }

    @Test
    void reversalOfReversalIsRejectedWith409() {
        long funding = createAccount("ReverseTwice Funding " + newKey(), "USD", true);
        long a = createAccount("ReverseTwice A " + newKey(), "USD", false);
        long b = createAccount("ReverseTwice B " + newKey(), "USD", false);
        assertThat(postTransfer(newKey(), funding, a, 1000, "USD").status()).isEqualTo(201);

        ApiResponse transfer = transferViaIntent(a, b, 300, "USD");
        assertThat(transfer.status()).isEqualTo(201);
        long transferId = transfer.longValue("id");

        ApiResponse reversal = client.post("/api/transfers/" + transferId + "/reverse", newKey(), null);
        assertThat(reversal.status()).isEqualTo(201);
        long reversalId = reversal.longValue("id");
        assertThat(balance(a)).isEqualTo(1000);
        assertThat(balance(b)).isZero();

        ApiResponse secondReversal = client.post("/api/transfers/" + reversalId + "/reverse", newKey(), null);
        assertThat(secondReversal.status()).isEqualTo(409);
        assertThat(secondReversal.text("title")).isEqualTo("Transfer cannot be reversed");

        Long reversalOfReversal = jdbc.queryForObject(
                "SELECT count(*) FROM transfers WHERE reverses_transfer_id = ?", Long.class, reversalId);
        assertThat(reversalOfReversal).isZero();
        assertThat(balance(a)).isEqualTo(1000);
        assertThat(balance(b)).isZero();
    }

    @Test
    void reversalRespectsOverdraftRule() {
        long funding = createAccount("ReversalOverdraft Funding " + newKey(), "USD", true);
        long a = createAccount("ReversalOverdraft A " + newKey(), "USD", false);
        long b = createAccount("ReversalOverdraft B " + newKey(), "USD", false);
        long c = createAccount("ReversalOverdraft C " + newKey(), "USD", false);
        assertThat(postTransfer(newKey(), funding, a, 100, "USD").status()).isEqualTo(201);

        ApiResponse aToB = transferViaIntent(a, b, 100, "USD");
        assertThat(aToB.status()).isEqualTo(201);
        assertThat(transferViaIntent(b, c, 100, "USD").status()).isEqualTo(201);

        ApiResponse reverse = client.post("/api/transfers/" + aToB.longValue("id") + "/reverse", newKey(), null);
        assertThat(reverse.status()).isEqualTo(422);
        assertThat(reverse.text("title")).isEqualTo("Insufficient funds");

        Long reversalCount = jdbc.queryForObject(
                "SELECT count(*) FROM transfers WHERE reverses_transfer_id = ?", Long.class, aToB.longValue("id"));
        assertThat(reversalCount).isZero();
    }

    @Test
    void directTransferFromNonOverdraftAccountIsRejected() {
        long funding = createAccount("Bypass Funding " + newKey(), "USD", true);
        long source = createAccount("Bypass Source " + newKey(), "USD", false);
        long destination = createAccount("Bypass Dest " + newKey(), "USD", false);
        assertThat(postTransfer(newKey(), funding, source, 500, "USD").status()).isEqualTo(201);

        ApiResponse direct = postTransfer(newKey(), source, destination, 100, "USD");
        assertThat(direct.status()).isEqualTo(422);
        assertThat(direct.text("title")).isEqualTo("Direct transfer not allowed");
        assertThat(balance(source)).isEqualTo(500);
        assertThat(balance(destination)).isZero();

        ApiResponse viaIntent = transferViaIntent(source, destination, 100, "USD");
        assertThat(viaIntent.status()).isEqualTo(201);
        assertThat(balance(source)).isEqualTo(400);
        assertThat(balance(destination)).isEqualTo(100);
    }

    @Test
    void duplicateExternalReferenceOnSameSourceReturns409() {
        long funding = createAccount("DuplicateRef Funding " + newKey(), "USD", true);
        long source = createAccount("DuplicateRef Source " + newKey(), "USD", false);
        long destination = createAccount("DuplicateRef Dest " + newKey(), "USD", false);
        assertThat(postTransfer(newKey(), funding, source, 1000, "USD").status()).isEqualTo(201);

        String externalReference = "invoice-" + newKey();
        String key = newKey();
        ApiResponse first = postIntentWithReference(key, source, destination, 100, "USD", externalReference);
        assertThat(first.status()).isEqualTo(201);
        assertThat(first.text("externalReference")).isEqualTo(externalReference);

        ApiResponse replay = postIntentWithReference(key, source, destination, 100, "USD", externalReference);
        assertThat(replay.status()).isEqualTo(201);
        assertThat(replay.json()).isEqualTo(first.json());

        ApiResponse duplicate = postIntentWithReference(
                newKey(), source, destination, 100, "USD", externalReference);
        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(duplicate.text("title")).isEqualTo("Duplicate payment intent");

        long otherSource = createAccount("DuplicateRef Other Source " + newKey(), "USD", false);
        ApiResponse otherSourceIntent = postIntentWithReference(
                newKey(), otherSource, destination, 100, "USD", externalReference);
        assertThat(otherSourceIntent.status()).isEqualTo(201);

        assertThat(postIntent(newKey(), source, destination, 150, "USD").status()).isEqualTo(201);
        assertThat(postIntent(newKey(), source, destination, 150, "USD").status()).isEqualTo(201);

        Long count = jdbc.queryForObject(
                "SELECT count(*) FROM payment_intents WHERE source_account_id = ? AND external_reference = ?",
                Long.class, source, externalReference);
        assertThat(count).isEqualTo(1L);
    }

    @Test
    void paymentIntentIsExecutedAtMostOnceEvenWithNewKey() {
        long funding = createAccount("Intent Funding " + newKey(), "USD", true);
        long source = createAccount("Intent Source " + newKey(), "USD", false);
        long destination = createAccount("Intent Dest " + newKey(), "USD", false);
        assertThat(postTransfer(newKey(), funding, source, 1000, "USD").status()).isEqualTo(201);

        ApiResponse intent = postIntent(newKey(), source, destination, 400, "USD");
        assertThat(intent.status()).isEqualTo(201);
        long intentId = intent.longValue("id");
        assertThat(intent.text("status")).isEqualTo("PENDING");

        ApiResponse early = client.post("/api/payment-intents/" + intentId + "/execute", newKey(), null);
        assertThat(early.status()).isEqualTo(409);
        assertThat(early.text("title")).isEqualTo("Payment intent is not approved");

        String approveKey = newKey();
        ApiResponse approved = client.post("/api/payment-intents/" + intentId + "/approve", approveKey, null);
        assertThat(approved.status()).isEqualTo(200);
        assertThat(approved.text("status")).isEqualTo("APPROVED");
        assertThat(approved.json().get("approvedAt").isNull()).isFalse();

        ApiResponse approvedReplay = client.post("/api/payment-intents/" + intentId + "/approve", approveKey, null);
        assertThat(approvedReplay.status()).isEqualTo(200);
        assertThat(approvedReplay.json()).isEqualTo(approved.json());

        String executeKey = newKey();
        ApiResponse executed = client.post("/api/payment-intents/" + intentId + "/execute", executeKey, null);
        assertThat(executed.status()).isEqualTo(201);
        assertThat(executed.json().get("paymentIntentId").asLong()).isEqualTo(intentId);
        assertThat(balance(destination)).isEqualTo(400);

        ApiResponse executedReplay = client.post("/api/payment-intents/" + intentId + "/execute", executeKey, null);
        assertThat(executedReplay.status()).isEqualTo(201);
        assertThat(executedReplay.json()).isEqualTo(executed.json());

        ApiResponse newKeyAttempt = client.post("/api/payment-intents/" + intentId + "/execute", newKey(), null);
        assertThat(newKeyAttempt.status()).isEqualTo(409);
        assertThat(newKeyAttempt.text("title")).isEqualTo("Payment intent already executed");

        Long transferCount = jdbc.queryForObject(
                "SELECT count(*) FROM transfers WHERE payment_intent_id = ?", Long.class, intentId);
        assertThat(transferCount).isEqualTo(1L);
        assertThat(balance(source)).isEqualTo(600);
        assertThat(balance(destination)).isEqualTo(400);

        assertThatThrownBy(() -> jdbc.update(
                "INSERT INTO transfers (payment_intent_id, currency) VALUES (?, 'USD')", intentId))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void concurrentIntentExecutionWithDifferentKeysRunsOnce() throws Exception {
        long funding = createAccount("ParallelIntent Funding " + newKey(), "USD", true);
        long source = createAccount("ParallelIntent Source " + newKey(), "USD", false);
        long destination = createAccount("ParallelIntent Dest " + newKey(), "USD", false);
        assertThat(postTransfer(newKey(), funding, source, 1000, "USD").status()).isEqualTo(201);

        ApiResponse intent = postIntent(newKey(), source, destination, 350, "USD");
        long intentId = intent.longValue("id");
        assertThat(client.post("/api/payment-intents/" + intentId + "/approve", newKey(), null).status())
                .isEqualTo(200);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CyclicBarrier barrier = new CyclicBarrier(2);
        Callable<ApiResponse> task = () -> {
            barrier.await(30, TimeUnit.SECONDS);
            return client.post("/api/payment-intents/" + intentId + "/execute", newKey(), null);
        };
        List<Future<ApiResponse>> futures = List.of(pool.submit(task), pool.submit(task));
        List<Integer> statuses = new ArrayList<>();
        for (Future<ApiResponse> future : futures) {
            statuses.add(future.get(30, TimeUnit.SECONDS).status());
        }
        pool.shutdown();

        assertThat(statuses).containsExactlyInAnyOrder(201, 409);
        Long transferCount = jdbc.queryForObject(
                "SELECT count(*) FROM transfers WHERE payment_intent_id = ?", Long.class, intentId);
        assertThat(transferCount).isEqualTo(1L);
        assertThat(balance(destination)).isEqualTo(350);
    }

    @Test
    void failedIntentExecutionRollsBackStatusAndKeySoRetryCanSucceed() {
        long source = createAccount("IntentFail Source " + newKey(), "USD", false);
        long destination = createAccount("IntentFail Dest " + newKey(), "USD", false);
        ApiResponse intent = postIntent(newKey(), source, destination, 200, "USD");
        long intentId = intent.longValue("id");
        String executeKey = newKey();
        assertThat(client.post("/api/payment-intents/" + intentId + "/approve", newKey(), null).status())
                .isEqualTo(200);

        ApiResponse failed = client.post("/api/payment-intents/" + intentId + "/execute", executeKey, null);
        assertThat(failed.status()).isEqualTo(422);
        assertThat(failed.text("title")).isEqualTo("Insufficient funds");
        assertThat(client.get("/api/payment-intents/" + intentId).text("status")).isEqualTo("APPROVED");

        Long storedKey = jdbc.queryForObject(
                "SELECT count(*) FROM idempotency_keys WHERE idempotency_key = ?", Long.class, executeKey);
        assertThat(storedKey).isZero();

        fund(source, 200);

        ApiResponse retried = client.post("/api/payment-intents/" + intentId + "/execute", executeKey, null);
        assertThat(retried.status()).isEqualTo(201);
        assertThat(balance(destination)).isEqualTo(200);
    }
}
