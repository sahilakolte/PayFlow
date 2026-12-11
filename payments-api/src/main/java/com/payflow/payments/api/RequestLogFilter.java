package com.payflow.payments.api;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

import static net.logstash.logback.argument.StructuredArguments.kv;

/**
 * Adds request_id to every log line and writes one summary line per request
 * (the "canonical log line" idea). Card numbers are never logged.
 */
@Component
@Order(1)
public class RequestLogFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger("request");

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String requestId = req.getHeader("X-Request-Id");
        if (requestId == null || requestId.isBlank() || requestId.length() > 64) {
            requestId = "req_" + UUID.randomUUID().toString().replace("-", "").substring(0, 20);
        }
        MDC.put("request_id", requestId);
        res.setHeader("Request-Id", requestId);
        long start = System.nanoTime();
        try {
            chain.doFilter(req, res);
        } finally {
            long ms = (System.nanoTime() - start) / 1_000_000;
            if (!req.getRequestURI().startsWith("/actuator")) {
                log.info("{} {} {}", req.getMethod(), req.getRequestURI(), res.getStatus(),
                        kv("http_method", req.getMethod()), kv("path", req.getRequestURI()),
                        kv("status", res.getStatus()), kv("duration_ms", ms));
            }
            MDC.clear();
        }
    }
}
