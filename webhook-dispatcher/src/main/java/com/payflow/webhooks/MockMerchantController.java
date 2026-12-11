package com.payflow.webhooks;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import static net.logstash.logback.argument.StructuredArguments.kv;

/**
 * Pretend merchant server for the demo. It checks the signature the way a real
 * merchant should. POST /mock-merchant/mode?fail=true makes it return 500 so we
 * can show retries and the dlq.
 */
@RestController
@RequestMapping("/mock-merchant")
public class MockMerchantController {

    private static final Logger log = LoggerFactory.getLogger(MockMerchantController.class);

    private final WebhookProperties props;
    private final Deque<Map<String, Object>> received = new ArrayDeque<>();
    private volatile boolean fail = false;

    public MockMerchantController(WebhookProperties props) {
        this.props = props;
    }

    @PostMapping("/webhooks")
    public ResponseEntity<Map<String, Object>> receive(@RequestHeader(value = Signer.HEADER, required = false) String sig,
                                                       @RequestHeader(value = "PayFlow-Event-Id", required = false) String eventId,
                                                       @RequestBody String body) {
        boolean valid = Signer.verify(props.signingSecret(), sig, body, Instant.now().getEpochSecond(), 300);
        if (!valid) {
            log.warn("mock merchant got bad signature", kv("event_id", eventId));
            return ResponseEntity.status(400).body(Map.of("error", "bad signature"));
        }
        if (fail) {
            return ResponseEntity.status(500).body(Map.of("error", "merchant is down (demo mode)"));
        }
        synchronized (received) {
            received.addFirst(Map.of("event_id", String.valueOf(eventId), "received_at", Instant.now().toString()));
            while (received.size() > 100) {
                received.removeLast();
            }
        }
        return ResponseEntity.ok(Map.of("received", true));
    }

    @PostMapping("/mode")
    public Map<String, Object> mode(@RequestParam boolean fail) {
        this.fail = fail;
        log.info("mock merchant mode changed", kv("fail", fail));
        return Map.of("fail", fail);
    }

    @GetMapping("/events")
    public List<Map<String, Object>> events() {
        synchronized (received) {
            return new ArrayList<>(received);
        }
    }
}
