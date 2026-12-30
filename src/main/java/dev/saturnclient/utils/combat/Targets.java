package dev.saturnclient.utils.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.combat.AntiBotModule;
import dev.saturnclient.systems.modules.player.OptimizerModule;
import dev.saturnclient.systems.modules.player.TeamsModule;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySelector;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.animal.AgeableWaterCreature;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.animal.fish.AbstractFish;
import net.minecraft.world.entity.monster.Enemy;

public final class Targets {
    private Targets() {
    }

    public static boolean attackable(Minecraft client, Entity entity) {
        if (!(entity instanceof Player player) || client.player == null || player == client.player
                || player.level() != client.level || !player.isAlive() || player.isRemoved() || player.isSpectator()) {
            return false;
        }
        return !bot(player) && !SaturnClient.FRIENDS.isFriend(player)
                && !SaturnClient.MODULES.get(TeamsModule.class).blocks(player);
    }

    /** Mobs you may attack: hostile ones, or animals that nobody owns. */
    public static boolean mob(Minecraft client, Entity entity, boolean hostile, boolean animals) {
        if (!(entity instanceof Mob mob) || client.player == null || !mob.isAlive() || mob.isRemoved()
                || mob.level() != client.level || !mob.isPickable()) return false;
        if (mob instanceof Enemy) return hostile;
        return animals && (mob instanceof Animal || mob instanceof AgeableWaterCreature || mob instanceof AbstractFish)
                && !(mob instanceof OwnableEntity owned && owned.getOwnerReference() != null);
    }

    public static boolean hurtReady(Minecraft client, Player enemy) {
        return enemy.hurtTime <= 1 + latencyTicks(client);
    }

    public static int latencyTicks(Minecraft client) {
        if (!SaturnClient.MODULES.get(OptimizerModule.class).pingCompensation()) return 0;
        var connection = client.getConnection();
        var info = connection == null || client.player == null ? null : connection.getPlayerInfo(client.player.getUUID());
        return info == null ? 0 : Math.max(info.getLatency(), 0) / 50;
    }

    public static boolean visible(Minecraft client, Player player, boolean throughWalls) {
        return throughWalls || client.player.hasLineOfSight(player);
    }

    public static boolean pickable(Entity entity) {
        return EntitySelector.CAN_BE_PICKED.test(entity);
    }

    public static boolean bot(Player player) {
        var antiBot = SaturnClient.MODULES.get(AntiBotModule.class);
        return antiBot.isEnabled() && antiBot.isBot(player);
    }
}
