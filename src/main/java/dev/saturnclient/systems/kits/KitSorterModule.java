package dev.saturnclient.systems.kits;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.gui.screens.KitScreen;
import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.MillisecondsSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.List;

/** Puts the kit you get where you want it, with one saved layout for each gamemode. */
public final class KitSorterModule extends Module {
    /** A kit counts as recognized from this resemblance on, and as gone below the second one. */
    private static final float KNOWN = .6f, GONE = .3f;
    /** Ticks the inventory has to stay the same: servers hand out kits in several steps. */
    private static final int SETTLE_TICKS = 4;
    /** After a world change the inventory is empty until the server sends it again. */
    private static final int ARRIVE_TICKS = 40;
    private static final int GIVE_UP_TICKS = 200;
    private static final int TRIES = 2;

    private final BooleanSetting onKit = addSetting(new BooleanSetting("Sort when I get a kit", true));
    private final BooleanSetting backpack = addSetting(new BooleanSetting("Sort the backpack too", true));
    private final MillisecondsSetting delay = addSetting(new MillisecondsSetting("Click delay", 50, 0, 250));
    private final BindSetting sortBind = addSetting(new BindSetting("Sort now bind"));

    private KitLayout sorting;
    private final ArrayDeque<KitPlan.Click> clicks = new ArrayDeque<>();
    private final int[] tries = new int[KitLayout.SIZE];
    private long nextClick;
    private int ticksLeft;
    private int moved;
    private boolean asked;

    private LocalPlayer known;
    private ItemStack[] last = {}, settled = {};
    private int still, arriving;
    private boolean handled, waiting, bindDown;
    private String lastUsed = "";

    public KitSorterModule() {
        super("Kit Sorter", "Save a layout for each gamemode. When you get a kit, Saturn sees which gamemode it is and puts everything where you like it.", Category.PLAYER);
        addSetting(new ActionSetting("Edit layouts", KitScreen::open));
    }

    @Override
    protected void onEnable() {
        // What you carry right now is not a new kit, unless it is nothing.
        known = Minecraft.getInstance().player;
        settled = last = new ItemStack[0];
        still = arriving = 0;
        waiting = false;
        bindDown = true;
        stop();
    }

    @Override
    protected void onDisable() {
        stop();
    }

    /** One key for both would switch the module off instead of sorting. */
    @Override
    public boolean toggleBindBlocked() {
        return sortBind.get() != -1 && sortBind.get().equals(bind().get());
    }

    @Override
    public void tick(Minecraft client) {
        boolean down = sortBind.isDown();
        if (down && !bindDown && free(client)) sortBest(client.player);
        bindDown = down;
        watch(client);
        work(client);
    }

    private static boolean free(Minecraft client) {
        var screen = client.gui.screen();
        if (!client.getWindow().isFocused() || SaturnClient.MODULES.get(ClickGuiModule.class).isEnabled()) return false;
        return screen == null || !(screen instanceof ChatScreen || screen.getFocused() instanceof EditBox);
    }

    // ------------------------------------------------------------------ which layout

    /** The saved layout that looks most like what the player has; the one used last wins a tie. */
    private KitLayout best(LocalPlayer player) {
        KitLayout best = null;
        float most = 0;
        for (KitLayout layout : KitLayouts.all()) {
            if (layout.empty()) continue;
            float alike = layout.resemblance(player) + (layout.name().equals(lastUsed) ? .001f : 0);
            if (alike > most) {
                most = alike;
                best = layout;
            }
        }
        return best;
    }

    private void sortBest(LocalPlayer player) {
        KitLayout best = best(player);
        if (best != null) sort(best);
        else tell(player, KitLayouts.all().stream().allMatch(KitLayout::empty) ? "Save a layout first: Player, Kit Sorter, Edit layouts" : "None of your layouts fits what you carry");
    }

    /** Starts moving things to where this layout has them. */
    public void sort(KitLayout layout) {
        begin(layout);
        asked = true;
    }

    private void begin(KitLayout layout) {
        stop();
        sorting = layout;
        lastUsed = layout.name();
        ticksLeft = GIVE_UP_TICKS;
        waiting = false;
    }

    public boolean sorting() {
        return sorting != null;
    }

    // ------------------------------------------------------------------ noticing a kit

