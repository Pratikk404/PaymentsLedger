package com.paymentsledger.api;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.paymentsledger.api.dto.AccountResponse;
import com.paymentsledger.api.dto.BalanceResponse;
import com.paymentsledger.api.dto.CreateAccountRequest;
import com.paymentsledger.api.dto.EntryResponse;
import com.paymentsledger.service.AccountService;
import com.paymentsledger.service.IdempotentResult;
import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/accounts")
public class AccountController {

    private final AccountService accounts;

    public AccountController(AccountService accounts) {
        this.accounts = accounts;
    }

    @PostMapping
    public ResponseEntity<JsonNode> createAccount(
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @Valid @RequestBody CreateAccountRequest request) {
        IdempotentResult result = accounts.createAccount(idempotencyKey, request);
        return ResponseEntity.status(result.status()).body(result.body());
    }

    @GetMapping("/{id}")
    public AccountResponse getAccount(@PathVariable long id) {
        return accounts.getAccount(id);
    }

    @GetMapping("/{id}/balance")
    public BalanceResponse getBalance(@PathVariable long id) {
        return accounts.getBalance(id);
    }

    @GetMapping("/{id}/entries")
    public List<EntryResponse> getEntries(
            @PathVariable long id,
            @RequestParam(required = false) Long after,
            @RequestParam(required = false) Integer limit) {
        return accounts.getEntries(id, after, limit);
    }
}
