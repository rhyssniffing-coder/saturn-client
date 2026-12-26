package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.ManualUseEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.events.TickBoundaryEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.HeartsSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.MillisecondsSetting;
import dev.saturnclient.settings.RaycastSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.AnchorDamage;
import dev.saturnclient.utils.combat.TargetFinder;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationRaycast;
import dev.saturnclient.utils.rotation.RotationUtils;
import dev.saturnclient.utils.world.BlockInteractionController;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Places a bed next to an enemy and right-clicks it, in dimensions where beds
 * explode. The blast is centred on the bed's head half, which lands one block
 * past the foot in the direction you are facing.
 */
public final class BedMacroModule extends Module {
    private static final int SEARCH = 2;
    private static final float MIN_BLAST = 1;

    private final IntSetting range = addSetting(new IntSetting("Range", 5, 1, 6));
    private final IntSetting fov = addSetting(new IntSetting("FOV", 360, 10, 360));
    private final IntSetting selfDistance = addSetting(new IntSetting("Self distance", 2, 0, 8));
    private final IntSetting targetDistance = addSetting(new IntSetting("Target distance", 2, 1, 4));
    private final HeartsSetting minHealth = addSetting(new HeartsSetting("Min health", 8, 0, 40));
    private final HeartsSetting maxSelfDamage = addSetting(new HeartsSetting("Max self damage", 8, 0, 40));
    private final BooleanSetting antiSuicide = addSetting(new BooleanSetting("Anti suicide", true));
    private final MillisecondsSetting cooldown = addSetting(new MillisecondsSetting("Cooldown", 250, 0, 5000));
    private final RaycastSetting raycast = addSetting(new RaycastSetting());
    private final BlockInteractionController<Target> interaction = new BlockInteractionController<>(
            this, this::isEnabled, this::addSetting, true) {
        @Override
        protected Target findTarget(Minecraft client) {
            return BedMacroModule.this.findTarget(client);
        }

        @Override
        protected boolean validTarget(Minecraft client, Target target) {
            return BedMacroModule.this.validTarget(client, target);
        }

        @Override
        protected boolean matches(Target target, BlockHitResult hit) {
            return BedMacroModule.matches(target, hit);
        }

        @Override
        protected BlockHitResult traceTarget(Minecraft client, Target target, Rotation rotation) {
            return RotationRaycast.blocks(rotation, client.player.blockInteractionRange(), ClipContext.Fluid.NONE,
                    only(target.hit().getBlockPos()));
        }

        @Override
        protected int rotationPriority() {
            return 9;
        }

        @Override
        protected boolean keepAimingBetweenInteractions() {
            return true;
        }

        @Override
        protected InteractionResult interact(Minecraft client, Target target, InteractionHand hand,
                                             BlockHitResult hit, Rotation rotation) {
            var player = client.player;
            // The bed's direction comes from where we face, so predict with the yaw the server knows.
            float yaw = player.getYRot();
            player.setYRot(rotation.yaw());
            try {
                var result = super.interact(client, target, hand, hit, rotation);
                if (!target.placing()) nextBed = System.nanoTime() + cooldown.get() * 1_000_000L;
                return result;
            } finally {
                player.setYRot(yaw);
            }
        }
    };
    private long nextBed;

    private record Target(BlockPos position, BlockHitResult hit, Vec3 aim, Item item, boolean placing, int slot)
            implements BlockInteractionController.BlockTarget {
    }

    public BedMacroModule() {
        super("Bed Macro", "Places beds next to enemies and blows them up. Works where beds explode, such as the Nether and the End.",
                Category.COMBAT);
    }

    private Target findTarget(Minecraft client) {
        var player = client.player;
        if (player.getHealth() + player.getAbsorptionAmount() < minHealth.get()) return null;
        for (Player enemy : TargetFinder.sorted(client, raycast.target(), target -> inRange(client, target),
                player::distanceToSqr)) {
            if (!explodes(client, enemy.blockPosition())) continue;
            Target target = detonation(client, enemy);
            if (target == null && System.nanoTime() - nextBed >= 0) target = placement(client, enemy);
            if (target == null) continue;
            SaturnClient.TARGETS.report(enemy);
            return target;
        }
        return null;
    }

    private boolean inRange(Minecraft client, Player enemy) {
        var eyes = client.player.getEyePosition();
        var box = enemy.getBoundingBox();
        double reach = range.get();
        return RotationUtils.nearestPoint(eyes, box).distanceToSqr(eyes) <= reach * reach
                && Math.abs(RotationUtils.yawDifference(client.player.getYRot(),
                RotationUtils.lookAt(eyes, box.getCenter()).yaw())) <= fov.get() / 2f;
    }

    private static boolean explodes(Minecraft client, BlockPos pos) {
        return client.level.environmentAttributes().getValue(EnvironmentAttributes.BED_RULE, pos).destroyOnUse();
    }

