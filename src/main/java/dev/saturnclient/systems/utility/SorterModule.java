package dev.saturnclient.systems.utility;

import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/** Empties the chests the player calls messy into the chests around, each item to where its kind is kept. */
public final class SorterModule extends WorkBotModule {
    private static final String STORE = "messy-chests";
    private static final int MOST_MESSY = 32;

    private enum Stage { PICK, LOOK, TAKE, BRING }

    /** One chest and what is known to be in it. */
    private static final class Box {
        final BlockPos pos;
        final boolean messy;
        List<ItemStack> items;
        List<ItemStack> labels = List.of();

        Box(BlockPos pos, boolean messy) {
            this.pos = pos;
            this.messy = messy;
        }

        boolean empty() {
            return items.stream().allMatch(ItemStack::isEmpty);
        }

        int count(ItemStack like) {
            return items.stream().filter(stack -> stack.is(like.getItem())).mapToInt(ItemStack::getCount).sum();
        }

        /** How much of what is in here is of this kind, 0..1. */
        double share(ItemGroups group) {
            int all = 0, same = 0;
            for (ItemStack stack : items) {
                if (stack.isEmpty()) continue;
                all++;
                if (ItemGroups.of(stack) == group) same++;
            }
            return all == 0 ? 0 : same / (double) all;
        }

        boolean fits(ItemStack stack) {
            int left = stack.getCount();
            for (ItemStack there : items) {
                if (there.isEmpty()) return true;
                if (ItemStack.isSameItemSameComponents(there, stack)) left -= there.getMaxStackSize() - there.getCount();
                if (left <= 0) return true;
            }
            return false;
        }

        /** Notes down what is on its way here, so the next stacks know how much room is left. */
        void expect(ItemStack stack) {
            int left = stack.getCount();
            for (ItemStack there : items) {
                if (there.isEmpty() || !ItemStack.isSameItemSameComponents(there, stack)) continue;
                int more = Math.min(left, there.getMaxStackSize() - there.getCount());
                there.grow(more);
                left -= more;
            }
            for (int slot = 0; slot < items.size() && left > 0; slot++) {
                if (!items.get(slot).isEmpty()) continue;
                items.set(slot, stack.copyWithCount(left));
                left = 0;
            }
        }
    }

    private record Load(ItemStack stack, Box to, Box from) {
    }

    private final IntSetting range = addSetting(new IntSetting("Search range", 16, 4, 48));
    private final BooleanSetting pockets;
    private final WorkChest chest = new WorkChest(this);
    private final Set<BlockPos> messy = new LinkedHashSet<>();
    private final List<Box> boxes = new ArrayList<>();
    private final Map<Integer, Load> loads = new TreeMap<>();
    private final Set<BlockPos> done = new HashSet<>();
    private Stage stage = Stage.PICK;
    private BlockPos home;
    private Box current;
    private int taking = -1;
    private int moved;
    private int homeless;
    private int unreachable;

    public SorterModule() {
        super("Storage Sorter", "Empties your messy chests into the right ones. Looks what is in the chests around, puts each item to its own kind and starts empty chests for the rest. An item frame on a chest works as a label.");
        addSetting(new ActionSetting("Pick messy chests", this::pick));
        pockets = addSetting(new BooleanSetting("Sort my inventory too", false));
        addShared();
    }

    private void pick() {
        setEnabled(false);
        WorkStore.places(STORE, List.of());
        setEnabled(true);
        closeMenu();
    }

    @Override
    public Item tool() {
        return Items.HOPPER;
    }

    @Override
    public Item offhand() {
        return Items.CHEST;
    }

    @Override
    protected void started(Minecraft client) {
        home = player.blockPosition();
        stage = Stage.PICK;
        messy.clear();
        messy.addAll(WorkStore.places(STORE));
        messy.removeIf(pos -> level.hasChunkAt(pos) && !WorkChest.chest(level.getBlockState(pos)));
        boxes.clear();
        loads.clear();
        done.clear();
        chest.reset();
        current = null;
        taking = -1;
        moved = homeless = unreachable = 0;
    }

