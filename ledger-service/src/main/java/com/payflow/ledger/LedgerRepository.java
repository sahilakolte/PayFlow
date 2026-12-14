package com.payflow.ledger;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

@Repository
public class LedgerRepository {

    private final JdbcTemplate jdbc;

    public LedgerRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // returns the new id, or empty if the reference is already there
    public Optional<Long> insertTransaction(Model.TransactionRequest t) {
        List<Long> ids = jdbc.queryForList(
                "insert into ledger_transactions(reference, type, currency, description) values (?, ?, ?, ?) "
                        + "on conflict (reference) do nothing returning id",
                Long.class, t.reference(), t.type(), t.currency(), t.description());
        if (ids.isEmpty()) {
            return Optional.empty();
        }
        long id = ids.get(0);
        for (Model.EntryRequest e : t.entries()) {
            jdbc.update("insert into ledger_entries(transaction_id, account, direction, amount, currency) values (?, ?, ?, ?, ?)",
                    id, e.account(), e.direction(), e.amount(), t.currency());
        }
        return Optional.of(id);
    }

    public Optional<Model.Transaction> findByReference(String reference) {
        List<Model.Transaction> l = load("where t.reference = ?", reference);
        return l.isEmpty() ? Optional.empty() : Optional.of(l.get(0));
    }

    public List<Model.Transaction> findByReferences(List<String> references) {
        String placeholders = String.join(", ", java.util.Collections.nCopies(references.size(), "?"));
        return load("where t.reference in (" + placeholders + ")", references.toArray());
    }

    public List<Model.Transaction> recent(String account, int limit) {
        if (account == null) {
            return load("where t.id in (select id from ledger_transactions order by id desc limit ?)", limit);
        }
        return load("where t.id in (select transaction_id from ledger_entries where account = ? "
                + "order by transaction_id desc limit ?)", account, limit);
    }

    private List<Model.Transaction> load(String where, Object... args) {
        Map<Long, Model.Transaction> byId = new LinkedHashMap<>();
        jdbc.query("select t.id, t.reference, t.type, t.currency, t.description, t.created_at, "
                + "e.account, e.direction, e.amount, e.currency from ledger_transactions t "
                + "join ledger_entries e on e.transaction_id = t.id " + where + " order by t.id desc, e.id", rs -> {
            long id = rs.getLong(1);
            Model.Transaction t = byId.computeIfAbsent(id, k -> {
                try {
                    return new Model.Transaction(id, rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getString(5), rs.getObject(6, OffsetDateTime.class), new ArrayList<>());
                } catch (java.sql.SQLException ex) {
                    throw new IllegalStateException(ex);
                }
            });
            t.entries().add(new Model.Entry(rs.getString(7), rs.getString(8), rs.getLong(9), rs.getString(10)));
        }, args);
        return new ArrayList<>(byId.values());
    }

    public record AccountTotal(String account, String currency, long debits, long credits) {
    }

    public List<AccountTotal> accountTotals(String account) {
        String sql = "select account, currency, "
                + "coalesce(sum(amount) filter (where direction = 'debit'), 0), "
                + "coalesce(sum(amount) filter (where direction = 'credit'), 0) from ledger_entries ";
        if (account != null) {
            return jdbc.query(sql + "where account = ? group by account, currency order by account",
                    (rs, i) -> new AccountTotal(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4)), account);
        }
        return jdbc.query(sql + "group by account, currency order by account",
                (rs, i) -> new AccountTotal(rs.getString(1), rs.getString(2), rs.getLong(3), rs.getLong(4)));
    }

    // reference -> sum of debits, used by payments-api to reconcile
    public List<Map<String, Object>> references() {
        return jdbc.queryForList("select t.reference, sum(e.amount) as amount from ledger_transactions t "
                + "join ledger_entries e on e.transaction_id = t.id and e.direction = 'debit' group by t.reference");
    }

    public List<String> unbalancedReferences() {
        return jdbc.queryForList("select t.reference from ledger_transactions t join ledger_entries e on e.transaction_id = t.id "
                + "group by t.reference having sum(case when e.direction = 'debit' then e.amount else -e.amount end) <> 0 "
                + "limit 100", String.class);
    }

    public List<String> transactionsWithoutEntries() {
        return jdbc.queryForList("select reference from ledger_transactions t where not exists "
                + "(select 1 from ledger_entries e where e.transaction_id = t.id) limit 100", String.class);
    }

    public Map<String, Object> totals() {
        return jdbc.queryForMap("select (select count(*) from ledger_transactions) as transaction_count, "
                + "(select count(*) from ledger_entries) as entry_count, "
                + "coalesce((select sum(amount) from ledger_entries where direction = 'debit'), 0) as total_debits, "
                + "coalesce((select sum(amount) from ledger_entries where direction = 'credit'), 0) as total_credits");
    }
}
