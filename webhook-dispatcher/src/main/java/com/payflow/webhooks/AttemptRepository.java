package com.payflow.webhooks;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Repository
public class AttemptRepository {

    private final JdbcTemplate jdbc;

    public AttemptRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void save(String eventId, String type, String merchantId, String url, int attempt, Integer statusCode,
                     boolean success, String error, long durationMs, Instant nextRetryAt) {
        jdbc.update("insert into webhook_attempts(event_id, event_type, merchant_id, url, attempt, status_code, success, "
                        + "error, duration_ms, next_retry_at) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                eventId, type, merchantId, url, attempt, statusCode, success,
                error == null ? null : (error.length() > 500 ? error.substring(0, 500) : error),
                (int) durationMs, nextRetryAt == null ? null : Timestamp.from(nextRetryAt));
    }

    public List<Map<String, Object>> list(String merchantId, String eventId, int limit) {
        StringBuilder sql = new StringBuilder("select id, event_id, event_type, merchant_id, url, attempt, status_code, "
                + "success, (not success and next_retry_at is null) as dead_lettered, "
                + "error, duration_ms, next_retry_at, created_at from webhook_attempts where 1=1");
        List<Object> args = new ArrayList<>();
        if (merchantId != null) {
            sql.append(" and merchant_id = ?");
            args.add(merchantId);
        }
        if (eventId != null) {
            sql.append(" and event_id = ?");
            args.add(eventId);
        }
        sql.append(" order by id desc limit ?");
        args.add(Math.min(Math.max(limit, 1), 200));
        return jdbc.queryForList(sql.toString(), args.toArray());
    }

    public Map<String, Object> stats() {
        return jdbc.queryForMap("select count(*) as attempts, "
                + "count(*) filter (where success) as delivered, "
                + "count(*) filter (where not success) as failed, "
                + "count(distinct event_id) as events from webhook_attempts");
    }
}
