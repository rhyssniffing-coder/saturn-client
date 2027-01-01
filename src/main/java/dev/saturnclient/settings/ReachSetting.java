package dev.saturnclient.settings;

import java.util.Locale;

/**
 * A distance in steps of a tenth of a block. Configs from before the finer steps, and the bots, give whole blocks;
 * those numbers lie below the smallest distance in tenths, so they are told apart by their size.
 */
public final class ReachSetting extends IntSetting {
    private static final int TENTHS = 10;

    public ReachSetting(String name, int blocks, int maxBlocks) {
        super(name, blocks * TENTHS, TENTHS, maxBlocks * TENTHS);
        if (maxBlocks >= TENTHS) throw new IllegalArgumentException("Whole blocks and tenths would look the same");
    }

    public double blocks() {
        return get() / (double) TENTHS;
    }

    @Override
    public void setValue(int value) {
        super.setValue(tenths(value));
    }

    @Override
    public void restore(int value) {
        super.restore(tenths(value));
    }

    private static int tenths(int value) {
        return value > 0 && value < TENTHS ? value * TENTHS : value;
    }

    @Override
    protected String formatValue(int value) {
        return String.format(Locale.ROOT, "%.1f blocks", value / (double) TENTHS);
    }
}
