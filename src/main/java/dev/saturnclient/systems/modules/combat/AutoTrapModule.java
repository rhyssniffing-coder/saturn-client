package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.InputEvent;
import dev.saturnclient.events.ManualUseEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.events.TickBoundaryEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.RaycastSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.TargetFinder;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationRaycast;
import dev.saturnclient.utils.rotation.RotationUtils;
import dev.saturnclient.utils.world.BlockInteractionController;
import dev.saturnclient.utils.world.BlockPlacement;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BasePressurePlateBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

public final class AutoTrapModule extends Module {
    private static final Logger LOGGER = LoggerFactory.getLogger(AutoTrapModule.class);
    private static final double JUMP_HEIGHT = 1.0;
    private static final int JUMP_WINDOW = 12;
    private static final int JUMP_COOLDOWN = 3;
    private static final int STAGE_TIMEOUT = 30;
    private static final int MAX_STAGE_RETRIES = 8;
    private static final int STAGE_SETTLE_TICKS = 2;
    private static final int TARGET_DRIFT_SQR = 9;
    private static final int SEQUENCE_COOLDOWN = 20;

    private final BooleanSetting autoObsidian = addSetting(new BooleanSetting("Auto Obsidian", false));
    private final ModeSetting waterPlacement = addSetting(
            new ModeSetting("Water placement", "Any", "Any", "Above", "Under"));
    private final BooleanSetting debugStates = addSetting(new BooleanSetting("Debug states", false));
    private final BooleanSetting headWeb = addSetting(new BooleanSetting("Head web", true));
    private final BooleanSetting plateFeet = addSetting(new BooleanSetting("Plate feet", false));
    private final BooleanSetting jump = addSetting(new BooleanSetting("Jump", true));
    private final RaycastSetting raycast = addSetting(new RaycastSetting());
    private final BlockInteractionController<Target> interaction = new BlockInteractionController<>(
            this, this::isEnabled, this::addSetting, true) {
        @Override
        protected Target findTarget(Minecraft client) {
            return AutoTrapModule.this.findTarget(client);
        }

        @Override
        protected boolean validTarget(Minecraft client, Target target) {
            return AutoTrapModule.this.validTarget(client, target);
        }

        @Override
        protected boolean matches(Target target, BlockHitResult hit) {
            return AutoTrapModule.this.matches(target, hit);
        }

        @Override
        protected int rotationPriority() {
            return 5;
        }

        @Override
        protected boolean restoreAfterUse() {
            return false;
        }

        @Override
        protected boolean holdSelection() {
            return true;
        }

        @Override
        protected boolean keepAimingBetweenInteractions() {
            return true;
        }

        @Override
        protected InteractionResult interact(Minecraft client, Target target, InteractionHand hand,
                                              BlockHitResult hit, Rotation rotation) {
            if (target.item() == Items.LAVA_BUCKET || target.item() == Items.WATER_BUCKET) {
                if (stage != Stage.IDLE) {
                    stageRetries++;
                    stageWaitUntil = client.player.tickCount + STAGE_SETTLE_TICKS;
                    if (debugStates.get()) {
                        LOGGER.debug("[AutoTrap] stage {} attempt {} at {}", stage, stageRetries, target.position());
                    }
                }
                return useHeldItem(client, hand, rotation);
            }
            return super.interact(client, target, hand, hit, rotation);
        }

        @Override
        protected BlockHitResult traceTarget(Minecraft client, Target target, Rotation rotation) {
            return AutoTrapModule.this.trace(client, client.player.getEyePosition(), rotation.direction(),
                    target.hit().getBlockPos());
        }
    };

    private boolean wantsJump;
    private int trappingUntil = -1;
    private BlockPos jumpHelper;
    private int jumpHelperAt = -100;
    private int jumpHelperUntil = -1;
    private int jumpIssuedAt = -100;

    private Stage stage = Stage.IDLE;
    private UUID stageTargetId;
    private Level stageLevel;
    private BlockPos stageTargetPos;
    private int stageDeadline = -1;
    private int stageRetries;
    private int stageWaitUntil = -1;
    private int sequenceCooldownUntil = -1;
    private List<BlockPos> stageFeet = List.of();
    private List<BlockPos> stageHeads = List.of();
    private List<List<BlockPos>> stageWaterOptions = List.of();
    private List<BlockPos> stageWater = List.of();
    private List<Spot> stageObsidian = List.of();

