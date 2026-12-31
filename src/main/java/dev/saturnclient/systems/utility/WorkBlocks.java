package dev.saturnclient.systems.utility;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.Container;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

import java.util.Set;

/** Questions about single blocks that all utility bots share. */
final class WorkBlocks {
    /** Tools are put away before they break. */
    static final int LAST_USES = 6;
    /** Blocks that are thrown away, or used up as steps and bridges, before anything else. */
    private static final Set<Block> JUNK = Set.of(Blocks.COBBLESTONE, Blocks.COBBLED_DEEPSLATE, Blocks.DIRT, Blocks.NETHERRACK,
            Blocks.STONE, Blocks.DEEPSLATE, Blocks.TUFF, Blocks.ANDESITE, Blocks.DIORITE, Blocks.GRANITE, Blocks.BLACKSTONE,
            Blocks.BASALT, Blocks.SMOOTH_BASALT, Blocks.CALCITE, Blocks.END_STONE, Blocks.COARSE_DIRT);
    private static final Set<Block> NATURAL = Set.of(Blocks.GRAVEL, Blocks.CLAY, Blocks.CALCITE, Blocks.DRIPSTONE_BLOCK,
            Blocks.POINTED_DRIPSTONE, Blocks.SMOOTH_BASALT, Blocks.SANDSTONE, Blocks.RED_SANDSTONE, Blocks.SOUL_SAND,
            Blocks.SOUL_SOIL, Blocks.GLOWSTONE, Blocks.COBBLESTONE, Blocks.COBBLED_DEEPSLATE, Blocks.SCULK, Blocks.SNOW_BLOCK,
            Blocks.END_STONE, Blocks.GRASS_BLOCK, Blocks.PODZOL, Blocks.MYCELIUM, Blocks.MUDDY_MANGROVE_ROOTS, Blocks.AMETHYST_BLOCK,
            Blocks.RAW_IRON_BLOCK, Blocks.RAW_COPPER_BLOCK, Blocks.INFESTED_STONE, Blocks.INFESTED_DEEPSLATE, Blocks.OBSIDIAN);

    private WorkBlocks() {
    }

    static boolean lava(BlockState state) {
        return state.getFluidState().is(FluidTags.LAVA);
    }

    static boolean water(BlockState state) {
        return state.getFluidState().is(FluidTags.WATER);
    }

    /** Hurts whoever stands in it or on it. */
    static boolean harmful(BlockState state) {
        return lava(state) || state.getBlock() instanceof BaseFireBlock
                || state.getBlock() instanceof CampfireBlock && state.getValue(CampfireBlock.LIT)
                || state.is(Blocks.MAGMA_BLOCK) || state.is(Blocks.CACTUS) || state.is(Blocks.SWEET_BERRY_BUSH)
                || state.is(Blocks.WITHER_ROSE) || state.is(Blocks.POWDER_SNOW) || state.is(Blocks.COBWEB)
                || state.is(Blocks.POINTED_DRIPSTONE);
    }

