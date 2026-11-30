package dev.saturnclient.utils.combat;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Local beta-lab state shared by combat modules and the Combat Lab overlay.
 *
 * <p>Nothing here writes packets. It records what a module believes happened so
 * the user can inspect tick phase, slot ownership and restore state while
 * checking timing chains.</p>
 */
public final class CombatLabState {
    public enum Phase {
        IDLE, SEARCH, SWAP, ATTACK, PLACE, BREAK, RESTORE
    }

    private static final int HISTORY_LIMIT = 8;
    private static final Deque<Entry> HISTORY = new ArrayDeque<>();
    private static Entry latest = new Entry("none", Phase.IDLE, "-", -1, "idle", 0, 0);
    private static long tick;
    private static long boundary;

    private CombatLabState() {
    }

    public static synchronized void tick(long value) {
        tick = value;
    }

    public static synchronized void boundary(long value) {
        boundary = value;
    }

    public static synchronized void report(String action, Phase phase, String target, int slot, String restore) {
        Entry entry = new Entry(action == null ? "-" : action, phase, target == null ? "-" : target,
                slot, restore == null ? "-" : restore, tick, boundary);
        latest = entry;
        HISTORY.addFirst(entry);
        while (HISTORY.size() > HISTORY_LIMIT) {
            HISTORY.removeLast();
        }
    }

    public static synchronized void clear() {
        latest = new Entry("none", Phase.IDLE, "-", -1, "idle", tick, boundary);
        HISTORY.clear();
    }

    public static synchronized Snapshot snapshot() {
        return new Snapshot(latest, List.copyOf(HISTORY));
    }

    public record Entry(String action, Phase phase, String target, int slot, String restore,
                        long tick, long boundary) {
    }

    public record Snapshot(Entry latest, List<Entry> history) {
    }
}
