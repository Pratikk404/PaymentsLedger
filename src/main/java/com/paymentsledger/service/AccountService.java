package com.paymentsledger.service;

import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.paymentsledger.api.dto.AccountResponse;
import com.paymentsledger.api.dto.BalanceResponse;
import com.paymentsledger.api.dto.CreateAccountRequest;
import com.paymentsledger.api.dto.EntryResponse;
import com.paymentsledger.exception.ApiException;
import com.paymentsledger.repository.AccountRepository;
import com.paymentsledger.repository.AccountRow;
import com.paymentsledger.repository.EntryRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

    private final AccountRepository accounts;
    private final EntryRepository entries;
    private final IdempotencyExecutor idempotency;
    private final ObjectMapper mapper;

    public AccountService(
            AccountRepository accounts,
            EntryRepository entries,
            IdempotencyExecutor idempotency,
            ObjectMapper mapper) {
        this.accounts = accounts;
        this.entries = entries;
        this.idempotency = idempotency;
        this.mapper = mapper;
    }

    @Transactional
    public IdempotentResult createAccount(String rawKey, CreateAccountRequest request) {
        return idempotency.execute(
                rawKey,
                "POST /api/accounts",
                "/api/accounts",
                request,
                201,
                () -> {
                    AccountRow row = accounts.insert(
                            request.name(),
                            request.currency(),
                            Boolean.TRUE.equals(request.allowOverdraft()));
                    return mapper.valueToTree(toResponse(row, 0L));
                });
    }

    @Transactional(readOnly = true)
    public AccountResponse getAccount(long id) {
        AccountRow row = accounts.findById(id)
                .orElseThrow(() -> ApiException.notFound("Account not found: " + id));
        return toResponse(row, accounts.balance(id));
    }

    @Transactional(readOnly = true)
    public BalanceResponse getBalance(long id) {
        AccountRow row = accounts.findById(id)
                .orElseThrow(() -> ApiException.notFound("Account not found: " + id));
        return new BalanceResponse(row.id(), row.currency(), accounts.balance(id));
    }

    @Transactional(readOnly = true)
    public List<EntryResponse> getEntries(long id, Long afterId, Integer limit) {
        accounts.findById(id)
                .orElseThrow(() -> ApiException.notFound("Account not found: " + id));
        long cursor = afterId == null ? 0L : afterId;
        if (cursor < 0) {
            throw ApiException.badRequest("after must be zero or greater.");
        }
        int pageSize = limit == null ? 50 : limit;
        if (pageSize < 1 || pageSize > 200) {
            throw ApiException.badRequest("limit must be between 1 and 200.");
        }
        return entries.findByAccount(id, cursor, pageSize);
    }

    private static AccountResponse toResponse(AccountRow row, long balanceMinor) {
        return new AccountResponse(
                row.id(),
                row.name(),
                row.currency(),
                row.allowOverdraft(),
                balanceMinor,
                row.createdAt());
    }
}
