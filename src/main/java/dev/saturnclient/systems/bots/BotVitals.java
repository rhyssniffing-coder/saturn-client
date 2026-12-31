package dev.saturnclient.systems.bots;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.numbers.StyledFormat;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.scores.DisplaySlot;

/**
 * How much health an enemy really has. Many duel servers report full health for everybody, so this reads the number
 * under the name tag when there is one, and otherwise counts along with the hits that landed.
 */
final class BotVitals {
    private static final float FULL = 20;
    /** Hits without a change in the reported health after which it counts as made up. */
    private static final int SUSPICIOUS_HITS = 2;
    private static final float SWORD_HIT = 2.2f;
    private static final float CRIT = 1.4f;
    private static final float SMASH_PER_BLOCK = 0.9f;
    private static final float SMASH_LIMIT = 12;
    /** A little over one heart every four seconds, as with a full food bar. */
    private static final float REGENERATION = 0.02f;
    /** A golden apple: regeneration plus absorption. */
    private static final float APPLE = 8;
    private static final float AFTER_TOTEM = 9;
    private static final int EATING_TICKS = 28;

    private static int id = -1;
    private static float estimate = FULL;
    private static float reported;
    private static int unchangedHits;
    private static int lastHurt;
    private static int eating;
    private static int hits;
    private static int pops;
    private static volatile int popped = -1;

    private BotVitals() {
    }

    static void reset() {
        id = -1;
        popped = -1;
    }

    /** From the network thread: an entity used up a totem. */
    static void totem(int entityId) {
        popped = entityId;
    }

    /** Hits that landed on the current enemy, whoever dealt them. */
    static int hits() {
        return hits;
    }

    static int pops() {
        return pops;
    }

    /** Once per tick. {@code fall} is the height of a smash that just went out, or 0. */
    static void watch(Minecraft client, Player target, double fall) {
        if (target == null) return;
        if (target.getId() != id) {
            id = target.getId();
            estimate = FULL;
            reported = raw(target);
            unchangedHits = lastHurt = eating = hits = pops = 0;
        }
        if (target.hurtTime > lastHurt) {
            hits++;
            unchangedHits = raw(target) == reported ? unchangedHits + 1 : 0;
            boolean mace = fall > BotMace.SMASH_FALL;
            float damage = mace ? (float) Math.min(SMASH_LIMIT, 5 + fall * SMASH_PER_BLOCK) : SWORD_HIT;
            if (!mace && client.player.fallDistance > 0 && client.player.getMainHandItem().is(ItemTags.SWORDS)) damage *= CRIT;
            estimate = Math.max(1, estimate - damage);
        }
        if (raw(target) != reported) unchangedHits = 0;
        reported = raw(target);
        lastHurt = target.hurtTime;
        if (estimate < FULL) estimate = Math.min(FULL, estimate + REGENERATION);
        boolean apple = target.isUsingItem() && (target.getUseItem().is(Items.GOLDEN_APPLE) || target.getUseItem().is(Items.ENCHANTED_GOLDEN_APPLE));
        if (apple) eating++;
        else {
            if (eating >= EATING_TICKS) estimate = Math.min(FULL + 4, estimate + APPLE);
            eating = 0;
        }
        if (popped == id) {
            popped = -1;
            pops++;
            estimate = AFTER_TOTEM;
        }
    }

    static float health(Player other) {
        Float shown = shown(other);
        if (shown != null) return shown;
        return other.getId() == id && unchangedHits >= SUSPICIOUS_HITS ? Math.min(estimate, FULL + 4) : raw(other);
    }

    private static float raw(Player other) {
        return other.getHealth() + other.getAbsorptionAmount();
    }

    /** The number under the name tag in health points, or null when there is none. */
    private static Float shown(Player other) {
        var client = Minecraft.getInstance();
        if (client.level == null || client.player == null) return null;
        var board = client.level.getScoreboard();
        var objective = board.getDisplayObjective(DisplaySlot.BELOW_NAME);
        if (objective == null) return null;
        String title = objective.getDisplayName().getString().toLowerCase(java.util.Locale.ROOT);
        if (!title.contains("❤") && !title.contains("♥") && !title.contains("health") && !title.contains("hp")) return null;
        Float theirs = number(client, other);
        if (theirs == null) return null;
        // Some servers count hearts and some half hearts; the player's own number tells which.
        Float own = number(client, client.player);
        boolean hearts = own != null && own > 0 ? raw(client.player) / own > 1.5f : theirs != Math.rint(theirs);
        return hearts ? theirs * 2 : theirs;
    }

    private static Float number(Minecraft client, Player player) {
        var board = client.level.getScoreboard();
        var objective = board.getDisplayObjective(DisplaySlot.BELOW_NAME);
        var score = board.getPlayerScoreInfo(player, objective);
        if (score == null) return null;
        String text = score.formatValue(objective.numberFormatOrDefault(StyledFormat.NO_STYLE)).getString().replaceAll("[^0-9.]", "");
        try {
            return text.isEmpty() ? (float) score.value() : Float.valueOf(text);
        } catch (NumberFormatException broken) {
            return (float) score.value();
        }
    }
}
