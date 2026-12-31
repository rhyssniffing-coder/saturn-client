package dev.saturnclient.systems.kits;

import com.google.gson.JsonObject;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.enchantment.ItemEnchantments;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * What a layout remembers about one item: enough to tell a healing from a strength potion and a Breach from a Density mace.
 *
 * @param effects potion effects with their level, counted from 0
 * @param traits  enchantments with their level, and the name somebody gave the item
 */
record KitItem(String item, Map<String, Integer> effects, Map<String, Integer> traits) {
    static final int NONE = -1;
    private static final int SAME = 100, SIMILAR = 40, LEVELS = 20, TRAITS = 30;
    private static final List<TagKey<Item>> FAMILIES = List.of(ItemTags.SWORDS, ItemTags.AXES, ItemTags.PICKAXES, ItemTags.SHOVELS,
            ItemTags.HOES, ItemTags.SPEARS, ItemTags.ARROWS, ItemTags.SHULKER_BOXES, ItemTags.PLANKS, ItemTags.WOOL,
            ItemTags.HEAD_ARMOR, ItemTags.CHEST_ARMOR, ItemTags.LEG_ARMOR, ItemTags.FOOT_ARMOR);

    static KitItem of(ItemStack stack) {
        if (stack.isEmpty()) return null;
        var effects = new TreeMap<String, Integer>();
        var potion = stack.get(DataComponents.POTION_CONTENTS);
        if (potion != null) {
            for (var effect : potion.getAllEffects()) effects.put(effect.getEffect().getRegisteredName(), effect.getAmplifier());
        }
        var traits = new TreeMap<String, Integer>();
        for (var type : List.of(DataComponents.ENCHANTMENTS, DataComponents.STORED_ENCHANTMENTS)) {
            for (var entry : stack.getOrDefault(type, ItemEnchantments.EMPTY).entrySet()) traits.put(entry.getKey().getRegisteredName(), entry.getIntValue());
        }
        var name = stack.get(DataComponents.CUSTOM_NAME);
        if (name != null) traits.put("name " + name.getString(), 1);
        var rocket = stack.get(DataComponents.FIREWORKS);
        if (rocket != null && !rocket.explosions().isEmpty()) traits.put("explodes", 1);
        return new KitItem(BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(), effects, traits);
    }

    private Item type() {
        var id = Identifier.tryParse(item);
        return id == null ? Items.AIR : BuiltInRegistries.ITEM.getValue(id);
    }

    /** How well a stack fills this place: {@link #NONE} when it is something else, more for a closer match. */
    int score(ItemStack stack) {
        return stack.isEmpty() ? NONE : score(of(stack));
    }

    int score(KitItem other) {
        boolean arrows = type().builtInRegistryHolder().is(ItemTags.ARROWS);
        boolean sameEffects = effects.keySet().equals(other.effects.keySet());
        if (!sameEffects && !arrows) return NONE;
        if (!item.equals(other.item) || !sameEffects) return similar(other) ? SIMILAR : NONE;
        int score = SAME + (effects.equals(other.effects) ? LEVELS : 0);
        var all = new TreeMap<>(traits);
        all.putAll(other.traits);
        if (all.isEmpty()) return score + TRAITS;
        int shared = 0;
        for (String trait : all.keySet()) {
            Integer mine = traits.get(trait), theirs = other.traits.get(trait);
            if (mine != null && theirs != null) shared += mine.equals(theirs) ? 2 : 1;
        }
        return score + TRAITS * shared / (2 * all.size());
    }

    /** A netherite sword where the layout has a diamond one, or another kind of golden apple. */
    private boolean similar(KitItem other) {
        var mine = type().builtInRegistryHolder();
        var theirs = other.type().builtInRegistryHolder();
        for (var family : FAMILIES) if (mine.is(family) && theirs.is(family)) return true;
        return apple(type()) && apple(other.type());
    }

    private static boolean apple(Item item) {
        return item == Items.GOLDEN_APPLE || item == Items.ENCHANTED_GOLDEN_APPLE;
    }

    boolean armor() {
        var type = type().builtInRegistryHolder();
        return type.is(ItemTags.HEAD_ARMOR) || type.is(ItemTags.CHEST_ARMOR) || type.is(ItemTags.LEG_ARMOR) || type.is(ItemTags.FOOT_ARMOR);
    }

    /** The same kind of thing, whatever its enchantments and name. */
    KitItem kind() {
        return new KitItem(item, effects, Map.of());
    }

    /** A stack to draw. It has the look of the saved item, not its real enchantments. */
    ItemStack icon() {
        var stack = new ItemStack(type());
        if (stack.isEmpty()) return stack;
        if (!effects.isEmpty()) {
            var list = new ArrayList<MobEffectInstance>();
            effects.forEach((id, level) -> {
                var found = Identifier.tryParse(id);
                if (found != null) BuiltInRegistries.MOB_EFFECT.get(found).ifPresent(effect -> list.add(new MobEffectInstance(effect, 1, level)));
            });
            stack.set(DataComponents.POTION_CONTENTS, new PotionContents(Optional.empty(), Optional.empty(), list, Optional.empty()));
        }
        if (traits.keySet().stream().anyMatch(trait -> trait.contains(":") && !trait.startsWith("name "))) stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        return stack;
    }

    /** "Mace, Density V, Wind burst III", for the line under the slots. */
    String title() {
        String name = new ItemStack(type()).getHoverName().getString();
        for (String trait : traits.keySet()) if (trait.startsWith("name ")) name = trait.substring(5);
        var text = new StringBuilder(name);
        effects.forEach((id, level) -> text.append(", ").append(words(id)).append(level > 0 ? " " + (level + 1) : ""));
        traits.forEach((id, level) -> {
            if (id.contains(":") && !id.startsWith("name ")) text.append(", ").append(words(id)).append(' ').append(level);
        });
        return text.toString();
    }

    private static String words(String id) {
        String plain = id.substring(id.indexOf(':') + 1).replace('_', ' ');
        return plain.isEmpty() ? id : Character.toUpperCase(plain.charAt(0)) + plain.substring(1);
    }

    JsonObject json() {
        var json = new JsonObject();
        json.addProperty("item", item);
        write(json, "effects", effects);
        write(json, "traits", traits);
        return json;
    }

    private static void write(JsonObject json, String name, Map<String, Integer> values) {
        if (values.isEmpty()) return;
        var object = new JsonObject();
        values.forEach(object::addProperty);
        json.add(name, object);
    }

    static KitItem read(JsonObject json) {
        return new KitItem(json.get("item").getAsString(), read(json, "effects"), read(json, "traits"));
    }

    private static Map<String, Integer> read(JsonObject json, String name) {
        var values = new TreeMap<String, Integer>();
        if (json.has(name)) json.getAsJsonObject(name).entrySet().forEach(entry -> values.put(entry.getKey(), entry.getValue().getAsInt()));
        return values;
    }
}
