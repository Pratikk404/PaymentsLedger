package com.paymentsledger.harness;

import java.util.ArrayList;
import java.util.HashMap;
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
 * All money moves use the approved payment intent flow.
 */
public final class FakeAgentClient {

    public record TransferRetry(ApiResponse first, ApiResponse second) {
    }

    private final ApiTestClient http;

    public FakeAgentClient(ApiTestClient http) {
        this.http = http;
    }

    public ApiResponse createIntent(String key, long source, long destination, long amountMinor, String currency) {
        Map<String, Object> body = new HashMap<>();
        body.put("sourceAccountId", source);
        body.put("destinationAccountId", destination);
        body.put("amountMinor", amountMinor);
        body.put("currency", currency);
        return http.post("/api/payment-intents", key, body);
    }

    public ApiResponse approveIntent(long intentId) {
        return http.post("/api/payment-intents/" + intentId + "/approve", java.util.UUID.randomUUID().toString(), null);
    }

    public ApiResponse executeIntent(String key, long intentId) {
        return http.post("/api/payment-intents/" + intentId + "/execute", key, null);
    }

    private long approvedIntent(long source, long destination, long amountMinor) {
        ApiResponse intent = createIntent(java.util.UUID.randomUUID().toString(), source, destination, amountMinor, "USD");
        if (intent.status() != 201) {
            throw new AssertionError("Intent creation failed: " + intent.status() + " " + intent.rawBody());
        }
        long intentId = intent.longValue("id");
        ApiResponse approved = approveIntent(intentId);
        if (approved.status() != 200) {
            throw new AssertionError("Intent approve failed: " + approved.status() + " " + approved.rawBody());
        }
        return intentId;
    }

    public TransferRetry identicalRetry(String key, long source, long destination, long amountMinor) {
        long intentId = approvedIntent(source, destination, amountMinor);
        ApiResponse first = executeIntent(key, intentId);
        ApiResponse second = executeIntent(key, intentId);
        return new TransferRetry(first, second);
    }

    public TransferRetry sameKeyChangedAmount(String key, long source, long destination, long amountMinor) {
        ApiResponse first = createIntent(key, source, destination, amountMinor, "USD");
        ApiResponse second = createIntent(key, source, destination, amountMinor + 1, "USD");
        return new TransferRetry(first, second);
    }

    public TransferRetry newKeyForSameIntent(long intentId, String firstKey, String secondKey) {
        return new TransferRetry(executeIntent(firstKey, intentId), executeIntent(secondKey, intentId));
    }

    public List<ApiResponse> parallelDuplicates(
            String key, long source, long destination, long amountMinor, int copies) throws Exception {
        long intentId = approvedIntent(source, destination, amountMinor);
        ExecutorService pool = Executors.newFixedThreadPool(copies);
        CyclicBarrier barrier = new CyclicBarrier(copies);
        List<Future<ApiResponse>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < copies; i++) {
                futures.add(pool.submit(() -> {
                    barrier.await(30, TimeUnit.SECONDS);
                    return executeIntent(key, intentId);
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

}
