package dev.saturnclient.systems.bots;

import dev.saturnclient.utils.rotation.Rotation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownExperienceBottle;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Mends the armor with as few bottles as possible: every piece to the same durability, taking a piece off once it is
 * there so that the rest of the experience goes to the others, and counting experience that is still in the air.
 */
final class BotMend {
    private static final EquipmentSlot[] ARMOR = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final int FIRST_ARMOR_MENU_SLOT = 5;
    private static final int HOTBAR_MENU_START = 36;
    private static final double ORB_RANGE = 5;
    private static final int WAIT_TICKS = 60;
    private static final int THROW_TICKS = 4;
    private static final int WORTHWHILE = 30;

    private final Map<EquipmentSlot, Item> removed = new EnumMap<>(EquipmentSlot.class);
    private boolean busy;
    private int goal;
    private int waited;
    private int thrownAt;

    boolean busy() {
        return busy;
    }

    /** Forgets everything after a death or a world change, when the armor is no longer the same. */
    void reset() {
        busy = false;
        removed.clear();
    }

    /** Some armor is still in the inventory. */
    boolean undressed() {
        return !removed.isEmpty();
    }

    boolean wanted(Minecraft client, int startAt) {
        int bottles = bottles(client);
        var pieces = worn(client.player);
        if (bottles == 0 || pieces.isEmpty()) return false;
        int lowest = Integer.MAX_VALUE;
        for (var stack : pieces) lowest = Math.min(lowest, left(stack));
        return lowest <= startAt && goalFor(pieces, bottles) >= lowest + WORTHWHILE;
    }

    void begin(Minecraft client) {
        goal = goalFor(worn(client.player), bottles(client));
        busy = true;
        waited = 0;
        thrownAt = client.player.tickCount - THROW_TICKS;
        removed.clear();
    }

    String status(Minecraft client) {
        int missing = missing(client.player);
        return "to " + goal + " durability, " + MendPlan.experience(missing) + " xp left, about " + MendPlan.bottles(missing) + " bottles";
    }

    /** Runs one step. Armor is always back on once this turns not busy. */
    void tick(Minecraft client, BotItemUse itemUse, boolean undress) {
        var player = client.player;
        if (player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()) return;
        // A damaged mending item in the offhand would take its share of the experience.
        if (mends(player, player.getOffhandItem()) && player.getOffhandItem().isDamaged()) {
            if (!BotInventory.offhand(client, stack -> stack.is(Items.TOTEM_OF_UNDYING))) {
                BotInventory.offhand(client, stack -> stack.is(Items.GOLDEN_APPLE) || stack.is(Items.EXPERIENCE_BOTTLE));
            }
            return;
        }
        int missing = missing(player);
        if (undress && missing > 0 && takeOff(client)) return;
        int coming = MendPlan.DURABILITY_PER_EXPERIENCE * experienceInAir(client);
        if (missing == 0 || coming == 0 && bottles(client) == 0 && !itemUse.busy() || waited > WAIT_TICKS) {
            finish(client);
            return;
        }
        if (coming >= missing) {
            waited++;
            return;
        }
        waited = 0;
        if (player.tickCount - thrownAt < THROW_TICKS || itemUse.busy()) return;
        if (itemUse.begin(client, stack -> stack.is(Items.EXPERIENCE_BOTTLE), new Rotation(player.getYRot(), 90), false)) {
            thrownAt = player.tickCount;
        }
    }

    /** Puts everything back on at once and stops. */
    void finish(Minecraft client) {
        busy = false;
        dress(client);
    }

    void dress(Minecraft client) {
        var player = client.player;
        if (removed.isEmpty() || player == null || client.gameMode == null || player.containerMenu != player.inventoryMenu) return;
        var inventory = player.getInventory();
        for (int index = 0; index < ARMOR.length; index++) {
            Item item = removed.get(ARMOR[index]);
            if (item == null) continue;
            if (!player.getItemBySlot(ARMOR[index]).isEmpty()) {
                removed.remove(ARMOR[index]);
                continue;
            }
            int best = -1;
            for (int slot = 0; slot < inventory.getNonEquipmentItems().size(); slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (stack.is(item) && (best < 0 || left(stack) > left(inventory.getItem(best)))) best = slot;
            }
            if (best >= 0) move(client, best < 9 ? HOTBAR_MENU_START + best : best);
            if (best < 0 || !player.getItemBySlot(ARMOR[index]).isEmpty()) removed.remove(ARMOR[index]);
        }
    }

    private boolean takeOff(Minecraft client) {
        var player = client.player;
        var inventory = player.getInventory();
        if (BotSupplies.empty(inventory, 0, inventory.getNonEquipmentItems().size()) < 2) return false;
        for (int index = 0; index < ARMOR.length; index++) {
            ItemStack stack = player.getItemBySlot(ARMOR[index]);
            // A piece without damage takes no experience, so it can stay on.
            if (!stack.isDamaged() || !mends(player, stack) || left(stack) < goal) continue;
            removed.put(ARMOR[index], stack.getItem());
            move(client, FIRST_ARMOR_MENU_SLOT + index);
            return true;
        }
        return false;
    }

    private static void move(Minecraft client, int menuSlot) {
        client.gameMode.handleContainerInput(client.player.inventoryMenu.containerId, menuSlot, 0, ContainerInput.QUICK_MOVE, client.player);
    }

    private int missing(LocalPlayer player) {
        var pieces = worn(player);
        int[] left = new int[pieces.size()];
        for (int piece = 0; piece < left.length; piece++) left[piece] = left(pieces.get(piece));
        return MendPlan.missing(left, goal);
    }

    private static int goalFor(List<ItemStack> pieces, int bottles) {
        int[] left = new int[pieces.size()];
        int[] max = new int[pieces.size()];
        for (int piece = 0; piece < left.length; piece++) {
            left[piece] = left(pieces.get(piece));
            max[piece] = pieces.get(piece).getMaxDamage();
        }
        return left.length == 0 ? 0 : MendPlan.goal(left, max, bottles);
    }

    private static List<ItemStack> worn(LocalPlayer player) {
        List<ItemStack> pieces = new ArrayList<>();
        for (var slot : ARMOR) {
            ItemStack stack = player.getItemBySlot(slot);
            if (stack.isDamageableItem() && mends(player, stack)) pieces.add(stack);
        }
        return pieces;
    }

    private static int experienceInAir(Minecraft client) {
        var area = client.player.getBoundingBox().inflate(ORB_RANGE);
        int experience = client.level.getEntitiesOfClass(ThrownExperienceBottle.class, area).size() * MendPlan.BOTTLE_EXPERIENCE;
        for (var orb : client.level.getEntitiesOfClass(ExperienceOrb.class, area)) experience += orb.getValue();
        return experience;
    }

    private static int bottles(Minecraft client) {
        int bottles = client.player.getOffhandItem().is(Items.EXPERIENCE_BOTTLE) ? client.player.getOffhandItem().getCount() : 0;
        for (var stack : client.player.getInventory().getNonEquipmentItems()) {
            if (stack.is(Items.EXPERIENCE_BOTTLE)) bottles += stack.getCount();
        }
        return bottles;
    }

    private static int left(ItemStack stack) {
        return stack.getMaxDamage() - stack.getDamageValue();
    }

    private static boolean mends(LocalPlayer player, ItemStack stack) {
        if (stack.isEmpty() || !stack.has(DataComponents.MAX_DAMAGE)) return false;
        var mending = player.level().registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.MENDING);
        return mending.map(holder -> EnchantmentHelper.getItemEnchantmentLevel(holder, stack) > 0).orElse(false);
    }
}
