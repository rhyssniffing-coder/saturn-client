package dev.saturnclient.systems.bots;

/** Works out how far a number of experience bottles can bring the armor. Pure maths, testable on its own. */
final class MendPlan {
    /** A bottle drops 3 to 11 experience. */
    static final int BOTTLE_EXPERIENCE = 7;
    /** Mending repairs 2 durability per experience point. */
    static final int DURABILITY_PER_EXPERIENCE = 2;

    private MendPlan() {
    }

    /**
     * The durability to bring every piece to. All pieces wear down together, so durability above the weakest piece's
     * maximum is wasted, and with few bottles an even lower level that all pieces can reach is best.
     *
     * @param left durability left on each piece
     * @param max  full durability of each piece
     */
    static int goal(int[] left, int[] max, int bottles) {
        int low = Integer.MAX_VALUE;
        int high = Integer.MAX_VALUE;
        for (int piece = 0; piece < left.length; piece++) {
            low = Math.min(low, left[piece]);
            high = Math.min(high, max[piece]);
        }
        int budget = bottles * BOTTLE_EXPERIENCE * DURABILITY_PER_EXPERIENCE;
        while (low < high) {
            int middle = (low + high + 1) / 2;
            if (missing(left, middle) <= budget) low = middle;
            else high = middle - 1;
        }
        return low;
    }

    /** Durability still missing on all pieces together. */
    static int missing(int[] left, int goal) {
        int missing = 0;
        for (int amount : left) missing += Math.max(0, goal - amount);
        return missing;
    }

    static int experience(int durability) {
        return (durability + DURABILITY_PER_EXPERIENCE - 1) / DURABILITY_PER_EXPERIENCE;
    }

    static int bottles(int durability) {
        return (experience(durability) + BOTTLE_EXPERIENCE - 1) / BOTTLE_EXPERIENCE;
    }
}
