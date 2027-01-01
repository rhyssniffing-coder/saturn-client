package dev.saturnclient.utils.combat;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.Setting;
import dev.saturnclient.utils.rotation.RotationUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.function.BiFunction;
import java.util.function.Consumer;

/** The settings for whom a module goes after, and the search for the best one of them. */
public final class TargetChoice {
    private final BooleanSetting players = new BooleanSetting("Players", true);
    private final BooleanSetting hostile = new BooleanSetting("Hostile mobs", false);
    private final BooleanSetting animals = new BooleanSetting("Animals", false);
    private final ModeSetting priority = new ModeSetting("Priority", "Closest", "Closest", "Lowest health", "Smallest turn");

    public TargetChoice(Consumer<Setting<?>> register, boolean ranked) {
        register.accept(players);
        register.accept(hostile);
        register.accept(animals);
        if (ranked) register.accept(priority);
    }

    /** True for a target of a chosen kind that may be attacked; never a friend, teammate or server bot. */
    public boolean allows(Minecraft client, Entity entity, boolean throughWalls) {
        if (entity instanceof Player player) return players.get() && TargetFinder.eligible(client, player, throughWalls);
        return Targets.mob(client, entity, hostile.get(), animals.get())
                && (throughWalls || client.player.hasLineOfSight(entity));
    }

    /** The best target within {@code range} and the cone of {@code fov} degrees around your view, or null. */
    public LivingEntity best(Minecraft client, double range, double fov, boolean throughWalls,
                             BiFunction<LivingEntity, Vec3, Vec3> aimPoint) {
        var player = client.player;
        var eyes = player.getEyePosition();
        LivingEntity best = null;
        double bestRank = Double.POSITIVE_INFINITY;
        for (var entity : client.level.getEntities(player, player.getBoundingBox().inflate(range + 2),
                candidate -> candidate instanceof LivingEntity)) {
            var target = (LivingEntity) entity;
            if (TargetFinder.hitboxDistanceSqr(eyes, target) > range * range) continue;
            var point = aimPoint.apply(target, eyes);
            if (eyes.distanceToSqr(point) < 1.0e-8 || !CombatCone.contains(player, point, fov)) continue;
            double rank = switch (priority.get()) {
                case "Lowest health" -> target.getHealth() + target.getAbsorptionAmount();
                case "Smallest turn" -> {
                    var turn = RotationUtils.lookAt(eyes, point);
                    yield Math.hypot(RotationUtils.yawDifference(player.getYRot(), turn.yaw()), turn.pitch() - player.getXRot());
                }
                default -> TargetFinder.hitboxDistanceSqr(eyes, target);
            };
            if (rank < bestRank && allows(client, target, throughWalls)) {
                best = target;
                bestRank = rank;
            }
        }
        return best;
    }
}