    private void watch(Minecraft client) {
        LocalPlayer player = client.player;
        if (player != known) {
            // A portal gives you a new player too; only another server or world counts as a fresh start.
            if (known == null || known.connection != player.connection) waiting = true;
            arriving = ARRIVE_TICKS;
            known = player;
        }
        if (player.isDeadOrDying()) {
            settled = new ItemStack[0];
            waiting = true;
            return;
        }
        ItemStack[] now = KitLayout.carried(player);
        if (sorting != null || player.containerMenu != player.inventoryMenu || client.gui.screen() instanceof AbstractContainerScreen<?>) {
            // Our own moves and yours are not a new kit. Taking a whole kit out of a chest is, see below.
            handled = true;
            still = 0;
            last = copy(now);
            return;
        }
        if (!same(now, last)) {
            last = copy(now);
            still = 0;
            return;
        }
        if (++still < SETTLE_TICKS) return;
        if (arriving > 0 && Arrays.stream(now).allMatch(ItemStack::isEmpty)) {
            arriving--;
            return;
        }
        arriving = 0;
        if (!waiting && same(now, settled)) return;
        boolean replaced = !handled && refilled(settled, now);
        settled = last;
        handled = false;
        KitLayout best = best(player);
        float alike = best == null ? 0 : best.resemblance(player);
        if (alike < GONE || replaced) waiting = true;
        if (!waiting || alike < KNOWN) return;
        waiting = false;
        if (onKit.get()) begin(best);
    }

    private static ItemStack[] copy(ItemStack[] stacks) {
        return Arrays.stream(stacks).map(ItemStack::copy).toArray(ItemStack[]::new);
    }

    private static boolean same(ItemStack[] a, ItemStack[] b) {
        return a.length == b.length && ItemStack.listMatches(List.of(a), List.of(b));
    }

    /**
     * Whether the server put a fresh kit over the old one, as between two rounds: several slots hold something else, and
     * there is more of something. Swapping hands or picking up loot does only one of the two.
     */
    private static boolean refilled(ItemStack[] before, ItemStack[] now) {
        if (before.length != now.length) return false;
        int other = 0;
        boolean more = false;
        for (int slot = 0; slot < now.length; slot++) {
            if (!before[slot].isEmpty() && !now[slot].isEmpty() && !ItemStack.isSameItem(before[slot], now[slot])) other++;
            more |= !now[slot].isEmpty() && amount(now, now[slot]) > amount(before, now[slot]);
        }
        return other >= 2 && more;
    }

    private static int amount(ItemStack[] stacks, ItemStack like) {
        int amount = 0;
        for (ItemStack stack : stacks) if (ItemStack.isSameItem(stack, like)) amount += stack.getCount();
        return amount;
    }

    // ------------------------------------------------------------------ moving

    private void stop() {
        sorting = null;
        clicks.clear();
        Arrays.fill(tries, 0);
        moved = 0;
        asked = false;
    }

    private void work(Minecraft client) {
        if (sorting == null) return;
        LocalPlayer player = client.player;
        if (player.isDeadOrDying() || player.isSpectator() || --ticksLeft < 0) {
            stop();
            return;
        }
        if (player.containerMenu != player.inventoryMenu || !player.inventoryMenu.getCarried().isEmpty()
                || player.isUsingItem() || SlotSelection.isOwned()) return;
        do {
            if (System.nanoTime() < nextClick) return;
            if (clicks.isEmpty() && !plan(player)) {
                if (moved > 0) tell(player, "Sorted for " + sorting.name());
                else if (asked) tell(player, "Everything is in place for " + sorting.name());
                stop();
                return;
            }
            var click = clicks.poll();
            InventoryUtils.swapPlayerInventoryItem(client, real(click.slot()), real(click.key()));
            // Half a tick early, so a 50 ms delay is every tick and not every other one.
            nextClick = System.nanoTime() + Math.max(0, delay.get() - 25) * 1_000_000L;
        } while (delay.get() == 0);
    }

    private static int real(int slot) {
        return slot == KitLayout.OFFHAND ? Inventory.SLOT_OFFHAND : slot;
    }

    /** Queues the clicks for the next stack that is not in its place yet. */
    private boolean plan(LocalPlayer player) {
        int[] sources = KitPlan.sources(KitLayout.carried(player), sorting.slots(), backpack.get());
        for (boolean quick : new boolean[]{true, false}) {
            for (int target = 0; target < sources.length; target++) {
                boolean first = target < KitLayout.HOTBAR || target == KitLayout.OFFHAND;
                if (first != quick || sources[target] < 0 || sources[target] == target || tries[target] >= TRIES) continue;
                tries[target]++;
                moved++;
                clicks.addAll(KitPlan.clicks(sources[target], target));
                return true;
            }
        }
        return false;
    }

    private static void tell(LocalPlayer player, String text) {
        player.sendOverlayMessage(Component.literal(text));
    }
}
