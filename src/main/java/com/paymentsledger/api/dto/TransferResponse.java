package com.paymentsledger.api.dto;

import java.time.Instant;
import java.util.List;

public record TransferResponse(
        long id,
        Long paymentIntentId,
        Long reversesTransferId,
        String currency,
        Instant createdAt,
        List<EntryResponse> entries) {
}
