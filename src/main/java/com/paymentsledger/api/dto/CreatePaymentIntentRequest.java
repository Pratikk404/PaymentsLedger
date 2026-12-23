package com.paymentsledger.api.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record CreatePaymentIntentRequest(
        @NotNull Long sourceAccountId,
        @NotNull Long destinationAccountId,
        @NotNull @Positive @Max(9007199254740991L) Long amountMinor,
        @NotBlank @Pattern(regexp = "^[A-Z]{3}$", message = "currency must be a 3-letter uppercase code") String currency,
        @Size(max = 255) @Pattern(regexp = "(?s).*\\S.*", message = "externalReference must not be blank") String externalReference) {
}
