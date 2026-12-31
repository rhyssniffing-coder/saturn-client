package dev.saturnclient.systems.kits;

import com.google.gson.JsonArray;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Where everything goes for one gamemode.
 *
 * @param own   made by the player, so it can be renamed and deleted
 * @param slots hotbar 0 to 8, backpack 9 to 35 and the offhand; null leaves that slot alone
 * @param worn  the armor of the kit, which only helps to recognize it
 */
public record KitLayout(String name, boolean own, List<KitItem> slots, List<KitItem> worn) {
    public static final int HOTBAR = 9, OFFHAND = 36, SIZE = 37;
    /** Armor is much the same in most gamemodes, so it says little about which one this is. */
    private static final float ARMOR_WEIGHT = .25f;

    static KitLayout blank(String name, boolean own) {
        return new KitLayout(name, own, Collections.nCopies(SIZE, null), List.of());
    }

    public boolean empty() {
        return slots.stream().allMatch(java.util.Objects::isNull);
    }

    /** The inventory in the order of {@link #slots}. */
    static ItemStack[] carried(Player player) {
        var stacks = new ItemStack[SIZE];
        for (int slot = 0; slot < SIZE; slot++) stacks[slot] = player.getInventory().getItem(slot == OFFHAND ? Inventory.SLOT_OFFHAND : slot);
        return stacks;
    }

    private static List<KitItem> worn(Player player) {
        var worn = new ArrayList<KitItem>();
        for (var slot : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)) {
            ItemStack stack = player.getItemBySlot(slot);
            if (!stack.isEmpty()) worn.add(KitItem.of(stack).kind());
        }
        return worn;
    }

    public KitLayout holding(Player player) {
        var slots = new ArrayList<KitItem>();
        for (ItemStack stack : carried(player)) slots.add(KitItem.of(stack));
        return new KitLayout(name, own, Collections.unmodifiableList(slots), worn(player));
    }

    public KitLayout swapped(int a, int b) {
        var changed = new ArrayList<>(slots);
        Collections.swap(changed, a, b);
        return new KitLayout(name, own, Collections.unmodifiableList(changed), worn);
    }

    public KitLayout without(int slot) {
        var changed = new ArrayList<>(slots);
        changed.set(slot, null);
        return new KitLayout(name, own, Collections.unmodifiableList(changed), worn);
    }

    public KitLayout renamed(String name) {
        return new KitLayout(name, own, slots, worn);
    }

    public KitLayout cleared() {
        return blank(name, own);
    }

    public ItemStack icon(int slot) {
        return slots.get(slot) == null ? ItemStack.EMPTY : slots.get(slot).icon();
    }

    public String title(int slot) {
        return slots.get(slot) == null ? "" : slots.get(slot).title();
    }

    /** 0 to 1: how much what the player has looks like this kit, wherever it lies. */
    float resemblance(Player player) {
        var have = new LinkedHashSet<KitItem>();
        for (ItemStack stack : carried(player)) if (!stack.isEmpty()) have.add(KitItem.of(stack).kind());
        have.addAll(worn(player));
        var want = new LinkedHashSet<KitItem>(worn);
        for (KitItem item : slots) if (item != null) want.add(item.kind());
        if (have.isEmpty() || want.isEmpty()) return 0;
        float found = covered(want, have), known = covered(have, want);
        return found + known == 0 ? 0 : 2 * found * known / (found + known);
    }

    /** The part of {@code these} that also is in {@code those}; a similar item counts half. */
    private static float covered(Set<KitItem> these, Collection<KitItem> those) {
        float all = 0, met = 0;
        for (KitItem item : these) {
            float weight = item.armor() ? ARMOR_WEIGHT : 1;
            int best = KitItem.NONE;
            for (KitItem other : those) best = Math.max(best, item.score(other));
            all += weight;
            met += weight * (best >= 100 ? 1 : best > 0 ? .5f : 0);
        }
        return met / all;
    }

    JsonObject json() {
        var json = new JsonObject();
        json.addProperty("name", name);
        json.addProperty("own", own);
        json.add("slots", array(slots));
        json.add("worn", array(worn));
        return json;
    }

    private static JsonArray array(List<KitItem> items) {
        var array = new JsonArray();
        for (KitItem item : items) array.add(item == null ? JsonNull.INSTANCE : item.json());
        return array;
    }

    static KitLayout read(JsonObject json) {
        var slots = new ArrayList<>(items(json.getAsJsonArray("slots")));
        while (slots.size() < SIZE) slots.add(null);
        return new KitLayout(json.get("name").getAsString(), json.get("own").getAsBoolean(),
                Collections.unmodifiableList(new ArrayList<>(slots.subList(0, SIZE))), items(json.getAsJsonArray("worn")));
    }

    private static List<KitItem> items(JsonArray array) {
        var items = new ArrayList<KitItem>();
        for (var element : array) items.add(element.isJsonNull() ? null : KitItem.read(element.getAsJsonObject()));
        return items;
    }
}
