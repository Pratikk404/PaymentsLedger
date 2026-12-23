package com.paymentsledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.paymentsledger.support.AbstractIntegrationTest;
import com.paymentsledger.support.ApiResponse;

import org.junit.jupiter.api.Test;

class ValidationApiTest extends AbstractIntegrationTest {

    @Test
    void missingIdempotencyKeyReturns400WithDocumentationLink() {
        ApiResponse response = postAccount("No Key", "USD", false, null);

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.contentType()).startsWith("application/problem+json");
        assertThat(response.text("title")).isEqualTo("Idempotency-Key is missing");
        assertThat(response.text("type")).contains("docs/idempotency.md");
    }

    @Test
    void quotedIdempotencyKeyIsAccepted() {
        String quotedKey = "\"quoted-" + newKey() + "\"";
        ApiResponse response = postAccount("Quoted Key", "USD", false, quotedKey);

        assertThat(response.status()).isEqualTo(201);
    }

    @Test
    void fractionalAmountIsRejected() {
        long from = createAccount("Fraction From " + newKey(), "USD", true);
        long to = createAccount("Fraction To " + newKey(), "USD", false);
        String body = """
                {"sourceAccountId": %d, "destinationAccountId": %d, "amountMinor": 10.5, "currency": "USD"}
                """.formatted(from, to);

        ApiResponse response = client.postRaw("/api/transfers", newKey(), body);

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.text("title")).isEqualTo("Malformed request");
    }

    @Test
    void unknownJsonFieldIsRejected() {
        String body = """
                {"name": "Extra", "currency": "USD", "unexpected": true}
                """;

        ApiResponse response = client.postRaw("/api/accounts", newKey(), body);

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.text("title")).isEqualTo("Malformed request");
    }

    @Test
    void negativeAmountIsRejected() {
        long from = createAccount("Negative From " + newKey(), "USD", true);
        long to = createAccount("Negative To " + newKey(), "USD", false);

        ApiResponse response = postTransfer(newKey(), from, to, -1, "USD");

        assertThat(response.status()).isEqualTo(400);
        assertThat(response.text("title")).isEqualTo("Validation failed");
    }

    @Test
    void sourceAndDestinationMustDiffer() {
        long account = createAccount("Same Account " + newKey(), "USD", true);

        ApiResponse response = postTransfer(newKey(), account, account, 100, "USD");

        assertThat(response.status()).isEqualTo(422);
        assertThat(response.text("title")).isEqualTo("Invalid transfer");
    }

    @Test
    void currencyMustMatchBothAccounts() {
        long usd = createAccount("USD Account " + newKey(), "USD", true);
        long eur = createAccount("EUR Account " + newKey(), "EUR", true);

        ApiResponse response = postTransfer(newKey(), usd, eur, 100, "USD");

        assertThat(response.status()).isEqualTo(422);
        assertThat(response.text("title")).isEqualTo("Currency mismatch");
    }

    @Test
    void unknownResourcesReturn404() {
        assertThat(client.get("/api/accounts/999999999").status()).isEqualTo(404);
        assertThat(client.get("/api/transfers/999999999").status()).isEqualTo(404);
        assertThat(client.get("/api/payment-intents/999999999").status()).isEqualTo(404);
        assertThat(client.post("/api/payment-intents/999999999/approve", newKey(), null).status())
                .isEqualTo(404);
    }
}
