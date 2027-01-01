package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.CombatLabState;
import dev.saturnclient.utils.combat.ShieldBlockUtils;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * Hits with the sword's damage and charge and the mace's Breach: the slot changes in the same tick as the hit, before
 * the game has given you the mace's own numbers.
 */
public final class BreachSwapModule extends Module {
    private final IntSetting armor = addSetting(new IntSetting("Least armor points", 8, 1, 20));
    private final BooleanSetting axes = addSetting(new BooleanSetting("With axes too", false));
    private final BooleanSetting playersOnly = addSetting(new BooleanSetting("Players only", true));
    private final IntSetting swapBackDelay = addSetting(new IntSetting("Swap back delay", 1, 1, 10));

    private LocalPlayer swappedPlayer;
    private int originalSlot = -1, maceSlot = -1;
    private long ticks, restoreTick;

    public BreachSwapModule() {
        super("Breach Swap", "When you hit someone in armor with your sword, swaps to your Breach mace for that one hit. You keep the sword's damage and most of their armor is ignored.", Category.COMBAT);
    }

    /** After Shield Breaker, which needs the axe more than this needs the mace. */
    @EventHandler(priority = 70)
    private void onAttack(AttackEvent event) {
        var client = event.client();
        var player = client.player;
        if (player == null || client.level == null || client.gameMode == null || player.isSpectator() || SlotSelection.isOwned()) return;
        ItemStack held = player.getMainHandItem();
        if (!held.is(ItemTags.SWORDS) && !(axes.get() && held.is(ItemTags.AXES))) return;
        if (!(client.level.getEntity(event.entityId()) instanceof LivingEntity target) || !target.isAlive()
                || playersOnly.get() && !(target instanceof Player) || target.getArmorValue() < armor.get()) return;
        // A shield stops the mace as well; an axe has to stay in the hand to break it.
        if (target instanceof Player blocker && ShieldBlockUtils.wouldBlockAttack(client, blocker)) return;
        var inventory = player.getInventory();
        int selected = inventory.getSelectedSlot();
        int mace = InventoryUtils.findHotbar(inventory, stack -> breaches(client, stack));
        if (mace < 0 || !SlotSelection.begin(this, inventory)) return;
        SlotSelection.select(this, inventory, mace);
        SlotSelection.syncCarriedItem(client);
        swappedPlayer = player;
        originalSlot = selected;
        maceSlot = mace;
        restoreTick = ticks + swapBackDelay.get();
        CombatLabState.report("Breach Swap", "Mace swap", CombatLabState.Phase.SWAP, target.getName().getString(), mace, "owned");
    }

    private static boolean breaches(Minecraft client, ItemStack stack) {
        return stack.is(Items.MACE) && client.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.BREACH)
                .map(breach -> EnchantmentHelper.getItemEnchantmentLevel(breach, stack) > 0).orElse(false);
    }

    @EventHandler(priority = 160)
    private void onPreTick(PreTickEvent event) {
        ticks++;
        if (originalSlot >= 0 && ticks >= restoreTick) restore(event.client());
    }

    private void restore(Minecraft client) {
        if (originalSlot < 0) return;
        if (swappedPlayer == client.player && SlotSelection.owns(this, swappedPlayer.getInventory())) {
            // You scrolled to something else meanwhile: that stays.
            boolean untouched = swappedPlayer.getInventory().getSelectedSlot() == maceSlot;
            SlotSelection.complete(this, untouched ? originalSlot : -1);
            SlotSelection.syncCarriedItem(client);
        } else {
            SlotSelection.complete(this, -1);
        }
        swappedPlayer = null;
        originalSlot = maceSlot = -1;
    }

    @Override
    protected void onDisable() {
        restore(Minecraft.getInstance());
    }
}
