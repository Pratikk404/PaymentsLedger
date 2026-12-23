package com.paymentsledger.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.paymentsledger.api.dto.CreatePaymentIntentRequest;
import com.paymentsledger.api.dto.PaymentIntentResponse;
import com.paymentsledger.exception.ApiException;
import com.paymentsledger.repository.AccountRepository;
import com.paymentsledger.repository.AccountRow;
import com.paymentsledger.repository.PaymentIntentRepository;
import com.paymentsledger.repository.PaymentIntentRow;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PaymentIntentService {

    private final PaymentIntentRepository intents;
    private final AccountRepository accounts;
    private final TransferWriter writer;
    private final IdempotencyExecutor idempotency;
    private final ObjectMapper mapper;

    public PaymentIntentService(
            PaymentIntentRepository intents,
            AccountRepository accounts,
            TransferWriter writer,
            IdempotencyExecutor idempotency,
            ObjectMapper mapper) {
        this.intents = intents;
        this.accounts = accounts;
        this.writer = writer;
        this.idempotency = idempotency;
        this.mapper = mapper;
    }

    @Transactional
    public IdempotentResult createIntent(String rawKey, CreatePaymentIntentRequest request) {
        return idempotency.execute(
                rawKey,
                "POST /api/payment-intents",
                "/api/payment-intents",
                request,
                201,
                () -> {
                    if (request.sourceAccountId().equals(request.destinationAccountId())) {
                        throw ApiException.unprocessable(
                                "Invalid payment intent",
                                "Source and destination accounts must differ.");
                    }
                    AccountRow source = accounts.findById(request.sourceAccountId())
                            .orElseThrow(() -> ApiException.notFound(
                                    "Account not found: " + request.sourceAccountId()));
                    AccountRow destination = accounts.findById(request.destinationAccountId())
                            .orElseThrow(() -> ApiException.notFound(
                                    "Account not found: " + request.destinationAccountId()));
                    if (!source.currency().equals(request.currency())
                            || !destination.currency().equals(request.currency())) {
                        throw ApiException.unprocessable(
                                "Currency mismatch",
                                "Payment intent currency must match both account currencies.");
                    }
                    PaymentIntentRow row;
                    try {
                        row = intents.insert(
                                request.sourceAccountId(),
                                request.destinationAccountId(),
                                request.amountMinor(),
                                request.currency(),
                                request.externalReference());
                    } catch (DuplicateKeyException duplicate) {
                        throw ApiException.conflict(
                                "Duplicate payment intent",
                                "Source account " + request.sourceAccountId()
                                        + " already has a payment intent with externalReference "
                                        + request.externalReference() + ".");
                    }
                    return mapper.valueToTree(toResponse(row));
                });
    }

    @Transactional
    public IdempotentResult approveIntent(String rawKey, long intentId) {
        return idempotency.execute(
                rawKey,
                "POST /api/payment-intents/{id}/approve",
                "/api/payment-intents/" + intentId + "/approve",
                null,
                200,
                () -> {
                    PaymentIntentRow row = intents.findByIdForUpdate(intentId)
                            .orElseThrow(() -> ApiException.notFound("Payment intent not found: " + intentId));

                    if ("PENDING".equals(row.status())) {
                        int updated = intents.markApproved(intentId);
                        if (updated != 1) {
                            throw ApiException.conflict(
                                    "Payment intent cannot be approved",
                                    "Payment intent " + intentId + " changed state.");
                        }
                        row = intents.findById(intentId)
                                .orElseThrow(() -> ApiException.notFound("Payment intent not found: " + intentId));
                    } else if (!"APPROVED".equals(row.status())) {
                        throw ApiException.conflict(
                                "Payment intent cannot be approved",
                                "Payment intent " + intentId + " is " + row.status() + ".");
                    }
                    return mapper.valueToTree(toResponse(row));
                });
    }

    @Transactional
    public IdempotentResult executeIntent(String rawKey, long intentId) {
        return idempotency.execute(
                rawKey,
                "POST /api/payment-intents/{id}/execute",
                "/api/payment-intents/" + intentId + "/execute",
                null,
                201,
                () -> mapper.valueToTree(writer.executeIntent(intentId)));
    }

    @Transactional(readOnly = true)
    public PaymentIntentResponse getIntent(long intentId) {
        PaymentIntentRow row = intents.findById(intentId)
                .orElseThrow(() -> ApiException.notFound("Payment intent not found: " + intentId));
        return toResponse(row);
    }

    private static PaymentIntentResponse toResponse(PaymentIntentRow row) {
        return new PaymentIntentResponse(
                row.id(),
                row.sourceAccountId(),
                row.destinationAccountId(),
                row.amountMinor(),
                row.currency(),
                row.status(),
                row.externalReference(),
                row.createdAt(),
                row.approvedAt(),
                row.executedAt());
    }
}
