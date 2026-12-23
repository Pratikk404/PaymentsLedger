package com.paymentsledger.api.dto;

import java.time.Instant;

public record PaymentIntentResponse(
        long id,
        long sourceAccountId,
        long destinationAccountId,
        long amountMinor,
        String currency,
        String status,
        String externalReference,
        Instant createdAt,
        Instant approvedAt,
        Instant executedAt) {
}
