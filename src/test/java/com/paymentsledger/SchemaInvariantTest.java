package com.paymentsledger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

import java.util.List;

import com.paymentsledger.support.AbstractIntegrationTest;
import com.paymentsledger.support.ApiResponse;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.support.TransactionTemplate;

class SchemaInvariantTest extends AbstractIntegrationTest {

    @Test
    void unbalancedTransferIsRejectedByDatabaseAtCommit() {
        long from = createAccount("Unbalanced From " + newKey(), "USD", false);
        long to = createAccount("Unbalanced To " + newKey(), "USD", false);
        long[] transferId = new long[1];
        TransactionTemplate tx = new TransactionTemplate(txManager);

        Throwable thrown = catchThrowable(() -> tx.executeWithoutResult(status -> {
            Long id = jdbc.queryForObject(
                    "INSERT INTO transfers (currency) VALUES ('USD') RETURNING id", Long.class);
            transferId[0] = id;
            jdbc.update("""
                    INSERT INTO entries (transfer_id, account_id, currency, direction, amount_minor)
                    VALUES (?, ?, 'USD', 'DEBIT', 100)
                    """, id, from);
            jdbc.update("""
                    INSERT INTO entries (transfer_id, account_id, currency, direction, amount_minor)
                    VALUES (?, ?, 'USD', 'CREDIT', 90)
                    """, id, to);
        }));

        assertThat(thrown).isNotNull();
        assertThat(rootMessages(thrown)).anyMatch(message -> message.contains("unbalanced"));
        Long persisted = jdbc.queryForObject(
                "SELECT count(*) FROM transfers WHERE id = ?", Long.class, transferId[0]);
        assertThat(persisted).isZero();
    }

    @Test
    void transferWithNoEntriesIsRejectedByDatabaseAtCommit() {
        long[] transferId = new long[1];
        TransactionTemplate tx = new TransactionTemplate(txManager);

        Throwable thrown = catchThrowable(() -> tx.executeWithoutResult(status -> {
            Long id = jdbc.queryForObject(
                    "INSERT INTO transfers (currency) VALUES ('USD') RETURNING id", Long.class);
            transferId[0] = id;
        }));

        assertThat(thrown).isNotNull();
        assertThat(rootMessages(thrown)).anyMatch(message -> message.contains("at least two entries"));
        Long persisted = jdbc.queryForObject(
                "SELECT count(*) FROM transfers WHERE id = ?", Long.class, transferId[0]);
        assertThat(persisted).isZero();
    }

    @Test
    void extraEntriesOnCommittedTransferAreRejected() {
        long funding = createAccount("History Funding " + newKey(), "USD", true);
        long destination = createAccount("History Dest " + newKey(), "USD", false);
        ApiResponse transfer = postTransfer(newKey(), funding, destination, 100, "USD");
        assertThat(transfer.status()).isEqualTo(201);
        long transferId = transfer.longValue("id");
        long account = destination;
        TransactionTemplate tx = new TransactionTemplate(txManager);

        Throwable thrown = catchThrowable(() -> tx.executeWithoutResult(status -> {
            jdbc.update("""
                    INSERT INTO entries (transfer_id, account_id, currency, direction, amount_minor)
                    VALUES (?, ?, 'USD', 'DEBIT', 900)
                    """, transferId, account);
            jdbc.update("""
                    INSERT INTO entries (transfer_id, account_id, currency, direction, amount_minor)
                    VALUES (?, ?, 'USD', 'CREDIT', 900)
                    """, transferId, account);
        }));

        assertThat(thrown).isNotNull();
        Long entryCount = jdbc.queryForObject(
                "SELECT count(*) FROM entries WHERE transfer_id = ?", Long.class, transferId);
        assertThat(entryCount).isEqualTo(2L);
    }

