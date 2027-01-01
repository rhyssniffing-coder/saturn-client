package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.MillisecondsSetting;
import dev.saturnclient.systems.kits.KitSorterModule;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.Arrays;
import java.util.Set;

/** Fills the hotbar slots you just used up with more TNT minecarts and rails from the backpack. */
public final class CartRefillModule extends Module {
    private static final Set<Item> RAILS = Set.of(Items.RAIL, Items.POWERED_RAIL, Items.DETECTOR_RAIL, Items.ACTIVATOR_RAIL);

    private final BooleanSetting carts = addSetting(new BooleanSetting("TNT minecarts", true));
    private final BooleanSetting rails = addSetting(new BooleanSetting("Rails", true));
    private final MillisecondsSetting delay = addSetting(new MillisecondsSetting("Delay", 100, 0, 1000));

    /** What each hotbar slot held last; only slots that ran out are refilled, never ones that were always empty. */
    private final Item[] held = new Item[Inventory.getSelectionSize()];
    private LocalPlayer known;
    /** When the slot that ran out may be filled, 0 while none has. */
    private long readyAt;

    public CartRefillModule() {
        super("Cart Refill", "When you use up a TNT minecart or your rails, puts more from your backpack into the same hotbar slot.", Category.COMBAT);
    }

    @Override
    protected void onEnable() {
        forget();
    }

    private void forget() {
        Arrays.fill(held, null);
        readyAt = 0;
    }

    private boolean wanted(ItemStack stack) {
        return carts.get() && stack.is(Items.TNT_MINECART) || rails.get() && RAILS.contains(stack.getItem());
    }

    @Override
    public void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player != known || player.isDeadOrDying() || player.isSpectator()) {
            known = player;
            forget();
            return;
        }
        // Whatever you move yourself in a window is not something that ran out.
        if (client.gui.screen() instanceof AbstractContainerScreen<?> || player.containerMenu != player.inventoryMenu
                || SaturnClient.MODULES.get(KitSorterModule.class).sorting()) {
            forget();
            return;
        }
        var inventory = player.getInventory();
        int empty = -1;
        for (int slot = 0; slot < held.length; slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (!stack.isEmpty()) held[slot] = wanted(stack) ? stack.getItem() : null;
            else if (held[slot] != null && empty < 0) empty = slot;
        }
        if (empty < 0) {
            readyAt = 0;
            return;
        }
        if (readyAt == 0) readyAt = System.nanoTime() + delay.get() * 1_000_000L;
        if (System.nanoTime() < readyAt || SlotSelection.isOwned() || player.isUsingItem() || !player.inventoryMenu.getCarried().isEmpty()) return;
        int source = backpack(inventory, held[empty]);
        if (source < 0) {
            held[empty] = null;
            return;
        }
        InventoryUtils.swapPlayerInventoryItem(client, source, empty);
        readyAt = 0;
    }

    /** The same item first; for rails any other kind will do. */
    private static int backpack(Inventory inventory, Item item) {
        int other = -1;
        for (int slot = Inventory.getSelectionSize(); slot < inventory.getNonEquipmentItems().size(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.is(item)) return slot;
            if (other < 0 && RAILS.contains(item) && RAILS.contains(stack.getItem())) other = slot;
        }
        return other;
    }
}
