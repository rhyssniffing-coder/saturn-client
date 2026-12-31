package dev.saturnclient.systems.utility;

import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.systems.utility.WorkWalker.Going;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** A bot that brings things home: picks up what it wants from the ground and puts it into one chest. */
abstract class GatherBotModule extends WorkBotModule {
    private static final int ITEM_TICKS = 40;
    private static final int FORGET_TICKS = 1200;
    /** Once there is nothing else to do, this much is worth a walk to the chest. */
    private static final int WORTH_STORING = 16;

    private final String store;
    private final WorkChest box = new WorkChest(this);
    protected BlockPos home;
    private BlockPos chest;
    private boolean choosing;
    private boolean storing;
    private boolean full;
    private final Set<Integer> own = new HashSet<>();
    private final Map<Integer, Integer> ignored = new HashMap<>();
    private int drop = -1;
    private int dropSince;
    private double dropAway;

    GatherBotModule(String name, String description, String store) {
        super(name, description);
        this.store = store;
        addSetting(new ActionSetting("Pick the chest", this::pickChest));
    }

    private void pickChest() {
        setEnabled(false);
        WorkStore.place(store);
        setEnabled(true);
        closeMenu();
    }

    /** Something this bot is here to bring home. */
    protected abstract boolean goods(ItemStack stack);

    /** How many of an item stay in the inventory, for planting. */
    protected int keep(ItemStack stack) {
        return 0;
    }

    @Override
    protected void started(Minecraft client) {
        home = player.blockPosition();
        int[] saved = WorkStore.place(store, 3);
        chest = saved == null ? null : new BlockPos(saved[0], saved[1], saved[2]);
        choosing = saved == null && WorkStore.place(store, 1) == null;
        storing = full = false;
        drop = -1;
        ignored.clear();
        box.reset();
        // What is carried already belongs to the player and is not put away.
        own.clear();
        var items = player.getInventory().getNonEquipmentItems();
        for (int slot = 0; slot < items.size(); slot++) if (goods(items.get(slot))) own.add(slot);
    }

    @Override
    protected void stopped(Minecraft client) {
        box.close(client);
    }

    @Override
    protected boolean choosing() {
        return choosing;
    }

    @Override
    protected boolean worksIn(Minecraft client) {
        return box.worksIn(client);
    }

    @Override
    protected void leftClick(Minecraft client) {
        // Remembered too, so it does not ask again next time.
        WorkStore.place(store, 0);
        choosing = false;
    }

    @Override
    protected void chose(Minecraft client, BlockHitResult block) {
        if (block == null || !WorkChest.chest(level.getBlockState(block.getBlockPos()))) return;
        chest = block.getBlockPos();
        WorkStore.place(store, chest.getX(), chest.getY(), chest.getZ());
        choosing = false;
    }

    /** Asks for the chest first. Returns true while the player is choosing. */
    protected final boolean asks() {
        if (!choosing) return false;
        hint("Right-click the chest for the harvest, left-click to keep it on you");
        say("Pick the chest", "right-click a chest or barrel");
        return true;
    }

    // ------------------------------------------------------------------ the chest

    /** An inventory slot with something for the chest, or -1. */
    private int loose() {
        var kept = new HashMap<Item, Integer>();
        var items = player.getInventory().getNonEquipmentItems();
        for (int slot = 0; slot < items.size(); slot++) {
            ItemStack stack = items.get(slot);
            if (!goods(stack)) continue;
            int before = kept.getOrDefault(stack.getItem(), 0);
            kept.put(stack.getItem(), before + stack.getCount());
            if (!own.contains(slot) && before >= keep(stack)) return slot;
        }
        return -1;
    }