    private enum Stage {
        IDLE, RESOLVE_TARGET, EQUIP_LAVA, LAVA_FEET, VERIFY_LAVA_FEET, LAVA_HEAD, VERIFY_LAVA_HEAD,
        EQUIP_WATER, WATER, VERIFY_WATER, OBSIDIAN
    }

    private enum Kind { WEB, WALL, ROOF, HELPER, LAVA, WATER }

    private record Spot(BlockPos position, Item item, Kind kind, BlockPos column) {
        private static Spot web(BlockPos position) {
            return new Spot(position, Items.COBWEB, Kind.WEB, null);
        }

        private static Spot wall(BlockPos position, Item item) {
            return wall(position, item, null);
        }

        private static Spot wall(BlockPos position, Item item, BlockPos column) {
            return new Spot(position, item, Kind.WALL, column);
        }

        private static Spot roof(BlockPos position, Item item) {
            return new Spot(position, item, Kind.ROOF, null);
        }

        private static Spot helper(BlockPos position, Item item) {
            return new Spot(position, item, Kind.HELPER, null);
        }

        private static Spot lava(BlockPos position) {
            return new Spot(position, Items.LAVA_BUCKET, Kind.LAVA, null);
        }

        private static Spot water(BlockPos position, BlockPos column) {
            return new Spot(position, Items.WATER_BUCKET, Kind.WATER, column);
        }
    }

    private record Target(BlockPos position, BlockHitResult hit, Vec3 aim, Item item, Player player, Spot spot)
            implements BlockInteractionController.BlockTarget {
    }

    public AutoTrapModule() {
        super("Auto Trap", "Boxes a target in with obsidian. Can make the obsidian itself from lava and water.", Category.COMBAT);
        interaction.setDefaultDelays(0, 0);
        headWeb.visibleWhen(() -> !autoObsidian.get());
        plateFeet.visibleWhen(() -> !autoObsidian.get());
        waterPlacement.visibleWhen(() -> autoObsidian.get());
        waterPlacement.onChanged(choice -> resetSequence());
    }

    @Override
    protected void onDisable() {
        interaction.disable();
        wantsJump = false;
        trappingUntil = -1;
        clearJump();
        resetSequence();
    }

    public boolean trapping(Minecraft client) {
        return isEnabled() && client.player != null && client.player.tickCount <= trappingUntil;
    }

    public void tickSwap(Minecraft client) {
        interaction.tickSwap(client);
    }

    @Override
    public void tick(Minecraft client) {
        interaction.tick(client);
        if (trapping(client) && !interaction.hasTarget()) {
            var held = SaturnClient.ROTATIONS.packetRotation();
            if (held != null) SaturnClient.ROTATIONS.requestSilent(held, 180, 5, true);
        }
    }

    @Override
    public void tickInput(Minecraft client) {
        interaction.tickInput(client);
    }

    public boolean allowManualUse(Minecraft client) {
        return interaction.allowManualUse(client);
    }

    public void afterTickBoundary() {
        interaction.afterTickBoundary();
    }

    public Input prepareInput(Minecraft client, Input input) {
        if (!isEnabled() || !jump.get() || !wantsJump || client.player == null || !client.player.onGround()) return input;
        int tick = client.player.tickCount;
        if (tick - jumpIssuedAt < JUMP_COOLDOWN) return input;
        jumpIssuedAt = tick;
        if (jumpHelper != null) {
            jumpHelperAt = tick;
            jumpHelperUntil = tick + JUMP_WINDOW;
        }
        wantsJump = false;
        return new Input(input.forward(), input.backward(), input.left(), input.right(), true, input.shift(), input.sprint());
    }

    private Player victim(Minecraft client) {
        return TargetFinder.nearest(client, true, player -> inReach(client, player), client.player::distanceToSqr);
    }

    private static boolean inReach(Minecraft client, Player player) {
        Vec3 eyes = client.player.getEyePosition();
        double reach = client.player.blockInteractionRange();
        return eyes.distanceToSqr(RotationUtils.nearestPoint(eyes, player.getBoundingBox())) <= reach * reach;
    }