    /** Carpets and thin snow count as open: one simply walks over them. */
    static boolean open(ClientLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir()) return true;
        if (state.is(BlockTags.CLIMBABLE)) return true;
        var shape = state.getCollisionShape(level, pos);
        return shape.isEmpty() || shape.max(Direction.Axis.Y) <= .2;
    }

    /** A door or gate that is shut and opens by hand. */
    static boolean shutDoor(BlockState state) {
        return (state.getBlock() instanceof DoorBlock && !state.is(Blocks.IRON_DOOR) || state.getBlock() instanceof FenceGateBlock)
                && !state.getValue(BlockStateProperties.OPEN);
    }

    static boolean openDoor(BlockState state) {
        return (state.getBlock() instanceof DoorBlock || state.getBlock() instanceof FenceGateBlock) && state.getValue(BlockStateProperties.OPEN);
    }

    static double floor(ClientLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.isAir() || harmful(state)) return -1;
        var shape = state.getCollisionShape(level, pos);
        if (shape.isEmpty()) return -1;
        double top = shape.max(Direction.Axis.Y);
        return top > 1 || top <= .2 ? -1 : top;
    }

    /** Lava or, with {@code water}, water that would run into this block once it is gone. */
    static boolean floods(ClientLevel level, BlockPos pos, boolean water) {
        var side = new BlockPos.MutableBlockPos();
        for (Direction direction : Direction.values()) {
            if (direction == Direction.DOWN) continue;
            BlockState state = level.getBlockState(side.setWithOffset(pos, direction));
            if (lava(state) || water && water(state)) return true;
        }
        return false;
    }

    static boolean breakable(ClientLevel level, BlockPos pos) {
        return level.getBlockState(pos).getDestroySpeed(level, pos) >= 0;
    }

    /** Chests, furnaces and other blocks that may hold somebody's items. */
    static boolean storage(ClientLevel level, BlockPos pos) {
        return level.getBlockState(pos).hasBlockEntity() && level.getBlockEntity(pos) instanceof Container;
    }

    /** Ground the world made itself, so digging through it does not wreck a build. */
    static boolean natural(BlockState state) {
        return state.is(BlockTags.BASE_STONE_OVERWORLD) || state.is(BlockTags.BASE_STONE_NETHER) || state.is(BlockTags.DIRT)
                || state.is(BlockTags.SAND) || state.is(BlockTags.BADLANDS_TERRACOTTA) || state.is(BlockTags.LEAVES)
                || state.is(BlockTags.ICE) || state.is(BlockTags.SNOW) || state.is(BlockTags.NYLIUM) || state.is(BlockTags.MOSS_BLOCKS)
                || state.is(BlockTags.ORES) || state.is(BlockTags.OVERWORLD_NATURAL_LOGS) || NATURAL.contains(state.getBlock())
                || state.is(Blocks.NETHER_QUARTZ_ORE) || state.is(Blocks.NETHER_GOLD_ORE) || state.is(Blocks.ANCIENT_DEBRIS)
                || state.canBeReplaced() && state.getFluidState().isEmpty();
    }

    static boolean junk(ItemStack stack) {
        return stack.getItem() instanceof BlockItem item && JUNK.contains(item.getBlock());
    }

    static int enchantment(ItemStack stack, ResourceKey<Enchantment> key) {
        var level = Minecraft.getInstance().level;
        if (level == null || stack.isEmpty()) return 0;
        return level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(key)
                .map(enchantment -> EnchantmentHelper.getItemEnchantmentLevel(enchantment, stack)).orElse(0);
    }

    static boolean worn(ItemStack stack) {
        return stack.isDamageableItem() && stack.getMaxDamage() - stack.getDamageValue() <= LAST_USES;
    }

    /** Whether the player can get this block's drops with something they carry. */
    static boolean harvestable(LocalPlayer player, BlockState state) {
        if (!state.requiresCorrectToolForDrops() || player.getAbilities().instabuild) return true;
        for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
            if (!stack.isEmpty() && !worn(stack) && stack.isCorrectToolForDrops(state)) return true;
        }
        return false;
    }

    /** Inventory slot of the best tool for a block, or -1 for the bare hand. */
    static int bestTool(LocalPlayer player, BlockState state) {
        if (player.getAbilities().instabuild) return -1;
        var items = player.getInventory().getNonEquipmentItems();
        int best = -1;
        double bestScore = 1;
        for (int slot = 0; slot < items.size(); slot++) {
            ItemStack stack = items.get(slot);
            if (stack.isEmpty() || worn(stack)) continue;
            double score = speed(stack, state);
            if (score > bestScore) {
                bestScore = score;
                best = slot;
            }
        }
        return best;
    }

    private static double speed(ItemStack stack, BlockState state) {
        double speed = stack.getDestroySpeed(state);
        boolean correct = stack.isCorrectToolForDrops(state);
        if (speed <= 1 && !(correct && state.requiresCorrectToolForDrops())) return 0;
        int efficiency = enchantment(stack, Enchantments.EFFICIENCY);
        if (speed > 1 && efficiency > 0) speed += efficiency * efficiency + 1;
        if (state.requiresCorrectToolForDrops() && correct) speed += 1000;
        // Between equal tools the one that brings more home.
        if (state.is(BlockTags.ORES)) speed += enchantment(stack, Enchantments.FORTUNE) * 40;
        return speed;
    }

    /** Ticks to break a block with the best tool carried. */
    static double digTicks(LocalPlayer player, ClientLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        float hardness = state.getDestroySpeed(level, pos);
        if (hardness < 0) return WorkPath.NO;
        if (hardness == 0 || player.getAbilities().instabuild) return 1;
        int slot = bestTool(player, state);
        ItemStack stack = slot < 0 ? ItemStack.EMPTY : player.getInventory().getItem(slot);
        double speed = Math.max(1, stack.getDestroySpeed(state));
        int efficiency = enchantment(stack, Enchantments.EFFICIENCY);
        if (speed > 1 && efficiency > 0) speed += efficiency * efficiency + 1;
        boolean drops = !state.requiresCorrectToolForDrops() || stack.isCorrectToolForDrops(state);
        double perTick = speed / hardness / (drops ? 30 : 100);
        return perTick >= 1 ? 1 : Math.ceil(1 / perTick) + 6;
    }
}
