package dev.saturnclient.systems.bots;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.bots.BotSupplies.Need;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.rotation.MoveFix;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationRaycast;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ShulkerBoxMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Restocks from a shulker box: puts it down, opens it, takes what the bot needs, breaks it and picks it up again.
 * The game has no way to open a shulker box while it is still an item, so it has to be placed.
 */
final class BotRegear {
    private static final int ROTATION_PRIORITY = 8;
    private static final float TOLERANCE = 3;
    private static final int REACH = 2;
    private static final int PLACE_TICKS = 20;
    private static final int OPEN_TICKS = 50;
    private static final int LOOT_TICKS = 160;
    private static final int BREAK_TICKS = 140;
    private static final int COLLECT_TICKS = 100;
    private static final int CONTENTS_TICKS = 4;
    private static final int CLICK_TICKS = 2;
    private static final int RETRY_TICKS = 12;
    private static final int BOX_SLOTS = 27;
    private static final int PAUSE_TICKS = 100;
    private static final int FAILURE_PAUSE_TICKS = 600;

    private enum Step { IDLE, PLACE, OPEN, LOOT, BREAK, COLLECT }

    private Step step = Step.IDLE;
    private List<Need> needs = List.of();
    private BlockPos box;
    private int stepAge;
    private int taken;
    private int shulkers;
    private int originalSlot;
    private int pausedUntil;
    private boolean mining;

    boolean busy() {
        return step != Step.IDLE;
    }

    boolean ready(Minecraft client) {
        int left = pausedUntil - client.player.tickCount;
        return !busy() && (left <= 0 || left > FAILURE_PAUSE_TICKS);
    }

    String status() {
        return switch (step) {
            case PLACE -> "putting the shulker down";
            case OPEN -> "opening the shulker";
            case LOOT -> "taking supplies (" + taken + ")";
            case BREAK -> "breaking the shulker";
            case COLLECT -> "picking the shulker up";
            case IDLE -> "";
        };
    }

    boolean begin(Minecraft client, int slot, List<Need> needs) {
        var player = client.player;
        var inventory = player.getInventory();
        if (busy() || SlotSelection.isOwned() || player.isUsingItem() || player.isHandsBusy()
                || player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()) return false;
        box = spot(client);
        // The shulker frees one slot when placed and needs one again when picked up.
        if (box == null || BotSupplies.empty(inventory, 0, inventory.getNonEquipmentItems().size()) < 1) {
            pausedUntil = player.tickCount + PAUSE_TICKS;
            return false;
        }
        int hand = slot;
        if (!Inventory.isHotbarSlot(slot)) {
            hand = BotSupplies.freeSlot(inventory, needs, -1);
            if (hand < 0) hand = inventory.getSelectedSlot();
            if (!InventoryUtils.swapPlayerInventoryItem(client, slot, hand)) return false;
        }
        if (!SlotSelection.begin(this, inventory)) return false;
        this.needs = needs;
        originalSlot = inventory.getSelectedSlot();
        shulkers = shulkers(inventory);
        taken = 0;
        SlotSelection.select(this, inventory, hand);
        SlotSelection.syncCarriedItem(client);
        enter(Step.PLACE);
        return true;
    }

    private void enter(Step next) {
        step = next;
        stepAge = 0;
    }

    /** Aims, clicks through the open box and keeps the time limits. {@code hurry} stops the looting early. */
    void tick(Minecraft client, boolean hurry) {
        if (!busy()) return;
        stepAge++;
        switch (step) {
            case PLACE -> {
                if (stepAge > PLACE_TICKS) fail(client, "could not put the shulker down here");
                else aim(client, floorPoint(box));
            }
            case OPEN -> {
                if (client.player.containerMenu instanceof ShulkerBoxMenu) {
                    enter(Step.LOOT);
                } else if (!placed(client) && stepAge > PLACE_TICKS) {
                    fail(client, "the server did not accept the shulker here");
                } else if (stepAge > OPEN_TICKS) {
                    enter(Step.BREAK);
                } else {
                    aim(client, Vec3.atCenterOf(box));
                }
            }
            case LOOT -> loot(client, hurry);
            case BREAK -> {
                if (!placed(client)) {
                    mine(client, false);
                    enter(Step.COLLECT);
                } else if (stepAge > BREAK_TICKS) {
                    fail(client, "could not break the shulker, it is still at " + box.toShortString());
                } else {
                    aim(client, Vec3.atCenterOf(box));
                }
            }
            case COLLECT -> {
                if (shulkers(client.player.getInventory()) >= shulkers) finish(client, taken > 0 ? PAUSE_TICKS : FAILURE_PAUSE_TICKS);
                else if (stepAge > COLLECT_TICKS) fail(client, "did not get the shulker back, look around " + box.toShortString());
            }
            case IDLE -> {
            }
        }
    }

