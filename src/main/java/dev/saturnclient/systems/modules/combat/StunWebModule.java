package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.ManualUseEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.events.TickBoundaryEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationRaycast;
import dev.saturnclient.utils.rotation.RotationUtils;
import dev.saturnclient.utils.world.BlockInteractionController;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Places cobweb under target's feet after you hit them.
 * Simple: visible slot swap, normal rotation, no bypass tricks.
 */
public final class StunWebModule extends Module {
    private static final int ROTATION_PRIORITY = 6;
    private static final int HIT_WINDOW = 12;

    private final IntSetting range = addSetting(new IntSetting("Range", 4, 1, 6));
    private final BooleanSetting predict = addSetting(new BooleanSetting("Predict Knockback", true));

    private final BlockInteractionController<Target> interaction;
    private Player currentTarget;
    private int ticks;
    private int hitTick = -1;

    public StunWebModule() {
        super("Stun Web", "Places a cobweb in the feet of the player you just hit.", Category.COMBAT);
        this.interaction = new BlockInteractionController<>(this, this::isEnabled, this::addSetting, false) {
            @Override protected Target findTarget(Minecraft c) { return StunWebModule.this.findTarget(c); }
            @Override protected boolean validTarget(Minecraft c, Target t) { return StunWebModule.this.valid(t, c); }
            @Override protected boolean matches(Target t, BlockHitResult h) { return StunWebModule.this.matches(t, h); }
            @Override protected BlockHitResult traceTarget(Minecraft c, Target t, Rotation r) { return StunWebModule.this.trace(c, t, r); }
            @Override protected int rotationPriority() { return ROTATION_PRIORITY; }
        };
        interaction.setDefaultDelays(0, 1);
    }

    @Override protected void onDisable() { interaction.disable(); currentTarget = null; }
    public void tickSwap(Minecraft c) { interaction.tickSwap(c); }
    @Override public void tick(Minecraft c) { interaction.tick(c); }
    @Override public void tickInput(Minecraft c) { interaction.tickInput(c); }
    public boolean allowManualUse(Minecraft c) { return interaction.allowManualUse(c); }
    public void afterTickBoundary() { interaction.afterTickBoundary(); }

    /** Positions: foot, head, ground, North, South, West, East (closest to the target first) */
    private Target findTarget(Minecraft client) {
        Player p = currentTarget;
        if (!validCandidate(p, client)) return null;
        if (ticks - hitTick > HIT_WINDOW && p.hurtTime <= 0) return null;

        Vec3 pred = predict(p);
        BlockPos base = BlockPos.containing(pred.x, pred.y, pred.z);

        BlockPos[] pos = {base, base.above(), base.below(),
                base.relative(Direction.NORTH), base.relative(Direction.SOUTH),
                base.relative(Direction.WEST), base.relative(Direction.EAST)};

        // One web on the spot is enough; do not carry on filling the blocks around them.
        if (client.level.getBlockState(base).is(Blocks.COBWEB)
                || client.level.getBlockState(p.blockPosition()).is(Blocks.COBWEB)) return null;

        Vec3 origin = pred.add(0, 0.5, 0);
        for (int i = 0; i < pos.length-1; i++) {
            for (int j = i+1; j < pos.length; j++) {
                if (Vec3.atCenterOf(pos[i]).distanceToSqr(origin) > Vec3.atCenterOf(pos[j]).distanceToSqr(origin)) {
                    BlockPos tmp = pos[i]; pos[i] = pos[j]; pos[j] = tmp;
                }
            }
        }

        for (BlockPos b : pos) {
            if (!client.level.getBlockState(b).canBeReplaced()) continue;
            if (new AABB(b).intersects(client.player.getBoundingBox())) continue;
            Target t = placeWeb(client, b, p);
            if (t != null) return t;
        }
        return null;
    }

