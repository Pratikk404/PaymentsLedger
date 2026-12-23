package com.paymentsledger.repository;

import java.time.Instant;

public record AccountRow(
        long id,
        String name,
        String currency,
        boolean allowOverdraft,
        Instant createdAt) {
}
