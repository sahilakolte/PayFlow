package com.payflow.webhooks;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@CrossOrigin(originPatterns = "${webhooks.cors-origins}")
public class WebhookController {

    private final AttemptRepository attempts;

    @Value("${info.app.version:dev}")
    private String version;

    public WebhookController(AttemptRepository attempts) {
        this.attempts = attempts;
    }

    // used by the dashboard to show delivery attempts
    @GetMapping("/v1/webhook_attempts")
    public Map<String, Object> list(@RequestParam(name = "merchant_id", required = false) String merchantId,
                                    @RequestParam(name = "event_id", required = false) String eventId,
                                    @RequestParam(defaultValue = "50") int limit) {
        List<Map<String, Object>> data = attempts.list(merchantId, eventId, limit);
        return Map.of("object", "list", "data", data);
    }

    @GetMapping("/v1/webhook_stats")
    public Map<String, Object> stats() {
        return attempts.stats();
    }

    @GetMapping("/version")
    public Map<String, String> version() {
        return Map.of("service", "webhook-dispatcher", "version", version);
    }
}
