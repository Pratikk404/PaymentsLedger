package com.paymentsledger.support;

import com.fasterxml.jackson.databind.JsonNode;

public record ApiResponse(int status, String rawBody, JsonNode json, String contentType) {

    public String text(String field) {
        return json == null || !json.has(field) ? null : json.get(field).asText();
    }

    public long longValue(String field) {
        return json.get(field).asLong();
    }
}
