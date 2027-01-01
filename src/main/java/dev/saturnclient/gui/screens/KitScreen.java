package dev.saturnclient.gui.screens;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.systems.kits.KitLayout;
import dev.saturnclient.systems.kits.KitLayouts;
import dev.saturnclient.systems.kits.KitSorterModule;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The layouts of the Kit Sorter: gamemodes on the left, where everything goes in the chosen one on the right. */
public final class KitScreen extends WorkScreen {
    private static final int SOFT = 0xFFB9BDD6;
    private static final float LIST = 190, ROW = 42, BODY = 48, BOTTOM = H - 52, SLOT = 34, STEP = 37;
    private static final int NONE = -1;
    private static int chosen;

    private final KitSorterModule sorter = SaturnClient.MODULES.get(KitSorterModule.class);
    private final Scroll scroll = new Scroll();
    private final AnimatedInput typed = new AnimatedInput();
    private final EditBox name;
    /** Icons are made once per saved layout, not every frame. */
    private final Map<KitLayout, List<ItemStack>> icons = new HashMap<>();
    private List<KitLayout> before;
    private int picked = NONE;
    private String said = "", pointed = "";

    private KitScreen(Screen current) {
        super("Kit Sorter", current);
        name = new EditBox(Minecraft.getInstance().font, Component.literal("Name"));
        name.setMaxLength(20);
        name.setResponder(typed::changed);
        choose(Math.min(chosen, KitLayouts.all().size() - 1));
    }

    public static void open() {
        if (needsWorld()) return;
        var gui = Minecraft.getInstance().gui;
        if (!(gui.screen() instanceof KitScreen)) gui.setScreen(new KitScreen(gui.screen()));
    }

    private KitLayout layout() {
        return KitLayouts.all().get(chosen);
    }

    private void choose(int index) {
        keepName();
        chosen = index;
        picked = NONE;
        said = "";
        name.setValue(layout().name());
    }

    /** Own layouts take the typed name once you are done with it, unless it is empty or another one has it. */
    private void keepName() {
        setFocused(null);
        name.setFocused(false);
        if (chosen >= KitLayouts.all().size() || !layout().own()) return;
        String wanted = name.getValue().strip();
        if (!wanted.isEmpty() && !wanted.equals(layout().name()) && !KitLayouts.taken(wanted, chosen)) {
            KitLayouts.replace(chosen, layout().renamed(wanted));
        }
        name.setValue(layout().name());
    }

    /** Changes the chosen layout and remembers how everything was, for Undo. */
    private void change(KitLayout changed, String said) {
        before = KitLayouts.all();
        KitLayouts.replace(chosen, changed);
        this.said = said;
        picked = NONE;
    }

    private void save() {
        keepName();
        var player = Minecraft.getInstance().player;
        KitLayout held = player == null ? layout().cleared() : layout().holding(player);
        if (held.empty()) {
            said = player == null ? "Join a world first, with your kit in your inventory" : "You carry nothing. Get your kit first";
            return;
        }
        change(held, "Saved. This is how " + layout().name() + " will be sorted");
    }

    private void sort() {
        keepName();
        if (Minecraft.getInstance().player == null) {
            said = "Join a world first";
            return;
        }
        sorter.setEnabled(true);
        sorter.sort(layout());
        said = "Sorting for " + layout().name();
    }

    private void undo() {
        KitLayouts.set(before);
        before = null;
        said = "Undone";
        chosen = Math.min(chosen, KitLayouts.all().size() - 1);
        picked = NONE;
        name.setValue(layout().name());
    }

    private void click(int slot) {
        if (picked == NONE) {
            if (layout().slots().get(slot) != null) picked = slot;
        } else if (picked == slot) {
            picked = NONE;
        } else {
            change(layout().swapped(picked, slot), "Swapped");
        }
    }

    private List<ItemStack> icons(KitLayout layout) {
        return icons.computeIfAbsent(layout, wanted -> java.util.stream.IntStream.range(0, KitLayout.SIZE).mapToObj(wanted::icon).toList());
    }

