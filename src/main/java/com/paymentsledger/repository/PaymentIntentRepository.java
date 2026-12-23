package com.paymentsledger.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentIntentRepository {

    private final JdbcTemplate jdbc;

    public PaymentIntentRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public PaymentIntentRow insert(
            long sourceAccountId,
            long destinationAccountId,
            long amountMinor,
            String currency,
            String externalReference) {
        return jdbc.queryForObject(
                """
                INSERT INTO payment_intents
                    (source_account_id, destination_account_id, amount_minor, currency, status, external_reference)
                VALUES (?, ?, ?, ?, 'PENDING', ?)
                RETURNING id, source_account_id, destination_account_id, amount_minor, currency, status,
                          external_reference, created_at, approved_at, executed_at
                """,
                (rs, rowNum) -> map(rs),
                sourceAccountId, destinationAccountId, amountMinor, currency, externalReference);
    }

    public Optional<PaymentIntentRow> findById(long id) {
        List<PaymentIntentRow> rows = jdbc.query(
                """
                SELECT id, source_account_id, destination_account_id, amount_minor, currency, status,
                       external_reference, created_at, approved_at, executed_at
                FROM payment_intents
                WHERE id = ?
                """,
                (rs, rowNum) -> map(rs), id);
        return rows.stream().findFirst();
    }

    public Optional<PaymentIntentRow> findByIdForUpdate(long id) {
        List<PaymentIntentRow> rows = jdbc.query(
                """
                SELECT id, source_account_id, destination_account_id, amount_minor, currency, status,
                       external_reference, created_at, approved_at, executed_at
                FROM payment_intents
                WHERE id = ?
                FOR UPDATE
                """,
                (rs, rowNum) -> map(rs), id);
        return rows.stream().findFirst();
    }

    public int markApproved(long id) {
        return jdbc.update(
                "UPDATE payment_intents SET status = 'APPROVED', approved_at = now() WHERE id = ? AND status = 'PENDING'",
                id);
    }

    public int markExecuted(long id) {
        return jdbc.update(
                "UPDATE payment_intents SET status = 'EXECUTED', executed_at = now() WHERE id = ? AND status = 'APPROVED'",
                id);
    }

    private static PaymentIntentRow map(ResultSet rs) throws SQLException {
        return new PaymentIntentRow(
                rs.getLong("id"),
                rs.getLong("source_account_id"),
                rs.getLong("destination_account_id"),
                rs.getLong("amount_minor"),
                rs.getString("currency").trim(),
                rs.getString("status"),
                rs.getString("external_reference"),
                SqlTime.instant(rs, "created_at"),
                SqlTime.instant(rs, "approved_at"),
                SqlTime.instant(rs, "executed_at"));
    }
}
