package com.paymentsledger.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.paymentsledger.api.dto.CreatePaymentIntentRequest;
import com.paymentsledger.api.dto.PaymentIntentResponse;
import com.paymentsledger.service.IdempotentResult;
import com.paymentsledger.service.PaymentIntentService;
import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/payment-intents")
public class PaymentIntentController {

    private final PaymentIntentService intents;

    public PaymentIntentController(PaymentIntentService intents) {
        this.intents = intents;
    }

    @PostMapping
    public ResponseEntity<JsonNode> createIntent(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreatePaymentIntentRequest request) {
        IdempotentResult result = intents.createIntent(idempotencyKey, request);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @GetMapping("/{id}")
    public PaymentIntentResponse getIntent(@PathVariable long id) {
        return intents.getIntent(id);
    }

    @PostMapping("/{id}/approve")
    public ResponseEntity<JsonNode> approveIntent(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable long id) {
        IdempotentResult result = intents.approveIntent(idempotencyKey, id);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @PostMapping("/{id}/execute")
    public ResponseEntity<JsonNode> executeIntent(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable long id) {
        IdempotentResult result = intents.executeIntent(idempotencyKey, id);
        return ResponseEntity.status(result.status()).body(result.body());
    }
}
