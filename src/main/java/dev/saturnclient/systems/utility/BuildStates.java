package dev.saturnclient.systems.utility;

import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AbstractCauldronBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.ChestType;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.state.properties.SlabType;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** What a block of a schematic is made of, and when a block in the world is as good as the one that was asked for. */
final class BuildStates {
    /** Decided by how a block is placed. Everything else follows from its surroundings or is set by clicking on it. */
    private static final Set<String> PLACED = Set.of("facing", "axis", "half", "type", "face", "hinge", "orientation", "attachment", "hanging",
            "vertical_direction");
    /** Set by clicking on the finished block. */
    private static final Set<String> CLICKED = Set.of("delay", "open", "mode", "inverted", "note");
    private static final List<String> SIDES = List.of("north", "east", "south", "west");
    private static final Set<String> COUNTED = Set.of("layers", "candles", "pickles", "eggs", "flower_amount", "segment_amount");
    /** Dirt becomes these by itself or with a tool. */
    private static final Set<Block> SOIL = Set.of(Blocks.DIRT, Blocks.GRASS_BLOCK, Blocks.FARMLAND, Blocks.DIRT_PATH);

    private BuildStates() {
    }

    /** The upper half of a door or the head of a bed: it appears together with the other half. */
    static boolean partOfOther(BlockState state) {
        return state.is(Blocks.PISTON_HEAD) || state.is(Blocks.MOVING_PISTON)
                || state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF) && state.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) == DoubleBlockHalf.UPPER
                || state.hasProperty(BlockStateProperties.BED_PART) && state.getValue(BlockStateProperties.BED_PART) == BedPart.HEAD;
    }

    /** False for water, fire, portals and anything else that is not an item to place. */
    static boolean possible(BlockState state) {
        return !state.liquid() && (state.getBlock() instanceof FlowerPotBlock || state.getBlock().asItem() instanceof BlockItem);
    }

    /** Items used up by this block. */
    static Map<Item, Integer> items(BlockState state) {
        if (SOIL.contains(state.getBlock())) return Map.of(Items.DIRT, 1);
        if (state.getBlock() instanceof FlowerPotBlock pot && pot.getPotted() != Blocks.AIR) {
            Item plant = pot.getPotted().asItem();
            return plant == Items.AIR ? Map.of(Items.FLOWER_POT, 1) : Map.of(Items.FLOWER_POT, 1, plant, 1);
        }
        return Map.of(state.getBlock().asItem(), amount(state));
    }

    /** Slabs count as two when double, candles and snow by how many there are. */
    static int amount(BlockState state) {
        if (state.hasProperty(BlockStateProperties.SLAB_TYPE)) return state.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.DOUBLE ? 2 : 1;
        IntegerProperty counted = counted(state);
        return counted == null ? 1 : state.getValue(counted);
    }

    private static IntegerProperty counted(BlockState state) {
        for (Property<?> property : state.getProperties()) {
            if (COUNTED.contains(property.getName()) && property instanceof IntegerProperty number) return number;
        }
        return null;
    }

    /** Items that can stand in for a material, the best first. */
    static List<Item> usable(Item material) {
        return material == Items.DIRT ? List.of(Items.GRASS_BLOCK, Items.DIRT) : List.of(material);
    }

    static boolean is(ItemStack stack, Item material) {
        for (Item item : usable(material)) if (stack.is(item)) return true;
        return false;
    }

    private static boolean sameBlock(BlockState have, BlockState want) {
        return have.getBlock() == want.getBlock() || SOIL.contains(have.getBlock()) && SOIL.contains(want.getBlock())
                || have.getBlock() instanceof AbstractCauldronBlock && want.getBlock() instanceof AbstractCauldronBlock;
    }

    /** Nothing left to do here. */
    static boolean matches(BlockState have, BlockState want) {
        return begun(have, want) && amount(have) >= amount(want) && have.getBlock() instanceof FlowerPotBlock == want.getBlock() instanceof FlowerPotBlock
                && (!(want.getBlock() instanceof FlowerPotBlock) || have.getBlock() == want.getBlock()) && !needsClick(have, want);
    }

    /** The right block facing the right way, though maybe not enough of it yet, still without its plant or not set. */
    static boolean begun(BlockState have, BlockState want) {
        if (want.getBlock() instanceof FlowerPotBlock) return have.getBlock() == want.getBlock() || have.is(Blocks.FLOWER_POT);
        if (!sameBlock(have, want)) return false;
        if (have.getBlock() != want.getBlock()) return true;
        for (Property<?> property : want.getProperties()) {
            String name = property.getName();
            if (name.equals("rotation")) {
                int apart = Math.abs(have.getValue(BlockStateProperties.ROTATION_16) - want.getValue(BlockStateProperties.ROTATION_16));
                if (Math.min(apart, 16 - apart) > 1) return false;
            }
            if (!PLACED.contains(name) || have.getValue(property).equals(want.getValue(property))) continue;
            // Two chests join by themselves, and a double slab starts as a single one.
            if (want.getBlock() instanceof ChestBlock && name.equals("type")) continue;
            if (name.equals("type") && want.hasProperty(BlockStateProperties.SLAB_TYPE) && want.getValue(BlockStateProperties.SLAB_TYPE) == SlabType.DOUBLE) continue;
            return false;
        }
        return true;
    }

    /** A repeater with another delay, a trapdoor that should be open. Iron ones only move with redstone. */
    static boolean needsClick(BlockState have, BlockState want) {
        if (have.getBlock() != want.getBlock()) return false;
        if (want.is(Blocks.LEVER)) return have.getValue(BlockStateProperties.POWERED) != want.getValue(BlockStateProperties.POWERED);
        // Dust on its own is a cross or a dot; next to other parts it finds its shape by itself.
        if (want.is(Blocks.REDSTONE_WIRE)) return dot(want) && cross(have) || cross(want) && dot(have);
        if (!byHand(want.getBlock())) return false;
        // Held open by redstone, so clicking would only get it out of step.
        if (want.hasProperty(BlockStateProperties.OPEN) && (want.getValue(BlockStateProperties.POWERED) || have.getValue(BlockStateProperties.POWERED))) return false;
        for (Property<?> property : want.getProperties()) {
            if (CLICKED.contains(property.getName()) && !have.getValue(property).equals(want.getValue(property))) return true;
        }
        return false;
    }

    private static boolean dot(BlockState wire) {
        return wire.getProperties().stream().filter(side -> SIDES.contains(side.getName())).allMatch(side -> wire.getValue(side).toString().equals("none"));
    }

    private static boolean cross(BlockState wire) {
        return wire.getProperties().stream().filter(side -> SIDES.contains(side.getName())).allMatch(side -> wire.getValue(side).toString().equals("side"));
    }

    /** Clicks after which a block should be set, with a few to spare. */
    static int clicks(BlockState want) {
        return want.is(Blocks.NOTE_BLOCK) ? 30 : want.is(Blocks.REPEATER) ? 8 : 4;
    }

    /** Gives off power, or a pulse as soon as something changes next to it. */
    static boolean powers(BlockState state) {
        return state.is(Blocks.REDSTONE_BLOCK) || state.is(Blocks.REDSTONE_TORCH) || state.is(Blocks.REDSTONE_WALL_TORCH) || state.is(Blocks.OBSERVER)
                || state.is(Blocks.DAYLIGHT_DETECTOR) || state.is(Blocks.TARGET);
    }

    /** Does something that cannot be taken back when it gets power too early. */
    static boolean reacts(BlockState state) {
        return state.is(Blocks.PISTON) || state.is(Blocks.STICKY_PISTON) || state.is(Blocks.DISPENSER) || state.is(Blocks.DROPPER) || state.is(Blocks.TNT)
                || state.is(Blocks.CRAFTER);
    }

    /** Only comes out right when the player looks up at it. */
    static boolean fromBelow(BlockState state) {
        if (state.is(Blocks.OBSERVER)) return state.getValue(BlockStateProperties.FACING) == net.minecraft.core.Direction.UP;
        if (state.is(Blocks.CRAFTER)) return state.getValue(BlockStateProperties.ORIENTATION).front() == net.minecraft.core.Direction.DOWN;
        return (state.is(Blocks.PISTON) || state.is(Blocks.STICKY_PISTON) || state.is(Blocks.DISPENSER) || state.is(Blocks.DROPPER))
                && state.getValue(BlockStateProperties.FACING) == net.minecraft.core.Direction.DOWN;
    }

    /** The way a rail runs: 0 north to south, 1 west to east, 2 a curve, -1 for anything else. */
    static int rail(BlockState state) {
        for (Property<?> property : state.getProperties()) {
            if (!property.getName().equals("shape") || !(state.getValue(property) instanceof net.minecraft.world.level.block.state.properties.RailShape shape)) continue;
            return switch (shape) {
                case NORTH_SOUTH, ASCENDING_NORTH, ASCENDING_SOUTH -> 0;
                case EAST_WEST, ASCENDING_EAST, ASCENDING_WEST -> 1;
                default -> 2;
            };
        }
        return -1;
    }

    static boolean byHand(Block block) {
        return block == Blocks.NOTE_BLOCK || block == Blocks.REPEATER || block == Blocks.COMPARATOR || block == Blocks.DAYLIGHT_DETECTOR
                || block instanceof net.minecraft.world.level.block.FenceGateBlock
                || block instanceof net.minecraft.world.level.block.DoorBlock && block != Blocks.IRON_DOOR
                || block instanceof net.minecraft.world.level.block.TrapDoorBlock && block != Blocks.IRON_TRAPDOOR;
    }

    /** Chests that join their neighbour must be placed without sneaking, everything else sneaking. */
    static boolean joins(BlockState want) {
        return want.getBlock() instanceof ChestBlock && want.getValue(ChestBlock.TYPE) != ChestType.SINGLE;
    }
}
