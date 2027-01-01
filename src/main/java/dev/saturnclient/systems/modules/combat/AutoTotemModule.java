package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.InputEvent;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.events.PacketSentEvent;
import dev.saturnclient.mixin.AbstractContainerScreenInvoker;
import dev.saturnclient.mixin.MouseHandlerAccessor;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.HeartsSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.player.TotemFlowModule;
import dev.saturnclient.settings.MillisecondsSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.time.GameTime;

import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.protocol.game.ServerboundContainerClosePacket;
import net.minecraft.network.protocol.game.ServerboundPlayerCommandPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Items;

import org.lwjgl.sdl.SDLMouse;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.concurrent.ThreadLocalRandom;

public final class AutoTotemModule extends Module {
    private final ModeSetting mode = addSetting(new ModeSetting("Mode", "Inventory", "Inventory", "Silent", "Grim"));
    private final BooleanSetting offhand = addSetting(new BooleanSetting("Offhand", true));
    private final IntSetting hotbarSlot = addSetting(new IntSetting("Hotbar slot", 0, 0, 9) {
        @Override
        protected String formatValue(int value) {
            return value == 0 ? "Off" : Integer.toString(value);
        }
    }.bounded());
    private final IntSetting delay = addSetting(new IntSetting("Delay (ms)", 100, 0, 1000));
    private final BooleanSetting dynamicDelay = addSetting(new BooleanSetting("Dynamic delay", true));
    private final IntSetting mouseSpeed = addSetting(new IntSetting("Mouse speed", 12, 1, 30));
    private final MillisecondsSetting closeDelay = addSetting(new MillisecondsSetting("Close delay", 150, 0, 1000));
    private final IntSetting candidates = addSetting(new IntSetting("Candidates", 4, 1, 9));
    private final BooleanSetting mouseMovement = addSetting(new BooleanSetting("Mouse movement", true));
    private final BooleanSetting lockMouse = addSetting(new BooleanSetting("Lock mouse", true));
    private final HeartsSetting replaceBelow = addSetting(new HeartsSetting("Replace items below", 40, 0, 40) {
        @Override
        protected String formatValue(int value) {
            return value == 0 ? "Never" : value >= 40 ? "Always" : super.formatValue(value);
        }
    });
    private boolean arrived;
    private boolean sentSprint;
    private Input sentInput = Input.EMPTY;
    private final FrameClock clock = new FrameClock();
    private InventoryScreen screen;
    private boolean opened;
    private boolean silentOpen;
    private boolean clicked;
    private boolean releasedKeys;
    private boolean grimHold;
    private Slot target;
    private int destination = -1;
    private long hoverStarted;
    private long swapped;
    private double cursorX = Double.NaN;
    private double cursorY = Double.NaN;
    private final java.util.ArrayDeque<DamageMark> damage = new java.util.ArrayDeque<>();
    private float lastHealth = Float.NaN;

    public AutoTotemModule() {
        super("Auto Totem", "Puts a totem in your offhand or a hotbar slot. Inventory mode opens your inventory to do it; Silent and Grim do not.", Category.COMBAT);
        mouseSpeed.visibleWhen(() -> !wantsSilent() && mouseMovement.get());
        lockMouse.visibleWhen(() -> !wantsSilent() && mouseMovement.get());
        mouseMovement.visibleWhen(() -> !wantsSilent());
        candidates.visibleWhen(() -> !wantsSilent());
        replaceBelow.visibleWhen(offhand::get);
        closeDelay.visibleWhen(() -> !grimSilent());
    }