    private boolean validCandidate(Player p, Minecraft client) {
        return p != null && client.player != null && client.level != null
                && p != client.player && p.level() == client.level
                && p.isAlive() && !p.isSpectator()
                && Targets.attackable(client, p)
                && p.distanceToSqr(client.player) <= range.get() * range.get();
    }

    private boolean valid(Target target, Minecraft client) {
        Player p = target.player();
        if (!validCandidate(p, client)) return false;
        if (ticks - hitTick > HIT_WINDOW && p.hurtTime <= 0) return false;
        if (!client.level.getBlockState(target.position()).canBeReplaced()) return false;
        double reach = client.player.blockInteractionRange();
        return client.player.getEyePosition().distanceToSqr(target.aim()) <= reach * reach
                && matches(target, trace(client, target,
                RotationUtils.lookAt(client.player.getEyePosition(), target.aim())));
    }

    private Vec3 predict(Player p) {
        Vec3 v = p.position();
        if (!predict.get()) return v;
        Vec3 m = p.getDeltaMovement();
        double h = Math.hypot(m.x, m.z);
        double s = h > 0.6 ? 0.6 / h : 1;
        return v.add(m.x * s * 2, 0, m.z * s * 2);
    }

    private static final SoundSource SOUND_SRC = SoundSource.PLAYERS;

    private Target placeWeb(Minecraft client, BlockPos pos, Player player) {
        for (Direction d : Direction.values()) {
            BlockPos sup = pos.relative(d);
            var st = client.level.getBlockState(sup);
            if (st.canBeReplaced() || st.getShape(client.level, sup).isEmpty()) continue;

            Vec3 aim = Vec3.atCenterOf(pos).add(d.getStepX() * 0.5, d.getStepY() * 0.5, d.getStepZ() * 0.5);
            BlockHitResult hit = RotationRaycast.blocks(
                    RotationUtils.lookAt(client.player.getEyePosition(), aim),
                    client.player.blockInteractionRange(), ClipContext.Fluid.NONE);

            if (hit != null && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(sup)
                    && hit.getDirection() == d.getOpposite()
                    && hit.getBlockPos().relative(hit.getDirection()).equals(pos)) {
                return new Target(pos.immutable(), hit, hit.getLocation(), Items.COBWEB, player);
            }
        }
        return null;
    }

    private BlockHitResult trace(Minecraft client, Target t, Rotation r) {
        return RotationRaycast.blocks(r, client.player.blockInteractionRange(), ClipContext.Fluid.NONE);
    }

    private boolean matches(Target t, BlockHitResult h) {
        return h != null && h.getType() == HitResult.Type.BLOCK
                && h.getBlockPos().equals(t.hit().getBlockPos())
                && h.getDirection() == t.hit().getDirection()
                && h.getBlockPos().relative(h.getDirection()).equals(t.position());
    }

    @Override protected boolean alwaysListening() { return true; }

    @EventHandler(priority = 200)
    private void onPreTick(PreTickEvent e) { ticks++; tickSwap(e.client()); }

    @EventHandler(priority = 25)
    private void onManualUse(ManualUseEvent e) { if (!allowManualUse(e.client())) e.cancel(); }

    @EventHandler(priority = 25)
    private void onTickBoundary(TickBoundaryEvent e) { afterTickBoundary(); }

    @EventHandler(priority = 90)
    private void onAttack(AttackEvent e) {
        var c = e.client();
        if (!isEnabled() || c.level == null || c.player == null) return;
        var ent = c.level.getEntity(e.entityId());
        if (ent instanceof Player p && Targets.attackable(c, p)) {
            currentTarget = p;
            hitTick = ticks;
        }
    }

    private record Target(BlockPos position, BlockHitResult hit, Vec3 aim, Item item, Player player)
            implements BlockInteractionController.BlockTarget {
        @Override public BlockPos position() { return position; }
        @Override public BlockHitResult hit() { return hit; }
        @Override public Vec3 aim() { return aim; }
        @Override public Item item() { return item; }
    }
}