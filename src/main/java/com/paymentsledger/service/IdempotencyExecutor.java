package com.paymentsledger.service;

import java.security.MessageDigest;
import java.util.Optional;
import java.util.function.Supplier;

import com.fasterxml.jackson.databind.JsonNode;
import com.paymentsledger.exception.ApiException;

import org.springframework.stereotype.Component;

@Component
public class IdempotencyExecutor {

    private final IdempotencyService idempotency;

    public IdempotencyExecutor(IdempotencyService idempotency) {
        this.idempotency = idempotency;
    }

    /**
     * Must be called inside an open database transaction. The advisory lock, the
     * ledger writes and the idempotency row all belong to that one transaction.
     */
    public IdempotentResult execute(
            String rawKey,
            String operation,
            String path,
            Object requestBody,
            int successStatus,
            Supplier<JsonNode> work) {

        String key = idempotency.parseHeader(rawKey);
        idempotency.acquireLockOrThrow(key);

        byte[] fingerprint = idempotency.fingerprint(operation, path, requestBody);
        Optional<IdempotencyService.StoredResponse> existing = idempotency.find(key);
        if (existing.isPresent()) {
            IdempotencyService.StoredResponse stored = existing.get();
            if (!MessageDigest.isEqual(stored.fingerprint(), fingerprint)) {
                throw ApiException.idempotencyKeyReuse();
            }
            return new IdempotentResult(stored.responseStatus(), stored.responseBody());
        }

        JsonNode responseBody = work.get();
        idempotency.store(key, operation, fingerprint, successStatus, responseBody);
        return new IdempotentResult(successStatus, responseBody);
    }
}
