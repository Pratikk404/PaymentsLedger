package com.paymentsledger.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

import com.paymentsledger.api.dto.EntryResponse;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class EntryRepository {

    private final JdbcTemplate jdbc;

    public EntryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public EntryResponse insert(long transferId, long accountId, String currency, String direction, long amountMinor) {
        return jdbc.queryForObject(
                """
                INSERT INTO entries (transfer_id, account_id, currency, direction, amount_minor)
                VALUES (?, ?, ?, ?, ?)
                RETURNING id, transfer_id, account_id, direction, amount_minor, currency, created_at
                """,
                (rs, rowNum) -> map(rs),
                transferId, accountId, currency, direction, amountMinor);
    }

    public List<EntryResponse> findByTransferId(long transferId) {
        return jdbc.query(
                """
                SELECT id, transfer_id, account_id, direction, amount_minor, currency, created_at
                FROM entries
                WHERE transfer_id = ?
                ORDER BY id
                """,
                (rs, rowNum) -> map(rs), transferId);
    }

    public List<EntryResponse> findByAccount(long accountId, long afterId, int limit) {
        return jdbc.query(
                """
                SELECT id, transfer_id, account_id, direction, amount_minor, currency, created_at
                FROM entries
                WHERE account_id = ? AND id > ?
                ORDER BY id
                LIMIT ?
                """,
                (rs, rowNum) -> map(rs), accountId, afterId, limit);
    }

    private static EntryResponse map(ResultSet rs) throws SQLException {
        return new EntryResponse(
                rs.getLong("id"),
                rs.getLong("transfer_id"),
                rs.getLong("account_id"),
                rs.getString("direction"),
                rs.getLong("amount_minor"),
                rs.getString("currency").trim(),
                SqlTime.instant(rs, "created_at"));
    }
}
