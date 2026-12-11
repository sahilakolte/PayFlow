package com.payflow.webhooks;

import org.junit.jupiter.api.Test;

import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class BackoffTest {

    @Test
    void delayGrowsAndStaysInRange() {
        Random rnd = new Random(1);
        for (int attempt = 1; attempt <= 6; attempt++) {
            long max = 1000L << (attempt - 1);
            for (int i = 0; i < 100; i++) {
                long d = Backoff.delayMs(1000, attempt, rnd);
                assertThat(d).isBetween(max / 2, max);
            }
        }
    }

    @Test
    void jitterSpreadsRetries() {
        Random rnd = new Random(1);
        long a = Backoff.delayMs(1000, 4, rnd);
        long b = Backoff.delayMs(1000, 4, rnd);
        assertThat(a).isNotEqualTo(b);
    }
}