    @Override
    protected void stopped(Minecraft client) {
        chest.close(client);
    }

    // ------------------------------------------------------------------ choosing

    @Override
    protected boolean choosing() {
        return stage == Stage.PICK;
    }

    @Override
    protected boolean worksIn(Minecraft client) {
        return chest.worksIn(client);
    }

    @Override
    protected void chose(Minecraft client, BlockHitResult hit) {
        if (hit == null || !WorkChest.chest(level.getBlockState(hit.getBlockPos()))) return;
        BlockPos pos = WorkChest.whole(client, hit.getBlockPos());
        if (!messy.remove(pos) && messy.size() < MOST_MESSY) messy.add(pos);
        WorkStore.places(STORE, messy);
    }

    @Override
    protected void leftClick(Minecraft client) {
        if (messy.isEmpty() && !pockets.get()) return;
        home = player.blockPosition();
        find(client);
        if (boxes.stream().allMatch(box -> box.messy)) {
            tell("there is no other chest within " + range.get() + " blocks to put things into.", false);
            boxes.clear();
            return;
        }
        stage = Stage.LOOK;
    }

    /** All chests and barrels in range, and the messy ones wherever they are. */
    private void find(Minecraft client) {
        var places = new LinkedHashSet<>(messy);
        int radius = (range.get() + 15) / 16;
        int middleX = SectionPos.blockToSectionCoord(home.getX()), middleZ = SectionPos.blockToSectionCoord(home.getZ());
        for (int x = middleX - radius; x <= middleX + radius; x++) for (int z = middleZ - radius; z <= middleZ + radius; z++) {
            if (!level.hasChunk(x, z)) continue;
            for (BlockPos pos : level.getChunk(x, z).getBlockEntities().keySet()) {
                if (WorkChest.chest(level.getBlockState(pos)) && pos.closerThan(home, range.get())) places.add(WorkChest.whole(client, pos));
            }
        }
        boxes.clear();
        for (BlockPos pos : places) boxes.add(new Box(pos, messy.contains(pos)));
        for (ItemFrame frame : level.getEntitiesOfClass(ItemFrame.class, new AABB(home).inflate(range.get() + 2))) {
            if (frame.getItem().isEmpty()) continue;
            BlockPos behind = BlockPos.containing(frame.position().subtract(net.minecraft.world.phys.Vec3.atLowerCornerOf(frame.getDirection().getUnitVec3i()).scale(.5)));
            BlockPos pos = WorkChest.chest(level.getBlockState(behind)) ? WorkChest.whole(client, behind) : behind;
            for (Box box : boxes) {
                if (!box.pos.equals(pos)) continue;
                box.labels = new ArrayList<>(box.labels);
                box.labels.add(frame.getItem().copy());
            }
        }
    }

    // ------------------------------------------------------------------ working

    @Override
    protected void work(Minecraft client) {
        switch (stage) {
            case PICK -> {
                hint(messy.isEmpty() ? "Right-click your messy chests" : "Right-click more messy chests, left-click to start (" + messy.size() + " picked)");
                say("Pick the messy chests", messy.isEmpty() ? "right-click a chest or barrel" : amount(messy.size(), "picked, left-click to start"));
            }
            case LOOK -> look(client);
            case TAKE -> take(client);
            case BRING -> bring(client);
        }
    }

    private void look(Minecraft client) {
        if (current == null || current.items != null) current = closest(boxes.stream().filter(box -> box.items == null).toList());
        if (current == null) {
            if (pockets.get()) empty();
            stage = loads.isEmpty() ? Stage.TAKE : Stage.BRING;
            return;
        }
        say("Looking into the chests", amount((int) boxes.stream().filter(box -> box.items != null).count(), "of " + boxes.size() + " seen"));
        switch (chest.visit(client, current.pos)) {
            case BUSY -> {
            }
            case LOST -> lose(client);
            case OPEN -> {
                read();
                chest.close(client);
            }
        }
    }

