package com.paymentsledger.support;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry);
    }

    @LocalServerPort
    protected int port;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected PlatformTransactionManager txManager;

    @Autowired
    protected DataSource dataSource;

    protected ApiTestClient client;

    @BeforeEach
    void createClient() {
        client = new ApiTestClient(port, objectMapper);
    }

    protected static String newKey() {
        return UUID.randomUUID().toString();
    }

    protected ApiResponse postAccount(String name, String currency, boolean allowOverdraft, String key) {
        return client.post("/api/accounts", key, Map.of(
                "name", name,
                "currency", currency,
                "allowOverdraft", allowOverdraft));
    }

    protected long createAccount(String name, String currency, boolean allowOverdraft) {
        ApiResponse response = postAccount(name, currency, allowOverdraft, newKey());
        if (response.status() != 201) {
            throw new AssertionError("Account creation failed: " + response.status() + " " + response.rawBody());
        }
        return response.longValue("id");
    }

    protected ApiResponse postTransfer(String key, long source, long destination, long amountMinor, String currency) {
        return client.post("/api/transfers", key, Map.of(
                "sourceAccountId", source,
                "destinationAccountId", destination,
                "amountMinor", amountMinor,
                "currency", currency));
    }

    protected ApiResponse postIntent(String key, long source, long destination, long amountMinor, String currency) {
        return postIntentWithReference(key, source, destination, amountMinor, currency, null);
    }

    protected ApiResponse postIntentWithReference(
            String key,
            long source,
            long destination,
            long amountMinor,
            String currency,
            String externalReference) {
        java.util.Map<String, Object> body = new java.util.HashMap<>();
        body.put("sourceAccountId", source);
        body.put("destinationAccountId", destination);
        body.put("amountMinor", amountMinor);
        body.put("currency", currency);
        if (externalReference != null) {
            body.put("externalReference", externalReference);
        }
        return client.post("/api/payment-intents", key, body);
    }

    protected ApiResponse approveIntent(long intentId) {
        return client.post("/api/payment-intents/" + intentId + "/approve", newKey(), null);
    }

    protected ApiResponse executeIntent(String key, long intentId) {
        return client.post("/api/payment-intents/" + intentId + "/execute", key, null);
    }

    protected long approvedIntent(long source, long destination, long amountMinor, String currency) {
        ApiResponse intent = postIntent(newKey(), source, destination, amountMinor, currency);
        if (intent.status() != 201) {
            throw new AssertionError("Intent creation failed: " + intent.status() + " " + intent.rawBody());
        }
        long intentId = intent.longValue("id");
        ApiResponse approved = approveIntent(intentId);
        if (approved.status() != 200) {
            throw new AssertionError("Intent approve failed: " + approved.status() + " " + approved.rawBody());
        }
        return intentId;
    }

    protected ApiResponse transferViaIntent(long source, long destination, long amountMinor, String currency) {
        long intentId = approvedIntent(source, destination, amountMinor, currency);
        return executeIntent(newKey(), intentId);
    }

    protected void fund(long accountId, long amountMinor) {
        long funding = createAccount("Funding " + newKey(), "USD", true);
        ApiResponse response = postTransfer(newKey(), funding, accountId, amountMinor, "USD");
        if (response.status() != 201) {
            throw new AssertionError("Funding failed: " + response.status() + " " + response.rawBody());
        }
    }

    protected long balance(long accountId) {
        return client.get("/api/accounts/" + accountId + "/balance").longValue("balanceMinor");
    }

    protected static List<String> rootMessages(Throwable throwable) {
        List<String> messages = new java.util.ArrayList<>();
        Throwable current = throwable;
        while (current != null) {
            if (current.getMessage() != null) {
                messages.add(current.getMessage());
            }
            current = current.getCause();
        }
        return messages;
    }
}