    // Friend filtering lives in TargetFinder.eligible -> Targets.attackable; keep it on every re-check.
    private static boolean usable(Minecraft client, Player player) {
        return TargetFinder.eligible(client, player, true);
    }

    private static List<BlockPos> walls(Set<Long> columns, List<BlockPos> footprint) {
        List<BlockPos> walls = new ArrayList<>();
        for (BlockPos feet : footprint) {
            for (var direction : Direction.Plane.HORIZONTAL) {
                BlockPos side = feet.relative(direction);
                if (!columns.contains(BlockPos.asLong(side.getX(), 0, side.getZ())) && !walls.contains(side)) {
                    walls.add(side);
                }
            }
        }
        return walls;
    }

    private static Item wallItem(Minecraft client) {
        var inventory = client.player.getInventory();
        if (InventoryUtils.findHotbar(inventory, Items.OBSIDIAN) >= 0) return Items.OBSIDIAN;
        var item = BlockPlacement.placeableItem(inventory);
        return item != null ? item : Items.OBSIDIAN;
    }

    private static BlockPos roofHelper(Minecraft client, List<BlockPos> roofs, Set<Long> columns) {
        Vec3 eyes = client.player.getEyePosition();
        BlockPos best = null;
        double bestScore = -Double.MAX_VALUE;
        for (BlockPos roof : roofs) {
            if (!client.level.getBlockState(roof).canBeReplaced()) return null;
        }
        for (BlockPos roof : roofs) {
            for (var direction : Direction.Plane.HORIZONTAL) {
                BlockPos helper = roof.relative(direction);
                if (columns.contains(BlockPos.asLong(helper.getX(), 0, helper.getZ()))) continue;
                Vec3 normal = Vec3.atLowerCornerOf(direction.getOpposite().getUnitVec3i());
                Vec3 face = Vec3.atCenterOf(helper).add(normal.scale(0.5));
                double score = eyes.subtract(face).dot(normal);
                if (score > bestScore) {
                    bestScore = score;
                    best = helper;
                }
            }
        }
        return best;
    }

    private static void add(List<Spot> spots, Set<BlockPos> added, Spot spot) {
        if (added.add(spot.position())) spots.add(spot);
    }

    private static boolean replaceable(Minecraft client, BlockPos position) {
        return client.level.getBlockState(position).canBeReplaced();
    }

    private static boolean lavaSource(Level level, BlockPos position) {
        var fluid = level.getFluidState(position);
        return fluid.isSource() && fluid.is(FluidTags.LAVA);
    }

    private static boolean waterSource(Level level, BlockPos position) {
        var fluid = level.getFluidState(position);
        return fluid.isSource() && fluid.is(FluidTags.WATER);
    }

    private static boolean obsidian(Level level, BlockPos position) {
        return level.getBlockState(position).is(Blocks.OBSIDIAN);
    }

    private static boolean hasItem(Minecraft client, Item item) {
        return InventoryUtils.findHotbar(client.player.getInventory(), item) >= 0;
    }

    private static boolean holding(Player player, Item item) {
        return player.getMainHandItem().is(item);
    }

    private Target findTarget(Minecraft client) {
        wantsJump = false;
        if (client.player == null || client.level == null) {
            resetSequence();
            return null;
        }
        if (autoObsidian.get()) return autoObsidianTarget(client);
        if (stage != Stage.IDLE) resetSequence();
        return normalTarget(client);
    }

    private Target normalTarget(Minecraft client) {
        var player = victim(client);
        if (player == null) {
            clearJump();
            return null;
        }
        var inventory = client.player.getInventory();
        var eyes = client.player.getEyePosition();
        int tick = client.player.tickCount;
        boolean jumpHelps = false;
        for (var spot : plan(client, player)) {
            if (!needed(client, spot) || InventoryUtils.findHotbar(inventory, spot.item()) < 0) continue;
            // Only the helper that was actually consumed by the current jump is suppressed.
            if (spot.kind() == Kind.HELPER && helperSuppressed(spot.position(), tick)) continue;
            var target = placement(client, spot, player, eyes);
            if (target != null) {
                if (spot.kind() == Kind.HELPER && spot.position().equals(jumpHelper)) clearJump();
                engage(client, player);
                return target;
            }
            if (!jumpHelps && client.player.onGround() && tick - jumpIssuedAt >= JUMP_COOLDOWN
                    && placement(client, spot, player, eyes.add(0, JUMP_HEIGHT, 0)) != null) {
                jumpHelps = true;
                if (spot.kind() == Kind.HELPER) jumpHelper = spot.position();
            }
        }
        wantsJump = jumpHelps && tick - jumpIssuedAt >= JUMP_COOLDOWN;
        if (wantsJump) engage(client, player);
        return null;
    }

