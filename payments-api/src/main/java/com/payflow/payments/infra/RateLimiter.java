package com.payflow.payments.infra;

import com.payflow.payments.PayflowProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Fixed window rate limit per merchant per minute, counter lives in redis so
 * it is shared by all payments-api pods.
 */
@Component
public class RateLimiter {

    private static final Logger log = LoggerFactory.getLogger(RateLimiter.class);

    public record Result(boolean allowed, long limit, long remaining) {
    }

    private final StringRedisTemplate redis;
    private final long limit;

    public RateLimiter(StringRedisTemplate redis, PayflowProperties props) {
        this.redis = redis;
        this.limit = props.rateLimitPerMinute();
    }

    public Result check(String merchantId) {
        long minute = System.currentTimeMillis() / 60_000;
        String key = "rl:" + merchantId + ":" + minute;
        try {
            Long count = redis.opsForValue().increment(key);
            if (count != null && count == 1) {
                redis.expire(key, Duration.ofSeconds(70));
            }
            long used = count == null ? 0 : count;
            return new Result(used <= limit, limit, Math.max(0, limit - used));
        } catch (Exception e) {
            // if redis is down we don't want to block payments
            log.warn("rate limiter unavailable: {}", e.getMessage());
            return new Result(true, limit, limit);
        }
    }
}