    private int looseCount() {
        var kept = new HashMap<Item, Integer>();
        int count = 0;
        var items = player.getInventory().getNonEquipmentItems();
        for (int slot = 0; slot < items.size(); slot++) {
            ItemStack stack = items.get(slot);
            if (!goods(stack)) continue;
            int before = kept.merge(stack.getItem(), stack.getCount(), Integer::sum) - stack.getCount();
            if (!own.contains(slot) && before >= keep(stack)) count += stack.getCount();
        }
        return count;
    }

    /** Brings the goods to the chest when it is time to. Returns true while that keeps the bot busy. */
    protected final boolean store(Minecraft client, boolean idle) {
        if (chest == null || full) {
            if (emptySlots() > 0) return false;
            finish(chest == null ? "stopped because the inventory is full. Pick a chest for the harvest." : "stopped because the chest and the inventory are full.", false);
            return true;
        }
        if (!storing) {
            storing = emptySlots() <= 1 && loose() >= 0 || idle && looseCount() >= WORTH_STORING;
            if (!storing) {
                if (emptySlots() > 0) return false;
                finish("stopped because the inventory is full of other things.", false);
                return true;
            }
        }
        say("Storing the harvest", box.worksIn(client) ? "" : "going to the chest");
        switch (box.visit(client, chest)) {
            case BUSY -> {
            }
            case LOST -> finish("stopped because it cannot open the chest.", false);
            case OPEN -> {
                int slot = loose(), place = slot < 0 ? -1 : box.slot(slot);
                if (place < 0) {
                    box.close(client);
                    storing = false;
                    return true;
                }
                int count = player.getInventory().getItem(slot).getCount();
                box.click(client, place, ContainerInput.QUICK_MOVE);
                if (player.getInventory().getItem(slot).getCount() == count) {
                    full = true;
                    storing = false;
                    tell("the chest is full. It goes on until the inventory is full too.", false);
                    box.close(client);
                }
            }
        }
        return true;
    }

    // ------------------------------------------------------------------ the ground

    /** Walks to the closest dropped item within {@code range}. Returns false when there is none. */
    protected final boolean collect(Minecraft client, double range, WorkWalker.Rules rules) {
        ignored.values().removeIf(until -> until < age);
        Entity item = drop < 0 ? null : level.getEntity(drop);
        if (!(item instanceof ItemEntity) || !item.isAlive() || ignored.containsKey(drop)) {
            item = null;
            double best = range * range;
            for (ItemEntity other : level.getEntitiesOfClass(ItemEntity.class, new AABB(player.blockPosition()).inflate(range))) {
                if (ignored.containsKey(other.getId()) || !goods(other.getItem()) || !fits(other.getItem())
                        || WorkBlocks.harmful(level.getBlockState(other.blockPosition()))) continue;
                double distance = other.distanceToSqr(player);
                if (distance < best) {
                    best = distance;
                    item = other;
                }
            }
            if (item == null) {
                drop = -1;
                return false;
            }
            drop = item.getId();
            dropSince = age;
            dropAway = Double.MAX_VALUE;
        }
        double away = item.distanceToSqr(player);
        if (away < dropAway - .2) {
            dropAway = away;
            dropSince = age;
        }
        say("Picking up", ((ItemEntity) item).getItem().getHoverName().getString());
        Going going = walker.go(client, "drop" + drop, at(item.position(), 1), rules);
        if (going == Going.ARRIVED) walker.drift(player, item.position());
        if (going == Going.STUCK || age - dropSince > ITEM_TICKS) ignored.put(drop, age + FORGET_TICKS);
        return true;
    }

    @Override
    protected void overlay(WorkRenderer renderer) {
        if (active() != this) return;
        if (choosing) {
            BlockHitResult hit = pointed(Minecraft.getInstance());
            if (hit != null && WorkChest.chest(level.getBlockState(hit.getBlockPos()))) renderer.block(hit.getBlockPos(), WorkRenderer.accent());
        } else if (chest != null) {
            renderer.box(new AABB(chest).inflate(.003), WorkRenderer.accent(), 0);
        }
    }
}
