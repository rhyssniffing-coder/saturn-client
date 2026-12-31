package dev.saturnclient.systems.bots;

import net.minecraft.world.entity.player.Player;

/** Lets the fight report read an enemy's health the way the bots do. */
public final class EnemyHealth {
    private EnemyHealth() {
    }

    /** Health points with absorption. Many duel servers report full health for everybody. */
    public static float of(Player other) {
        return BotVitals.health(other);
    }
}