    private void read() {
        AbstractContainerMenu menu = chest.menu();
        var items = new ArrayList<ItemStack>();
        for (int slot = 0; slot < chest.size(); slot++) items.add(menu.getSlot(slot).getItem().copy());
        current.items = items;
    }

    /** A chest that cannot be opened: covered by a block, locked or out of reach. */
    private void lose(Minecraft client) {
        chest.close(client);
        chest.reset();
        boxes.remove(current);
        unreachable++;
        Box gone = current;
        current = null;
        for (var entry : loads.entrySet()) {
            Load load = entry.getValue();
            if (load.to() == gone) entry.setValue(load.from() == null || load.from() == gone ? null : new Load(load.stack(), load.from(), load.from()));
        }
        loads.values().removeIf(java.util.Objects::isNull);
    }

    private Box closest(List<Box> some) {
        return some.stream().min(Comparator.comparingDouble(box -> box.pos.distToCenterSqr(player.position()))).orElse(null);
    }

    /** Where a stack belongs: a label for it, its own kind, a similar kind, or an empty chest. */
    private Box home(ItemStack stack) {
        ItemGroups group = ItemGroups.of(stack);
        Box best = null;
        double most = 0;
        for (Box box : boxes) {
            if (box.messy || box.items == null || !box.fits(stack)) continue;
            double score;
            if (box.labels.stream().anyMatch(label -> label.is(stack.getItem()))) score = 5000;
            else if (!box.labels.isEmpty()) score = box.labels.stream().anyMatch(label -> ItemGroups.of(label) == group) ? 1500 : 0;
            else if (box.count(stack) > 0) score = 2000 + Math.min(2900, box.count(stack));
            else if (box.empty()) score = 10;
            else score = box.share(group) >= .5 ? 1000 + box.share(group) * 100 : 0;
            if (score == 0) continue;
            // Between equal ones the closest.
            score -= Math.min(5, Math.sqrt(box.pos.distSqr(home)) * .05);
            if (score > most) {
                most = score;
                best = box;
            }
        }
        return best;
    }

    /** The player's own things except the hotbar, but only those that have a place. */
    private void empty() {
        var items = player.getInventory().getNonEquipmentItems();
        for (int slot = 9; slot < items.size(); slot++) {
            ItemStack stack = items.get(slot);
            Box to = stack.isEmpty() ? null : home(stack);
            if (to != null) load(slot, stack, to, null);
        }
    }

    private void load(int slot, ItemStack stack, Box to, Box from) {
        loads.put(slot, new Load(stack.copy(), to, from));
        to.expect(stack);
    }

    private int freeSlot() {
        var items = player.getInventory().getNonEquipmentItems();
        for (int i = 0; i < items.size(); i++) {
            int slot = (i + 9) % items.size();
            if (items.get(slot).isEmpty() && !loads.containsKey(slot)) return slot;
        }
        return -1;
    }

    private void take(Minecraft client) {
        if (current == null || !current.messy || done.contains(current.pos)) current = closest(boxes.stream().filter(box -> box.messy && !done.contains(box.pos)).toList());
        if (current == null) {
            end();
            return;
        }
        say("Emptying a messy chest", amount(moved, "stacks sorted"));
        switch (chest.visit(client, current.pos)) {
            case BUSY -> {
            }
            case LOST -> lose(client);
            case OPEN -> {
                AbstractContainerMenu menu = chest.menu();
                if (!menu.getCarried().isEmpty()) {
                    // Second half of a move: puts it down in the free slot it was meant for.
                    int free = taking >= 0 && player.getInventory().getItem(taking).isEmpty() ? taking : freeSlot();
                    int place = free < 0 ? -1 : chest.slot(free);
                    ItemStack stack = menu.getCarried().copy();
                    Box to = home(stack);
                    if (place < 0 || to == null) {
                        for (int slot = 0; slot < chest.size() && place < 0; slot++) if (menu.getSlot(slot).getItem().isEmpty()) place = slot;
                        chest.click(client, place, ContainerInput.PICKUP);
                        return;
                    }
                    chest.click(client, place, ContainerInput.PICKUP);
                    load(free, stack, to, current);
                    taking = -1;
                    return;
                }
                int free = freeSlot();
                if (free >= 0) {
                    for (int slot = 0; slot < chest.size(); slot++) {
                        ItemStack stack = menu.getSlot(slot).getItem();
                        if (stack.isEmpty() || home(stack) == null) continue;
                        taking = free;
                        chest.click(client, slot, ContainerInput.PICKUP);
                        return;
                    }
                }
                read();
                if (loads.isEmpty()) {
                    if (free < 0) {
                        finish("stopped because it needs at least one empty slot in your inventory.", false);
                        return;
                    }
                    // The rest has no place anywhere.
                    done.add(current.pos);
                    homeless += (int) current.items.stream().filter(stack -> !stack.isEmpty()).count();
                }
                chest.close(client);
                current = null;
                if (!loads.isEmpty()) stage = Stage.BRING;
            }
        }
    }

