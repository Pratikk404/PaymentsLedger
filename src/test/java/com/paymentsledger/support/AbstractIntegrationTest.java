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
        return client.post("/api/payment-intents", key, Map.of(
                "sourceAccountId", source,
                "destinationAccountId", destination,
                "amountMinor", amountMinor,
                "currency", currency));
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
