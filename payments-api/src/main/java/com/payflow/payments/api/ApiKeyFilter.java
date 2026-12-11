package com.payflow.payments.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.payflow.payments.infra.RateLimiter;
import com.payflow.payments.model.Merchant;
import com.payflow.payments.model.MerchantRepository;
import com.payflow.payments.service.Hashing;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Checks "Authorization: Bearer sk_..." on /v1 routes, then applies the rate limit.
 * We only store sha256 of api keys in the db.
 */
@Component
@Order(2)
public class ApiKeyFilter extends OncePerRequestFilter {

    public static final String MERCHANT_ATTR = "merchant";

    private final MerchantRepository merchants;
    private final RateLimiter rateLimiter;
    private final ObjectMapper mapper;
    private final Map<String, Merchant> cache = new ConcurrentHashMap<>();

    public ApiKeyFilter(MerchantRepository merchants, RateLimiter rateLimiter, ObjectMapper mapper) {
        this.merchants = merchants;
        this.rateLimiter = rateLimiter;
        this.mapper = mapper;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return !req.getRequestURI().startsWith("/v1/") || "OPTIONS".equals(req.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String header = req.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ")) {
            error(res, 401, "authentication_error", "missing_api_key", "Missing API key, use Authorization: Bearer sk_...");
            return;
        }
        String hash = Hashing.sha256(header.substring(7).trim());
        Merchant m = cache.computeIfAbsent(hash, h -> merchants.findByApiKeyHash(h).orElse(null));
        if (m == null) {
            error(res, 401, "authentication_error", "invalid_api_key", "Invalid API key");
            return;
        }
        MDC.put("merchant_id", m.getId());

        RateLimiter.Result rl = rateLimiter.check(m.getId());
        res.setHeader("X-RateLimit-Limit", String.valueOf(rl.limit()));
        res.setHeader("X-RateLimit-Remaining", String.valueOf(rl.remaining()));
        if (!rl.allowed()) {
            error(res, 429, "rate_limit_error", "rate_limited", "Too many requests, slow down");
            return;
        }
        req.setAttribute(MERCHANT_ATTR, m);
        chain.doFilter(req, res);
    }

    private void error(HttpServletResponse res, int status, String type, String code, String msg) throws IOException {
        res.setStatus(status);
        res.setContentType("application/json");
        mapper.writeValue(res.getOutputStream(), ErrorBody.of(type, code, msg));
    }
}
