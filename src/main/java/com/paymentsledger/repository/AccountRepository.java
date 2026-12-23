package com.paymentsledger.repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class AccountRepository {

    private final JdbcTemplate jdbc;

    public AccountRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public AccountRow insert(String name, String currency, boolean allowOverdraft) {
        return jdbc.queryForObject(
                """
                INSERT INTO accounts (name, currency, allow_overdraft)
                VALUES (?, ?, ?)
                RETURNING id, name, currency, allow_overdraft, created_at
                """,
                (rs, rowNum) -> map(rs),
                name, currency, allowOverdraft);
    }

    public Optional<AccountRow> findById(long id) {
        List<AccountRow> rows = jdbc.query(
                "SELECT id, name, currency, allow_overdraft, created_at FROM accounts WHERE id = ?",
                (rs, rowNum) -> map(rs), id);
        return rows.stream().findFirst();
    }

    public Optional<AccountRow> findByIdForUpdate(long id) {
        List<AccountRow> rows = jdbc.query(
                "SELECT id, name, currency, allow_overdraft, created_at FROM accounts WHERE id = ? FOR UPDATE",
                (rs, rowNum) -> map(rs), id);
        return rows.stream().findFirst();
    }

    public long balance(long accountId) {
        Long balance = jdbc.queryForObject(
                """
                SELECT COALESCE(SUM(CASE WHEN direction = 'CREDIT' THEN amount_minor ELSE -amount_minor END), 0)::bigint
                FROM entries
                WHERE account_id = ?
                """,
                Long.class, accountId);
        return balance == null ? 0L : balance;
    }

    private static AccountRow map(ResultSet rs) throws SQLException {
        return new AccountRow(
                rs.getLong("id"),
                rs.getString("name"),
                rs.getString("currency").trim(),
                rs.getBoolean("allow_overdraft"),
                SqlTime.instant(rs, "created_at"));
    }
}
