package dev.saturnclient.systems.modules.player;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.InputEvent;
import dev.saturnclient.events.ManualUseEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.events.TickBoundaryEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.HeartsSetting;
import dev.saturnclient.settings.RaycastSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.player.FallPrediction;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationRaycast;
import dev.saturnclient.utils.world.BlockInteractionController;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

public final class AutoMlgModule extends Module {
    private static final int AIM_LEAD_TICKS = 8;
    private static final int ROTATION_PRIORITY = 10;
    private static final int PICKUP_TIMEOUT_TICKS = 60;
    /** What can break a fall, best first. Water comes before these wherever it does not evaporate. */
    private static final List<Item> SOFT_ITEMS = List.of(Items.POWDER_SNOW_BUCKET, Items.COBWEB, Items.SLIME_BLOCK, Items.HAY_BLOCK);
    private final HeartsSetting maxDamage = addSetting(new HeartsSetting("Max damage", 10, 0, 40));
    private final BooleanSetting otherItems = addSetting(new BooleanSetting("Use other items", true));
    private final RaycastSetting raycast = addSetting(new RaycastSetting());
    private BlockPos placedWater;
    private int placedAt;
    private boolean placing;
    private final BlockInteractionController<Target> interaction = new BlockInteractionController<>(
            this, this::isEnabled, this::addSetting, true) {
        @Override
        protected boolean keepAimingBetweenInteractions() {
            return true;
        }

        @Override
        protected int rotationPriority() {
            return ROTATION_PRIORITY;
        }

        @Override
        protected boolean restoreAfterUse() {
            return false;
        }

        @Override
        protected Target findTarget(Minecraft client) {
            return AutoMlgModule.this.findTarget(client);
        }

        @Override
        protected boolean validTarget(Minecraft client, Target target) {
            return true;
        }

        @Override
        protected boolean matches(Target target, BlockHitResult hit) {
            return AutoMlgModule.this.matches(target, hit);
        }

        @Override
        protected BlockHitResult traceTarget(Minecraft client, Target target, Rotation rotation) {
            return RotationRaycast.blocks(rotation, client.player.blockInteractionRange(),
                    target.item() == Items.BUCKET ? ClipContext.Fluid.SOURCE_ONLY : ClipContext.Fluid.NONE,
                    only(target.hit().getBlockPos()));
        }

        @Override
        protected InteractionResult interact(Minecraft client, Target target, InteractionHand hand,
                                             BlockHitResult hit, Rotation rotation) {
            if (SOFT_ITEMS.contains(target.item())) {
                var result = super.interact(client, target, hand, hit, rotation);
                if (target.item() == Items.POWDER_SNOW_BUCKET && result instanceof InteractionResult.Success) {
                    placedWater = target.position().above();
                    placedAt = client.player.tickCount;
                }
                return result;
            }
            placing = target.item() == Items.WATER_BUCKET;
            try {
                return useHeldItem(client, hand, rotation);
            } finally {
                placing = false;
            }
        }
    };

    private record Target(BlockPos position, BlockHitResult hit, Vec3 aim, Item item) implements BlockInteractionController.BlockTarget {
    }

