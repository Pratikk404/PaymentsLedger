package com.paymentsledger.support;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

public class ApiTestClient {

    private final HttpClient http;
    private final String baseUrl;
    private final ObjectMapper mapper;

    public ApiTestClient(int port, ObjectMapper mapper) {
        this.baseUrl = "http://localhost:" + port;
        this.mapper = mapper;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    public ApiResponse post(String path, String idempotencyKey, Object body) {
        try {
            String json = body == null ? null : mapper.writeValueAsString(body);
            return postRaw(path, idempotencyKey, json);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public ApiResponse postRaw(String path, String idempotencyKey, String rawBody) {
        try {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(Duration.ofSeconds(30))
                    .POST(rawBody == null
                            ? HttpRequest.BodyPublishers.noBody()
                            : HttpRequest.BodyPublishers.ofString(rawBody));
            if (rawBody != null) {
                builder.header("Content-Type", "application/json");
            }
            if (idempotencyKey != null) {
                builder.header("Idempotency-Key", idempotencyKey);
            }
            HttpResponse<String> response = http.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            String contentType = response.headers().firstValue("Content-Type").orElse("");
            JsonNode node = parse(response.body());
            return new ApiResponse(response.statusCode(), response.body(), node, contentType);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public ApiResponse get(String path) {
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl + path))
                    .timeout(Duration.ofSeconds(30))
                    .GET()
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            String contentType = response.headers().firstValue("Content-Type").orElse("");
            return new ApiResponse(response.statusCode(), response.body(), parse(response.body()), contentType);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    private JsonNode parse(String body) {
        if (body == null || body.isBlank()) {
            return null;
        }
        try {
            return mapper.readTree(body);
        } catch (Exception e) {
            return null;
        }
    }
}
