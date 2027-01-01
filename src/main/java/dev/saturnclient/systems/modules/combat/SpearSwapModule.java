package dev.saturnclient.systems.modules.combat;

import net.minecraft.world.item.ItemStack;
import java.util.function.Predicate;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.mixin.MinecraftAttackInvoker;
import dev.saturnclient.settings.BindModeSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.player.AttributeSwap;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * Documented state machine (no bypass claims):
 * <ol>
 *   <li>IDLE: no slot ownership; wait for {@code nextSwapTick} and a ready attack.</li>
 *   <li>ARMED: a Lunge spear is in the hotbar and {@link SlotSelection} ownership is acquired.</li>
 *   <li>SWAPPED: {@code originalSlot} and {@code spearSlot} are recorded; the spear is equipped.</li>
 *   <li>ATTACKED: piercing attacks are sent and {@code restoreTick} is scheduled.</li>
 *   <li>RESTORE/COOLDOWN: verify ownership, restore the original slot, release ownership,
 *       and schedule the next swap.</li>
 * </ol>
 * Ownership conflicts or a player/world change always unwind to IDLE.
 */
public final class SpearSwapModule extends Module {
    private final BooleanSetting fastSpear = addSetting(new BooleanSetting("FastSpear", false));
    private final BooleanSetting clickSimulation = addSetting(new BooleanSetting("Click simulation", false));
    private final IntSetting attacks = addSetting(new IntSetting("Attacks", 1, 1, 10));
    private final IntSetting swapBackDelay = addSetting(new IntSetting("Swap back delay", 2, 1, 20));
    private final IntSetting cooldown = addSetting(new IntSetting("Cooldown", 0, 0, 10));
    private final BooleanSetting fromInventory = addSetting(new BooleanSetting("Use inventory", true));
    private LocalPlayer swappedPlayer;
    private int originalSlot = -1;
    private int spearSlot = -1;
    private long ticks;
    private long restoreTick;
    private long nextSwapTick;
    private boolean attacked;

    public SpearSwapModule() {
        super("Spear Swap", "Swaps to a Lunge spear, stabs, and goes back to the item you were holding.", Category.COMBAT);
    }

    @Override
    protected void onEnable() {
        nextSwapTick = ticks;
    }

    @Override
    public void tickInput(Minecraft client) {
        var player = client.player;
        if (!Gameplay.canAct(client) || client.gameMode == null
                || player.isUsingItem() || player.isHandsBusy()) {
            return;
        }
        if (originalSlot >= 0) {
            return;
        }
        if (SlotSelection.isOwned() || ticks < nextSwapTick) {
            return;
        }
        if (!fastSpear.get() && player.getAttackStrengthScale(0) < 1) {
            return;
        }

        int slot = findSpear(client, player);
        if (slot < 0) {
            if (bindMode().get() == BindModeSetting.Mode.TOGGLE) {
                setEnabled(false);
            }
            return;
        }
        var spear = player.getInventory().getItem(slot);
        var piercingWeapon = spear.get(DataComponents.PIERCING_WEAPON);
        if (piercingWeapon == null) {
            return;
        }
        var inventory = player.getInventory();
        if (!SlotSelection.begin(this, inventory)) {
            return;
        }
        swappedPlayer = player;
        originalSlot = inventory.getSelectedSlot();
        spearSlot = slot;
        if (!AttributeSwap.swap(client, slot)) {
            restore(client);
            return;
        }
        attacked = false;
        tryAttack(client);
    }

    private void tryAttack(Minecraft client) {
        var player = client.player;
        var spear = player.getMainHandItem();
        var piercingWeapon = spear.get(DataComponents.PIERCING_WEAPON);
        var lunge = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.LUNGE);
        if (piercingWeapon == null || !spear.is(ItemTags.SPEARS)
                || EnchantmentHelper.getItemEnchantmentLevel(lunge, spear) <= 0) {
            restore(client);
            return;
        }
        if (clickSimulation.get()) {
            // Simulated clicks run vanilla's full attack flow - crosshair target,
            // swing animation, attack-strength ticker - instead of sending the
            // pierce packet bare. Aim at the target or the click only swings.
            var invoker = (MinecraftAttackInvoker) client;
            boolean clicked = false;
            for (int attack = 0; attack < attacks.get(); attack++) {
                clicked |= invoker.saturn$attack();
            }
            if (!clicked) {
                restore(client);
                return;
            }
        } else {
            for (int attack = 0; attack < attacks.get(); attack++) {
                AttackUtils.piercingAttack(client);
            }
        }
        attacked = true;
        restoreTick = ticks + swapBackDelay.get();
    }

    public void tickSwap(Minecraft client) {
        ticks++;
        if (originalSlot < 0) {
            return;
        }
        if (!isCurrentSwap(client) || !swappedPlayer.isAlive() || (attacked && ticks >= restoreTick)) {
            restore(client);
            if (bindMode().get() == BindModeSetting.Mode.TOGGLE) {
                setEnabled(false);
            }
        }
    }

    @Override
    protected void onDisable() {
        restore(Minecraft.getInstance());
    }

    private boolean isCurrentSwap(Minecraft client) {
        return client.player == swappedPlayer && client.level == swappedPlayer.level()
                && SlotSelection.owns(this, swappedPlayer.getInventory())
                && swappedPlayer.getInventory().getSelectedSlot() == spearSlot;
    }

    private void restore(Minecraft client) {
        if (originalSlot < 0) {
            return;
        }
        if (isCurrentSwap(client)) {
            AttributeSwap.swap(client, originalSlot);
            int repeatDelay = attacked && isEnabled() && bindMode().get() == BindModeSetting.Mode.HOLD
                    ? cooldown.get() : 0;
            nextSwapTick = ticks + Math.max(fastSpear.get() ? 1 : 0, repeatDelay);
        }
        SlotSelection.complete(this, -1);
        swappedPlayer = null;
        originalSlot = -1;
        spearSlot = -1;
        restoreTick = 0;
        attacked = false;
    }

    private int findSpear(Minecraft client, LocalPlayer player) {
        var lunge = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.LUNGE);
        Predicate<ItemStack> wanted = stack -> stack.is(ItemTags.SPEARS)
                && EnchantmentHelper.getItemEnchantmentLevel(lunge, stack) > 0;
        int slot = InventoryUtils.findHotbar(player.getInventory(), wanted);
        return slot < 0 && fromInventory.get() ? InventoryUtils.fetch(client, wanted) : slot;
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 170)
    private void onPreTick(PreTickEvent event) {
        tickSwap(event.client());
    }
}
