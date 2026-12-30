package dev.saturnclient.systems.bots;

/**
 * How a player goes about a whole fight. The techs, such as webs, pearl catches or crossbow carts, belong to every
 * playstyle: the bot uses whichever fits the moment, and the playstyle decides when it attacks, waits and leaves.
 *
 * @param about   shown under the bot's name while this playstyle is selected
 * @param retreat health at which the bot backs off to heal; 0 never backs off
 * @param potion  health at which it splashes a healing potion
 * @param apples  health in percent at which it eats a golden apple while nobody is close
 * @param behind  leaves a trade early once it is this much health behind the enemy; 0 never does
 */
record Playstyle(String name, String about, Approach approach, int retreat, int potion, int apples, int behind) {
    enum Approach {
        /** Head-on, all the time. */
        AGGRESSIVE,
        /** In for the hit, out of reach until the next one. */
        EVASIVE,
        /** Presses only with a clear lead and leaves a losing trade at once. */
        SAFE_AGRO,
        /** Presses while ahead and leaves when the enemy could come back. */
        DEFENSIVE,
        /** Lets the enemy come, answers their hits and does not chase. */
        PATIENT,
        /** Gets away after every big hit and comes back for the next one. */
        HIT_AND_RUN,
        /** Fights carefully until the enemy leaves an opening for the big hit. */
        OPPORTUNIST
    }

    static Playstyle of(String name, String about, Approach approach) {
        return switch (approach) {
            case AGGRESSIVE -> new Playstyle(name, about, approach, 0, 8, 35, 0);
            case EVASIVE, HIT_AND_RUN -> new Playstyle(name, about, approach, 8, 12, 50, 0);
            case SAFE_AGRO -> new Playstyle(name, about, approach, 8, 12, 65, 3);
            case DEFENSIVE -> new Playstyle(name, about, approach, 9, 12, 65, 5);
            case PATIENT, OPPORTUNIST -> new Playstyle(name, about, approach, 11, 14, 80, 0);
        };
    }
}