    @Override
    public void tick(Minecraft client) {
        var player = client.player;
        if (player == null || client.gameMode == null || !player.isAlive() || player.isSpectator()
                || player.isCreative() || client.gameMode.isServerControlledInventory()) {
            damage.clear();
            lastHealth = Float.NaN;
            reset(client);
            return;
        }
        if (screen != null && client.gui.screen() != screen) {
            reset(client);
            return;
        }
        if (silentOpen && (client.gui.screen() != null || player.containerMenu != player.inventoryMenu)) {
            closeSilent(client);
            return;
        }
        trackDamage(player);
        if (swapped != 0) {
            if (GameTime.nanos() - swapped >= closeDelay.get() * 1_000_000L) {
                if (silentOpen) closeSilent(client);
                else if (opened) player.closeContainer();
                reset(client);
            }
            return;
        }

        int next = destination(client);
        if (next < 0 || !hasTotem(client, next)) {
            if (silentOpen) closeSilent(client);
            else if (screen != null && opened) player.closeContainer();
            reset(client);
            return;
        }

        if (!active()) {
            if (!client.getWindow().isFocused()) return;

            if (player.isUsingItem()) client.gameMode.releaseUsingItem(player);
            if (wantsSilent() && client.gui.screen() == null && player.containerMenu == player.inventoryMenu) {
                silentOpen = true;
                if (!grim()) {
                    releasedKeys = true;
                    KeyMapping.releaseAll();
                    if (player.isSprinting()) player.setSprinting(false);
                }
            } else if (client.gui.screen() instanceof InventoryScreen existing) {
                screen = existing;
                opened = false;
            } else if (client.gui.screen() == null) {
                screen = new InventoryScreen(player);
                opened = true;
                client.gui.setScreen(screen);
            } else {
                return;
            }
            destination = -1;
            target = null;
            cursorX = ((MouseHandlerAccessor) client.mouseHandler).saturn$xpos();
            cursorY = ((MouseHandlerAccessor) client.mouseHandler).saturn$ypos();
            clock.reset();
        }
        if (next != destination || !valid(client, target, next)) {
            destination = next;
            target = pickTotem(client, next);
            hoverStarted = 0;
            arrived = false;
        }

        if (target == null || !menu(client).getCarried().isEmpty()) {
            hoverStarted = 0;
            return;
        }
        if (!silentOpen && mouseMovement.get() && !arrived) {
            hoverStarted = 0;
            return;
        }
        long now = GameTime.nanos();
        if (hoverStarted == 0) hoverStarted = now;
        if (now - hoverStarted < effectiveDelay(client)) return;
        if (silentOpen && grim()) grimHold = true;
        if (!still()) return;

        client.gameMode.handleContainerInput(menu(client).containerId, target.index, destination,
                ContainerInput.SWAP, player);
        clicked = true;
        swapped = now;
        if (silentOpen && grim()) closeSilent(client);
    }

    @EventHandler
    private void onOverlayRender(OverlayRenderEvent event) {
        var client = event.client();
        if (!mouseMovement.get() || screen == null || target == null || swapped != 0 || client.gui.screen() != screen) return;
        var window = client.getWindow();
        var access = (AbstractContainerScreenInvoker) screen;
        double scaleX = (double) window.getScreenWidth() / window.getGuiScaledWidth();
        double scaleY = (double) window.getScreenHeight() / window.getGuiScaledHeight();
        double goalX = (access.saturn$leftPos() + target.x + 8) * scaleX;
        double goalY = (access.saturn$topPos() + target.y + 8) * scaleY;
        if (Double.isNaN(cursorX)) {
            cursorX = ((MouseHandlerAccessor) client.mouseHandler).saturn$xpos();
            cursorY = ((MouseHandlerAccessor) client.mouseHandler).saturn$ypos();
        }
        float dt = clock.nextDelta();
        double nextX = FrameClock.approach((float) cursorX, (float) goalX, mouseSpeed.get(), dt);
        double nextY = FrameClock.approach((float) cursorY, (float) goalY, mouseSpeed.get(), dt);
        if (Math.abs(nextX - goalX) < 0.5 && Math.abs(nextY - goalY) < 0.5) {
            nextX = goalX;
            nextY = goalY;
            arrived = true;
        }
        if (nextX == cursorX && nextY == cursorY && !locksMouse()) return;
        cursorX = nextX;
        cursorY = nextY;
        SDLMouse.SDL_WarpMouseInWindow(window.handle(), (float) cursorX, (float) cursorY);
        var mouse = (MouseHandlerAccessor) client.mouseHandler;
        mouse.saturn$setXpos(cursorX);
        mouse.saturn$setYpos(cursorY);
    }

