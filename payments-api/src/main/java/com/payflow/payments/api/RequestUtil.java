package com.payflow.payments.api;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;

final class RequestUtil {

    private RequestUtil() {
    }

    // method + path + body, so the same key can't be reused for a different call
    static String fingerprint(ObjectMapper mapper, HttpServletRequest req, Object body) {
        try {
            return req.getMethod() + " " + req.getRequestURI() + " " + mapper.writeValueAsString(body);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException(e);
        }
    }

    static String clientIp(HttpServletRequest req) {
        String fwd = req.getHeader("X-Forwarded-For");
        if (fwd != null && !fwd.isBlank()) {
            return fwd.split(",")[0].trim();
        }
        return req.getRemoteAddr();
    }
}