    private void bring(Minecraft client) {
        var items = player.getInventory().getNonEquipmentItems();
        // Gone from the pocket for another reason, such as a full-looking slot that was eaten from.
        loads.entrySet().removeIf(entry -> !items.get(entry.getKey()).is(entry.getValue().stack().getItem()));
        if (loads.isEmpty()) {
            chest.close(client);
            current = null;
            stage = Stage.TAKE;
            return;
        }
        if (current == null || loads.values().stream().noneMatch(load -> load.to() == current)) {
            chest.close(client);
            current = closest(loads.values().stream().map(Load::to).distinct().toList());
        }
        say("Putting things away", amount(loads.size(), "stacks to go, ") + amount(moved, "sorted"));
        switch (chest.visit(client, current.pos)) {
            case BUSY -> {
            }
            case LOST -> lose(client);
            case OPEN -> {
                for (var entry : loads.entrySet()) {
                    Load load = entry.getValue();
                    if (load.to() != current) continue;
                    int slot = entry.getKey(), place = chest.slot(slot), count = items.get(slot).getCount();
                    if (place >= 0) chest.click(client, place, ContainerInput.QUICK_MOVE);
                    if (items.get(slot).isEmpty()) {
                        if (load.to() != load.from()) moved++;
                        loads.remove(slot);
                    } else if (items.get(slot).getCount() == count) {
                        full(slot, load);
                    }
                    break;
                }
                if (loads.values().stream().noneMatch(load -> load.to() == current)) {
                    read();
                    chest.close(client);
                    current = null;
                }
            }
        }
    }

    /** Somebody filled the chest meanwhile: another one, or back to where it came from. */
    private void full(int slot, Load load) {
        read();
        ItemStack stack = player.getInventory().getItem(slot);
        Box to = home(stack);
        loads.remove(slot);
        if (to != null && to != load.to()) load(slot, stack, to, load.from());
        else if (load.from() != null && load.from() != load.to() && boxes.contains(load.from())) load(slot, stack, load.from(), load.from());
    }

    private void end() {
        String text = "done, " + amount(moved, moved == 1 ? "stack" : "stacks") + " sorted.";
        if (homeless > 0) text += " " + amount(homeless, homeless == 1 ? "stack has" : "stacks have") + " no place yet, put down an empty chest for " + (homeless == 1 ? "it." : "them.");
        if (unreachable > 0) text += " " + amount(unreachable, unreachable == 1 ? "chest" : "chests") + " could not be opened.";
        finish(text, homeless == 0);
    }

    @Override
    protected void overlay(WorkRenderer renderer) {
        if (active() != this) return;
        if (stage == Stage.PICK) {
            BlockHitResult hit = pointed(Minecraft.getInstance());
            if (hit != null && WorkChest.chest(level.getBlockState(hit.getBlockPos()))) renderer.block(hit.getBlockPos(), 0xFFFFFFFF);
            for (BlockPos pos : messy) renderer.block(pos, WorkRenderer.accent());
            return;
        }
        for (Box box : boxes) renderer.box(new AABB(box.pos).inflate(.003), box == current ? 0xFFFFFFFF : box.messy ? 0xFFFFB454 : WorkRenderer.accent(), 0);
    }
}