    public AutoMlgModule() {
        super("Auto MLG", "Places water under you just before a damaging landing, then picks it back up. In the Nether, or without water, it uses powder snow, a cobweb, slime or hay.", Category.PLAYER);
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
    protected void onDisable() {
        placedWater = null;
        interaction.disable();
    }

    public void recordPlacedWater(BlockPos position) {
        if (placing) {
            placedWater = position.immutable();
            placedAt = Minecraft.getInstance().player.tickCount;
        }
    }

    private BlockPos only(BlockPos pos) {
        return raycast.target() ? pos : null;
    }

    private Target findTarget(Minecraft client) {
        var player = client.player;
        if (placedWater != null) {
            var pickup = pickupTarget(client);
            if (pickup != null) return pickup;
        }
        if (player.getDeltaMovement().y >= 0 || !FallPrediction.airborne(player)) {
            return null;
        }
        Item item = softener(client);
        if (item == null) return null;
        var landing = FallPrediction.predict(client.level, player, AIM_LEAD_TICKS);
        if (landing.kind() != FallPrediction.Kind.GROUND || !FallPrediction.exceeds(client, landing.fall(), maxDamage.get())) {
            return null;
        }
        var position = landing.position();
        if (alreadySoft(client, position)) return null;
        // Blocks land in the space above, so that space has to be free.
        if (item != Items.WATER_BUCKET && !client.level.getBlockState(position.above()).canBeReplaced()) return null;
        var aim = new Vec3(position.getX() + 0.5, landing.top(), position.getZ() + 0.5);
        return new Target(position, new BlockHitResult(aim, Direction.UP, position, false), aim, item);
    }

    private Item softener(Minecraft client) {
        var inventory = client.player.getInventory();
        boolean evaporates = client.level.environmentAttributes().getDimensionValue(EnvironmentAttributes.WATER_EVAPORATES);
        if (!evaporates && InventoryUtils.findHotbar(inventory, Items.WATER_BUCKET) >= 0) return Items.WATER_BUCKET;
        if (!otherItems.get()) return null;
        for (Item item : SOFT_ITEMS) {
            if (InventoryUtils.findHotbar(inventory, item) >= 0) return item;
        }
        return null;
    }

    /** True when something on the way down, or the landing itself, already breaks the fall. */
    private static boolean alreadySoft(Minecraft client, BlockPos landing) {
        var level = client.level;
        if (level.getBlockState(landing).is(Blocks.SLIME_BLOCK) || level.getBlockState(landing).is(Blocks.HAY_BLOCK)) return true;
        var cursor = landing.mutable();
        for (int y = landing.getY(); y <= client.player.getBlockY() + 1; y++) {
            var state = level.getBlockState(cursor.setY(y));
            if (state.is(Blocks.COBWEB) || state.is(Blocks.POWDER_SNOW)) return true;
        }
        return false;
    }

    private Target pickupTarget(Minecraft client) {
        var player = client.player;
        var fluid = client.level.getFluidState(placedWater);
        boolean snow = client.level.getBlockState(placedWater).is(Blocks.POWDER_SNOW);
        boolean expired = player.tickCount - placedAt > PICKUP_TIMEOUT_TICKS;
        if (expired || !snow && (!fluid.isSource() || !fluid.is(FluidTags.WATER))
                || InventoryUtils.findHotbar(player.getInventory(), Items.BUCKET) < 0) {
            placedWater = null;
            return null;
        }
        var aim = Vec3.atLowerCornerOf(placedWater).add(0.5, (snow ? 0.5 : fluid.getHeight(client.level, placedWater) * 0.5), 0.5);
        return new Target(placedWater, new BlockHitResult(aim, Direction.UP, placedWater, false), aim, Items.BUCKET);
    }

    private boolean matches(Target target, BlockHitResult hit) {
        if (hit == null || hit.getType() != HitResult.Type.BLOCK) return false;
        var pos = hit.getBlockPos();
        var goal = target.position();
        if (target.item() == Items.BUCKET) {
            var player = Minecraft.getInstance().player;
            return pos.equals(goal) && player.onGround() && player.fallDistance == 0;
        }
        if (target.item() != Items.WATER_BUCKET) return pos.equals(goal) && hit.getDirection() == Direction.UP;
        return pos.getX() == goal.getX() && pos.getZ() == goal.getZ() && pos.getY() >= goal.getY();
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 195)
    private void onPreTick(PreTickEvent event) {
        interaction.tickSwap(event.client());
    }

    @EventHandler(priority = 10)
    private void onInput(InputEvent event) {
        if (placedWater != null || !interaction.hasTarget()) return;
        var input = event.input();
        event.input(new Input(input.forward(), input.backward(), input.left(), input.right(), input.jump(), true, input.sprint()));
    }

    @EventHandler(priority = 10)
    private void onManualUse(ManualUseEvent event) {
        if (!interaction.allowManualUse(event.client())) event.cancel();
    }

    @EventHandler(priority = 10)
    private void onTickBoundary(TickBoundaryEvent event) {
        interaction.afterTickBoundary();
    }
}
