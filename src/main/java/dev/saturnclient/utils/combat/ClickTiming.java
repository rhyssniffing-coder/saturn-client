package dev.saturnclient.utils.combat;

import java.util.concurrent.ThreadLocalRandom;

/**
 * Small humanized timing helpers for beta clicker modules.
 *
 * <p>The delays use a bounded triangular distribution instead of a fixed
 * interval. This is local timing only, intended to reduce mechanical
 * mismatches in test chains; it is not an anticheat bypass.</p>
 */
public final class ClickTiming {
    private ClickTiming() {
    }

    public static long nextDelayNanos(int minMillis, int maxMillis, int jitterMillis) {
        int low = Math.min(minMillis, maxMillis);
        int high = Math.max(minMillis, maxMillis);
        int base = low == high ? low : ThreadLocalRandom.current().nextInt(low, high + 1);
        return Math.max(1L, (base + jitter(jitterMillis)) * 1_000_000L);
    }

    public static int nextBurstCount(int size, int jitterMillis) {
        if (size <= 1) {
            return 1;
        }
        return Math.max(1, size + jitter(jitterMillis));
    }

    private static int jitter(int range) {
        if (range <= 0) {
            return 0;
        }
        var random = ThreadLocalRandom.current();
        return (random.nextInt(-range, range + 1) + random.nextInt(-range, range + 1)) / 2;
    }
}
