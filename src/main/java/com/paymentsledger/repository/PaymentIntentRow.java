package com.paymentsledger.repository;

import java.time.Instant;

public record PaymentIntentRow(
        long id,
        long sourceAccountId,
        long destinationAccountId,
        long amountMinor,
        String currency,
        String status,
        Instant createdAt,
        Instant approvedAt,
        Instant executedAt) {
}