    /** Recent damage taken, pruned to a 5 second window. */
    private record DamageMark(long at, float amount) {
    }

    private void trackDamage(net.minecraft.world.entity.player.Player player) {
        float health = player.getHealth() + player.getAbsorptionAmount();
        if (!Float.isNaN(lastHealth) && health < lastHealth) {
            damage.addLast(new DamageMark(GameTime.nanos(), lastHealth - health));
        }
        lastHealth = health;
    }

    private float recentDamage() {
        long now = GameTime.nanos();
        damage.removeIf(mark -> now - mark.at() > 5_000_000_000L);
        float total = 0;
        for (DamageMark mark : damage) {
            total += mark.amount();
        }
        return total;
    }

    /**
     * The hover wait, shortened when things are going badly: low health or fresh
     * damage squares into the delay so a mild scrape barely moves it.
     */
    private long effectiveDelay(Minecraft client) {
        long base = delay.get() * 1_000_000L;
        if (!dynamicDelay.get() || client.player == null) {
            return base;
        }
        float health = client.player.getHealth() + client.player.getAbsorptionAmount();
        float healthScore = Math.clamp((20f - health) / 18f, 0f, 1f);
        float damageScore = Math.clamp(recentDamage() / 20f, 0f, 1f);
        float danger = Math.max(healthScore, damageScore);
        return (long) (base * (1f - danger * danger));
    }

    public boolean locksMouse() {
        return silentBusy() || isEnabled() && lockMouse.get() && mouseMovement.get() && screen != null && target != null
                && swapped == 0 && !Double.isNaN(cursorX);
    }

    public boolean holdsInput() {
        return isEnabled() && (screen != null && swapped == 0 || silentOpen && (!grim() || grimHold));
    }

    public boolean silentBusy() {
        return isEnabled() && silentOpen && !grim();
    }

    private boolean inventoryOnly() {
        return mode.get().equals("Inventory");
    }

    private boolean wantsSilent() {
        return !inventoryOnly();
    }

    private boolean grim() {
        return mode.get().equals("Grim");
    }

    private boolean grimSilent() {
        return grim() && wantsSilent();
    }

    private boolean active() {
        return screen != null || silentOpen;
    }

    private AbstractContainerMenu menu(Minecraft client) {
        return silentOpen ? client.player.inventoryMenu : screen.getMenu();
    }

    private void closeSilent(Minecraft client) {
        if (clicked && client.player != null && client.getConnection() != null) {
            client.getConnection().send(new ServerboundContainerClosePacket(client.player.inventoryMenu.containerId));
        }
        boolean restore = releasedKeys && client.gui.screen() == null;
        reset(client);
        if (restore) KeyMapping.setAll();
    }

    @EventHandler(priority = Integer.MAX_VALUE)
    private void onInput(InputEvent event) {
        if (!holdsInput()) return;
        event.input(Input.EMPTY);
        var player = event.client().player;
        if (player != null && player.isSprinting()) player.setSprinting(false);
    }

