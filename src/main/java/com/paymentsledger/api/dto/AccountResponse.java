package com.paymentsledger.api.dto;

import java.time.Instant;

public record AccountResponse(
        long id,
        String name,
        String currency,
        boolean allowOverdraft,
        long balanceMinor,
        Instant createdAt) {
}
