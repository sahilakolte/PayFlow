package com.payflow.webhooks;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "webhooks")
public record WebhookProperties(String signingSecret, int maxAttempts, long baseDelayMs, int timeoutMs,
                                List<String> corsOrigins) {
}
