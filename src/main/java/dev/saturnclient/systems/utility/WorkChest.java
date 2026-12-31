package dev.saturnclient.systems.utility;

import dev.saturnclient.systems.utility.WorkWalker.Going;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Walks to a chest or barrel, opens it and clicks in it at a pace the server follows. */
final class WorkChest {
    private static final int ANSWER_TICKS = 30;
    private static final int CLICK_PAUSE = 3;
    private static final int SETTLE = 6;
    private static final int TRIES = 3;
    private static final int PATIENCE = 20;
    private static final double CLOSE = 2.8;

    enum Visit { BUSY, OPEN, LOST }

    private final WorkBotModule bot;
    private BlockPos going;
    private boolean used;
    private boolean open;
    private int asked;
    private int tries;
    private int waits;
    private int pause;

    WorkChest(WorkBotModule bot) {
        this.bot = bot;
    }

    static boolean chest(BlockState state) {
        return state.getBlock() instanceof ChestBlock || state.getBlock() instanceof BarrelBlock;
    }

    /** Both halves of a large chest are one place. */
    static BlockPos whole(Minecraft client, BlockPos pos) {
        BlockState state = client.level.getBlockState(pos);
        if (!(state.getBlock() instanceof ChestBlock) || state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) return pos;
        BlockPos other = pos.relative(ChestBlock.getConnectedDirection(state));
        return pos.compareTo(other) <= 0 ? pos : other;
    }

    void reset() {
        going = null;
        used = open = false;
        asked = -1;
        tries = waits = pause = 0;
    }

    boolean worksIn(Minecraft client) {
        return open && client.gui.screen() instanceof AbstractContainerScreen<?>;
    }

    /** Goes there and opens it. Once it says OPEN, one click may follow. */
    Visit visit(Minecraft client, BlockPos pos) {
        if (!pos.equals(going)) {
            close(client);
            reset();
            going = pos;
        }
        if (worksIn(client)) {
            used = false;
            asked = -1;
            return pause-- > 0 ? Visit.BUSY : Visit.OPEN;
        }
        if (used && bot.hands.clicked()) {
            used = false;
            open = true;
            asked = bot.age;
            pause = SETTLE;
            return Visit.BUSY;
        }
        used = false;
        if (open) {
            if (bot.age - asked < ANSWER_TICKS) return Visit.BUSY;
            open = false;
            if (++tries >= TRIES) return Visit.LOST;
        }
        if (bot.level.hasChunkAt(pos) && !chest(bot.level.getBlockState(pos))) return Visit.LOST;
        AABB near = new AABB(pos).inflate(bot.player.blockInteractionRange() - .5);
        // Just around a corner it can be seen but hardly hit, so after a moment it goes closer.
        boolean closer = waits > PATIENCE;
        boolean there = near.contains(bot.player.getEyePosition()) && (!closer || Vec3.atCenterOf(pos).distanceTo(bot.player.getEyePosition()) < CLOSE);
        if (there && bot.hands.use(client, pos)) {
            used = true;
            return ++waits > ANSWER_TICKS * 4 ? Visit.LOST : Visit.BUSY;
        }
        WorkPath.Goal goal = bot.reaching(client, pos);
        Going way = bot.walker.go(client, "chest" + closer + pos.toShortString(), !closer ? goal : new WorkPath.Goal() {
            @Override
            public boolean reached(WorkPath.Cell cell) {
                return Vec3.atCenterOf(pos).distanceTo(bot.eyes(cell)) < CLOSE - .3 && goal.reached(cell);
            }

            @Override
            public double estimate(WorkPath.Cell cell) {
                return goal.estimate(cell);
            }
        }, WorkWalker.WALK_ONLY);
        if (way != Going.MOVING) waits++;
        return way == Going.STUCK && closer || waits > ANSWER_TICKS * 4 ? Visit.LOST : Visit.BUSY;
    }

    AbstractContainerMenu menu() {
        return bot.player.containerMenu;
    }

    /** Number of slots that belong to the chest; the player's own come after them. */
    int size() {
        return menu().slots.size() - Inventory.INVENTORY_SIZE;
    }

    /** Where an inventory slot is in the open menu. */
    int slot(int inventory) {
        var slots = menu().slots;
        for (int slot = size(); slot < slots.size(); slot++) {
            if (slots.get(slot).container == bot.player.getInventory() && slots.get(slot).getContainerSlot() == inventory) return slot;
        }
        return -1;
    }

    void click(Minecraft client, int slot, ContainerInput how) {
        client.gameMode.handleContainerInput(menu().containerId, slot, 0, how, bot.player);
        pause = CLICK_PAUSE;
    }

    void close(Minecraft client) {
        if (worksIn(client)) bot.player.closeContainer();
        open = used = false;
        going = null;
    }
}
