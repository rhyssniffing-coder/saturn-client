package dev.saturnclient.systems.modules.player;

import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.settings.HeartsSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.IncomingPacketEvent;
import dev.saturnclient.mixin.EntityEventPacketAccessor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.world.item.Items;
import net.minecraft.world.inventory.ContainerInput;

/**
 * Refills the offhand totem from the inventory right after one pops. An item you put there yourself stays
 * until your health drops below the chosen limit.
 */
public final class TotemFlowModule extends Module {
    private final IntSetting delay = addSetting(new IntSetting("Delay", 1, 0, 10));
    private final HeartsSetting replaceBelow = addSetting(new HeartsSetting("Replace items below", 8, 0, 40) {
        @Override
        protected String formatValue(int value) {
            return value == 0 ? "Never" : value >= 40 ? "Always" : super.formatValue(value);
        }
    });
    private int wait;
    /** Set by the pop itself, so taking the totem out by hand in the inventory does not count as one. */
    private boolean popped;

    public TotemFlowModule() {
        super("Instant Totem", "Refills your offhand totem after a pop without opening the inventory. Other items stay in your offhand until your health drops below the limit.", Category.COMBAT);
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
        if (!wanted(client, client.player)) {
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
            popped = false;
            return;
        }
    }

    private boolean wanted(Minecraft client, LocalPlayer player) {
        if (player.isUsingItem() && player.getUsedItemHand() == net.minecraft.world.InteractionHand.OFF_HAND) return false;
        if (low(player, replaceBelow.get())) return true;
        if (!player.getOffhandItem().isEmpty()) {
            popped = false;
            return false;
        }
        return popped || client.gui.screen() == null;
    }

    /** 0 never replaces what you hold, 40 always does. */
    public static boolean low(LocalPlayer player, int limit) {
        return limit >= 40 || limit > 0 && player.getHealth() + player.getAbsorptionAmount() <= limit;
    }

    @Override
    protected void onEnable() {
        popped = false;
    }

    @EventHandler
    private void onIncomingPacket(IncomingPacketEvent event) {
        var player = Minecraft.getInstance().player;
        if (player != null && event.packet() instanceof ClientboundEntityEventPacket packet
                && packet.getEventId() == EntityEvent.PROTECTED_FROM_DEATH
                && ((EntityEventPacketAccessor) packet).saturn$entityId() == player.getId()) {
            popped = true;
        }
    }
}