    private boolean helperSuppressed(BlockPos position, int tick) {
        return jumpHelper != null && jumpHelper.equals(position) && jumpHelperAt >= 0
                && tick >= jumpHelperAt && tick < jumpHelperUntil;
    }

    private void clearJump() {
        jumpHelper = null;
        jumpHelperAt = -100;
        jumpHelperUntil = -1;
    }

    private void engage(Minecraft client, Player player) {
        trappingUntil = client.player.tickCount + 10;
        SaturnClient.TARGETS.report(player);
    }

    /** Any pressure plate or lever carried for the feet trap, hotbar first. */
    private Item trapItem(Minecraft client) {
        var player = client.player;
        var inventory = player.getInventory();
        int hotbar = InventoryUtils.findHotbar(inventory, AutoTrapModule::isTrapTrigger);
        if (hotbar >= 0) return inventory.getItem(hotbar).getItem();
        // Pull one from the main inventory into a free hotbar slot, never overwriting items.
        int stored = InventoryUtils.findInventory(inventory, AutoTrapModule::isTrapTrigger);
        if (stored < 0) return null;
        int free = InventoryUtils.findHotbar(inventory, ItemStack::isEmpty);
        if (free < 0 || client.gameMode == null || SlotSelection.isOwned()
                || player.containerMenu != player.inventoryMenu) {
            return null;
        }
        if (!InventoryUtils.swapPlayerInventoryItem(client, stored, free)) return null;
        return inventory.getItem(free).getItem();
    }

    private static boolean isTrapTrigger(ItemStack stack) {
        return stack.getItem() instanceof BlockItem block
                && (block.getBlock() instanceof BasePressurePlateBlock || block.getBlock() instanceof LeverBlock);
    }

    /** Pressure plates and floor levers need a sturdy face below to survive. */
    private static boolean plateSupport(Minecraft client, BlockPos feet) {
        var below = feet.below();
        return client.level.getBlockState(below).isFaceSturdy(client.level, below, Direction.UP);
    }

    private List<Spot> plan(Minecraft client, Player player) {
        var box = player.getBoundingBox();
        int feetY = Mth.floor(player.getY() + 0.2);
        Set<Long> columns = new LinkedHashSet<>();
        for (int x = Mth.floor(box.minX + 1.0E-4); x <= Mth.floor(box.maxX - 1.0E-4); x++) {
            for (int z = Mth.floor(box.minZ + 1.0E-4); z <= Mth.floor(box.maxZ - 1.0E-4); z++) {
                columns.add(BlockPos.asLong(x, 0, z));
            }
        }
        List<BlockPos> footprint = new ArrayList<>();
        for (long column : columns) footprint.add(BlockPos.of(column).atY(feetY));
        Item wall = wallItem(client);
        // "Plate feet": trap each feet column with a carried pressure plate or lever
        // instead of a cobweb. Plates and levers have empty collision shapes, so they
        // place into the victim's block just like cobwebs do.
        Item trigger = plateFeet.get() ? trapItem(client) : null;
        List<Spot> spots = new ArrayList<>();
        for (BlockPos feet : footprint) {
            if (trigger != null && plateSupport(client, feet)) {
                spots.add(new Spot(feet, trigger, Kind.WEB, null));
            } else {
                spots.add(Spot.web(feet));
            }
        }
        if (headWeb.get()) for (BlockPos feet : footprint) spots.add(Spot.web(feet.above()));
        List<BlockPos> walls = walls(columns, footprint);
        for (BlockPos side : walls) spots.add(Spot.wall(side, wall));
        for (BlockPos side : walls) spots.add(Spot.wall(side.above(), wall));
        List<BlockPos> roofs = new ArrayList<>();
        for (BlockPos feet : footprint) roofs.add(feet.above(2));
        for (BlockPos roof : roofs) spots.add(Spot.roof(roof, wall));
        BlockPos helper = roofHelper(client, roofs, columns);
        if (helper != null) spots.add(Spot.helper(helper, wall));
        return spots;
    }

