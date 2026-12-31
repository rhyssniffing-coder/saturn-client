package dev.saturnclient.systems.fights;

/** What you did in one fight, or since the report was reset. */
public final class FightTally {
    private static final int COMBO_TICKS = 60;
    private int hits;
    private int taken;
    private int crits;
    private int pots;
    private int pearls;
    private int combo;
    private int running;
    private int lastHit;

    void clear() {
        hits = taken = crits = pots = pearls = combo = running = lastHit = 0;
    }

    void copy(FightTally other) {
        hits = other.hits;
        taken = other.taken;
        crits = other.crits;
        pots = other.pots;
        pearls = other.pearls;
        combo = other.combo;
        running = other.running;
        lastHit = other.lastHit;
    }

    void hit(int tick) {
        hits++;
        running = tick - lastHit > COMBO_TICKS ? 1 : running + 1;
        lastHit = tick;
        combo = Math.max(combo, running);
    }

    void hurt() {
        taken++;
        running = 0;
    }

    void crit() {
        crits++;
    }

    void pot() {
        pots++;
    }

    void pearl() {
        pearls++;
    }

    public int hits() {
        return hits;
    }

    public int taken() {
        return taken;
    }

    public int crits() {
        return crits;
    }

    public int pots() {
        return pots;
    }

    public int pearls() {
        return pearls;
    }

    /** The longest run of hits without being hit back. */
    public int combo() {
        return combo;
    }
}