    private int destination(Minecraft client) {
        var player = client.player;
        var inventory = player.getInventory();
        if (offhand.get() && !player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)
                && (player.getOffhandItem().isEmpty() || TotemFlowModule.low(player, replaceBelow.get()))) return Inventory.SLOT_OFFHAND;
        if (hotbarSlot.get() > 0 && !inventory.getItem(hotbarSlot.get() - 1).is(Items.TOTEM_OF_UNDYING)) {
            return hotbarSlot.get() - 1;
        }
        return -1;
    }

    private boolean valid(Minecraft client, Slot slot, int destination) {
        if (slot == null) return false;
        var player = client.player;
        var inventory = player.getInventory();
        int index = slot.getContainerSlot();
        return slot.container == inventory && index >= 0 && index < Inventory.INVENTORY_SIZE && index != destination
                && slot.getItem().is(Items.TOTEM_OF_UNDYING) && slot.mayPickup(player)
                && slot.mayPlace(inventory.getItem(destination));
    }

    private boolean hasTotem(Minecraft client, int destination) {
        for (var slot : client.player.inventoryMenu.slots) {
            if (valid(client, slot, destination)) return true;
        }
        return false;
    }

    private Slot pickTotem(Minecraft client, int destination) {
        if (silentOpen) {
            var totems = new ArrayList<Slot>();
            for (var slot : client.player.inventoryMenu.slots) {
                if (valid(client, slot, destination)) totems.add(slot);
            }
            return totems.isEmpty() ? null : totems.get(ThreadLocalRandom.current().nextInt(totems.size()));
        }
        var window = client.getWindow();
        var access = (AbstractContainerScreenInvoker) screen;
        double scaleX = (double) window.getScreenWidth() / window.getGuiScaledWidth();
        double scaleY = (double) window.getScreenHeight() / window.getGuiScaledHeight();
        double mouseX = ((MouseHandlerAccessor) client.mouseHandler).saturn$xpos();
        double mouseY = ((MouseHandlerAccessor) client.mouseHandler).saturn$ypos();
        var totems = new ArrayList<Slot>();
        for (var slot : screen.getMenu().slots) {
            if (valid(client, slot, destination)) totems.add(slot);
        }
        if (totems.isEmpty()) return null;
        totems.sort(Comparator.comparingDouble(slot -> {
            double dx = (access.saturn$leftPos() + slot.x + 8) * scaleX - mouseX;
            double dy = (access.saturn$topPos() + slot.y + 8) * scaleY - mouseY;
            return dx * dx + dy * dy;
        }));
        return totems.get(ThreadLocalRandom.current().nextInt(Math.min(candidates.get(), totems.size())));
    }

    private boolean still() {
        return !sentSprint && !sentInput.forward() && !sentInput.backward() && !sentInput.left() && !sentInput.right()
                && !sentInput.jump() && !sentInput.shift();
    }

    @EventHandler
    private void onPacketSent(PacketSentEvent event) {
        if (event.packet() instanceof ServerboundPlayerInputPacket input) {
            sentInput = input.input();
        } else if (event.packet() instanceof ServerboundPlayerCommandPacket command) {
            if (command.getAction() == ServerboundPlayerCommandPacket.Action.START_SPRINTING) sentSprint = true;
            if (command.getAction() == ServerboundPlayerCommandPacket.Action.STOP_SPRINTING) sentSprint = false;
        }
    }

    @Override
    protected void onEnable() {
        damage.clear();
        lastHealth = Float.NaN;
        var player = Minecraft.getInstance().player;
        sentSprint = player != null && player.isSprinting();
        sentInput = player == null ? Input.EMPTY : player.input.keyPresses;
    }

    @Override
    protected void onDisable() {
        var client = Minecraft.getInstance();
        if (silentOpen) {
            closeSilent(client);
            return;
        }
        if (screen != null && opened && client.player != null && client.gui.screen() == screen) {
            client.player.closeContainer();
        }
        reset(client);
    }

    private void reset(Minecraft client) {
        arrived = false;
        screen = null;
        opened = false;
        silentOpen = false;
        clicked = false;
        releasedKeys = false;
        grimHold = false;
        target = null;
        destination = -1;
        hoverStarted = 0;
        swapped = 0;
        cursorX = Double.NaN;
        cursorY = Double.NaN;
    }
}
