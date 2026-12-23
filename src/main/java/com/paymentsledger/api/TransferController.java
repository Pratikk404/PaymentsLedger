package com.paymentsledger.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.paymentsledger.api.dto.CreateTransferRequest;
import com.paymentsledger.api.dto.TransferResponse;
import com.paymentsledger.service.IdempotentResult;
import com.paymentsledger.service.TransferService;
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
@RequestMapping("/api/transfers")
public class TransferController {

    private final TransferService transfers;

    public TransferController(TransferService transfers) {
        this.transfers = transfers;
    }

    @PostMapping
    public ResponseEntity<JsonNode> createTransfer(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateTransferRequest request) {
        IdempotentResult result = transfers.createTransfer(idempotencyKey, request);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @GetMapping("/{id}")
    public TransferResponse getTransfer(@PathVariable long id) {
        return transfers.getTransfer(id);
    }

    @PostMapping("/{id}/reverse")
    public ResponseEntity<JsonNode> reverseTransfer(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @PathVariable long id) {
        IdempotentResult result = transfers.reverseTransfer(idempotencyKey, id);
        return ResponseEntity.status(result.status()).body(result.body());
    }
}