    /** Clicks in the world, using the rotation the server already knows about. */
    void tickInput(Minecraft client) {
        if (!busy()) return;
        var player = client.player;
        if (!SlotSelection.owns(this, player.getInventory())) {
            fail(client, "something else took over the hotbar");
            return;
        }
        BlockHitResult hit = client.hitResult instanceof BlockHitResult block && block.getType() == HitResult.Type.BLOCK ? block : null;
        switch (step) {
            case PLACE -> {
                if (!BotSupplies.shulker(player.getMainHandItem())) {
                    fail(client, "the shulker is not in the hand");
                } else if (hit != null && hit.getBlockPos().equals(box.below()) && hit.getDirection() == Direction.UP
                        && facing(client, floorPoint(box)) && click(client, hit)) {
                    enter(Step.OPEN);
                }
            }
            case OPEN -> {
                if (placed(client) && stepAge % RETRY_TICKS == 2 && hit != null && hit.getBlockPos().equals(box)) click(client, hit);
            }
            case BREAK -> {
                pickTool(client);
                mine(client, hit != null && hit.getBlockPos().equals(box));
            }
            default -> {
            }
        }
    }

    private void loot(Minecraft client, boolean hurry) {
        var player = client.player;
        if (!(player.containerMenu instanceof ShulkerBoxMenu menu)) {
            enter(Step.BREAK);
            return;
        }
        if (stepAge < CONTENTS_TICKS) return;
        if (stepAge % CLICK_TICKS != 0 && !hurry && stepAge <= LOOT_TICKS) return;
        int slot = hurry || stepAge > LOOT_TICKS ? -1 : next(client, menu);
        if (slot >= 0) {
            client.gameMode.handleContainerInput(menu.containerId, slot, 0, ContainerInput.QUICK_MOVE, player);
            taken++;
            return;
        }
        player.closeContainer();
        enter(Step.BREAK);
    }

    /** Box slot of the item the bot is shortest of, or -1 when it has enough or no room is left. */
    private int next(Minecraft client, ShulkerBoxMenu menu) {
        var inventory = client.player.getInventory();
        if (BotSupplies.empty(inventory, 0, inventory.getNonEquipmentItems().size()) < 2) return -1;
        int best = -1;
        double lowest = 1;
        for (Need need : needs) {
            if (need.want() == 0) continue;
            double filled = (double) BotSupplies.stacks(inventory, need) / need.want();
            if (filled >= lowest) continue;
            for (int slot = 0; slot < BOX_SLOTS; slot++) {
                if (!need.matches(menu.slots.get(slot).getItem())) continue;
                best = slot;
                lowest = filled;
                break;
            }
        }
        return best;
    }

    /** Where to walk to pick the box up, or null. */
    Vec3 goal(Minecraft client) {
        if (step != Step.COLLECT) return null;
        ItemEntity nearest = null;
        for (var item : client.level.getEntitiesOfClass(ItemEntity.class, new AABB(box).inflate(6),
                entity -> BotSupplies.shulker(entity.getItem()))) {
            if (nearest == null || client.player.distanceToSqr(item) < client.player.distanceToSqr(nearest)) nearest = item;
        }
        return nearest == null ? null : nearest.position();
    }

    void stop(Minecraft client) {
        if (!busy()) return;
        if (client.player != null && client.player.containerMenu instanceof ShulkerBoxMenu) client.player.closeContainer();
        if (step != Step.PLACE && client.player != null && client.level != null && placed(client)) {
            tell(client, "Bot stopped while regearing. The shulker is still at " + box.toShortString() + ".");
        }
        finish(client, 0);
    }

    private void fail(Minecraft client, String reason) {
        tell(client, "Regear stopped: " + reason + ".");
        if (client.player.containerMenu instanceof ShulkerBoxMenu) client.player.closeContainer();
        finish(client, FAILURE_PAUSE_TICKS);
    }

    private void finish(Minecraft client, int pause) {
        mine(client, false);
        step = Step.IDLE;
        needs = List.of();
        if (client.player == null) {
            SlotSelection.complete(this, -1);
            return;
        }
        pausedUntil = client.player.tickCount + pause;
        boolean restore = SlotSelection.owns(this, client.player.getInventory());
        SlotSelection.complete(this, restore ? originalSlot : -1);
        if (restore) SlotSelection.syncCarriedItem(client);
    }

