package dev.saturnclient.systems.modules.world;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.ManualUseEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.events.TickBoundaryEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.RaycastSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.ShieldStates;
import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.utils.combat.WebCatchPrediction;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationRaycast;
import dev.saturnclient.utils.world.BlockInteractionController;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Web control for PvP. Two jobs, straight from the block's mechanics:
 *
 * <ul>
 *   <li><b>Catch</b>: place a cobweb in the predicted path of an airborne target.
 *       Falling into a cobweb cancels fall damage entirely and slows the target to
 *       25% speed, so it saves you from mace divers and elytra chasers.</li>
 *   <li><b>Trap</b>: web a grounded target's feet (and head), since cobwebs have no
 *       collision and can be placed inside a hitbox. A webbed player escapes at
 *       25% walk speed with a heavily reduced jump.</li>
 * </ul>
 *
 * "Only On Shield Break" restricts every placement to the window right after the
 * target's shield item gets disabled (blocking stops while hurt), which vanilla
 * keeps active for 5 seconds.
 *
 * Placement into an air cell is done by clicking the face of an adjacent block,
 * exactly like manual placement; the interaction only fires when the live
 * raycast resolves back into the target cell.
 */
public final class AutoWebModule extends Module {
    private final RaycastSetting raycast = addSetting(new RaycastSetting());
    private final BooleanSetting onlyInAir = addSetting(new BooleanSetting("Only In Air", true));
    private final BooleanSetting trapHead = addSetting(new BooleanSetting("Trap Head", true));
    private final BooleanSetting onlyOnShieldBreak = addSetting(new BooleanSetting("Only On Shield Break", false));
    private final BlockInteractionController<Target> interaction;

    /** Vanilla disables an axe-struck shield for 100 ticks (5s); the web window matches it. */
    private static final int SHIELD_DISABLE_TICKS = 100;

    private final Map<Player, Vec3> previousPositions = new HashMap<>();
    private final Map<Player, Vec3> motion = new HashMap<>();
    private final Map<Player, Integer> launched = new HashMap<>();
    private final Map<Player, Boolean> blocking = new HashMap<>();
    private final Map<Player, Integer> shieldDisabled = new HashMap<>();
    private final Set<Player> caught = new HashSet<>();
    private ClientLevel trackedLevel;

    private record Target(BlockPos position, BlockHitResult hit, Vec3 aim, Item item, Player player)
            implements BlockInteractionController.BlockTarget {
        @Override public BlockPos position() { return position; }
        @Override public BlockHitResult hit() { return hit; }
        }

    public AutoWebModule() {
        super("Auto Web", "Places cobwebs on nearby players to trap them, on the ground or in the air.", Category.COMBAT);
        this.interaction = new BlockInteractionController<>(this, this::isEnabled, this::addSetting, true) {
            @Override protected Target findTarget(Minecraft c) { return AutoWebModule.this.findTarget(c); }
            @Override protected boolean validTarget(Minecraft c, Target t) { return AutoWebModule.this.validTarget(c, t); }
            @Override protected boolean matches(Target t, BlockHitResult h) { return AutoWebModule.this.matches(t, h); }
            @Override protected BlockHitResult traceTarget(Minecraft c, Target t, Rotation r) { return AutoWebModule.this.traceTarget(c, t, r); }
        };
    }

    @Override protected void onDisable() { interaction.disable(); clearTracking(); trackedLevel = null; }
    public void tickSwap(Minecraft c) { interaction.tickSwap(c); trackPlayers(c); }
    @Override public void tick(Minecraft c) { interaction.tick(c); }
    @Override public void tickInput(Minecraft c) { interaction.tickInput(c); }
    public boolean allowManualUse(Minecraft c) { return interaction.allowManualUse(c); }
    public void afterTickBoundary() { interaction.afterTickBoundary(); }

    private BlockHitResult traceTarget(Minecraft client, Target target, Rotation rotation) {
        return RotationRaycast.blocks(rotation, client.player.blockInteractionRange(), ClipContext.Fluid.NONE,
                raycast.target() ? target.hit().getBlockPos() : null);
    }

    private List<WebCatchPrediction.Step> catchPath(Player player) {
        var movement = motion.getOrDefault(player, player.getDeltaMovement());
        int wait = interaction.predictionWaitTicks();
        return WebCatchPrediction.path(player.getBoundingBox(), movement, player.getGravity(), wait);
    }

