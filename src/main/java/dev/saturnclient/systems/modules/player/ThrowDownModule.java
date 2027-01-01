package dev.saturnclient.systems.modules.player;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;

/**
 * Takes a throwable to hand, looks straight down, throws it at your feet and goes back to the item you held.
 * The modules built on it say which items count and when to throw them.
 */
public abstract class ThrowDownModule extends Module {
    private final int priority;
    private static final float DOWN = 90;
    private IntSetting switchDelay;
    private IntSetting throwDelay;
    private IntSetting swapBackDelay;
    private RotationSettings rotations;
    private InteractionHand hand;
    private int originalSlot = -1;
    private int selectedSlot = -1;
    private int ticks;
    private int switchedAt;
    private int thrownAt = Integer.MIN_VALUE / 2;
    private int finishedAt = -1;

    protected ThrowDownModule(String name, String description, Category category, int priority) {
        super(name, description, category);
        this.priority = priority;
    }

    /** Adds the timing and aim settings; a module calls this after its own, so those stand on top. */
    protected final void addThrowSettings(int throwTicks) {
        switchDelay = addSetting(new IntSetting("Switch delay", 1, 0, 20));
        throwDelay = addSetting(new IntSetting("Throw delay", throwTicks, 1, 20));
        swapBackDelay = addSetting(new IntSetting("Swap back delay", 2, 1, 20));
        rotations = new RotationSettings(this::addSetting);
    }

    /** True for a stack worth throwing right now. */
    protected abstract boolean throwable(LocalPlayer player, ItemStack stack);

    /** True while the module wants to throw and carries something for it. */
    protected abstract boolean wanted(LocalPlayer player);

    /** Runs after each throw. */
    protected void thrown(LocalPlayer player, ItemStack stack) {
    }

    protected final boolean carries(LocalPlayer player) {
        return throwable(player, player.getOffhandItem())
                || InventoryUtils.findHotbar(player.getInventory(), stack -> throwable(player, stack)) >= 0;
    }

    @Override
    protected void onEnable() {
        hand = null;
        originalSlot = selectedSlot = -1;
        finishedAt = -1;
    }

    public void beforeTick(Minecraft client) {
        ticks++;
        if (hand == null) return;
        if (!ready(client) || SaturnClient.ROTATIONS.hasHigherPriority(priority) || !wanted(client.player)) finish(client);
        if (finishedAt >= 0 && ticks - finishedAt >= swapBackDelay.get()) release(client);
    }

    @Override
    public void tick(Minecraft client) {
        if (hand == null || finishedAt >= 0 || !ready(client)) return;
        rotations.request(client, new Rotation(client.player.getYRot(), DOWN), priority);
    }

    @Override
    public void tickInput(Minecraft client) {
        if (!ready(client)) return;
        var player = client.player;
        if (hand == null) {
            if (finishedAt < 0 && !SaturnClient.ROTATIONS.hasHigherPriority(priority) && wanted(player)) start(client);
            return;
        }
        if (finishedAt >= 0) return;
        if (hand == InteractionHand.MAIN_HAND && (!SlotSelection.owns(this, player.getInventory())
                || player.getInventory().getSelectedSlot() != selectedSlot)) {
            hand = null;
            originalSlot = selectedSlot = -1;
            return;
        }
        var stack = player.getItemInHand(hand);
        if (!throwable(player, stack)) {
            finish(client);
            return;
        }
        var current = rotations.current(client);
        var server = SaturnClient.ROTATIONS.serverRotation();
        var packet = SaturnClient.ROTATIONS.packetRotation();
        if (current.pitch() < DOWN - 0.5f || rotations.silent() && (server == null || server.pitch() < DOWN - 0.5f
                || packet != null && packet.pitch() < DOWN - 0.5f)
                || ticks - switchedAt < switchDelay.get() || ticks - thrownAt < throwDelay.get()) {
            return;
        }
        var animation = stack.getInteractAnimation();
        var used = stack.copy();
        var result = client.gameMode.useItem(player, hand);
        if (!(result instanceof InteractionResult.Success success)) return;
        thrownAt = ticks;
        thrown(player, used);
        if (success.swingSource() == InteractionResult.SwingSource.PREDICTED) player.swing(hand, animation, false);
    }

    private void start(Minecraft client) {
        var player = client.player;
        if (throwable(player, player.getOffhandItem())) {
            hand = InteractionHand.OFF_HAND;
            switchedAt = ticks - switchDelay.get();
            return;
        }
        var inventory = player.getInventory();
        int slot = InventoryUtils.findHotbar(inventory, stack -> throwable(player, stack));
        if (slot < 0 || !SlotSelection.begin(this, inventory)) return;
        originalSlot = inventory.getSelectedSlot();
        if (!SlotSelection.select(this, inventory, slot)) {
            SlotSelection.complete(this, -1);
            originalSlot = -1;
            return;
        }
        SlotSelection.syncCarriedItem(client);
        selectedSlot = slot;
        hand = InteractionHand.MAIN_HAND;
        switchedAt = slot == originalSlot ? ticks - switchDelay.get() : ticks;
    }

    private void finish(Minecraft client) {
        if (finishedAt < 0) finishedAt = ticks;
    }

    private void release(Minecraft client) {
        var player = client.player;
        if (hand == InteractionHand.MAIN_HAND) {
            boolean restore = player != null && SlotSelection.owns(this, player.getInventory())
                    && player.getInventory().getSelectedSlot() == selectedSlot;
            SlotSelection.complete(this, restore ? originalSlot : -1);
            if (restore) SlotSelection.syncCarriedItem(client);
        }
        hand = null;
        originalSlot = selectedSlot = -1;
        finishedAt = -1;
    }

    private static boolean ready(Minecraft client) {
        var player = client.player;
        return Gameplay.canAct(client) && client.gameMode != null
                && !player.isUsingItem() && !player.isHandsBusy() && !player.isPassenger()
                && player.containerMenu == player.inventoryMenu;
    }

    @Override
    protected void onDisable() {
        if (hand != null) release(Minecraft.getInstance());
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 70)
    private void onPreTick(PreTickEvent event) {
        beforeTick(event.client());
    }
}