    void reset() {
        pausedUntil = 0;
    }

    private static void tell(Minecraft client, String text) {
        if (client.player != null) client.player.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.YELLOW));
    }

    private boolean placed(Minecraft client) {
        return client.level.getBlockState(box).getBlock() instanceof ShulkerBoxBlock;
    }

    private static int shulkers(Inventory inventory) {
        int count = 0;
        for (var stack : inventory.getNonEquipmentItems()) if (BotSupplies.shulker(stack)) count += stack.getCount();
        return count;
    }

    private static boolean click(Minecraft client, BlockHitResult hit) {
        var player = client.player;
        var animation = player.getMainHandItem().getInteractAnimation();
        if (!(client.gameMode.useItemOn(player, InteractionHand.MAIN_HAND, hit) instanceof InteractionResult.Success success)) return false;
        if (success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
            player.swing(InteractionHand.MAIN_HAND, animation, false);
        }
        return true;
    }

    /** Holds the attack key: the game itself resets block breaking in every tick the key is up. */
    private void mine(Minecraft client, boolean down) {
        if (down || mining) client.options.keyAttack.setDown(down);
        mining = down;
    }

    /** A pickaxe if there is one; never a spear, which cannot break blocks. */
    private void pickTool(Minecraft client) {
        var inventory = client.player.getInventory();
        int slot = InventoryUtils.findHotbar(inventory, stack -> stack.is(ItemTags.PICKAXES));
        if (slot < 0 && breaksBlocks(inventory.getSelectedItem())) return;
        if (slot < 0) slot = InventoryUtils.findHotbar(inventory, BotRegear::breaksBlocks);
        if (slot < 0 || slot == inventory.getSelectedSlot()) return;
        SlotSelection.select(this, inventory, slot);
        SlotSelection.syncCarriedItem(client);
    }

    private static boolean breaksBlocks(ItemStack stack) {
        return !stack.has(DataComponents.KINETIC_WEAPON) && !stack.has(DataComponents.PIERCING_WEAPON);
    }

    private static void aim(Minecraft client, Vec3 point) {
        SaturnClient.ROTATIONS.requestExact(RotationUtils.lookAt(client.player.getEyePosition(), point), ROTATION_PRIORITY, MoveFix.SILENT);
    }

    private static boolean facing(Minecraft client, Vec3 point) {
        Rotation sent = SaturnClient.ROTATIONS.serverRotation();
        Rotation wanted = RotationUtils.lookAt(client.player.getEyePosition(), point);
        return sent != null && Math.abs(sent.pitch() - wanted.pitch()) <= TOLERANCE
                && Math.abs(RotationUtils.yawDifference(sent.yaw(), wanted.yaw())) <= TOLERANCE;
    }

    private static Vec3 floorPoint(BlockPos cell) {
        return Vec3.atBottomCenterOf(cell);
    }

    /** Nearest free cell beside the player with solid ground below and room for the lid above. */
    private static BlockPos spot(Minecraft client) {
        var player = client.player;
        var level = client.level;
        BlockPos feet = player.blockPosition();
        AABB body = player.getBoundingBox().inflate(0.1);
        BlockPos best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (BlockPos cell : BlockPos.betweenClosed(feet.offset(-REACH, -1, -REACH), feet.offset(REACH, 1, REACH))) {
            double distance = player.getEyePosition().distanceToSqr(floorPoint(cell));
            BlockPos floor = cell.below();
            var ground = level.getBlockState(floor);
            if (distance >= bestDistance || !level.getBlockState(cell).isAir() || !BotNavigator.empty(level, cell.above())
                    || !ground.isFaceSturdy(level, floor, Direction.UP) || ground.hasBlockEntity()
                    || ground.getMenuProvider(level, floor) != null) continue;
            AABB space = new AABB(cell);
            if (space.intersects(body) || !level.getEntities(player, space).isEmpty()) continue;
            var hit = RotationRaycast.blocks(RotationUtils.lookAt(player.getEyePosition(), floorPoint(cell)),
                    player.blockInteractionRange(), ClipContext.Fluid.NONE);
            if (hit == null || hit.getType() != HitResult.Type.BLOCK || !hit.getBlockPos().equals(floor)
                    || hit.getDirection() != Direction.UP) continue;
            best = cell.immutable();
            bestDistance = distance;
        }
        return best;
    }
}
