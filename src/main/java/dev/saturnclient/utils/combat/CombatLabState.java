package dev.saturnclient.utils.combat;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Small source-tagged event log for local combat diagnostics.
 *
 * <p>This is deliberately not a shared tick counter. Timing chains own their own
 * clocks; this class only records what a module observed after it happened. It
 * never writes packets or claims server state.</p>
 */
public final class CombatLabState {
    public enum Phase {
        IDLE, SEARCH, SWAP, ATTACK, PLACE, BREAK, RESTORE
    }

    private static final int HISTORY_LIMIT = 8;
    private static final Deque<Entry> HISTORY = new ArrayDeque<>();
    private static Entry latest = new Entry("none", "Idle", Phase.IDLE, "-", -1, "idle", 0);

    private CombatLabState() {
    }

    public static synchronized void report(String source, String action, Phase phase, String target,
                                           int slot, String restore) {
        Entry entry = new Entry(
                source == null || source.isBlank() ? "combat" : source,
                action == null || action.isBlank() ? "-" : action,
                phase,
                target == null || target.isBlank() ? "-" : target,
                slot,
                restore == null || restore.isBlank() ? "-" : restore,
                System.nanoTime());
        latest = entry;
        HISTORY.addFirst(entry);
        while (HISTORY.size() > HISTORY_LIMIT) {
            HISTORY.removeLast();
        }
    }

    public static synchronized void clear() {
        latest = new Entry("none", "Idle", Phase.IDLE, "-", -1, "idle", 0);
        HISTORY.clear();
    }

    public static synchronized Snapshot snapshot() {
        return new Snapshot(latest, List.copyOf(HISTORY));
    }

    public record Entry(String source, String action, Phase phase, String target, int slot,
                        String restore, long timeNanos) {
    }

    public record Snapshot(Entry latest, List<Entry> history) {
    }
}
