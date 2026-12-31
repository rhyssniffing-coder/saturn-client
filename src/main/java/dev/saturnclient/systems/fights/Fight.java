package dev.saturnclient.systems.fights;

/** One finished fight as it is kept on disk. Opponents are never named. The field names are the ones in the file. */
public final class Fight {
    /** When it ended, in milliseconds since 1970. */
    public long time;
    public String mode = "Other";
    public boolean won;
    /** Nobody was seen dying, so the last health told who won. */
    public boolean guessed;
    /** A Saturn bot did most of the fighting. */
    public boolean bot;
    public int seconds;
    public int hits;
    public int taken;
    public int combo;
    public int crits;
    public int pots;
    public int pearls;
    /** The moment a lost fight was lost: the second it began, what did it and how much health it cost. */
    public int lostAt;
    public String lostTo = "";
    public float lostHealth;
}
