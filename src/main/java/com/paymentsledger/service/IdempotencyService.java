package com.paymentsledger.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.paymentsledger.exception.ApiException;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class IdempotencyService {

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public IdempotencyService(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public String parseHeader(String rawHeader) {
        if (rawHeader == null || rawHeader.isBlank()) {
            throw ApiException.missingIdempotencyKey();
        }
        String value = rawHeader.trim();
        // The draft defines a Structured Field String (quoted). We also accept the
        // bare form used by most clients.
        if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1);
        }
        if (value.isEmpty()) {
            throw ApiException.invalidIdempotencyKey("Idempotency-Key must not be empty.");
        }
        if (value.length() > 255) {
            throw ApiException.invalidIdempotencyKey("Idempotency-Key must be at most 255 characters.");
        }
        return value;
    }

    public void acquireLockOrThrow(String key) {
        Boolean acquired = jdbc.queryForObject(
                "SELECT pg_try_advisory_xact_lock(?)",
                Boolean.class, advisoryLockKey(key));
        if (!Boolean.TRUE.equals(acquired)) {
            throw ApiException.idempotencyInProgress();
        }
    }

    public byte[] fingerprint(String operation, String path, Object requestBody) {
        String canonicalBody = "";
        if (requestBody != null) {
            JsonNode tree = canonicalize(mapper.valueToTree(requestBody));
            try {
                canonicalBody = mapper.writeValueAsString(tree);
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("Cannot serialize request fingerprint", e);
            }
        }
        String input = operation + "\n" + (path == null ? "" : path) + "\n" + canonicalBody;
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(input.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    public Optional<StoredResponse> find(String key) {
        List<StoredResponse> rows = jdbc.query(
                """
                SELECT request_fingerprint, response_status, response_body::text AS response_body
                FROM idempotency_keys
                WHERE idempotency_key = ?
                """,
                (rs, rowNum) -> {
                    try {
                        return new StoredResponse(
                                rs.getBytes("request_fingerprint"),
                                rs.getInt("response_status"),
                                mapper.readTree(rs.getString("response_body")));
                    } catch (JsonProcessingException e) {
                        throw new IllegalStateException("Stored response body is not valid JSON", e);
                    }
                },
                key);
        return rows.stream().findFirst();
    }

    public void store(String key, String operation, byte[] fingerprint, int status, JsonNode responseBody) {
        String bodyJson;
        try {
            bodyJson = mapper.writeValueAsString(responseBody);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize response body", e);
        }
        jdbc.update(
                """
                INSERT INTO idempotency_keys
                    (idempotency_key, operation, request_fingerprint, response_status, response_body)
                VALUES (?, ?, ?, ?, CAST(? AS jsonb))
                """,
                key, operation, fingerprint, status, bodyJson);
    }

    public static long advisoryLockKey(String key) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(key.getBytes(StandardCharsets.UTF_8));
            long value = 0L;
            for (int i = 0; i < 8; i++) {
                value = (value << 8) | (digest[i] & 0xffL);
            }
            return value;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private JsonNode canonicalize(JsonNode node) {
        if (node.isObject()) {
            ObjectNode sorted = mapper.createObjectNode();
            List<String> names = new ArrayList<>();
            node.fieldNames().forEachRemaining(names::add);
            Collections.sort(names);
            for (String name : names) {
                sorted.set(name, canonicalize(node.get(name)));
            }
            return sorted;
        }
        if (node.isArray()) {
            ArrayNode array = mapper.createArrayNode();
            node.forEach(child -> array.add(canonicalize(child)));
            return array;
        }
        return node;
    }

    public record StoredResponse(byte[] fingerprint, int responseStatus, JsonNode responseBody) {
    }
}
