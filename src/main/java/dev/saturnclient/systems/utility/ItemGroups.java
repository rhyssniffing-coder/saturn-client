package dev.saturnclient.systems.utility;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.regex.Pattern;

/** Kinds of items that belong into one chest together. */
enum ItemGroups {
    TOOLS, POTIONS, BOOKS, REDSTONE, METALS, WOOD, PLANTS, FOOD, COLORS, STONE, MOBS, BLOCKS, OTHER;

    private static final Pattern POTION = Pattern.compile("potion|brewing_stand|blaze_powder|nether_wart|ghast_tear|magma_cream|fermented|glistering|glass_bottle|dragon_breath|phantom_membrane|rabbit_foot");
    private static final Pattern RED = Pattern.compile("redstone(?!_ore)|repeater|comparator|piston|observer|hopper|dispenser|dropper|crafter|lever|button|pressure_plate|tripwire|target|daylight|rail|minecart|note_block|sculk_sensor|slime_block|honey_block|^tnt$|copper_bulb");
    private static final Pattern METAL = Pattern.compile("_ore$|^raw_|_ingot$|_nugget$|_scrap$|ancient_debris|^(coal|charcoal|diamond|emerald|lapis_lazuli|quartz|amethyst_shard)$|^(coal|iron|gold|diamond|emerald|lapis|netherite|copper)_block$|smithing_template");
    private static final Pattern PLANT = Pattern.compile("_seeds$|bone_meal|sapling|propagule|leaves|flower|tulip|sugar_cane|bamboo$|cactus|kelp$|vine|^wheat$|cocoa_beans|mushroom|fern|grass$|bush$|azalea|moss|lily|hay_block|fungus|roots$");
    private static final Pattern COLOR = Pattern.compile("_dye$|wool$|carpet$|concrete|terracotta|stained_glass|_bed$|banner$|^glass|candle|shulker_box");
    private static final Pattern ROCK = Pattern.compile("stone|deepslate|andesite|diorite|granite|tuff|calcite|brick|^dirt$|dirt$|sand$|gravel|clay|mud|basalt|netherrack|obsidian|flint$|grass_block|podzol|ice$|snow|prismarine|purpur|quartz_|soul_s");
    private static final Pattern MOB = Pattern.compile("^bone$|string|gunpowder|rotten_flesh|spider_eye|ender_pearl|blaze_rod|breeze_rod|slime_ball|leather$|feather|ink_sac|shulker_shell|_head$|_skull$|scute|rabbit_hide|egg$|wither_rose|prismarine_(shard|crystals)|nautilus|honeycomb$");

    static ItemGroups of(ItemStack stack) {
        String name = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        BlockState block = stack.getItem() instanceof BlockItem item ? item.getBlock().defaultBlockState() : null;
        if (stack.has(DataComponents.MAX_DAMAGE) || name.endsWith("arrow") || name.endsWith("_harness") || name.endsWith("horse_armor")) return TOOLS;
        if (has(POTION, name)) return POTIONS;
        if (name.endsWith("book") || name.equals("paper") || name.endsWith("map")) return BOOKS;
        if (has(RED, name)) return REDSTONE;
        if (has(METAL, name)) return METALS;
        if (stack.is(ItemTags.LOGS) || stack.is(ItemTags.PLANKS) || name.equals("stick") || block != null && (block.is(BlockTags.WOODEN_STAIRS)
                || block.is(BlockTags.WOODEN_SLABS) || block.is(BlockTags.WOODEN_FENCES) || block.is(BlockTags.WOODEN_DOORS) || block.is(BlockTags.WOODEN_TRAPDOORS)
                || block.is(BlockTags.FENCE_GATES) || block.is(BlockTags.ALL_SIGNS))) return WOOD;
        if (has(PLANT, name)) return PLANTS;
        if (has(MOB, name)) return MOBS;
        if (stack.has(DataComponents.FOOD)) return FOOD;
        if (has(COLOR, name)) return COLORS;
        if (block != null && has(ROCK, name) || name.equals("flint") || name.equals("clay_ball") || name.equals("brick")) return STONE;
        return block != null ? BLOCKS : OTHER;
    }

    private static boolean has(Pattern pattern, String name) {
        return pattern.matcher(name).find();
    }
}