    private Target findTarget(Minecraft client) {
        if (InventoryUtils.findHotbar(client.player.getInventory(), Items.COBWEB) < 0) return null;
        Vec3 eyes = client.player.getEyePosition();

        // Closest web-able target, rather than whichever the iteration finds first.
        Player webbedPlayer = null;
        double bestDistance = Double.MAX_VALUE;
        for (Player p : client.level.players()) {
            if (!Targets.attackable(client, p)) continue;
            if (caught.contains(p)) continue;
            if (onlyInAir.get() && p.onGround()) continue;
            if (onlyOnShieldBreak.get() && !shieldDisabled.containsKey(p)) continue;
            if (p.onGround() ? trapComplete(client, p) : inCobweb(client, p)) continue;
            double distance = eyes.distanceToSqr(p.position());
            if (distance < bestDistance) {
                bestDistance = distance;
                webbedPlayer = p;
            }
        }
        if (webbedPlayer == null) return null;

        if (webbedPlayer.onGround() && !onlyInAir.get()) {
            Target trap = findGroundTrap(client, webbedPlayer);
            if (trap != null) return trap;
        }

        var path = catchPath(webbedPlayer);
        if (!path.isEmpty()) {
            return findWebFromPath(client, webbedPlayer, path, eyes);
        }
        return null;
    }

    /** Feet web first, then the head web once the feet cell is filled. */
    private Target findGroundTrap(Minecraft client, Player player) {
        BlockPos feet = player.blockPosition();
        Target target = webTarget(client, feet, player);
        if (target != null) return target;
        if (!trapHead.get()) return null;
        BlockPos head = feet.above();
        if (!player.getBoundingBox().intersects(new AABB(head))) return null;
        return webTarget(client, head, player);
    }

    /**
     * Builds a web placement for an air cell by finding the best adjacent block
     * face to click, mirroring how a player places a web into mid-air.
     */
    private Target webTarget(Minecraft client, BlockPos pos, Player player) {
        if (!client.level.getBlockState(pos).canBeReplaced()) return null;
        if (new AABB(pos).intersects(client.player.getBoundingBox())) return null;

        Vec3 eyes = client.player.getEyePosition();
        double range = client.player.blockInteractionRange();
        BlockHitResult bestHit = null;
        Vec3 bestAim = null;
        double bestDistance = Double.MAX_VALUE;
        for (Direction offset : Direction.values()) {
            BlockPos neighbor = pos.relative(offset);
            BlockState state = client.level.getBlockState(neighbor);
            if (state.isAir() || state.getShape(client.level, neighbor).isEmpty()) continue;
            Direction face = offset.getOpposite();
            Vec3 point = Vec3.atCenterOf(neighbor)
                    .add(face.getStepX() * 0.5, face.getStepY() * 0.5, face.getStepZ() * 0.5);
            double distance = eyes.distanceToSqr(point);
            if (distance > range * range || distance >= bestDistance) continue;
            bestDistance = distance;
            bestAim = point;
            bestHit = new BlockHitResult(point, face, neighbor, false);
        }
        if (bestHit == null) return null;
        return new Target(pos.immutable(), bestHit, bestAim, Items.COBWEB, player);
    }

    private Target findWebFromPath(Minecraft client, Player player, List<WebCatchPrediction.Step> path, Vec3 eyes) {
        double bestDist = Double.MAX_VALUE;
        Target best = null;
        for (int i = 0; i < path.size(); i++) {
            var step = path.get(i);
            var predicted = step.from().minmax(step.to());
            var min = BlockPos.containing(predicted.minX, predicted.minY, predicted.minZ);
            var max = BlockPos.containing(predicted.maxX - 1e-7, predicted.maxY - 1e-7, predicted.maxZ - 1e-7);
            for (BlockPos pos : BlockPos.betweenClosed(min, max)) {
                if (!client.player.isWithinBlockInteractionRange(pos, 0)) continue;
                if (!WebCatchPrediction.intersects(new AABB(pos), step)) continue;
                Target candidate = webTarget(client, pos.immutable(), player);
                if (candidate == null) continue;
                double dist = eyes.distanceToSqr(candidate.aim());
                if (dist < bestDist) {
                    bestDist = dist;
                    best = candidate;
                }
            }
        }
        return best;
    }

    /** A grounded target is done once the feet cell (and optionally head) are webbed or unusable. */
    private boolean trapComplete(Minecraft client, Player player) {
        BlockPos feet = player.blockPosition();
        boolean feetWebbed = webbedAt(client, feet);
        if (!feetWebbed && client.level.getBlockState(feet).canBeReplaced()) return false;
        if (!trapHead.get()) return true;
        BlockPos head = feet.above();
        if (!player.getBoundingBox().intersects(new AABB(head))) return true;
        if (webbedAt(client, head)) return true;
        return !client.level.getBlockState(head).canBeReplaced();
    }

