package dev.saturnclient.systems.utility;

import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.EnchantmentTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.EnchantmentInstance;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.Set;

/** What villagers trade and which profession does it. Only a hint: what a villager really offers is read from the villager. */
public final class TradeCatalog {
    private static final String COLORS = "white light_gray gray black brown red orange yellow lime green cyan light_blue blue purple magenta pink";
    /** {@code *} stands for every colour. Trades of all levels; a few exist only for some biomes. */
    private static final String[][] BUY = {
            {"librarian", "enchanted_book bookshelf lantern glass clock compass red_candle yellow_candle"},
            {"armorer", "iron_boots iron_leggings iron_chestplate iron_helmet chainmail_boots chainmail_leggings chainmail_chestplate chainmail_helmet diamond_boots diamond_leggings diamond_chestplate diamond_helmet shield bell"},
            {"toolsmith", "stone_axe stone_shovel stone_pickaxe stone_hoe iron_axe iron_shovel iron_pickaxe diamond_axe diamond_shovel diamond_pickaxe diamond_hoe bell"},
            {"weaponsmith", "iron_sword iron_axe diamond_sword diamond_axe bell"},
            {"cleric", "ender_pearl experience_bottle redstone lapis_lazuli glowstone"},
            {"farmer", "golden_carrot glistering_melon_slice bread apple pumpkin_pie cookie cake"},
            {"fletcher", "arrow flint bow crossbow"},
            {"butcher", "cooked_porkchop cooked_chicken rabbit_stew"},
            {"fisherman", "cooked_cod cooked_salmon cod_bucket campfire fishing_rod"},
            {"leatherworker", "leather_helmet leather_chestplate leather_leggings leather_boots leather_horse_armor saddle"},
            {"cartographer", "map item_frame globe_banner_pattern *_banner"},
            {"mason", "brick chiseled_stone_bricks dripstone_block polished_andesite polished_diorite polished_granite quartz_block quartz_pillar *_terracotta *_glazed_terracotta"},
            {"shepherd", "shears painting *_wool *_carpet *_bed *_banner"}};
    private static final String[][] SELL = {
            {"farmer", "wheat carrot potato beetroot pumpkin melon"},
            {"fletcher", "stick flint string feather tripwire_hook"},
            {"librarian", "paper book ink_sac writable_book"},
            {"cleric", "rotten_flesh gold_ingot rabbit_foot turtle_scute glass_bottle nether_wart"},
            {"armorer", "coal iron_ingot lava_bucket diamond"},
            {"toolsmith", "coal iron_ingot flint diamond"},
            {"weaponsmith", "coal iron_ingot flint diamond"},
            {"mason", "clay_ball stone andesite diorite granite quartz"},
            {"butcher", "chicken porkchop rabbit coal beef mutton dried_kelp_block sweet_berries"},
            {"fisherman", "string coal cod salmon tropical_fish pufferfish oak_boat spruce_boat jungle_boat acacia_boat dark_oak_boat"},
            {"leatherworker", "leather flint rabbit_hide turtle_scute"},
            {"cartographer", "paper glass_pane compass"},
            {"shepherd", "white_wool gray_wool black_wool brown_wool *_dye"}};

    /** One thing to buy or sell. {@code enchantment} is empty unless this is an enchanted book. */
    public record Ware(String item, String enchantment, int level) {
        public ItemStack stack() {
            if (!enchantment.isEmpty()) {
                var found = TradeCatalog.enchantment(enchantment);
                if (found != null) return EnchantmentHelper.createBook(new EnchantmentInstance(found, level));
            }
            return new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(item)));
        }

        public String name() {
            var found = enchantment.isEmpty() ? null : TradeCatalog.enchantment(enchantment);
            return found == null ? stack().getHoverName().getString() : Enchantment.getFullname(found, level).getString();
        }

        /** Whether this stack is what was asked for; a book of a higher level is fine too. */
        boolean matches(ItemStack stack) {
            if (!stack.is(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(item)))) return false;
            if (enchantment.isEmpty()) return true;
            var found = TradeCatalog.enchantment(enchantment);
            return found != null && stack.getOrDefault(DataComponents.STORED_ENCHANTMENTS, ItemEnchantments.EMPTY).getLevel(found) >= level;
        }
    }

    private TradeCatalog() {
    }

    private static Holder<Enchantment> enchantment(String name) {
        var level = Minecraft.getInstance().level;
        if (level == null) return null;
        return level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Identifier.withDefaultNamespace(name)).map(found -> (Holder<Enchantment>) found).orElse(null);
    }

    /** Everything on offer, books one by one at their highest level, with the professions that have it. */
    public static Map<Ware, String> wares(boolean buy) {
        var found = new LinkedHashMap<Ware, String>();
        for (String[] profession : buy ? BUY : SELL) {
            for (String name : profession[1].split(" ")) {
                if (name.equals("enchanted_book")) {
                    for (Ware book : books()) found.put(book, title(profession[0]));
                } else if (name.startsWith("*")) {
                    for (String color : COLORS.split(" ")) add(found, color + name.substring(1), profession[0]);
                } else {
                    add(found, name, profession[0]);
                }
            }
        }
        return found;
    }

    private static void add(Map<Ware, String> found, String name, String profession) {
        // A name this version of the game does not know is left out.
        if (BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(name)) == Items.AIR) return;
        found.merge(new Ware(name, "", 0), title(profession), (all, one) -> all + ", " + one);
    }

    private static List<Ware> books() {
        var level = Minecraft.getInstance().level;
        if (level == null) return List.of();
        var books = new ArrayList<Ware>();
        for (var enchantment : level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getTagOrEmpty(EnchantmentTags.TRADEABLE)) {
            enchantment.unwrapKey().ifPresent(key -> books.add(new Ware("enchanted_book", key.identifier().getPath(), enchantment.value().getMaxLevel())));
        }
        books.sort(Comparator.comparing(Ware::name));
        return books;
    }

    /** Professions that may have this trade. */
    static Set<String> professions(boolean buy, String item) {
        var found = new TreeSet<String>();
        for (String[] profession : buy ? BUY : SELL) {
            for (String name : profession[1].split(" ")) {
                if (name.equals(item) || name.startsWith("*") && item.endsWith(name.substring(1))) found.add(profession[0]);
            }
        }
        return found;
    }

    private static String title(String name) {
        return Character.toUpperCase(name.charAt(0)) + name.substring(1);
    }
}
