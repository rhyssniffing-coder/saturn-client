package dev.saturnclient.utils.player;

import java.util.HashSet;
import java.util.Set;

/** Remembers keys pressed since the last tick, so a tap that starts and ends between two ticks still counts. */
public final class InputTaps {
    private static final Set<Integer> PENDING = new HashSet<>();
    private static Set<Integer> current = Set.of();

    private InputTaps() {
    }

    public static void pressed(int key) {
        PENDING.add(key);
    }

    public static void tick() {
        current = Set.copyOf(PENDING);
        PENDING.clear();
    }

    public static boolean tapped(int key) {
        return current.contains(key);
    }
}
