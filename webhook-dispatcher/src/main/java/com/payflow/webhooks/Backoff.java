package com.payflow.webhooks;

import java.util.Random;

/**
 * Exponential backoff with jitter. Without jitter every failed webhook from an
 * outage retries at the exact same moment and hits the merchant all at once.
 */
public final class Backoff {

    private Backoff() {
    }

    // attempt is the attempt that just failed (1 based)
    public static long delayMs(long baseMs, int attempt, Random rnd) {
        long exp = baseMs * (1L << Math.min(attempt - 1, 16));
        long half = exp / 2;
        return half + (long) (rnd.nextDouble() * half);
    }
}
