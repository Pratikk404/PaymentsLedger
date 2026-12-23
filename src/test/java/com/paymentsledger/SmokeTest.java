package com.paymentsledger;

import static org.assertj.core.api.Assertions.assertThat;

import com.paymentsledger.support.AbstractIntegrationTest;
import com.paymentsledger.support.ApiResponse;

import org.junit.jupiter.api.Test;

class SmokeTest extends AbstractIntegrationTest {

    @Test
    void accountCanBeCreatedAndRead() {
        ApiResponse created = postAccount("Smoke", "USD", false, newKey());
        assertThat(created.status()).isEqualTo(201);
        long id = created.longValue("id");

        ApiResponse fetched = client.get("/api/accounts/" + id);
        assertThat(fetched.status()).isEqualTo(200);
        assertThat(fetched.longValue("balanceMinor")).isZero();
    }
}
