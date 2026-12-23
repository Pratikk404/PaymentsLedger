package com.paymentsledger.service;

import com.fasterxml.jackson.databind.JsonNode;

public record IdempotentResult(int status, JsonNode body) {
}
