package com.paymentsledger.harness;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.paymentsledger.support.ApiResponse;
import com.paymentsledger.support.ApiTestClient;

/**
 * Deterministic fake agent. It reproduces the retry mistakes an LLM agent can
 * make, without any model or randomness other than unique idempotency keys.
 */
public final class FakeAgentClient {

    public record TransferRetry(ApiResponse first, ApiResponse second) {
    }

    private final ApiTestClient http;

    public FakeAgentClient(ApiTestClient http) {
        this.http = http;
    }

    public ApiResponse transfer(String key, long source, long destination, long amountMinor, String currency) {
        return http.post("/api/transfers", key, Map.of(
                "sourceAccountId", source,
                "destinationAccountId", destination,
                "amountMinor", amountMinor,
                "currency", currency));
    }

    public ApiResponse executeIntent(String key, long intentId) {
        return http.post("/api/payment-intents/" + intentId + "/execute", key, null);
    }

    public TransferRetry identicalRetry(String key, long source, long destination, long amountMinor) {
        ApiResponse first = transfer(key, source, destination, amountMinor, "USD");
        ApiResponse second = transfer(key, source, destination, amountMinor, "USD");
        return new TransferRetry(first, second);
    }

    public TransferRetry sameKeyChangedAmount(String key, long source, long destination, long amountMinor) {
        ApiResponse first = transfer(key, source, destination, amountMinor, "USD");
        ApiResponse second = transfer(key, source, destination, amountMinor + 1, "USD");
        return new TransferRetry(first, second);
    }

    public TransferRetry newKeyForSameIntent(long intentId, String firstKey, String secondKey) {
        return new TransferRetry(executeIntent(firstKey, intentId), executeIntent(secondKey, intentId));
    }

    public List<ApiResponse> parallelDuplicates(
            String key, long source, long destination, long amountMinor, int copies) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(copies);
        CyclicBarrier barrier = new CyclicBarrier(copies);
        List<Future<ApiResponse>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < copies; i++) {
                futures.add(pool.submit(() -> {
                    barrier.await(30, TimeUnit.SECONDS);
                    return transfer(key, source, destination, amountMinor, "USD");
                }));
            }
            List<ApiResponse> responses = new ArrayList<>();
            for (Future<ApiResponse> future : futures) {
                responses.add(future.get(60, TimeUnit.SECONDS));
            }
            return responses;
        } finally {
            pool.shutdownNow();
        }
    }

    public ApiResponse lostResponseAfterCommit(String key, long source, long destination, long amountMinor) {
        // The first call commits. The client discards its response as if the connection dropped.
        transfer(key, source, destination, amountMinor, "USD");
        return transfer(key, source, destination, amountMinor, "USD");
    }
}