    private boolean webbedAt(Minecraft client, BlockPos pos) {
        return client.level.getBlockState(pos).is(Blocks.COBWEB);
    }

    private boolean validTarget(Minecraft client, Target target) {
        Player p = target.player();
        if (p == null || p == client.player || p.level() != client.level) return false;
        if (!p.isAlive() || p.isSpectator() || caught.contains(p)) return false;
        if (onlyInAir.get() && p.onGround()) return false;
        return client.level.getBlockState(target.position()).canBeReplaced();
    }

    /** The click counts when it lands on a face whose placement resolves into the target cell. */
    private boolean matches(Target target, BlockHitResult hit) {
        return hit != null && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().relative(hit.getDirection()).equals(target.position());
    }

    private static boolean inCobweb(Minecraft client, Player player) {
        AABB box = player.getBoundingBox().deflate(1e-7);
        for (BlockPos pos : BlockPos.betweenClosed(
                BlockPos.containing(box.minX, box.minY, box.minZ),
                BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            BlockState state = client.level.getBlockState(pos);
            if (state.is(Blocks.COBWEB) && new AABB(pos).intersects(box)) return true;
        }
        return false;
    }

    private void trackPlayers(Minecraft client) {
        if (!isEnabled() || client.player == null || client.level == null) { clearTracking(); trackedLevel = client.level; return; }
        if (trackedLevel != client.level) { clearTracking(); trackedLevel = client.level; }
        for (Player p : client.level.players()) {
            if (p == client.player) continue;
            Vec3 prev = previousPositions.put(p, p.position());
            Vec3 movement = (prev == null || prev.distanceToSqr(p.position()) < 1e-8) ? p.getDeltaMovement() : p.position().subtract(prev);
            motion.put(p, movement);
            trackShield(client, p);
            if (inCobweb(client, p)) {
                // Grounded targets keep being trapped until the full trap is done.
                if (!p.onGround() || trapComplete(client, p)) caught.add(p);
                continue;
            }
            if (!p.isAlive() || p.isSpectator() || p.onGround()) { launched.remove(p); caught.remove(p); continue; }
            // Track players who have been launched (falling from above or hit)
            Integer remaining = launched.get(p);
            if (remaining != null) { if (remaining <= 1) launched.remove(p); else launched.put(p, remaining - 1); }
            if (p.hurtTime > 0 && movement.y > 0.03 && !caught.contains(p)) launched.putIfAbsent(p, 20);
        }
        previousPositions.keySet().retainAll(client.level.players());
        motion.keySet().retainAll(client.level.players());
        launched.keySet().retainAll(client.level.players());
        blocking.keySet().retainAll(client.level.players());
        shieldDisabled.keySet().retainAll(client.level.players());
        caught.retainAll(client.level.players());
    }

    /** A blocking target that stops blocking while hurt just had its shield disabled. */
    private void trackShield(Minecraft client, Player player) {
        boolean nowBlocking = isShieldBlocking(player);
        Boolean wasBlocking = blocking.put(player, nowBlocking);
        Integer remaining = shieldDisabled.get(player);
        if (remaining != null) {
            if (remaining <= 1) shieldDisabled.remove(player);
            else shieldDisabled.put(player, remaining - 1);
        }
        if (wasBlocking != null && wasBlocking && !nowBlocking && player.hurtTime > 0) {
            shieldDisabled.put(player, SHIELD_DISABLE_TICKS);
        }
    }

    /** True while the target is actively blocking with a shield item. */
    private static boolean isShieldBlocking(Player target) {
        if (!ShieldStates.INSTANCE.isUsingItem(target)) return false;
        return ShieldStates.INSTANCE.itemInHand(target, ShieldStates.INSTANCE.usedHand(target)).is(Items.SHIELD);
    }

    private void clearTracking() {
        previousPositions.clear(); motion.clear(); launched.clear(); caught.clear();
        blocking.clear(); shieldDisabled.clear();
    }

    @Override protected boolean alwaysListening() { return true; }

    @EventHandler(priority = 200)
    private void onPreTick(PreTickEvent event) { tickSwap(event.client()); }

    @EventHandler(priority = 20)
    private void onManualUse(ManualUseEvent event) { if (!allowManualUse(event.client())) event.cancel(); }

    @EventHandler(priority = 20)
    private void onTickBoundary(TickBoundaryEvent event) { afterTickBoundary(); }
}
