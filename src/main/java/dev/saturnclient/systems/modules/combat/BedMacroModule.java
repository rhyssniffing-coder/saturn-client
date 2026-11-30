package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.events.TickBoundaryEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.MillisecondsSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.combat.CombatCone;
import dev.saturnclient.utils.combat.CombatLabState;
import dev.saturnclient.utils.combat.TargetFinder;
import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.rotation.RotationRaycast;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.attribute.BedRule;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Conservative bed chain with anti-suicide checks and explicit same-tick or
 * next-tick timing separation. Full-world first-block raycast validation is
 * used before placing or breaking. Local beta logic for reducing mechanical
 * mismatches; no bypass is claimed.
 */
public final class BedMacroModule extends Module {
    private final IntSetting range = addSetting(new IntSetting("Range", 4, 1, 6));
    private final IntSetting fov = addSetting(new IntSetting("FOV", 180, 0, 360));
    private final IntSetting selfDistance = addSetting(new IntSetting("Self distance", 4, 2, 8));
    private final IntSetting targetDistance = addSetting(new IntSetting("Target distance", 2, 1, 4));
    private final IntSetting minHealth = addSetting(new IntSetting("Min health", 8, 1, 20) {
        @Override
        protected String formatValue(int value) {
            return value + " hearts";
        }
    });
    private final BooleanSetting requireAirAbove = addSetting(new BooleanSetting("Require air above", true));
    private final ModeSetting timing = addSetting(new ModeSetting("Timing", "Next tick", "Next tick", "Same tick"));
    private final IntSetting switchDelay = addSetting(new IntSetting("Switch delay", 1, 0, 10));
    private final MillisecondsSetting cooldown = addSetting(new MillisecondsSetting("Cooldown", 1000, 0, 5000));

    private enum Phase {
        IDLE, PLACE, BREAK
    }

    private record Plan(BlockPos position, BlockHitResult support, Vec3 aim, Player target) {
    }

    private Phase phase = Phase.IDLE;
    private Plan plan;
    private Player target;
    private LocalPlayer swappedPlayer;
    private int originalSlot = -1;
    private int bedSlot = -1;
    private long ticks;
    private long tickBoundary;
    private long switchTick;
    private long breakAtTick;
    private long breakDeadline;
    private long nextStartTick;
    private long restoreBoundary = -1;
    private Direction breakingDirection;
    private boolean breaking;
    private boolean restorePending;

    public BedMacroModule() {
        super("Bed Macro", "Places and breaks a bed with anti-suicide checks and tick separation, reducing mechanical mismatches; no bypass claimed.", Category.COMBAT);
    }

    @Override
    protected void onDisable() {
        stopBreaking();
        restore(Minecraft.getInstance());
        clearChain();
        SaturnClient.ROTATIONS.clear();
    }

    @Override
    public long delayRemaining() {
        if (!isEnabled() || phase != Phase.IDLE || ticks >= nextStartTick) return -1;
        return (nextStartTick - ticks) * 50L;
    }

    @Override
    public long delayLimit() {
        return cooldown.get();
    }

    @Override
    public void tick(Minecraft client) {
        if (!isEnabled() || !active(client) || !safe(client)) {
            if (phase != Phase.IDLE) reset(client);
            return;
        }
        if (phase == Phase.IDLE && !restorePending && ticks >= nextStartTick) {
            begin(client);
        }
    }

    @Override
    public void tickInput(Minecraft client) {
        if (!isEnabled() || !active(client) || !safe(client)
                || SlotSelection.isOwned() && !ownsSelection(client)) {
            if (phase != Phase.IDLE) reset(client);
            return;
        }
        if (phase == Phase.PLACE) {
            place(client);
            return;
        }
        if (phase == Phase.BREAK) {
            breakBed(client);
        }
    }

    private void begin(Minecraft client) {
        var player = client.player;
        var inventory = player.getInventory();
        int bed = InventoryUtils.findHotbar(inventory, stack -> stack.is(ItemTags.BEDS));
        if (bed < 0 || !SlotSelection.begin(this, inventory)) {
            return;
        }
        var found = findPlan(client);
        if (found == null) {
            SlotSelection.complete(this, -1);
            return;
        }
        plan = found;
        target = found.target();
        swappedPlayer = player;
        originalSlot = inventory.getSelectedSlot();
        bedSlot = bed;
        phase = Phase.PLACE;
        switchTick = -1;
        SaturnClient.TARGETS.report(target);
        CombatLabState.report("Bed plan", CombatLabState.Phase.SEARCH,
                target.getName().getString(), originalSlot, "owned");
        requestAim(client, plan.aim());
    }