    // ---- Auto Obsidian state machine -------------------------------------------------

    private Target autoObsidianTarget(Minecraft client) {
        int tick = client.player.tickCount;
        if (stage == Stage.IDLE) {
            if (tick < sequenceCooldownUntil) return null;
            Player candidate = victim(client);
            if (candidate == null) return null;
            if (!buildLiquidPlan(client, candidate)) return null;
            stageTargetId = candidate.getUUID();
            stageLevel = client.level;
            stageTargetPos = candidate.blockPosition().immutable();
            enter(Stage.RESOLVE_TARGET, tick);
            engage(client, candidate);
        } else {
            if (lockedTarget(client) == null) {
                return cancel(client, "target lost, dead, out of range or now friendly", tick);
            }
            if (tick > stageDeadline) {
                return cancel(client, "stage timeout", tick);
            }
            trappingUntil = Math.max(trappingUntil, tick + 4);
        }

        for (int guard = 0; guard < 12; guard++) {
            Player player = lockedTarget(client);
            if (player == null) return cancel(client, "target lost during stage", tick);
            Vec3 eyes = client.player.getEyePosition();
            switch (stage) {
                case RESOLVE_TARGET -> enter(Stage.EQUIP_LAVA, tick);
                case EQUIP_LAVA -> {
                    if (!hasItem(client, Items.LAVA_BUCKET)) return cancel(client, "no lava bucket", tick);
                    if (holding(client.player, Items.LAVA_BUCKET)) {
                        enter(Stage.LAVA_FEET, tick);
                        continue;
                    }
                    Target target = nextLiquidTarget(client, player, eyes, stageFeet, Items.LAVA_BUCKET);
                    if (target == null) return waitOrFail(client, "lava feet geometry", tick);
                    return target;
                }
                case LAVA_FEET -> {
                    if (allCorrect(client, stageFeet, Items.LAVA_BUCKET)) {
                        enter(Stage.VERIFY_LAVA_FEET, tick);
                        continue;
                    }
                    return placeOrWait(client, player, eyes, stageFeet, Items.LAVA_BUCKET, tick);
                }
                case VERIFY_LAVA_FEET -> {
                    if (allCorrect(client, stageFeet, Items.LAVA_BUCKET)) {
                        enter(Stage.LAVA_HEAD, tick);
                        continue;
                    }
                    return waitOrFail(client, "lava feet verification", tick);
                }
                case LAVA_HEAD -> {
                    if (allCorrect(client, stageHeads, Items.LAVA_BUCKET)) {
                        enter(Stage.VERIFY_LAVA_HEAD, tick);
                        continue;
                    }
                    return placeOrWait(client, player, eyes, stageHeads, Items.LAVA_BUCKET, tick);
                }
                case VERIFY_LAVA_HEAD -> {
                    if (allCorrect(client, stageHeads, Items.LAVA_BUCKET)) {
                        enter(Stage.EQUIP_WATER, tick);
                        continue;
                    }
                    return waitOrFail(client, "lava head verification", tick);
                }
                case EQUIP_WATER -> {
                    if (!hasItem(client, Items.WATER_BUCKET)) return cancel(client, "no water bucket", tick);
                    if (holding(client.player, Items.WATER_BUCKET)) {
                        enter(Stage.WATER, tick);
                        continue;
                    }
                    Target target = nextWaterTarget(client, player, eyes);
                    if (target == null) return waitOrFail(client, "water geometry", tick);
                    return target;
                }
                case WATER -> {
                    if (allCorrect(client, stageWater, Items.WATER_BUCKET)) {
                        enter(Stage.VERIFY_WATER, tick);
                        continue;
                    }
                    Target target = nextWaterTarget(client, player, eyes);
                    if (target == null) return waitOrFail(client, "water placement", tick);
                    return target;
                }
                case VERIFY_WATER -> {
                    if (allCorrect(client, stageWater, Items.WATER_BUCKET)) {
                        enter(Stage.OBSIDIAN, tick);
                        stageWaitUntil = tick + STAGE_SETTLE_TICKS;
                        continue;
                    }
                    return waitOrFail(client, "water verification", tick);
                }
                case OBSIDIAN -> {
                    Target target = nextObsidianTarget(client, player, eyes);
                    if (target != null) return target;
                    if (tick >= stageWaitUntil) {
                        if (debugStates.get()) LOGGER.debug("[AutoTrap] liquid sequence complete");
                        resetSequence();
                        sequenceCooldownUntil = tick + SEQUENCE_COOLDOWN;
                        return null;
                    }
                    return null;
                }
                case IDLE -> {
                    return null;
                }
            }
        }
        return null;
    }

