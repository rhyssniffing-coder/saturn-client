package dev.saturnclient.systems.bots;

import dev.saturnclient.utils.combat.AnchorDamage;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Finds the spot where crystals hurt the target most and the player least. */
final class CrystalStand {
    private static final double[] RADII = {1.5, 3};
    private static final int DIRECTIONS = 8;
    private static final int CRYSTALS = 4;
    private static final int CRYSTAL_RANGE = 3;
    private static final double SELF_WEIGHT = 1.2;
    private static final double WALK_COST = 0.3;
    private static final double KILL_BONUS = 10;
    /** Outweighs any damage: never pick a spot where the own crystal kills. */
    private static final double DEATH_COST = 40;

    private record Blast(Vec3 center, float damage) {
    }

    private CrystalStand() {
    }

    /** Best place to stand within a few steps, or null when no crystal can reach the target. */
    static Vec3 find(Minecraft client, Player target) {
        var player = client.player;
        var level = client.level;
        List<Blast> blasts = blasts(client, target);
        if (blasts.isEmpty()) return null;
        float health = player.getHealth() + player.getAbsorptionAmount();
        float enemyHealth = target.getHealth() + target.getAbsorptionAmount();
        double reach = player.blockInteractionRange();
        Vec3 best = null;
        double bestScore = 0;
        for (Vec3 spot : spots(level, player.position())) {
            Vec3 offset = spot.subtract(player.position());
            Vec3 eyes = spot.add(0, player.getEyeHeight(), 0);
            for (Blast blast : blasts) {
                if (eyes.distanceTo(blast.center()) > reach) continue;
                float self = AnchorDamage.crystalHealthDamage(client, player, blast.center(), null, offset);
                double score = blast.damage() - self * SELF_WEIGHT - offset.horizontalDistance() * WALK_COST
                        + (blast.damage() >= enemyHealth ? KILL_BONUS : 0) - (self >= health ? DEATH_COST : 0);
                if (best == null || score > bestScore) {
                    best = spot;
                    bestScore = score;
                }
            }
        }
        return best;
    }

    /** The strongest places around the target where a crystal, or obsidian and a crystal, would fit. */
    private static List<Blast> blasts(Minecraft client, Player target) {
        var level = client.level;
        BlockPos feet = target.blockPosition();
        List<Blast> blasts = new ArrayList<>();
        for (BlockPos base : BlockPos.betweenClosed(feet.offset(-CRYSTAL_RANGE, -1, -CRYSTAL_RANGE),
                feet.offset(CRYSTAL_RANGE, 0, CRYSTAL_RANGE))) {
            var state = level.getBlockState(base);
            boolean ready = state.is(Blocks.OBSIDIAN) || state.is(Blocks.BEDROCK);
            boolean buildable = state.canBeReplaced()
                    && level.getBlockState(base.below()).isFaceSturdy(level, base.below(), Direction.UP);
            Vec3 center = Vec3.atBottomCenterOf(base.above());
            if (!ready && !buildable || !level.getBlockState(base.above()).isAir() || !level.getBlockState(base.above(2)).isAir()
                    || target.getBoundingBox().intersects(center.x - 0.5, center.y, center.z - 0.5, center.x + 0.5, center.y + 2, center.z + 0.5)
                    || buildable && target.getBoundingBox().intersects(center.x - 0.5, center.y - 1, center.z - 0.5, center.x + 0.5, center.y, center.z + 0.5)) {
                continue;
            }
            // Damage falls with distance, so only the closest few are worth the full exposure check.
            blasts.add(new Blast(center, (float) -center.distanceToSqr(target.position())));
        }
        blasts.sort((a, b) -> Float.compare(b.damage(), a.damage()));
        List<Blast> best = new ArrayList<>();
        for (Blast blast : blasts.subList(0, Math.min(CRYSTALS, blasts.size()))) {
            float damage = AnchorDamage.crystalHealthDamage(client, target, blast.center());
            if (damage > 0) best.add(new Blast(blast.center(), damage));
        }
        return best;
    }

    private static List<Vec3> spots(ClientLevel level, Vec3 from) {
        var terrain = BotNavigator.terrain(level);
        List<Vec3> spots = new ArrayList<>();
        spots.add(from);
        for (double radius : RADII) {
            for (int index = 0; index < DIRECTIONS; index++) {
                double angle = Math.PI * 2 * index / DIRECTIONS;
                BlockPos cell = BlockPos.containing(from.x + Math.cos(angle) * radius, from.y + 0.1, from.z + Math.sin(angle) * radius);
                for (int up = 1; up >= -1; up--) {
                    if (!PathFinder.standable(terrain, cell.getX(), cell.getY() + up, cell.getZ())) continue;
                    spots.add(Vec3.atBottomCenterOf(cell.above(up)));
                    break;
                }
            }
        }
        return spots;
    }
}
