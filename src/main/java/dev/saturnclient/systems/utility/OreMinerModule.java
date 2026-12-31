package dev.saturnclient.systems.utility;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.utility.WorkWalker.Going;
import dev.saturnclient.utils.player.InventoryUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Finds the chosen ores in the loaded chunks and digs its way there, around lava and without long falls. */
public final class OreMinerModule extends WorkBotModule {
    private static final int CHUNKS_PER_TICK = 2;
    private static final int MOST_ORES = 6000;
    private static final int SKIP_TICKS = 2400;
    private static final int TUNNEL = 24;
    private static final double REPAIR_BELOW = .15;
    private static final double REPAIRED = .6;
    private static final int KEEP_FILLER = 64;
    private static final double DROP_RANGE = 7;
    private static final int DROP_TICKS = 30;

    private record Ore(BooleanSetting wanted, int depth, boolean gives, Set<Block> blocks) {
    }

    private final List<Ore> ores = List.of(
            ore("Coal", false, 45, true, Blocks.COAL_ORE, Blocks.DEEPSLATE_COAL_ORE),
            ore("Copper", false, 48, false, Blocks.COPPER_ORE, Blocks.DEEPSLATE_COPPER_ORE),
            ore("Iron", true, 16, false, Blocks.IRON_ORE, Blocks.DEEPSLATE_IRON_ORE),
            ore("Lapis", false, 0, true, Blocks.LAPIS_ORE, Blocks.DEEPSLATE_LAPIS_ORE),
            ore("Redstone", false, -57, true, Blocks.REDSTONE_ORE, Blocks.DEEPSLATE_REDSTONE_ORE),
            ore("Gold", true, -16, false, Blocks.GOLD_ORE, Blocks.DEEPSLATE_GOLD_ORE, Blocks.NETHER_GOLD_ORE),
            ore("Emerald", false, 100, true, Blocks.EMERALD_ORE, Blocks.DEEPSLATE_EMERALD_ORE),
            ore("Diamond", true, -57, true, Blocks.DIAMOND_ORE, Blocks.DEEPSLATE_DIAMOND_ORE),
            ore("Nether quartz", false, 40, true, Blocks.NETHER_QUARTZ_ORE),
            ore("Ancient debris", false, 15, false, Blocks.ANCIENT_DEBRIS));
    private final IntSetting range = addSetting(new IntSetting("Search range", 48, 16, 128));
    private final BooleanSetting tidy = addSetting(new BooleanSetting("Throw away stone", true));

    private final Set<BlockPos> found = new HashSet<>();
    private final Map<BlockPos, Integer> skipped = new HashMap<>();
    private final Map<Integer, Integer> ignoredDrops = new HashMap<>();
    private int scanAt;
    private int rounds;
    private BlockPos target;
    private int drop = -1;
    private int dropSince;
    private double dropAway;
    private int mined;
    private boolean repairing;
    private int repairAgain;
    private int swappedFrom = -1;
    private Direction heading;
    private Vec3 tunnel;
    private int turns;

    public OreMinerModule() {
        super("Auto Ore Miner", "Mines the ores you pick and takes safe routes around lava and drops. Repairs its Mending pickaxe and eats when its health gets low.");
        addShared();
    }

    private Ore ore(String name, boolean on, int depth, boolean gives, Block... blocks) {
        return new Ore(addSetting(new BooleanSetting(name, on)), depth, gives, Set.of(blocks));
    }

    @Override
    public Item tool() {
        return Items.NETHERITE_PICKAXE;
    }

    @Override
    public Item offhand() {
        return Items.DIAMOND;
    }

    private final WorkWalker.Rules rules = new WorkWalker.Rules() {
        @Override
        public boolean mayDig(BlockPos pos, BlockState state) {
            return WorkBlocks.natural(state) && !WorkBlocks.storage(level, pos);
        }

        @Override
        public boolean mayPlace(BlockPos pos) {
            return true;
        }
    };