    private Player lockedTarget(Minecraft client) {
        if (stage == Stage.IDLE || stageTargetId == null || client.level != stageLevel || client.player == null) {
            return null;
        }
        Player player = null;
        for (var candidate : client.level.players()) {
            if (stageTargetId.equals(candidate.getUUID())) {
                player = candidate;
                break;
            }
        }
        if (player == null || !player.isAlive() || player.level() != client.level) return null;
        if (!usable(client, player) || !inReach(client, player)) return null;
        if (stageTargetPos != null) {
            BlockPos position = player.blockPosition();
            double dx = position.getX() - stageTargetPos.getX();
            double dy = position.getY() - stageTargetPos.getY();
            double dz = position.getZ() - stageTargetPos.getZ();
            if (dx * dx + dy * dy + dz * dz > TARGET_DRIFT_SQR) return null;
        }
        return player;
    }

    private boolean buildLiquidPlan(Minecraft client, Player player) {
        var box = player.getBoundingBox();
        int feetY = Mth.floor(player.getY() + 0.2);
        Set<Long> columns = new LinkedHashSet<>();
        for (int x = Mth.floor(box.minX + 1.0E-4); x <= Mth.floor(box.maxX - 1.0E-4); x++) {
            for (int z = Mth.floor(box.minZ + 1.0E-4); z <= Mth.floor(box.maxZ - 1.0E-4); z++) {
                columns.add(BlockPos.asLong(x, 0, z));
            }
        }
        List<BlockPos> footprint = new ArrayList<>();
        for (long column : columns) footprint.add(BlockPos.of(column).atY(feetY));
        if (footprint.isEmpty()) return false;

        List<BlockPos> heads = new ArrayList<>();
        List<List<BlockPos>> options = new ArrayList<>();
        for (BlockPos feet : footprint) {
            heads.add(feet.above());
            options.add(waterOptions(feet, waterPlacement.get()));
        }
        stageFeet = List.copyOf(footprint);
        stageHeads = List.copyOf(heads);
        stageWaterOptions = List.copyOf(options);
        stageWater = new ArrayList<>(Collections.nCopies(stageFeet.size(), null));

        Set<BlockPos> used = new HashSet<>();
        for (var column : options) used.addAll(column);
        used.addAll(stageFeet);
        used.addAll(stageHeads);
        stageObsidian = List.copyOf(structureSpots(client, stageFeet, columns, wallItem(client), used));
        return true;
    }

    private static List<BlockPos> waterOptions(BlockPos feet, String mode) {
        BlockPos above = feet.above(2);
        BlockPos below = feet.below();
        return switch (mode) {
            // Water above the head is aimed at the roof block and falls onto the head lava.
            case "Above" -> List.of(above);
            // Water at the feet is poured into the feet lava first, then lower down if blocked.
            case "Under" -> List.of(feet, below, below.below());
            // Any tries the roof, the feet and then progressively lower positions.
            default -> List.of(above, feet, below, below.below());
        };
    }

    private static List<Spot> structureSpots(Minecraft client, List<BlockPos> footprint, Set<Long> columns,
                                             Item wall, Set<BlockPos> used) {
        List<Spot> spots = new ArrayList<>();
        Set<BlockPos> added = new HashSet<>();
        List<BlockPos> roofs = new ArrayList<>();
        for (BlockPos feet : footprint) roofs.add(feet.above(2));
        BlockPos helper = roofHelper(client, roofs, columns);
        if (helper != null && !used.contains(helper)) add(spots, added, Spot.helper(helper, wall));
        for (BlockPos roof : roofs) {
            if (!used.contains(roof)) add(spots, added, Spot.roof(roof, wall));
        }
        for (BlockPos side : walls(columns, footprint)) {
            if (!used.contains(side)) add(spots, added, Spot.wall(side, wall));
            BlockPos upper = side.above();
            if (!used.contains(upper)) add(spots, added, Spot.wall(upper, wall));
        }
        return spots;
    }

