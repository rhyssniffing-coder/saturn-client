package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.ManualUseEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.events.TickBoundaryEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.CombatLabState;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationRaycast;
import dev.saturnclient.utils.rotation.RotationUtils;
import dev.saturnclient.utils.world.BlockInteractionController;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Block placement that validates the first block in the whole world raycast,
 * not only the chosen support. Local beta logic for reducing mechanical
 * mismatches; no bypass is claimed.
 */
public final class RotationPlaceModule extends Module {
    private final BooleanSetting fullWorldRaycast = addSetting(new BooleanSetting("Full world raycast", true));

    private final BlockInteractionController<Target> interaction = new BlockInteractionController<>(
            this, this::isEnabled, this::addSetting, true) {
        @Override
        protected Target findTarget(Minecraft client) {
            return RotationPlaceModule.this.findTarget(client);
        }

        @Override
        protected boolean validTarget(Minecraft client, Target target) {
            return RotationPlaceModule.this.validTarget(client, target);
        }

        @Override
        protected boolean matches(Target target, BlockHitResult hit) {
            return RotationPlaceModule.this.matches(target, hit);
        }

        @Override
        protected BlockHitResult traceTarget(Minecraft client, Target target, Rotation rotation) {
            return RotationPlaceModule.this.traceTarget(client, target, rotation);
        }
    };

    private record Target(BlockPos position, BlockHitResult hit, Vec3 aim, Item item)
            implements BlockInteractionController.BlockTarget {
    }

    public RotationPlaceModule() {
        super("RotationPlace", "Places only when the first full-world raycast block matches; reducing mechanical mismatches, no bypass claimed.", Category.COMBAT);
    }

    @Override
    protected void onDisable() {
        interaction.disable();
        CombatLabState.report("RotationPlace disabled", CombatLabState.Phase.IDLE, "-", -1, "released");
    }

    @Override
    public void tick(Minecraft client) {
        interaction.tick(client);
    }

    @Override
    public void tickInput(Minecraft client) {
        interaction.tickInput(client);
    }

    private Target findTarget(Minecraft client) {
        var player = client.player;
        if (player == null || client.level == null || !(player.getMainHandItem().getItem() instanceof BlockItem)) {
            return null;
        }
        Rotation rotation = SaturnClient.ROTATIONS.packetRotation();
        if (rotation == null) {
            rotation = new Rotation(player.getYRot(), player.getXRot());
        }
        var hit = RotationRaycast.blocks(rotation, player.blockInteractionRange(), ClipContext.Fluid.NONE);
        if (!matchesFirstBlock(hit)) {
            return null;
        }
        var place = hit.getBlockPos().relative(hit.getDirection());
        var state = client.level.getBlockState(place);
        if (!state.canBeReplaced() || !player.isWithinBlockInteractionRange(place, 0)) {
            return null;
        }
        CombatLabState.report("Placement target", CombatLabState.Phase.SEARCH, place.toShortString(), -1, "pending");
        return new Target(place.immutable(), hit, hit.getLocation(), player.getMainHandItem().getItem());
    }

    private boolean validTarget(Minecraft client, Target target) {
        if (client.player == null || client.level == null) {
            return false;
        }
        return client.player.getMainHandItem().is(target.item())
                && client.level.getBlockState(target.position()).canBeReplaced()
                && matchesFirstBlock(RotationRaycast.blocks(aimRotation(client, target),
                client.player.blockInteractionRange(), ClipContext.Fluid.NONE));
    }

    private static Rotation aimRotation(Minecraft client, Target target) {
        return RotationUtils.lookAt(client.player.getEyePosition(), target.aim());
    }

    private boolean matches(Target target, BlockHitResult hit) {
        return hit != null && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(target.hit().getBlockPos())
                && hit.getDirection() == target.hit().getDirection()
                && hit.getBlockPos().relative(hit.getDirection()).equals(target.position());
    }

    private BlockHitResult traceTarget(Minecraft client, Target target, Rotation rotation) {
        if (!fullWorldRaycast.get()) {
            return RotationRaycast.blocks(rotation, client.player.blockInteractionRange(),
                    ClipContext.Fluid.NONE, target.hit().getBlockPos());
        }
        return RotationRaycast.blocks(rotation, client.player.blockInteractionRange(), ClipContext.Fluid.NONE);
    }

    private static boolean matchesFirstBlock(BlockHitResult hit) {
        return hit != null && hit.getType() == HitResult.Type.BLOCK;
    }

    public boolean allowManualUse(Minecraft client) {
        return interaction.allowManualUse(client);
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 200)
    private void onPreTick(PreTickEvent event) {
        interaction.tickSwap(event.client());
    }

    @EventHandler(priority = 20)
    private void onTickBoundary(TickBoundaryEvent event) {
        interaction.afterTickBoundary();
    }

    @EventHandler(priority = 20)
    private void onManualUse(ManualUseEvent event) {
        if (!allowManualUse(event.client())) {
            event.cancel();
        }
    }
}