    @Override
    protected void started(Minecraft client) {
        found.clear();
        skipped.clear();
        ignoredDrops.clear();
        scanAt = rounds = mined = turns = repairAgain = 0;
        target = null;
        tunnel = null;
        drop = -1;
        repairing = false;
        swappedFrom = -1;
        heading = player.getDirection();
        if (ores.stream().noneMatch(ore -> ore.wanted().get())) finish("pick at least one ore in its settings first.", false);
    }

    @Override
    protected void stopped(Minecraft client) {
        putBack(client);
    }

    @Override
    protected void work(Minecraft client) {
        if (client.player.inventoryMenu != client.player.containerMenu) return;
        scan();
        ItemStack pickaxe = pickaxe();
        if (pickaxe.isEmpty()) {
            finish("stopped because it has no pickaxe left. It puts one away before it breaks.", false);
            return;
        }
        if (repair(client, pickaxe)) return;
        if (makeRoom(client)) return;
        if (target != null && !worth(target)) {
            if (level.getBlockState(target).isAir()) mined++;
            target = null;
        }
        if (target == null && collect(client)) return;
        if (target == null) target = nearest();
        if (target != null) mine(client);
        else if (rounds == 0) say("Looking around", "searching the chunks nearby for ores");
        else tunnel(client);
    }

    // ------------------------------------------------------------------ finding

    private int radius() {
        return (range.get() + 15) / 16;
    }