    private void enter(Stage next, int tick) {
        if (debugStates.get() && next != stage) LOGGER.debug("[AutoTrap] stage {} -> {}", stage, next);
        stage = next;
        stageDeadline = tick + STAGE_TIMEOUT;
        stageRetries = 0;
        stageWaitUntil = -1;
    }

    private void resetSequence() {
        if (debugStates.get() && stage != Stage.IDLE) LOGGER.debug("[AutoTrap] stage {} -> IDLE", stage);
        stage = Stage.IDLE;
        stageTargetId = null;
        stageLevel = null;
        stageTargetPos = null;
        stageDeadline = -1;
        stageRetries = 0;
        stageWaitUntil = -1;
        stageFeet = List.of();
        stageHeads = List.of();
        stageWaterOptions = List.of();
        stageWater = List.of();
        stageObsidian = List.of();
    }

    private Target cancel(Minecraft client, String reason, int tick) {
        if (debugStates.get()) LOGGER.debug("[AutoTrap] stage {} cancelled: {}", stage, reason);
        resetSequence();
        sequenceCooldownUntil = tick + SEQUENCE_COOLDOWN;
        return null;
    }

    private Target waitOrFail(Minecraft client, String reason, int tick) {
        if (tick >= stageDeadline || stageRetries >= MAX_STAGE_RETRIES) {
            return cancel(client, reason, tick);
        }
        return null;
    }

    private Target placeOrWait(Minecraft client, Player player, Vec3 eyes, List<BlockPos> positions,
                               Item item, int tick) {
        if (tick >= stageDeadline || stageRetries >= MAX_STAGE_RETRIES) {
            return cancel(client, "retry limit placing " + item, tick);
        }
        if (tick < stageWaitUntil) return null;
        return nextLiquidTarget(client, player, eyes, positions, item);
    }

    private static boolean allCorrect(Minecraft client, List<BlockPos> positions, Item item) {
        for (BlockPos position : positions) {
            if (position == null || !correct(client, item, position)) return false;
        }
        return true;
    }

    private static boolean correct(Minecraft client, Item item, BlockPos position) {
        return item == Items.LAVA_BUCKET ? lavaSource(client.level, position) : waterSource(client.level, position);
    }

    private Target nextLiquidTarget(Minecraft client, Player player, Vec3 eyes, List<BlockPos> positions, Item item) {
        if (!hasItem(client, item)) return null;
        for (BlockPos position : positions) {
            if (correct(client, item, position)) continue;
            var spot = item == Items.LAVA_BUCKET ? Spot.lava(position) : Spot.water(position, null);
            Target target = placement(client, spot, player, eyes);
            if (target != null) return target;
        }
        return null;
    }

    private Target nextWaterTarget(Minecraft client, Player player, Vec3 eyes) {
        if (!hasItem(client, Items.WATER_BUCKET)) return null;
        for (int i = 0; i < stageFeet.size(); i++) {
            BlockPos chosen = stageWater.get(i);
            if (chosen != null && waterSource(client.level, chosen)) continue;
            List<BlockPos> options = stageWaterOptions.get(i);
            int from = 0;
            if (chosen != null) {
                int index = options.indexOf(chosen);
                from = index < 0 ? 0 : index + 1;
            }
            for (int j = from; j < options.size(); j++) {
                BlockPos candidate = options.get(j);
                if (!replaceable(client, candidate)) continue;
                Target target = placement(client, Spot.water(candidate, stageFeet.get(i)), player, eyes);
                if (target != null) {
                    stageWater.set(i, candidate);
                    return target;
                }
            }
        }
        return null;
    }

    private Target nextObsidianTarget(Minecraft client, Player player, Vec3 eyes) {
        for (Spot spot : stageObsidian) {
            if (!structureNeeded(client, spot) || !hasItem(client, spot.item())) continue;
            Target target = placement(client, spot, player, eyes);
            if (target != null) return target;
        }
        return null;
    }

    private static boolean structureNeeded(Minecraft client, Spot spot) {
        var state = client.level.getBlockState(spot.position());
        if (!state.canBeReplaced()) return false;
        return !(spot.item() instanceof BlockItem block) || spot.item() == Items.COBWEB
                || client.level.isUnobstructed(block.getBlock().defaultBlockState(), spot.position(), CollisionContext.empty());
    }

