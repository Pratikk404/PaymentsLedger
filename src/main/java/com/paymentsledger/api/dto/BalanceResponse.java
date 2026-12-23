package com.paymentsledger.api.dto;

public record BalanceResponse(
        long accountId,
        String currency,
        long balanceMinor) {
}
