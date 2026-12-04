package dev.saturnclient.utils.combat;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Bounded local timing for beta clicker modules.
 *
 * <p>The delay is chosen inside the configured millisecond range and jitter is
 * applied in milliseconds. This is local scheduling only; it does not claim an
 * anticheat bypass.</p>
 */
public final class ClickTiming {
    private ClickTiming() {
    }

    public static long nextDelayNanos(int minMillis, int maxMillis, int jitterMillis) {
        int low = Math.min(minMillis, maxMillis);
        int high = Math.max(minMillis, maxMillis);
        int base = low == high ? low : ThreadLocalRandom.current().nextInt(low, high + 1);
        long delayMillis = Math.max(1L, (long) base + jitter(jitterMillis));
        return delayMillis * 1_000_000L;
    }

    private static int jitter(int rangeMillis) {
        if (rangeMillis <= 0) {
            return 0;
        }
        var random = ThreadLocalRandom.current();
        return (random.nextInt(-rangeMillis, rangeMillis + 1)
                + random.nextInt(-rangeMillis, rangeMillis + 1)) / 2;
    }
}
