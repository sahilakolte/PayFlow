package com.payflow.payments.infra;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Writes ledger postings / events to the outbox table. Must be called inside the
 * same transaction as the payment change so we never lose one of them.
 */
@Component
public class Outbox {

    public static final String LEDGER = "LEDGER";
    public static final String EVENT = "EVENT";

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public Outbox(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public void add(String kind, String ref, Object payload) {
        try {
            jdbc.update("insert into outbox(kind, ref, payload) values (?, ?, ?)",
                    kind, ref, mapper.writeValueAsString(payload));
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    public long pending(String kind) {
        Long n = jdbc.queryForObject("select count(*) from outbox where status = 'PENDING' and kind = ?",
                Long.class, kind);
        return n == null ? 0 : n;
    }
}