    private Plan findPlan(Minecraft client) {
        var player = client.player;
        var eyes = player.getEyePosition();
        Plan best = null;
        Player bestTarget = null;
        double bestScore = Double.POSITIVE_INFINITY;
        for (var enemy : client.level.players()) {
            if (!Targets.attackable(client, enemy) || !TargetFinder.eligible(client, enemy, false)) {
                continue;
            }
            var point = AttackUtils.aimPoint(enemy, eyes, false, 0);
            if (!CombatCone.contains(eyes, player.getYRot(), point, fov.get())) {
                continue;
            }
            var feet = BlockPos.containing(enemy.position());
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        var candidate = placement(client, feet.offset(dx, dy, dz), enemy);
                        if (candidate == null) {
                            continue;
                        }
                        double score = Vec3.atCenterOf(candidate.position()).distanceToSqr(enemy.position());
                        if (score < bestScore) {
                            best = candidate;
                            bestTarget = enemy;
                            bestScore = score;
                        }
                    }
                }
            }
        }
        return bestTarget == null ? null : new Plan(best.position(), best.support(), best.aim(), bestTarget);
    }

    private Plan placement(Minecraft client, BlockPos pos, Player enemy) {
        var player = client.player;
        var state = client.level.getBlockState(pos);
        if (!player.isWithinBlockInteractionRange(pos, 0) || !state.canBeReplaced()
                || new AABB(pos).intersects(player.getBoundingBox().inflate(0.5))) {
            return null;
        }
        Vec3 center = Vec3.atCenterOf(pos);
        if (center.distanceTo(player.position()) < selfDistance.get()
                || center.distanceTo(enemy.position()) > targetDistance.get()) {
            return null;
        }
        if (requireAirAbove.get()) {
            var above = client.level.getBlockState(pos.above());
            var higher = client.level.getBlockState(pos.above(2));
            if (!above.canBeReplaced() || !higher.canBeReplaced()) {
                return null;
            }
        }
        for (var direction : Direction.values()) {
            var support = pos.relative(direction);
            var supportState = client.level.getBlockState(support);
            if (supportState.canBeReplaced() || supportState.getShape(client.level, support).isEmpty()) {
                continue;
            }
            var aim = center.add(direction.getStepX() * 0.5, direction.getStepY() * 0.5,
                    direction.getStepZ() * 0.5);
            var rotation = RotationUtils.lookAt(player.getEyePosition(), aim);
            var hit = RotationRaycast.blocks(rotation, player.blockInteractionRange(), ClipContext.Fluid.NONE);
            if (!matchesSupport(hit, support, direction.getOpposite(), pos)) {
                continue;
            }
            return new Plan(pos.immutable(), hit, hit.getLocation(), enemy);
        }
        return null;
    }

    private void place(Minecraft client) {
        if (!ensureBedSlot(client) || !safe(client)) {
            reset(client);
            return;
        }
        if (switchTick >= 0 && ticks - switchTick < switchDelay.get()) {
            return;
        }
        var player = client.player;
        var rotation = SaturnClient.ROTATIONS.packetRotation();
        if (rotation == null) {
            return;
        }
        var hit = RotationRaycast.blocks(rotation, player.blockInteractionRange(), ClipContext.Fluid.NONE);
        if (!matchesSupport(hit, plan.support().getBlockPos(), plan.support().getDirection(), plan.position())) {
            reset(client);
            return;
        }
        var stack = player.getMainHandItem();
        int count = stack.getCount();
        var animation = stack.getInteractAnimation();
        var result = client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit);
        if (result instanceof InteractionResult.Success success
                && success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
            player.swing(InteractionHand.MAIN_HAND, animation, false);
            if (!stack.isEmpty() && (stack.getCount() != count || player.hasInfiniteMaterials())) {
                player.itemUsed(InteractionHand.MAIN_HAND);
            }
        }
        phase = Phase.BREAK;
        breaking = false;
        breakAtTick = timing.get().equals("Same tick") ? ticks : ticks + 1;
        restoreBoundary = tickBoundary;
        restorePending = true;
        CombatLabState.report("Bed placed", CombatLabState.Phase.PLACE,
                target == null ? "-" : target.getName().getString(), bedSlot, "deferred");
    }

    private void breakBed(Minecraft client) {
        if (!ownsSelection(client) || client.player.getInventory().getSelectedSlot() != bedSlot) {
            reset(client);
            return;
        }
        if (ticks < breakAtTick) {
            return;
        }
        var state = client.level.getBlockState(plan.position());
        if (!(state.getBlock() instanceof BedBlock)) {
            reset(client, true);
            return;
        }
        var rotation = SaturnClient.ROTATIONS.packetRotation();
        if (rotation == null) {
            return;
        }
        var hit = RotationRaycast.blocks(rotation, client.player.blockInteractionRange(), ClipContext.Fluid.NONE);
        if (!matchesBed(hit, plan.position())) {
            reset(client, true);
            return;
        }
        if (!breaking) {
            client.gameMode.startDestroyBlock(plan.position(), hit.getDirection());
            breakingDirection = hit.getDirection();
            breaking = true;
            breakDeadline = ticks + 12;
            CombatLabState.report("Bed break", CombatLabState.Phase.BREAK,
                    target == null ? "-" : target.getName().getString(), bedSlot, "deferred");
            return;
        }
        if (ticks >= breakDeadline || !(client.level.getBlockState(plan.position()).getBlock() instanceof BedBlock)) {
            reset(client, true);
            return;
        }
        client.gameMode.continueDestroyBlock(plan.position(), breakingDirection);
    }

    private boolean ensureBedSlot(Minecraft client) {
        if (!ownsSelection(client)) {
            return false;
        }
        var inventory = client.player.getInventory();
        int bed = InventoryUtils.findHotbar(inventory, stack -> stack.is(ItemTags.BEDS));
        if (bed < 0) {
            return false;
        }
        bedSlot = bed;
        if (inventory.getSelectedSlot() != bed) {
            SlotSelection.select(this, inventory, bed);
            SlotSelection.syncCarriedItem(client);
            switchTick = ticks;
        }
        return inventory.getSelectedSlot() == bed && SlotSelection.owns(this, inventory);
    }

    private static boolean matchesSupport(BlockHitResult hit, BlockPos support, Direction direction, BlockPos placed) {
        return hit != null && hit.getType() == HitResult.Type.BLOCK
                && hit.getBlockPos().equals(support) && hit.getDirection() == direction
                && support.relative(hit.getDirection()).equals(placed);
    }

    private static boolean matchesBed(BlockHitResult hit, BlockPos bed) {
        return hit != null && hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(bed);
    }

    private void requestAim(Minecraft client, Vec3 aim) {
        var rotation = RotationUtils.lookAt(client.player.getEyePosition(), aim);
        SaturnClient.ROTATIONS.requestSilent(rotation, 180, 9);
    }

    private boolean safe(Minecraft client) {
        var player = client.player;
        if (player.getHealth() < minHealth.get() * 2f || player.isInLiquid()) {
            return false;
        }
        // MC 26.3 replaced DimensionType.bedWorks() with the BED_RULE environment attribute.
        BedRule rule = client.level.dimensionType().attributes()
                .applyModifier(EnvironmentAttributes.BED_RULE, EnvironmentAttributes.BED_RULE.defaultValue());
        return !rule.destroyOnUse();
    }

    private boolean ownsSelection(Minecraft client) {
        return swappedPlayer != null && client.player == swappedPlayer && client.level == swappedPlayer.level()
                && SlotSelection.owns(this, swappedPlayer.getInventory());
    }

    private void stopBreaking() {
        if (breaking && Minecraft.getInstance().gameMode != null) {
            Minecraft.getInstance().gameMode.stopDestroyBlock();
        }
        breaking = false;
        breakingDirection = null;
    }

    private void restore(Minecraft client) {
        if (client.player != null && client.level != null && SlotSelection.owns(this, client.player.getInventory())) {
            SlotSelection.complete(this, originalSlot);
            SlotSelection.syncCarriedItem(client);
            CombatLabState.report("Slot restored", CombatLabState.Phase.RESTORE, "-", originalSlot, "free");
        }
        swappedPlayer = null;
        originalSlot = -1;
        bedSlot = -1;
        restorePending = false;
        restoreBoundary = -1;
        stopBreaking();
    }

    private void reset(Minecraft client) {
        reset(client, false);
    }

    private void reset(Minecraft client, boolean deferRestore) {
        if (deferRestore && originalSlot >= 0 && ownsSelection(client)) {
            restoreBoundary = tickBoundary;
            restorePending = true;
        } else {
            restore(client);
        }
        clearChain();
        nextStartTick = ticks + ticks(cooldown.get());
    }

    private void clearChain() {
        plan = null;
        target = null;
        phase = Phase.IDLE;
        switchTick = -1;
        breakAtTick = 0;
        breakDeadline = 0;
        breaking = false;
        breakingDirection = null;
        SaturnClient.ROTATIONS.clear();
    }

    private static boolean active(Minecraft client) {
        var player = client.player;
        return player != null && client.level != null && client.gameMode != null && player.isAlive()
                && !player.isSpectator() && !player.isHandsBusy() && Gameplay.canAct(client)
                && player.containerMenu == player.inventoryMenu;
    }

    private static int ticks(int milliseconds) {
        return Math.max(0, Math.round(milliseconds / 50f));
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 160)
    private void onPreTick(PreTickEvent event) {
        ticks++;
        CombatLabState.tick(ticks);
        if (isEnabled() && phase != Phase.IDLE && event.client().player != null && !active(event.client())) {
            reset(event.client());
        }
    }

    @EventHandler(priority = 70)
    private void onTickBoundary(TickBoundaryEvent event) {
        tickBoundary++;
        CombatLabState.boundary(tickBoundary);
        if (restorePending && tickBoundary > restoreBoundary) {
            restore(Minecraft.getInstance());
        }
    }
}
