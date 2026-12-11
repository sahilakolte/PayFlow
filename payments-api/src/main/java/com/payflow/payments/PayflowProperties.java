package com.payflow.payments;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;

@ConfigurationProperties(prefix = "payflow")
public record PayflowProperties(
        String ledgerUrl,
        Risk risk,
        int rateLimitPerMinute,
        int feePercentBps,
        int feeFixed,
        List<String> corsOrigins,
        Seed seed) {

    public record Risk(boolean enabled, String url) {
    }

    public record Seed(String apiKey, String webhookUrl) {
    }
}
