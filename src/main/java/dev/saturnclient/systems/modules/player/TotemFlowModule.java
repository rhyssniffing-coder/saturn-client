package dev.saturnclient.systems.modules.player;

import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.settings.IntSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.item.Items;
import net.minecraft.world.inventory.ContainerInput;

/** Keeps a totem in the offhand: refills it from the inventory right after one pops. */
public final class TotemFlowModule extends Module {
    private final IntSetting delay = addSetting(new IntSetting("Delay", 1, 0, 10));
    private int wait;

    public TotemFlowModule() {
        super("Instant Totem", "Refills your offhand totem after a pop without opening the inventory or moving the mouse. Auto Totem is the slower, adjustable version.", Category.COMBAT);
    }

    @Override
    public void tick(Minecraft client) {
        if (client.player == null || client.gameMode == null) {
            return;
        }
        if (client.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) {
            wait = delay.get();
            return;
        }
        if (client.gui.screen() != null && !(client.gui.screen() instanceof InventoryScreen)) {
            return;
        }
        if (wait-- > 0) {
            return;
        }
        var inventory = client.player.getInventory();
        for (int i = 0; i < 36; i++) {
            if (!inventory.getItem(i).is(Items.TOTEM_OF_UNDYING)) {
                continue;
            }
            int slot = i < 9 ? 36 + i : i;
            
            client.gameMode.handleContainerInput(client.player.inventoryMenu.containerId, slot, 40, ContainerInput.SWAP, client.player);
            wait = delay.get();
            return;
        }
    }
}
