package dev.saturnclient.systems.bots;

import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * One fight as something to learn from. Keeps the techniques the bot chose for it, watches which ones the opponent
 * uses, and hands both to {@link BotMemory} with the result. What an opponent wins with, the bot uses more itself.
 */
final class BotStudy {
    private static final double SWING_RANGE = 5;
    private static final int SHORTEST = 60;
    private static final int LONGEST_RHYTHM = 30;
    private static final int SHORTEST_RHYTHM = 5;
    private static final double[] CAUTION = {0, -3, 3};
    private static final double[] PEARL_FROM = {9, 7, 14};
    private static final int[] DIVE_HEIGHT = {0, -1, 2};
    /** Fewer sightings than this say nothing about how somebody plays. */
    private static final int ENOUGH = 4;
    private static final int KNOCK_TICKS = 6;
    /** Anybody can lose this much to a single hit. */
    private static final float LAST_HIT = 6;
    /** A hit usually sends people further than this in {@link #KNOCK_TICKS}. */
    private static final double HELD_GROUND = 1.2;
    /** The part of a fight between two hits: near enough to choose the distance, after the last swing. */
    private static final double SPACING_RANGE = 6;
    private static final double PRESSES = 2.3;
    private static final double STEPS_OUT = 2.9;
    private static final double LOW_DIVE = 4;
    private static final double HIGH_DIVE = 7;

    /** Whether to stay on the enemy or step out between hits; 0 leaves it to the playstyle. */
    private static final String FOOTWORK = "footwork";
    /** 0 waits a moment for a falling hit, 1 swings as soon as the weapon is ready. */
    private static final String CRITS = "crits";
    /** 0 jumps into every hit to lose less ground, 1 takes the knockback. */
    private static final String RESETS = "resets";
    private static final String PEARLS = "pearl";
    private static final String HEALING = "caution";
    private static final String HEIGHT = "height";

    private static final String PLAYSTYLE = "playstyle";
    private static final List<String> QUESTIONS = List.of(FOOTWORK, CRITS, RESETS, PEARLS, HEALING, HEIGHT);

    /** The one thing this fight may try out. Everything else is done the way that worked best, or the result says nothing. */
    private String experiment = "";
    private final Map<String, Integer> choices = new LinkedHashMap<>();
    private UUID enemy;
    private String bot = "";
    private boolean learning;
    private int ticks;
    private float ownHealth;
    private float theirHealth;
    private int taken;
    private boolean swung;
    private boolean ate;
    private boolean dived;
    private int lastSwing;

    private int hitsSeen;
    private int critsSeen;
    private double spacing;
    private int spacingSeen;
    private int knocks;
    private int held;
    private Vec3 knockedFrom;
    private int knockedAt;
    private int lastHurt;
    private double pearledFrom;
    private boolean pearling;
    private double ateAt;
    private double usualRetreat;
    private double peak;
    private double diveHeight;

    boolean running() {
        return enemy != null;
    }

    UUID enemy() {
        return enemy;
    }

    /** {@code retreat} is the health at which this playstyle usually heals. */
    void begin(Player target, String bot, boolean learning, double retreat) {
        enemy = target.getUUID();
        this.bot = bot;
        this.learning = learning;
        experiment = QUESTIONS.get(ThreadLocalRandom.current().nextInt(QUESTIONS.size()));
        usualRetreat = retreat;
        choices.clear();
        ticks = taken = hitsSeen = critsSeen = spacingSeen = knocks = held = lastHurt = 0;
        ownHealth = theirHealth = Float.MAX_VALUE;
        spacing = pearledFrom = ateAt = diveHeight = 0;
        swung = ate = dived = pearling = false;
        knockedFrom = null;
        lastSwing = -1;
        peak = target.getY();
    }

    /** {@code won} is null when nobody was seen dying. */
    void end(Boolean won) {
        boolean fought = enemy != null;
        enemy = null;
        if (won == null) won = guess();
        if (!fought || !learning || ticks < SHORTEST || BotVitals.hits() + taken == 0 && won == null) return;
        BotMemory.shared().learn(bot, choices, seen(), BotMemory.result(won, BotVitals.hits(), taken), won);
    }

    /** Duel servers take both players away the moment somebody dies, so the last health tells who that was. */
    private Boolean guess() {
        if (Math.min(ownHealth, theirHealth) > LAST_HIT || Math.abs(ownHealth - theirHealth) < 1) return null;
        return ownHealth > theirHealth;
    }

    /** What the opponent did, in the words of the bot's own choices. */
    private Map<String, Integer> seen() {
        var seen = new LinkedHashMap<String, Integer>();
        if (spacingSeen >= ENOUGH * 10) {
            double gap = spacing / spacingSeen;
            if (gap < PRESSES) seen.put(key(FOOTWORK), 2);
            else if (gap > STEPS_OUT) seen.put(key(FOOTWORK), 1);
        }
        if (hitsSeen >= ENOUGH) {
            if (critsSeen * 2 >= hitsSeen) seen.put(key(CRITS), 0);
            else if (critsSeen * 5 <= hitsSeen) seen.put(key(CRITS), 1);
        }
        if (knocks >= ENOUGH) seen.put(key(RESETS), held * 2 >= knocks ? 0 : 1);
        if (pearledFrom > 0) seen.put(key(PEARLS), pearledFrom < 8 ? 1 : pearledFrom > 12 ? 2 : 0);
        if (ateAt > 0 && usualRetreat > 0) {
            double later = ateAt - usualRetreat;
            seen.put(key(HEALING), later < -1.5 ? 1 : later > 1.5 ? 2 : 0);
        }
        if (diveHeight > 0) seen.put(key(HEIGHT), diveHeight < LOW_DIVE ? 1 : diveHeight > HIGH_DIVE ? 2 : 0);
        return seen;
    }