    /** Looks through a few chunks each tick, over and over, because new ones load while the bot moves. */
    private void scan() {
        int radius = radius(), side = radius * 2 + 1;
        for (int i = 0; i < CHUNKS_PER_TICK; i++) {
            int dx = scanAt % side - radius, dz = scanAt / side - radius;
            if (++scanAt >= side * side) {
                scanAt = 0;
                rounds++;
                found.removeIf(pos -> pos.distManhattan(player.blockPosition()) > range.get() * 4 || !anyOre(level.getBlockState(pos)));
            }
            int chunkX = SectionPos.blockToSectionCoord(player.getBlockX()) + dx, chunkZ = SectionPos.blockToSectionCoord(player.getBlockZ()) + dz;
            if (!level.hasChunk(chunkX, chunkZ) || found.size() > MOST_ORES) continue;
            var chunk = level.getChunk(chunkX, chunkZ);
            var sections = chunk.getSections();
            for (int index = 0; index < sections.length; index++) {
                var section = sections[index];
                if (section.hasOnlyAir() || !section.maybeHas(this::anyOre)) continue;
                int baseY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index));
                for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
                    if (anyOre(section.getBlockState(x, y, z))) found.add(new BlockPos(chunkX * 16 + x, baseY + y, chunkZ * 16 + z));
                }
            }
        }
    }

    private boolean anyOre(BlockState state) {
        for (Ore ore : ores) if (ore.blocks().contains(state.getBlock())) return true;
        return false;
    }

    /** Chosen by the player, or good for XP while the pickaxe needs it. */
    private boolean worth(BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        for (Ore ore : ores) {
            if (ore.blocks().contains(state.getBlock())) return (repairing ? ore.gives() : ore.wanted().get()) && WorkBlocks.harvestable(player, state);
        }
        return false;
    }

    private BlockPos nearest() {
        skipped.values().removeIf(until -> until < age);
        BlockPos best = null;
        double closest = Double.MAX_VALUE;
        double limit = range.get();
        for (BlockPos pos : found) {
            double dx = pos.getX() + .5 - player.getX(), dy = pos.getY() - player.getY(), dz = pos.getZ() + .5 - player.getZ();
            double flat = Math.sqrt(dx * dx + dz * dz);
            if (flat > limit) continue;
            double distance = flat + Math.abs(dy) * 1.4;
            if (distance < closest && !skipped.containsKey(pos) && worth(pos) && !WorkBlocks.floods(level, pos, false) && !hands.denied(pos)) {
                closest = distance;
                best = pos;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ mining

    private String name(BlockPos pos) {
        return level.getBlockState(pos).getBlock().getName().getString();
    }

    private void mine(Minecraft client) {
        tunnel = null;
        say(repairing ? "Repairing its pickaxe" : "Going for " + name(target), repairing ? "XP from " + name(target) : status(target));
        if ((player.onGround() || player.isInWater()) && hands.dig(client, target)) {
            say(repairing ? "Repairing its pickaxe" : "Mining " + name(target), amount(mined, "ores so far"));
            return;
        }
        Going going = walker.go(client, target, reaching(client, target), rules);
        if (going == Going.STUCK || going == Going.ARRIVED && ++waits > 20) {
            skipped.put(target, age + SKIP_TICKS);
            target = null;
        }
        if (going != Going.ARRIVED) waits = 0;
    }

    private int waits;

    private String status(BlockPos pos) {
        int away = (int) Math.sqrt(pos.distToCenterSqr(player.getX(), player.getY(), player.getZ()));
        return away + " blocks away, " + amount(mined, "ores so far");
    }

    /** Nothing in range: digs a tunnel at the height where the chosen ore is most common. */
    private void tunnel(Minecraft client) {
        if (tunnel == null) {
            int y = depth();
            tunnel = new Vec3(player.getBlockX() + .5 + heading.getStepX() * TUNNEL, y, player.getBlockZ() + .5 + heading.getStepZ() * TUNNEL);
        }
        say("Tunnelling at height " + (int) tunnel.y, "no chosen ore within " + range.get() + " blocks");
        Going going = walker.go(client, tunnel, at(tunnel, 1.5), rules);
        if (going == Going.MOVING) return;
        tunnel = null;
        if (going == Going.ARRIVED) {
            turns = 0;
        } else {
            heading = heading.getClockWise();
            if (++turns > 4) finish("stopped because there is no safe way on from here.", false);
        }
    }

    private int depth() {
        int best = player.getBlockY();
        boolean nether = level.dimension() == net.minecraft.world.level.Level.NETHER;
        for (Ore ore : ores) {
            boolean fromNether = ore.blocks().contains(Blocks.ANCIENT_DEBRIS) || ore.blocks().contains(Blocks.NETHER_QUARTZ_ORE);
            if (ore.wanted().get() && (fromNether == nether)) best = ore.depth();
        }
        return Math.max(best, level.getMinY() + 5);
    }

    /** Picks up what fell from the last ore; stone and dirt stay where they are. */
    private boolean collect(Minecraft client) {
        ignoredDrops.values().removeIf(until -> until < age);
        Entity item = drop < 0 ? null : level.getEntity(drop);
        if (!(item instanceof ItemEntity) || !item.isAlive() || ignoredDrops.containsKey(drop)) {
            item = null;
            double best = DROP_RANGE * DROP_RANGE;
            for (ItemEntity other : level.getEntitiesOfClass(ItemEntity.class, player.getBoundingBox().inflate(DROP_RANGE))) {
                if (ignoredDrops.containsKey(other.getId()) || WorkBlocks.junk(other.getItem()) || !fits(other.getItem())
                        || WorkBlocks.lava(level.getBlockState(other.blockPosition()))) continue;
                double distance = other.distanceToSqr(player);
                if (distance < best) {
                    best = distance;
                    item = other;
                }
            }
            if (item == null) return false;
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
        if (going == Going.STUCK || age - dropSince > DROP_TICKS) ignoredDrops.put(drop, age + SKIP_TICKS);
        return true;
    }

    // ------------------------------------------------------------------ inventory and tools

    /** The pickaxe that is used the most, also when it is nearly worn out and can be mended. */
    private ItemStack pickaxe() {
        ItemStack best = ItemStack.EMPTY;
        for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
            if (stack.is(ItemTags.PICKAXES) && (!WorkBlocks.worn(stack) || mends(stack)) && (best.isEmpty() || value(stack) > value(best))) best = stack;
        }
        if (player.getOffhandItem().is(ItemTags.PICKAXES) && swappedFrom >= 0) return player.getOffhandItem();
        return best;
    }

    private static double value(ItemStack stack) {
        return stack.getDestroySpeed(Blocks.STONE.defaultBlockState()) + WorkBlocks.enchantment(stack, Enchantments.EFFICIENCY)
                + WorkBlocks.enchantment(stack, Enchantments.FORTUNE);
    }

    private static boolean mends(ItemStack stack) {
        return WorkBlocks.enchantment(stack, Enchantments.MENDING) > 0;
    }

    private static double condition(ItemStack stack) {
        return stack.isDamageableItem() ? 1 - stack.getDamageValue() / (double) stack.getMaxDamage() : 1;
    }

    /** Mends with bottles o' enchanting when there are some, otherwise by mining ores that give XP. */
    private boolean repair(Minecraft client, ItemStack pickaxe) {
        double condition = condition(pickaxe);
        if (repairing && condition >= REPAIRED || !mends(pickaxe)) {
            if (repairing) target = null;
            repairing = false;
        } else if (!repairing && condition < REPAIR_BELOW && age >= repairAgain && rounds > 0) {
            repairing = true;
            target = null;
        }
        if (!repairing) return putBack(client);
        int bottles = find(stack -> stack.is(Items.EXPERIENCE_BOTTLE));
        if (bottles >= 0) {
            if (swappedFrom < 0) {
                int slot = find(stack -> stack == pickaxe);
                if (slot >= 0 && InventoryUtils.swapPlayerInventoryItem(client, slot, Inventory.SLOT_OFFHAND)) swappedFrom = slot;
                return true;
            }
            say("Repairing its pickaxe", (int) (condition * 100) + "%, using bottles o' enchanting");
            hands.throwDown(client, bottles);
            return true;
        }
        if (putBack(client)) return true;
        boolean ores = target != null || nearest() != null;
        if (!ores) {
            // Nothing to mend with nearby: go on with what is left of it, and stop before it breaks.
            repairing = false;
            repairAgain = age + 600;
            if (WorkBlocks.worn(pickaxe)) {
                finish("stopped to save your " + pickaxe.getHoverName().getString() + ". There is no XP nearby to repair it with.", false);
                return true;
            }
        } else if (WorkBlocks.worn(pickaxe)) {
            finish("stopped to save your " + pickaxe.getHoverName().getString() + ", it is about to break.", false);
            return true;
        }
        return false;
    }

    /** Takes the pickaxe out of the offhand again. */
    private boolean putBack(Minecraft client) {
        if (swappedFrom < 0) return false;
        int slot = swappedFrom;
        swappedFrom = -1;
        return InventoryUtils.swapPlayerInventoryItem(client, slot, Inventory.SLOT_OFFHAND);
    }

    /** Throws stone and dirt away once the inventory is full, but keeps a stack to build steps with. */
    private boolean makeRoom(Minecraft client) {
        if (emptySlots() > 0 || age % 4 != 0) return false;
        if (tidy.get()) {
            var items = player.getInventory().getNonEquipmentItems();
            int kept = 0;
            for (int slot = 0; slot < items.size(); slot++) {
                ItemStack stack = items.get(slot);
                if (!WorkBlocks.junk(stack)) continue;
                if (kept < KEEP_FILLER) {
                    kept += stack.getCount();
                    continue;
                }
                var menu = player.inventoryMenu;
                for (int index = 0; index < menu.slots.size(); index++) {
                    var place = menu.slots.get(index);
                    if (place.container == player.getInventory() && place.getContainerSlot() == slot) {
                        client.gameMode.handleContainerInput(menu.containerId, index, 1, ContainerInput.THROW, player);
                        return false;
                    }
                }
            }
        }
        if (!roomForOres()) finish("stopped because the inventory is full. " + amount(mined, "ores mined."), true);
        return false;
    }

    /** Some stack in the inventory that is not full and came out of an ore. */
    private boolean roomForOres() {
        for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
            if (stack.isEmpty() || stack.getCount() < stack.getMaxStackSize() && !WorkBlocks.junk(stack) && stack.getMaxStackSize() > 1) return true;
        }
        return false;
    }

    @Override
    protected void overlay(WorkRenderer renderer) {
        if (active() != this) return;
        if (target != null) renderer.block(target, WorkRenderer.accent());
        for (WorkPath.Cell cell : walker.ahead()) {
            renderer.box(new net.minecraft.world.phys.AABB(cell.x() + .4, cell.y() + .05, cell.z() + .4, cell.x() + .6, cell.y() + .15, cell.z() + .6),
                    WorkRenderer.accent(), 0);
        }
    }
}