    @Test
    void moneyColumnsAreIntegerMinorUnitsOnly() {
        List<String> moneyColumns = jdbc.queryForList("""
                SELECT table_name || '.' || column_name || ':' || data_type
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name IN ('accounts', 'payment_intents', 'transfers', 'entries', 'idempotency_keys')
                  AND (column_name LIKE '%amount%' OR column_name LIKE '%minor%')
                ORDER BY table_name, column_name
                """, String.class);

        assertThat(moneyColumns).contains(
                "payment_intents.amount_minor:bigint",
                "entries.amount_minor:bigint");
        assertThat(moneyColumns).allMatch(column -> column.endsWith(":bigint"));

        List<String> floatingColumns = jdbc.queryForList("""
                SELECT table_name || '.' || column_name || ':' || data_type
                FROM information_schema.columns
                WHERE table_schema = 'public'
                  AND table_name IN ('accounts', 'payment_intents', 'transfers', 'entries', 'idempotency_keys')
                  AND data_type IN ('real', 'double precision', 'numeric', 'money')
                """, String.class);
        assertThat(floatingColumns).isEmpty();
    }

    @Test
    void transfersAreImmutableInDatabase() {
        long funding = createAccount("Immutable Funding " + newKey(), "USD", true);
        long destination = createAccount("Immutable Dest " + newKey(), "USD", false);
        ApiResponse transfer = postTransfer(newKey(), funding, destination, 500, "USD");
        assertThat(transfer.status()).isEqualTo(201);
        long transferId = transfer.longValue("id");

        Throwable update = catchThrowable(() ->
                jdbc.update("UPDATE transfers SET created_at = created_at WHERE id = ?", transferId));
        assertThat(update).isInstanceOf(DataAccessException.class);
        assertThat(rootMessages(update)).anyMatch(message -> message.contains("immutable"));

        Throwable delete = catchThrowable(() ->
                jdbc.update("DELETE FROM transfers WHERE id = ?", transferId));
        assertThat(delete).isInstanceOf(DataAccessException.class);
        assertThat(rootMessages(delete)).anyMatch(message -> message.contains("immutable"));

        Throwable truncate = catchThrowable(() -> jdbc.execute("TRUNCATE TABLE transfers CASCADE"));
        assertThat(truncate).isInstanceOf(DataAccessException.class);
        assertThat(rootMessages(truncate)).anyMatch(message -> message.contains("immutable"));

        Long stillThere = jdbc.queryForObject(
                "SELECT count(*) FROM transfers WHERE id = ?", Long.class, transferId);
        assertThat(stillThere).isEqualTo(1L);
        Long entries = jdbc.queryForObject(
                "SELECT count(*) FROM entries WHERE transfer_id = ?", Long.class, transferId);
        assertThat(entries).isEqualTo(2L);
    }

    @Test
    void entriesAreAppendOnlyInDatabase() {
        long funding = createAccount("AppendOnly Funding " + newKey(), "USD", true);
        long destination = createAccount("AppendOnly Dest " + newKey(), "USD", false);
        ApiResponse transfer = postTransfer(newKey(), funding, destination, 500, "USD");
        assertThat(transfer.status()).isEqualTo(201);
        long entryId = transfer.json().get("entries").get(0).get("id").asLong();

        Throwable update = catchThrowable(() ->
                jdbc.update("UPDATE entries SET amount_minor = 1 WHERE id = ?", entryId));
        assertThat(update).isInstanceOf(DataAccessException.class);
        assertThat(rootMessages(update)).anyMatch(message -> message.contains("append-only"));

        Throwable delete = catchThrowable(() ->
                jdbc.update("DELETE FROM entries WHERE id = ?", entryId));
        assertThat(delete).isInstanceOf(DataAccessException.class);
        assertThat(rootMessages(delete)).anyMatch(message -> message.contains("append-only"));

        Throwable truncate = catchThrowable(() -> jdbc.execute("TRUNCATE TABLE entries"));
        assertThat(truncate).isInstanceOf(DataAccessException.class);
        assertThat(rootMessages(truncate)).anyMatch(message -> message.contains("append-only"));

        Long stillThere = jdbc.queryForObject(
                "SELECT count(*) FROM entries WHERE transfer_id = ?", Long.class, transfer.longValue("id"));
        assertThat(stillThere).isEqualTo(2L);
    }
}