    @Override
    void draw() {
        hint("A new kit is sorted by the layout it looks like");
        button(sorter.isEnabled() ? "Turned on" : "Turned off", W - 16 - 96, 11, 96, 26, sorter.isEnabled(), sorter::toggle);
        PageStyle.card(r, 16, BODY, LIST, BOTTOM - BODY, 0);
        List<KitLayout> all = KitLayouts.all();
        list(scroll, 22, BODY + 6, LIST - 14, BOTTOM - BODY - 12, all.size() * ROW, top -> {
            for (int i = 0; i < all.size(); i++) if (top + i * ROW < BOTTOM && top + (i + 1) * ROW > BODY) entry(all.get(i), i, top + i * ROW);
        });

        KitLayout layout = layout();
        float x = 16 + LIST + 12, w = W - x - 16, grid = x + 14;
        PageStyle.card(r, x, BODY, w, BOTTOM - BODY, 0);
        if (layout.own()) {
            boolean hot = spot(grid - 4, BODY + 8, 200, 24, () -> {
                setFocused(name);
                name.setFocused(true);
            });
            r.sdf.roundedRect(grid - 4, BODY + 8, 200, 24, 8, name.isFocused() || hot ? 0x2CFFFFFF : 0x1AFFFFFF);
            typed.draw(r, name, "Name", name.isFocused(), grid + 6, BODY + 11, 180, 18, SaturnStyle.accent(), delta);
            button("Delete", x + w - 74, BODY + 7, 60, 26, false, this::delete);
        } else {
            text(layout.name(), grid, BODY + 8, 24, 14, w - 28, 0xFFFFFFFF, true);
        }

        pointed = "";
        float hotbar = BODY + 172;
        text("Backpack", grid, BODY + 38, 14, 9.5f, 200, SOFT, false);
        for (int slot = KitLayout.HOTBAR; slot < KitLayout.OFFHAND; slot++) {
            slot(layout, slot, grid + (slot % 9) * STEP, BODY + 54 + (slot / 9 - 1) * STEP);
        }
        text("Hotbar", grid, hotbar - 2, 14, 9.5f, 200, SOFT, false);
        for (int slot = 0; slot < KitLayout.HOTBAR; slot++) slot(layout, slot, grid + slot * STEP, hotbar + 14);
        text("Offhand", grid, hotbar + 54, 14, 9.5f, 200, SOFT, false);
        slot(layout, KitLayout.OFFHAND, grid, hotbar + 70);

        float side = grid + STEP + 8, room = w - 28 - STEP - 8;
        String line = !pointed.isEmpty() ? pointed : picked != NONE ? "Now click the slot it should go to"
                : !said.isEmpty() ? said : layout.empty() ? "Nothing saved yet. Put your kit in order, then press Save my inventory." : "Click two slots to swap them. Right-click one to leave it free.";
        r.text.drawWrapped(line, side, hotbar + 72, 10.5f, room, 0xFFFFFFFF);

        float y = H - 41;
        button("Back", 16, y, 70, 28, false, this::onClose);
        button("New layout", 94, y, 112, 28, false, () -> {
            keepName();
            before = KitLayouts.all();
            choose(KitLayouts.add());
            scroll.top();
        });
        if (before != null) button("Undo", x, y, 60, 28, false, this::undo);
        if (!layout.empty()) {
            button("Clear", x + 68, y, 60, 28, false, () -> change(layout().cleared(), "Cleared"));
            button("Sort now", x + 136, y, 84, 28, false, this::sort);
        }
        button("Save my inventory", W - 16 - 158, y, 158, 28, true, this::save);
    }

    private void entry(KitLayout layout, int index, float y) {
        float x = 22, w = LIST - 14, h = ROW - 4;
        boolean hot = spot(x, y, w, h, () -> choose(index));
        row(x, y, w, h, hot, index == chosen);
        text(layout.name(), x + 8, y + 3, 16, 11, w - 16, 0xFFFFFFFF, true);
        if (layout.empty()) {
            text("Nothing saved", x + 8, y + 19, 14, 9.5f, w - 16, SOFT, false);
            return;
        }
        List<ItemStack> stacks = icons(layout);
        for (int slot = 0; slot < KitLayout.HOTBAR; slot++) {
            r.sdf.roundedRect(x + 8 + slot * 17.5f, y + 20, 15, 15, 3, 0x18FFFFFF);
            if (!stacks.get(slot).isEmpty()) item(stacks.get(slot), x + 9 + slot * 17.5f, y + 21, 13);
        }
    }

    private void slot(KitLayout layout, int slot, float x, float y) {
        boolean hot = spot(x, y, SLOT, SLOT, () -> click(slot), () -> {
            if (layout().slots().get(slot) != null) change(layout().without(slot), "That slot is left as it is");
        });
        r.sdf.roundedRect(x, y, SLOT, SLOT, 7, slot == picked ? SaturnStyle.alpha(SaturnStyle.accent(), 0x55) : hot ? 0x30FFFFFF : 0x16FFFFFF);
        r.sdf.border(x, y, SLOT, SLOT, 7, 1, slot == picked ? SaturnStyle.accent() : 0x20FFFFFF);
        ItemStack stack = icons(layout).get(slot);
        if (!stack.isEmpty()) item(stack, x + 5, y + 5, 24);
        if (hot) pointed = layout.title(slot);
    }

    private void delete() {
        before = KitLayouts.all();
        int gone = chosen;
        KitLayouts.remove(gone);
        chosen = Math.min(gone, KitLayouts.all().size() - 1);
        picked = NONE;
        name.setValue(layout().name());
        said = "Deleted";
    }

    @Override
    public void onClose() {
        keepName();
        super.onClose();
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_ESCAPE) {
            onClose();
            return true;
        }
        if (!name.isFocused()) return true;
        if (event.key() == InputConstants.KEY_RETURN) {
            keepName();
            return true;
        }
        typed.edited();
        return name.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        return name.isFocused() && name.charTyped(event);
    }
}
