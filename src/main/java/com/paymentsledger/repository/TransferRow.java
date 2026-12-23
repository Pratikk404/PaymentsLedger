package com.paymentsledger.repository;

import java.time.Instant;

public record TransferRow(
        long id,
        Long paymentIntentId,
        Long reversesTransferId,
        String currency,
        Instant createdAt) {
}
