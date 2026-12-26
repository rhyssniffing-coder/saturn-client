package dev.saturnclient.systems.stars;

/** The rules of the shooting star game: what a catch is worth and how a streak gets harder. No Minecraft code in here. */
public final class StarStreak {
    /** Catches in a row after which the pauses between stars disappear. */
    public static final int RUSH = 5;
    /** Fake stars join from here on. */
    public static final int FAKES = 15;
    public static final int STAR_POINTS = 10;
    public static final int GOLD_FACTOR = 5;
    private static final int[] TIER_AT = {0, 5, 10, 20, 30, 45, 60, 80};
    private static final int[] TIER_FACTOR = {1, 2, 3, 4, 5, 6, 8, 10};

    private int count;
    private int points;

    /** Adds a catch and returns the points it is worth. */
    public int hit(boolean gold) {
        count++;
        int worth = STAR_POINTS * (gold ? GOLD_FACTOR : 1) * multiplier();
        points += worth;
        return worth;
    }

    public void reset() {
        count = 0;
        points = 0;
    }

    public int count() {
        return count;
    }

    /** Points earned in this streak. */
    public int points() {
        return points;
    }

    public boolean rushing() {
        return count >= RUSH;
    }

    /** 0 before the rush, then one higher for every multiplier step. */
    public int tier() {
        return tier(count);
    }

    public static int tier(int count) {
        int tier = 0;
        while (tier + 1 < TIER_AT.length && count >= TIER_AT[tier + 1]) tier++;
        return tier;
    }

    public int multiplier() {
        return TIER_FACTOR[tier()];
    }

    /** 0..1 on the way to the next multiplier; 1 at the highest one. */
    public float tierProgress() {
        int tier = tier();
        return tier + 1 >= TIER_AT.length ? 1 : (count - TIER_AT[tier]) / (float) (TIER_AT[tier + 1] - TIER_AT[tier]);
    }

    /** Music layers that play at this streak, 0 to 4. */
    public int intensity() {
        return Math.min(4, tier());
    }

    /** Stars on screen at once during the rush. */
    public int starsAtOnce() {
        return count < 12 ? 2 : count < 25 ? 3 : count < 45 ? 4 : 5;
    }

    /** Speed of a star in units of a 960 wide screen per second. */
    public float speed() {
        return rushing() ? 330 + 7.2f * Math.min(count, 60) : 270;
    }

    /** Seconds between two stars of the rush, so they never arrive as one clump. */
    public float gap() {
        return Math.max(.14f, .42f - count * .006f);
    }

    /** Hit radius in interface units: forgiving at first, tighter later. */
    public float reach() {
        return Math.max(13, 20 - count * .14f);
    }

    /** 0..1, how loud and big the feedback of the next catch is. */
    public float heat() {
        return Math.min(1, count / 25f);
    }
}
