package dev.saturnclient.systems.gamble;

import java.util.random.RandomGenerator;

/**
 * Rules of Mines: every safe tile raises what the bet is worth, a mine takes it. The bet itself is booked by the
 * caller: taken when a round starts, {@link #payout()} given when it ends. No Minecraft code in here.
 */
public final class Mines {
    public static final int SIDE = 5, TILES = SIDE * SIDE, MOST_MINES = TILES - 1;
    /** Share of a fair multiplier that is paid out; the rest is the house edge. */
    public static final double RETURN = .99;

    public enum State { READY, PLAYING, WON, LOST }

    private final RandomGenerator random;
    private final boolean[] mine = new boolean[TILES];
    private final boolean[] open = new boolean[TILES];
    private State state = State.READY;
    private int bet;
    private int mines = 3;
    private int found;
    private int payout;
    private int hit = -1;

    public Mines(RandomGenerator random) {
        this.random = random;
    }

    public void start(int bet, int mines) {
        if (state == State.PLAYING) throw new IllegalStateException("A round is running");
        if (bet <= 0 || mines < 1 || mines > MOST_MINES) throw new IllegalArgumentException(bet + ", " + mines);
        this.bet = bet;
        this.mines = mines;
        found = payout = 0;
        hit = -1;
        java.util.Arrays.fill(mine, false);
        java.util.Arrays.fill(open, false);
        // Every set of tiles is equally likely, and it is fixed before the first click.
        for (int left = mines, i = 0; i < TILES; i++) {
            if (random.nextInt(TILES - i) >= left) continue;
            mine[i] = true;
            left--;
        }
        state = State.PLAYING;
    }

    /** Opens a tile. Returns false when nothing happened because it is already open or no round is running. */
    public boolean open(int tile) {
        if (state != State.PLAYING || tile < 0 || tile >= TILES || open[tile]) return false;
        open[tile] = true;
        if (mine[tile]) {
            hit = tile;
            state = State.LOST;
            return true;
        }
        found++;
        if (found == TILES - mines || worth() >= Table.MOST_WIN) cashOut();
        return true;
    }

    /** Ends the round with what it is worth now; possible after the first safe tile. */
    public boolean cashOut() {
        if (state != State.PLAYING || found == 0) return false;
        payout = worth();
        state = State.WON;
        return true;
    }

    /** What the bet is multiplied by after {@code found} safe tiles. */
    public static double multiplier(int mines, int found) {
        if (found == 0) return 1;
        double fair = 1;
        for (int i = 0; i < found; i++) fair *= (TILES - i) / (double) (TILES - mines - i);
        return fair * RETURN;
    }

    public static int worth(int bet, int mines, int found) {
        return (int) Math.min(Table.MOST_WIN, Math.floor(bet * multiplier(mines, found) + 1e-6));
    }

    /** What cashing out now would pay. */
    public int worth() {
        return worth(bet, mines, found);
    }

    /** 0..1 that the next tile is safe. */
    public double chance() {
        int closed = TILES - found;
        return closed == 0 ? 0 : (closed - mines) / (double) closed;
    }

    public State state() {
        return state;
    }

    public int bet() {
        return bet;
    }

    public int mines() {
        return mines;
    }

    public int found() {
        return found;
    }

    public int payout() {
        return payout;
    }

    /** The mine that ended the round, or -1. */
    public int hit() {
        return hit;
    }

    public boolean opened(int tile) {
        return open[tile];
    }

    /** Where the mines are; only answered once the round is over. */
    public boolean mineAt(int tile) {
        return state != State.PLAYING && mine[tile];
    }
}
