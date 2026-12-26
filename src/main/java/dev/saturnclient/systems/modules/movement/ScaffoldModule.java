package dev.saturnclient.systems.modules.movement;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.ManualUseEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.events.TickBoundaryEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.world.BlockInteractionController;
import dev.saturnclient.utils.world.BlockPlacement;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import java.util.ArrayList;
import java.util.Comparator;

/**
 * Beta scaffold with three explicitly local techniques: Direct only places when the camera is
 * already on target, Rotate requests visible rotations, and Conservative uses silent rotations
 * with full-world validation. No server-side bypass is claimed.
 */
public final class ScaffoldModule extends Module {
    private static final int SEARCH_RADIUS = 2;
    private static final int SEARCH_DEPTH = 3;
    private static final int LOOK_AHEAD_TICKS = 3;
    private static final double MOVING_SQR = 0.0025;
    private static final int ROTATION_PRIORITY = 8;

    private final ModeSetting technique = addSetting(new ModeSetting(
            "Technique", "Conservative", "Direct", "Rotate", "Conservative"));
    private final BooleanSetting fullWorldRaycast = addSetting(new BooleanSetting("Full-world raycast", true));
    private final BooleanSetting edgeStop = addSetting(new BooleanSetting("Stop at edges", true));

    private final BlockInteractionController<BlockPlacement.Target> interaction = new BlockInteractionController<>(
            this, this::isEnabled, this::addSetting, true) {
        @Override
        protected boolean keepAimingBetweenInteractions() {
            return !"Direct".equals(technique.get());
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
        protected BlockPlacement.Target findTarget(Minecraft client) {
            return ScaffoldModule.this.findTarget(client);
        }

        @Override
        protected boolean validTarget(Minecraft client, BlockPlacement.Target target) {
            return client.level != null && client.level.getBlockState(target.position()).canBeReplaced()
                    && BlockPlacement.placeableItem(client.player.getInventory()) != null;
        }

        @Override
        protected boolean matches(BlockPlacement.Target target, BlockHitResult hit) {
            return BlockPlacement.matches(target, hit);
        }

        @Override
        protected BlockHitResult traceTarget(Minecraft client, BlockPlacement.Target target, Rotation rotation) {
            Vec3 eyes = client.player.getEyePosition();
            if (fullWorldRaycast.get()) {
                return BlockPlacement.trace(client, eyes, rotation.direction());
            }
            return BlockPlacement.trace(client, eyes, rotation.direction(), target.hit().getBlockPos());
        }
    };

    private boolean previousSilent = true;
    private int floorY;

    public ScaffoldModule() {
        super("Scaffold", "Places blocks under you as you walk. Direct uses your own aim, Rotate turns you, and Conservative turns without moving your view.", Category.MOVEMENT);
        interaction.setDefaultDelays(1, 1);
        technique.onChanged(ignored -> {
            if (isEnabled()) applyTechnique();
        });
    }

    private void applyTechnique() {
        interaction.rotations().setSilent("Conservative".equals(technique.get()));
    }

    @Override
    protected void onEnable() {
        previousSilent = interaction.rotations().silent();
        floorY = Integer.MAX_VALUE;
        applyTechnique();
    }

    @Override
    protected void onDisable() {
        interaction.rotations().setSilent(previousSilent);
        interaction.disable();
    }

    @Override
    public void tick(Minecraft client) {
        if ("Direct".equals(technique.get())) {
            interaction.rotations().setSilent(false);
            return;
        }
        interaction.tick(client);
    }

    @Override
    public void tickInput(Minecraft client) {
        interaction.tickInput(client);
    }

    /**
     * Called from PlayerEdgeClipMixin: waits at the edge until the next block is down. The side of the
     * last block only comes into view past its edge, one or two ticks before you would walk off it.
     */
    public static boolean edgeClipRequested() {
        var module = SaturnClient.MODULES.get(ScaffoldModule.class);
        var client = Minecraft.getInstance();
        var player = client.player;
        return module.isEnabled() && module.edgeStop.get() && player != null && player.onGround()
                && !client.options.keyJump.isDown() && BlockPlacement.placeableItem(player.getInventory()) != null;
    }

    /** True when a block is missing under you or where the next few ticks take you. */
    private static boolean gapAhead(Minecraft client, int y) {
        var player = client.player;
        var motion = player.getDeltaMovement();
        var feet = player.getBoundingBox().expandTowards(motion.x * LOOK_AHEAD_TICKS, 0, motion.z * LOOK_AHEAD_TICKS);
        for (int x = Mth.floor(feet.minX); x <= Mth.floor(feet.maxX - 1.0e-7); x++) {
            for (int z = Mth.floor(feet.minZ); z <= Mth.floor(feet.maxZ - 1.0e-7); z++) {
                if (client.level.getBlockState(new BlockPos(x, y, z)).canBeReplaced()) return true;
            }
        }
        return false;
    }

    private BlockPlacement.Target findTarget(Minecraft client) {
        var player = client.player;
        if (client.level == null || player.isSpectator() || player.isFallFlying()) return null;
        var item = BlockPlacement.placeableItem(player.getInventory());
        if (!(item instanceof BlockItem)) return null;
        var state = ((BlockItem) item).getBlock().defaultBlockState();
        Vec3 eyes = player.getEyePosition();
        int centerX = Mth.floor(player.getX());
        int centerZ = Mth.floor(player.getZ());
        if (player.onGround()) floorY = Mth.floor(player.getY()) - 1;
        int top = Mth.floor(player.getY()) - 1;
        // Jumping forward keeps the bridge at one height; jumping on the spot still builds a tower.
        boolean bridging = !player.onGround() && top >= floorY
                && player.getDeltaMovement().horizontalDistanceSqr() > MOVING_SQR;
        if (bridging) top = floorY;
        if (player.onGround() && !gapAhead(client, top)) return null;
        // In the air there's only time for the blocks you are about to land on.
        var motion = player.getDeltaMovement();
        var landing = new AABB(player.getX(), top, player.getZ(), player.getX(), top + 1, player.getZ()).inflate(0.1, 0, 0.1)
                .expandTowards(motion.x * LOOK_AHEAD_TICKS, 0, motion.z * LOOK_AHEAD_TICKS);
        var spots = new ArrayList<BlockPos>();
        for (int y = top; y > top - (bridging ? 1 : SEARCH_DEPTH); y--) {
            for (int x = centerX - SEARCH_RADIUS; x <= centerX + SEARCH_RADIUS; x++) {
                for (int z = centerZ - SEARCH_RADIUS; z <= centerZ + SEARCH_RADIUS; z++) {
                    if (bridging && !landing.intersects(x, y, z, x + 1, y + 1, z + 1)) continue;
                    var pos = new BlockPos(x, y, z);
                    if (!client.level.getBlockState(pos).canBeReplaced()) continue;
                    if (!client.level.isUnobstructed(state, pos, CollisionContext.empty())) continue;
                    spots.add(pos);
                }
            }
        }
        spots.sort(Comparator.comparingDouble(pos -> Vec3.atCenterOf(pos).distanceToSqr(player.position())));
        for (var pos : spots) {
            var target = BlockPlacement.find(client, pos, item, eyes, !fullWorldRaycast.get());
            if (target != null) return target;
        }
        return null;
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 194)
    private void onPreTick(PreTickEvent event) {
        interaction.tickSwap(event.client());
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
