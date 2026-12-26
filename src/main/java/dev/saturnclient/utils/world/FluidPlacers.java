package dev.saturnclient.utils.world;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Remembers which other player poured a water or lava source. The server never says who did it, so the source goes to
 * the player in reach who held a full bucket a moment ago and looks closest to it.
 */
public final class FluidPlacers {
    private static final int BUCKET_MEMORY_TICKS = 10;
    /** Block reach plus room for the delay between a player's shown and real position. */
    private static final double REACH = 6.5;

    private final Map<BlockPos, Player> placers = new HashMap<>();
    private final Map<Player, Long> lastBucket = new HashMap<>();
    private final Set<BlockPos> appeared = new HashSet<>();
    private Level level;
    private long ticks;

    /** Call before the packet is applied, so the old block can still be seen. */
    public void onPacket(Minecraft client, Packet<?> packet) {
        if (client.level == null) return;
        if (packet instanceof ClientboundBlockUpdatePacket update) {
            changed(client.level, update.getPos(), update.getBlockState());
        } else if (packet instanceof ClientboundSectionBlocksUpdatePacket update) {
            update.runUpdates((pos, state) -> changed(client.level, pos, state));
        }
    }

    private void changed(Level current, BlockPos pos, BlockState state) {
        if (state.getFluidState().isSource() && !current.getFluidState(pos).isSource()) appeared.add(pos.immutable());
    }

    public void tick(Minecraft client) {
        if (level != client.level) {
            placers.clear();
            lastBucket.clear();
            appeared.clear();
            level = client.level;
        }
        if (level == null || client.player == null) return;
        ticks++;
        for (var player : level.players()) {
            if (player != client.player && (fullBucket(player.getMainHandItem()) || fullBucket(player.getOffhandItem()))) {
                lastBucket.put(player, ticks);
            }
        }
        lastBucket.values().removeIf(tick -> ticks - tick > BUCKET_MEMORY_TICKS);
        placers.keySet().removeIf(pos -> level.hasChunkAt(pos) && !level.getFluidState(pos).isSource());
        if (appeared.isEmpty()) return;
        List<BlockPos> filledIn = new ArrayList<>();
        for (var pos : appeared) {
            if (!level.getFluidState(pos).isSource()) continue;
            Player player = pouredBy(pos);
            if (player == null) filledIn.add(pos);
            else placers.put(pos, player);
        }
        // Water between two sources turns into a source by itself and belongs to whoever poured those.
        for (var pos : filledIn) {
            Player player = neighbour(pos);
            if (player != null) placers.put(pos, player);
        }
        appeared.clear();
    }

    /** The other player who poured this source, or null when nobody was seen doing it. */
    public Player placer(BlockPos pos) {
        return placers.get(pos);
    }

    private Player pouredBy(BlockPos pos) {
        Player best = null;
        double bestDot = -2;
        Vec3 point = Vec3.atCenterOf(pos);
        for (var player : lastBucket.keySet()) {
            if (player.isRemoved() || player.isSpectator()) continue;
            Vec3 offset = point.subtract(player.getEyePosition());
            if (offset.lengthSqr() > REACH * REACH) continue;
            double dot = Vec3.directionFromRotation(player.getXRot(), player.getYHeadRot()).dot(offset.normalize());
            if (dot > bestDot) {
                bestDot = dot;
                best = player;
            }
        }
        return best;
    }

    private Player neighbour(BlockPos pos) {
        Player owner = null;
        int sources = 0;
        for (var direction : Direction.Plane.HORIZONTAL) {
            var side = pos.relative(direction);
            if (!level.getFluidState(side).isSource()) continue;
            Player player = placers.get(side);
            if (player == null || owner != null && owner != player) return null;
            owner = player;
            sources++;
        }
        return sources >= 2 ? owner : null;
    }

    private static boolean fullBucket(ItemStack stack) {
        return stack.getItem() instanceof BucketItem && !stack.is(Items.BUCKET);
    }
}
