package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.settings.MillisecondsSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.time.GameTime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;

abstract class KeyThrowModule extends Module {
    private static final long NANOS_PER_MS = 1_000_000L;
    /** The switch back never lands in the throw tick, keeping the packet order sane. */
    private static final long MIN_SWITCH_BACK_MS = 50;
    private final MillisecondsSetting throwDelay = addSetting(new MillisecondsSetting("Throw delay (ms)", 50, 0, 1000));
    private final MillisecondsSetting switchBackDelay = addSetting(new MillisecondsSetting("Swap back delay (ms)", 50, 0, 1000));
    private final BooleanSetting fromInventory = addSetting(new BooleanSetting("Use inventory", true));
    private final Item item;
    private LocalPlayer player;
    private ClientLevel level;
    private int originalSlot = -1;
    private int selectedSlot = -1;
    private boolean thrown;
    private long readyAt;

    protected KeyThrowModule(String name, String description, Item item) {
        super(name, description, Category.COMBAT);
        this.item = item;
    }

    @Override
    protected void onEnable() {
        var client = Minecraft.getInstance();
        player = client.player;
        level = client.level;
        originalSlot = selectedSlot = -1;
        thrown = false;
        if (!valid(client)) {
            setEnabled(false);
            return;
        }
        var inventory = player.getInventory();
        int slot = player.getMainHandItem().is(item) ? inventory.getSelectedSlot()
                : InventoryUtils.findHotbar(inventory, item);
        if (slot < 0 && fromInventory.get()) slot = InventoryUtils.fetch(client, item);
        if (slot < 0 || player.getCooldowns().isOnCooldown(inventory.getItem(slot))
                || !SlotSelection.begin(this, inventory)) {
            setEnabled(false);
            return;
        }
        originalSlot = inventory.getSelectedSlot();
        selectedSlot = slot;
        if (!SlotSelection.select(this, inventory, selectedSlot)) {
            setEnabled(false);
            return;
        }
        SlotSelection.syncCarriedItem(client);
        readyAt = GameTime.nanos() + throwDelay.get() * NANOS_PER_MS;
    }

    public void beforeTick(Minecraft client) {
        if (isEnabled() && (!valid(client) || !ownsSlot())) setEnabled(false);
    }

    @Override
    public void tickInput(Minecraft client) {
        if (!valid(client) || !ownsSlot()) {
            setEnabled(false);
            return;
        }
        if (GameTime.nanos() < readyAt) return;
        if (thrown) {
            setEnabled(false);
            return;
        }
        var stack = player.getMainHandItem();
        if (!stack.is(item) || player.getCooldowns().isOnCooldown(stack)) {
            setEnabled(false);
            return;
        }
        SaturnClient.ROTATIONS.holdLocalRotation(client, false);
        var animation = stack.getInteractAnimation();
        var result = client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
        if (!(result instanceof InteractionResult.Success success)) {
            setEnabled(false);
            return;
        }
        thrown = true;
        readyAt = GameTime.nanos() + Math.max(MIN_SWITCH_BACK_MS, switchBackDelay.get()) * NANOS_PER_MS;
        if (success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
            player.swing(InteractionHand.MAIN_HAND, animation, false);
        }
    }

    private boolean valid(Minecraft client) {
        return player != null && client.player == player && level != null && client.level == level
                && client.gameMode != null && player.isAlive() && !player.isSpectator()
                && !player.isUsingItem() && !player.isHandsBusy() && !player.isPassenger()
                && Gameplay.focused(client)
                && player.containerMenu == player.inventoryMenu;
    }

    private boolean ownsSlot() {
        return player != null && SlotSelection.owns(this, player.getInventory())
                && player.getInventory().getSelectedSlot() == selectedSlot;
    }

    @Override
    protected void onDisable() {
        var client = Minecraft.getInstance();
        boolean current = player != null && client.player == player && client.level == level;
        boolean owned = current && SlotSelection.owns(this, player.getInventory());
        boolean restore = owned && player.getInventory().getSelectedSlot() == selectedSlot;
        SlotSelection.complete(this, restore ? originalSlot : -1);
        if (restore) SlotSelection.syncCarriedItem(client);
        player = null;
        level = null;
        originalSlot = selectedSlot = -1;
        thrown = false;
        readyAt = 0;
    }

    @EventHandler(priority = 80)
    private void onPreTick(PreTickEvent event) {
        beforeTick(event.client());
    }
}
