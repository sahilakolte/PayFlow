package com.payflow.payments.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.payflow.payments.api.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.util.List;
import java.util.function.Supplier;

/**
 * Idempotency keys like stripe. Same key + same body returns the saved response,
 * same key + different body is an error, and a key that is still running gets a 409.
 *
 * The row is inserted first (committed) so it works as a lock across pods.
 * The actual work and marking the key COMPLETED happen in one transaction, so
 * if the pod dies in the middle nothing is half saved and the key can be retried.
 */
@Service
public class IdempotencyService {

    private static final Logger log = LoggerFactory.getLogger(IdempotencyService.class);
    private static final Duration CACHE_TTL = Duration.ofHours(24);
    private static final int STALE_SECONDS = 60;

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final ObjectMapper mapper;
    private final StringRedisTemplate redis;

    record Saved(String hash, String status, Integer code, String body) {
    }

    public IdempotencyService(JdbcTemplate jdbc, TransactionTemplate tx, ObjectMapper mapper,
                              StringRedisTemplate redis) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.mapper = mapper;
        this.redis = redis;
    }

    public ResponseEntity<String> run(String merchantId, String key, String requestFingerprint,
                                      HttpStatus okStatus, Supplier<Object> action) {
        if (key == null || key.isBlank()) {
            String body = tx.execute(s -> toJson(action.get()));
            return respond(okStatus.value(), body, false);
        }
        if (key.length() > 255) {
            throw ApiException.invalid("idempotency_key_too_long", "Idempotency-Key must be at most 255 characters");
        }
        MDC.put("idempotency_key", key);
        String hash = Hashing.sha256(requestFingerprint);

        Saved cached = fromCache(merchantId, key);
        if (cached != null) {
            return replay(cached, hash);
        }

        int inserted = jdbc.update("insert into idempotency_keys(merchant_id, idem_key, request_hash, status) "
                + "values (?, ?, ?, 'STARTED') on conflict do nothing", merchantId, key, hash);
        if (inserted == 0) {
            Saved saved = load(merchantId, key);
            if ("COMPLETED".equals(saved.status())) {
                return replay(saved, hash);
            }
            if (!takeOverStale(merchantId, key, hash)) {
                throw new ApiException(HttpStatus.CONFLICT, "idempotency_error", "idempotency_key_in_use",
                        "A request with this Idempotency-Key is already in progress");
            }
        }

        try {
            String body = tx.execute(s -> {
                String json = toJson(action.get());
                jdbc.update("update idempotency_keys set status = 'COMPLETED', response_code = ?, response_body = ? "
                        + "where merchant_id = ? and idem_key = ?", okStatus.value(), json, merchantId, key);
                return json;
            });
            toCache(merchantId, key, new Saved(hash, "COMPLETED", okStatus.value(), body));
            return respond(okStatus.value(), body, false);
        } catch (RuntimeException e) {
            // work was rolled back, free the key so the client can retry
            jdbc.update("delete from idempotency_keys where merchant_id = ? and idem_key = ? and status = 'STARTED'",
                    merchantId, key);
            throw e;
        }
    }

    private ResponseEntity<String> replay(Saved saved, String hash) {
        if (!saved.hash().equals(hash)) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, "idempotency_error", "idempotency_key_reused",
                    "Idempotency-Key was already used with a different request");
        }
        log.info("idempotent replay");
        MDC.put("replayed", "true");
        return respond(saved.code(), saved.body(), true);
    }

    // a STARTED row older than a minute means the pod died mid request
    private boolean takeOverStale(String merchantId, String key, String hash) {
        int n = jdbc.update("update idempotency_keys set created_at = now() where merchant_id = ? and idem_key = ? "
                        + "and status = 'STARTED' and request_hash = ? and created_at < now() - make_interval(secs => ?)",
                merchantId, key, hash, STALE_SECONDS);
        return n == 1;
    }

    private Saved load(String merchantId, String key) {
        List<Saved> rows = jdbc.query("select request_hash, status, response_code, response_body from idempotency_keys "
                        + "where merchant_id = ? and idem_key = ?",
                (rs, i) -> new Saved(rs.getString(1), rs.getString(2), (Integer) rs.getObject(3), rs.getString(4)),
                merchantId, key);
        if (rows.isEmpty()) {
            // deleted between our insert and select (other request failed), just ask to retry
            throw new ApiException(HttpStatus.CONFLICT, "idempotency_error", "idempotency_key_in_use",
                    "Please retry the request");
        }
        return rows.get(0);
    }

    private Saved fromCache(String merchantId, String key) {
        try {
            String v = redis.opsForValue().get(cacheKey(merchantId, key));
            return v == null ? null : mapper.readValue(v, Saved.class);
        } catch (Exception e) {
            return null; // redis is only a cache, postgres has the real record
        }
    }

    private void toCache(String merchantId, String key, Saved saved) {
        try {
            redis.opsForValue().set(cacheKey(merchantId, key), mapper.writeValueAsString(saved), CACHE_TTL);
        } catch (Exception e) {
            log.debug("could not cache idempotent response: {}", e.getMessage());
        }
    }

    private static String cacheKey(String merchantId, String key) {
        return "idem:" + merchantId + ":" + key;
    }

    private String toJson(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    private static ResponseEntity<String> respond(int code, String body, boolean replayed) {
        var b = ResponseEntity.status(code).contentType(MediaType.APPLICATION_JSON);
        if (replayed) {
            b.header("Idempotent-Replayed", "true");
        }
        return b.body(body);
    }
}