    /** Once per tick while fighting. */
    void watch(LocalPlayer player, Player target, boolean hitByTarget, boolean diving) {
        if (enemy == null || !target.getUUID().equals(enemy)) return;
        ticks++;
        ownHealth = player.getHealth() + player.getAbsorptionAmount();
        theirHealth = target.isDeadOrDying() ? 0 : BotVitals.health(target);
        if (hitByTarget) taken++;
        if (!learning) return;
        var habits = BotMemory.shared().habits(bot);
        double gap = BotMelee.gap(target.getEyePosition(), player.getBoundingBox());
        watchHits(habits, target, gap, hitByTarget, diving);
        watchKnockback(target);
        boolean eating = target.isUsingItem() && (target.getUseItem().is(Items.GOLDEN_APPLE) || target.getUseItem().is(Items.ENCHANTED_GOLDEN_APPLE));
        if (eating && !ate) ateAt = BotVitals.health(target);
        ate = eating;
        if (diving && !dived) habits.dives++;
        dived = diving;
    }

    private void watchHits(BotMemory.Habits habits, Player target, double gap, boolean hitByTarget, boolean diving) {
        boolean swinging = target.isSwinging();
        int since = ticks - lastSwing;
        // A hit counts as a swing too, in case the arm was not seen moving.
        if ((swinging && !swung || hitByTarget && (lastSwing < 0 || since >= SHORTEST_RHYTHM)) && gap < SWING_RANGE) {
            if (lastSwing >= 0 && since >= SHORTEST_RHYTHM && since <= LONGEST_RHYTHM) habits.rhythm(since);
            lastSwing = ticks;
        }
        swung = swinging;
        if (lastSwing >= 0 && ticks - lastSwing > 2 && ticks - lastSwing < 12 && gap < SPACING_RANGE) {
            spacing += gap;
            spacingSeen++;
        }
        peak = target.onGround() ? target.getY() : Math.max(peak, target.getY());
        if (!hitByTarget || gap >= SWING_RANGE) return;
        double fallen = peak - target.getY();
        if (target.getMainHandItem().is(Items.MACE) && fallen > BotMace.SMASH_FALL) {
            diveHeight = Math.max(diveHeight, fallen);
            return;
        }
        if (!diving) habits.reach(gap);
        hitsSeen++;
        if (!target.onGround() && target.getY() < target.yo) critsSeen++;
    }

    /** People who jump into a hit barely move from it. */
    private void watchKnockback(Player target) {
        if (target.hurtTime > lastHurt && target.onGround()) {
            knockedFrom = target.position();
            knockedAt = ticks;
        }
        lastHurt = target.hurtTime;
        if (knockedFrom == null || ticks - knockedAt < KNOCK_TICKS) return;
        knocks++;
        if (target.position().subtract(knockedFrom).horizontalDistance() < HELD_GROUND) held++;
        knockedFrom = null;
    }

    /** The opponent has a pearl in the air that comes down at {@code landing}, or none. */
    void pearl(LocalPlayer player, Player target, Vec3 landing) {
        if (landing != null && !pearling && landing.distanceTo(player.position()) < SWING_RANGE) pearledFrom = player.distanceTo(target);
        pearling = landing != null;
    }

    private String key(String question) {
        return bot + "/" + question;
    }

    /** Index into the choices of a question, the same for the whole fight. */
    int choose(String question, int count) {
        if (enemy == null || !learning) return 0;
        return choices.computeIfAbsent(key(question), key -> question.equals(experiment) || question.equals(PLAYSTYLE)
                ? BotMemory.shared().choose(key, count) : BotMemory.shared().favourite(key, count));
    }

    /** Added to the health at which the bot leaves to heal. */
    double caution() {
        return CAUTION[choose(HEALING, CAUTION.length)];
    }

    /** Distance from which an aggressive bot throws a pearl at the enemy. */
    double pearlFrom() {
        return PEARL_FROM[choose(PEARLS, PEARL_FROM.length)];
    }

    /** Added to the height from which a glide turns into a dive. */
    int diveHeight() {
        return DIVE_HEIGHT[choose(HEIGHT, DIVE_HEIGHT.length)];
    }

    boolean crits() {
        return choose(CRITS, 2) == 0;
    }

    boolean resets() {
        return choose(RESETS, 2) == 0;
    }

    BotMelee.Footwork footwork(BotMelee.Footwork usual) {
        return switch (choose(FOOTWORK, 3)) {
            case 1 -> BotMelee.Footwork.COMBO;
            case 2 -> BotMelee.Footwork.PRESS;
            default -> usual;
        };
    }

    /** How people play in this gamemode, or null. */
    BotMemory.Habits known() {
        return enemy == null || !learning ? null : BotMemory.shared().habits(bot);
    }

    /** For the thoughts display, at the start of a fight. */
    String recap() {
        var habits = known();
        if (habits == null || habits.fights == 0 || ticks > SHORTEST) return null;
        var text = new StringBuilder("learned from " + habits.fights + (habits.fights == 1 ? " duel" : " duels"));
        var memory = BotMemory.shared();
        int footwork = memory.favourite(key(FOOTWORK), 3);
        if (footwork > 0) text.append(footwork == 1 ? ", stepping out works" : ", pressing works");
        if (memory.favourite(key(CRITS), 2) == 1) text.append(", quick hits work");
        if (memory.favourite(key(HEALING), CAUTION.length) == 2) text.append(", healing early works");
        return text.toString();
    }
}
