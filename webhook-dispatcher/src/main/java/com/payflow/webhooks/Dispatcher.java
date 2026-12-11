package com.payflow.webhooks;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Random;

import static net.logstash.logback.argument.StructuredArguments.kv;

@Component
public class Dispatcher {

    private static final Logger log = LoggerFactory.getLogger(Dispatcher.class);
    static final String ATTEMPT_HEADER = "x-attempt";

    private final WebhookProperties props;
    private final AttemptRepository attempts;
    private final RabbitTemplate rabbit;
    private final ObjectMapper mapper;
    private final HttpClient http;
    private final Random rnd = new Random();

    public Dispatcher(WebhookProperties props, AttemptRepository attempts, RabbitTemplate rabbit, ObjectMapper mapper) {
        this.props = props;
        this.attempts = attempts;
        this.rabbit = rabbit;
        this.mapper = mapper;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(props.timeoutMs())).build();
    }

    @RabbitListener(queues = RabbitTopology.DELIVER_QUEUE)
    public void onMessage(Message message) {
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        Integer header = message.getMessageProperties().getHeader(ATTEMPT_HEADER);
        int attempt = header == null ? 1 : header;

        JsonNode event;
        try {
            event = mapper.readTree(body);
        } catch (Exception e) {
            log.error("bad event json, sending to dlq");
            rabbit.send(RabbitTopology.WEBHOOKS, "dead", message);
            return;
        }
        String eventId = event.path("id").asText();
        String type = event.path("type").asText();
        String merchantId = event.path("merchant_id").asText();
        String url = event.path("webhook_url").asText(null);
        MDC.put("event_id", eventId);
        MDC.put("merchant_id", merchantId);
        try {
            if (url == null || url.isBlank()) {
                log.info("merchant has no webhook url, skipping", kv("event_type", type));
                return;
            }
            deliver(message, body, eventId, type, merchantId, url, attempt);
        } finally {
            MDC.remove("event_id");
            MDC.remove("merchant_id");
        }
    }

    private void deliver(Message message, String body, String eventId, String type, String merchantId, String url,
                         int attempt) {
        long start = System.currentTimeMillis();
        Integer status = null;
        String error = null;
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis(props.timeoutMs()))
                    .header("Content-Type", "application/json")
                    .header("User-Agent", "PayFlow-Webhooks/1.0")
                    .header("PayFlow-Event-Id", eventId)
                    .header(Signer.HEADER, Signer.sign(props.signingSecret(), Instant.now().getEpochSecond(), body))
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<Void> res = http.send(req, HttpResponse.BodyHandlers.discarding());
            status = res.statusCode();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            error = "interrupted";
        } catch (Exception e) {
            error = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
        }
        long ms = System.currentTimeMillis() - start;
        boolean ok = status != null && status >= 200 && status < 300;
        if (ok) {
            attempts.save(eventId, type, merchantId, url, attempt, status, true, null, ms, null);
            log.info("webhook delivered", kv("event_type", type), kv("attempt", attempt), kv("status", status),
                    kv("duration_ms", ms), kv("outcome", "delivered"));
            return;
        }
        if (error == null) {
            error = "http " + status;
        }

        if (attempt >= props.maxAttempts()) {
            attempts.save(eventId, type, merchantId, url, attempt, status, false, error, ms, null);
            log.warn("webhook gave up, moved to dlq", kv("event_type", type), kv("attempt", attempt),
                    kv("error", error), kv("outcome", "dead_lettered"));
            rabbit.send(RabbitTopology.WEBHOOKS, "dead", message);
            return;
        }
        long delay = Backoff.delayMs(props.baseDelayMs(), attempt, rnd);
        attempts.save(eventId, type, merchantId, url, attempt, status, false, error, ms, Instant.now().plusMillis(delay));
        log.warn("webhook failed, will retry", kv("event_type", type), kv("attempt", attempt), kv("error", error),
                kv("retry_in_ms", delay), kv("outcome", "retry"));

        MessageProperties mp = new MessageProperties();
        mp.setContentType("application/json");
        mp.setMessageId(eventId);
        mp.setHeader(ATTEMPT_HEADER, attempt + 1);
        mp.setExpiration(String.valueOf(delay));
        // default exchange, routing key = queue name
        rabbit.send("", RabbitTopology.retryQueue(attempt), new Message(message.getBody(), mp));
    }
}