    /** A bed that already stands close enough to hurt the enemy. */
    private Target detonation(Minecraft client, Player enemy) {
        var player = client.player;
        // Sneaking with an item in hand skips the bed and would place against it instead.
        if (player.isShiftKeyDown()) return null;
        Target best = null;
        float bestDamage = MIN_BLAST;
        BlockPos feet = enemy.blockPosition();
        int radius = SEARCH + 2;
        for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-radius, -2, -radius), feet.offset(radius, 3, radius))) {
            var state = client.level.getBlockState(pos);
            if (!(state.getBlock() instanceof BedBlock)) continue;
            BlockPos head = state.getValue(BedBlock.PART) == BedPart.HEAD ? pos.immutable()
                    : pos.relative(state.getValue(BedBlock.FACING));
            float damage = AnchorDamage.healthDamage(client, enemy, head, null);
            if (damage <= bestDamage || !safe(client, head)) continue;
            var hit = AnchorAuraModule.blockHit(client, pos.immutable(), raycast.target());
            if (hit == null) continue;
            bestDamage = damage;
            best = new Target(pos.immutable(), hit, hit.getLocation(), null, false, player.getInventory().getSelectedSlot());
        }
        return best;
    }

    private Target placement(Minecraft client, Player enemy) {
        var player = client.player;
        int slot = InventoryUtils.findHotbar(player.getInventory(), stack -> stack.is(ItemTags.BEDS));
        if (slot < 0) return null;
        var item = player.getInventory().getItem(slot).getItem();
        if (!(item instanceof BlockItem bed)) return null;
        var placed = bed.getBlock().defaultBlockState();
        var eyes = player.getEyePosition();
        double reach = player.blockInteractionRange() + 1;
        Target best = null;
        float bestDamage = MIN_BLAST;
        BlockPos feet = enemy.blockPosition();
        for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-SEARCH, -1, -SEARCH), feet.offset(SEARCH, 2, SEARCH))) {
            if (Vec3.atCenterOf(pos).distanceToSqr(eyes) > reach * reach) continue;
            BlockPos spot = pos.immutable();
            var hit = AnchorAuraModule.placementHit(client, spot, placed, raycast.target());
            if (hit == null) continue;
            BlockPos head = spot.relative(Direction.fromYRot(RotationUtils.lookAt(eyes, hit.getLocation()).yaw()));
            if (!client.level.getBlockState(head).canBeReplaced()
                    || Vec3.atCenterOf(head).distanceTo(enemy.getBoundingBox().getCenter()) > targetDistance.get() + 0.5) continue;
            float damage = AnchorDamage.healthDamage(client, enemy, head, null);
            if (damage <= bestDamage || !safe(client, head)) continue;
            bestDamage = damage;
            best = new Target(spot, hit, hit.getLocation(), item, true, slot);
        }
        return best;
    }

    private boolean safe(Minecraft client, BlockPos head) {
        var player = client.player;
        if (AnchorDamage.harmless(player)) return true;
        if (Vec3.atCenterOf(head).distanceTo(player.position()) < selfDistance.get()) return false;
        float self = AnchorDamage.healthDamage(client, player, head, null);
        return self <= maxSelfDamage.get() && (!antiSuicide.get() || self < player.getHealth() - 1);
    }

    private boolean validTarget(Minecraft client, Target target) {
        var state = client.level.getBlockState(target.position());
        if (target.placing() ? !state.canBeReplaced() || !AnchorAuraModule.clearOfPlayers(client, target.position())
                : !(state.getBlock() instanceof BedBlock)) return false;
        var eyes = client.player.getEyePosition();
        return matches(target, RotationRaycast.blocks(RotationUtils.lookAt(eyes, target.aim()),
                client.player.blockInteractionRange(), ClipContext.Fluid.NONE, only(target.hit().getBlockPos())));
    }

    private static boolean matches(Target target, BlockHitResult hit) {
        if (hit == null || hit.getType() != HitResult.Type.BLOCK
                || !hit.getBlockPos().equals(target.hit().getBlockPos())) return false;
        return !target.placing() || hit.getDirection() == target.hit().getDirection();
    }

    private BlockPos only(BlockPos pos) {
        return raycast.target() ? pos : null;
    }

    @Override
    public void tick(Minecraft client) {
        interaction.tick(client);
    }

    @Override
    public void tickInput(Minecraft client) {
        interaction.tickInput(client);
    }

    @Override
    public long delayRemaining() {
        long left = nextBed - System.nanoTime();
        return !isEnabled() || left <= 0 ? -1 : left / 1_000_000L;
    }

    @Override
    public long delayLimit() {
        return cooldown.get();
    }

    @Override
    protected void onEnable() {
        nextBed = System.nanoTime();
    }

    @Override
    protected void onDisable() {
        interaction.disable();
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 218)
    private void onPreTick(PreTickEvent event) {
        interaction.tickSwap(event.client());
    }

    @EventHandler(priority = 38)
    private void onManualUse(ManualUseEvent event) {
        if (!interaction.allowManualUse(event.client())) event.cancel();
    }

    @EventHandler(priority = 38)
    private void onTickBoundary(TickBoundaryEvent event) {
        interaction.afterTickBoundary();
    }
}
