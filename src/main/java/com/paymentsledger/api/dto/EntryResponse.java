package com.paymentsledger.api.dto;

import java.time.Instant;

public record EntryResponse(
        long id,
        long transferId,
        long accountId,
        String direction,
        long amountMinor,
        String currency,
        Instant createdAt) {
}