    private static Item expectedItem(Stage stage) {
        return switch (stage) {
            case EQUIP_LAVA, LAVA_FEET, VERIFY_LAVA_FEET -> Items.LAVA_BUCKET;
            case EQUIP_WATER, WATER, VERIFY_WATER -> Items.WATER_BUCKET;
            default -> null;
        };
    }

    private static boolean needed(Minecraft client, Spot spot) {
        var level = client.level;
        var state = level.getBlockState(spot.position());
        if (!state.canBeReplaced()) return false;
        if (spot.kind() == Kind.LAVA && lavaSource(level, spot.position())) return false;
        if (spot.kind() == Kind.WATER) {
            if (spot.column() == null || !lavaSource(level, spot.column())
                    || !lavaSource(level, spot.column().above())) return false;
            var fluid = level.getFluidState(spot.position());
            if (fluid.isSource() && fluid.is(FluidTags.WATER)) return false;
        }
        if (spot.kind() == Kind.WALL && spot.column() != null
                && (!obsidian(level, spot.column()) || !obsidian(level, spot.column().above()))) {
            return false;
        }
        return !(spot.item() instanceof BlockItem block) || spot.item() == Items.COBWEB
                || level.isUnobstructed(block.getBlock().defaultBlockState(), spot.position(), CollisionContext.empty());
    }

    private Target placement(Minecraft client, Spot spot, Player player, Vec3 eyes) {
        double reach = client.player.blockInteractionRange();
        BlockPos pos = spot.position();
        for (var direction : Direction.values()) {
            var support = pos.relative(direction);
            var state = client.level.getBlockState(support);
            if (state.canBeReplaced() || state.getShape(client.level, support).isEmpty()) continue;
            var aim = Vec3.atCenterOf(pos).add(direction.getStepX() * 0.5, direction.getStepY() * 0.5, direction.getStepZ() * 0.5);
            if (eyes.distanceTo(aim) > reach) continue;
            var hit = trace(client, eyes, aim.subtract(eyes).normalize(), support);
            if (hit != null && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(support)
                    && hit.getBlockPos().relative(hit.getDirection()).equals(pos)) {
                return new Target(pos.immutable(), hit, hit.getLocation(), spot.item(), player, spot);
            }
        }
        return null;
    }

    private boolean validTarget(Minecraft client, Target target) {
        if (target.player() == null || client.player == null || client.level == null) return false;
        if (autoObsidian.get()) {
            if (stage == Stage.IDLE || lockedTarget(client) == null) return false;
            if (!target.player().getUUID().equals(stageTargetId)) return false;
            // Stage verification owns the fluid state checks; needed() can stall on stale client state.
            Item expected = expectedItem(stage);
            if (expected != null && target.item() != expected) return false;
        } else {
            if (!usable(client, target.player()) || !inReach(client, target.player())) return false;
            if (!needed(client, target.spot())) return false;
        }
        var eyes = client.player.getEyePosition();
        return matches(target, trace(client, eyes, RotationUtils.lookAt(eyes, target.aim()).direction(), target.hit().getBlockPos()));
    }

    private BlockHitResult trace(Minecraft client, Vec3 eyes, Vec3 direction, BlockPos support) {
        double reach = client.player.blockInteractionRange();
        Vec3 end = eyes.add(direction.scale(reach));
        if (raycast.target()) return RotationRaycast.block(eyes, end, support);
        return client.level.clip(new ClipContext(eyes, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, client.player));
    }

    private boolean matches(Target target, BlockHitResult hit) {
        return hit != null && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(target.hit().getBlockPos())
                && hit.getDirection() == target.hit().getDirection();
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 210)
    private void onPreTick(PreTickEvent event) {
        tickSwap(event.client());
    }

    @EventHandler(priority = 30)
    private void onManualUse(ManualUseEvent event) {
        if (!allowManualUse(event.client())) event.cancel();
    }

    @EventHandler(priority = 30)
    private void onTickBoundary(TickBoundaryEvent event) {
        afterTickBoundary();
    }

    @EventHandler(priority = 70)
    private void onInput(InputEvent event) {
        event.input(prepareInput(event.client(), event.input()));
    }
}
