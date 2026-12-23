package com.paymentsledger.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class TransferRepository {

    private final JdbcTemplate jdbc;

    public TransferRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public TransferRow insert(Long paymentIntentId, Long reversesTransferId, String currency) {
        return jdbc.queryForObject(
                """
                INSERT INTO transfers (payment_intent_id, reverses_transfer_id, currency)
                VALUES (?, ?, ?)
                RETURNING id, payment_intent_id, reverses_transfer_id, currency, created_at
                """,
                (rs, rowNum) -> map(rs),
                paymentIntentId, reversesTransferId, currency);
    }

    public Optional<TransferRow> findById(long id) {
        List<TransferRow> rows = jdbc.query(
                "SELECT id, payment_intent_id, reverses_transfer_id, currency, created_at FROM transfers WHERE id = ?",
                (rs, rowNum) -> map(rs), id);
        return rows.stream().findFirst();
    }

    public Optional<TransferRow> findByIdForUpdate(long id) {
        List<TransferRow> rows = jdbc.query(
                "SELECT id, payment_intent_id, reverses_transfer_id, currency, created_at FROM transfers WHERE id = ? FOR UPDATE",
                (rs, rowNum) -> map(rs), id);
        return rows.stream().findFirst();
    }

    public boolean existsReversalOf(long originalTransferId) {
        Boolean exists = jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM transfers WHERE reverses_transfer_id = ?)",
                Boolean.class, originalTransferId);
        return Boolean.TRUE.equals(exists);
    }

    private static TransferRow map(ResultSet rs) throws SQLException {
        return new TransferRow(
                rs.getLong("id"),
                rs.getObject("payment_intent_id", Long.class),
                rs.getObject("reverses_transfer_id", Long.class),
                rs.getString("currency").trim(),
                SqlTime.instant(rs, "created_at"));
    }
}
