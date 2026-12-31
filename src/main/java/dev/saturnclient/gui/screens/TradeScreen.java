package dev.saturnclient.gui.screens;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.systems.utility.TradeCatalog;
import dev.saturnclient.systems.utility.TraderModule;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** The shopping list of the Villager Trader: everything villagers trade on the left, what it should get on the right. */
public final class TradeScreen extends WorkScreen {
    private static final int SOFT = 0xFFB9BDD6;
    private static final float HALF = 288, ROW = 28, BODY = 48, BOTTOM = H - 52;

    private record Entry(TradeCatalog.Ware ware, ItemStack stack, String name, String professions) {
    }

    private final TraderModule trader = SaturnClient.MODULES.get(TraderModule.class);
    private final Scroll wares = new Scroll(), list = new Scroll();
    private final AnimatedInput typed = new AnimatedInput();
    private final EditBox search;
    private final Map<Boolean, List<Entry>> catalog = Map.of(true, entries(true), false, entries(false));
    private final Map<TradeCatalog.Ware, ItemStack> icons = new java.util.HashMap<>();
    private List<Entry> shown = List.of();
    private boolean buy = true;

    private TradeScreen(Screen current) {
        super("Villager Trader", current);
        search = new EditBox(Minecraft.getInstance().font, Component.literal("Search"));
        search.setMaxLength(40);
        search.setResponder(value -> {
            typed.changed(value);
            filter();
        });
        search.setFocused(true);
        filter();
    }

    public static void open() {
        if (needsWorld()) return;
        var gui = Minecraft.getInstance().gui;
        if (!(gui.screen() instanceof TradeScreen)) gui.setScreen(new TradeScreen(gui.screen()));
    }

    private static List<Entry> entries(boolean buy) {
        var found = new ArrayList<Entry>();
        TradeCatalog.wares(buy).forEach((ware, professions) -> found.add(new Entry(ware, ware.stack(), ware.name(), professions)));
        return found;
    }

    private void filter() {
        String wanted = search.getValue().toLowerCase(Locale.ROOT).strip();
        shown = catalog.get(buy).stream().filter(entry -> entry.name().toLowerCase(Locale.ROOT).contains(wanted)
                || entry.professions().toLowerCase(Locale.ROOT).contains(wanted)).toList();
        wares.top();
    }

    private void side(boolean buy) {
        this.buy = buy;
        filter();
    }

    /** Things that stack come in sixteens, books and tools one by one. */
    private static int step(ItemStack stack) {
        return stack.getMaxStackSize() > 1 ? 16 : 1;
    }

    @Override
    void draw() {
        hint("Pick what it should buy or sell for emeralds");
        PageStyle.card(r, 16, BODY, HALF, BOTTOM - BODY, 0);
        button("Buy", 24, BODY + 8, 56, 24, buy, () -> side(true));
        button("Sell", 84, BODY + 8, 56, 24, !buy, () -> side(false));
        float field = 146;
        r.sdf.roundedRect(field, BODY + 8, HALF + 8 - field, 24, 8, 0x1AFFFFFF);
        typed.draw(r, search, "Search", true, field + 10, BODY + 11, HALF - field - 12, 18, SaturnStyle.accent(), delta);
        list(wares, 22, BODY + 38, HALF - 14, BOTTOM - BODY - 44, shown.size() * ROW, top -> {
            for (int i = 0; i < shown.size(); i++) {
                Entry entry = shown.get(i);
                float y = top + i * ROW;
                if (y > BOTTOM || y + ROW < BODY) continue;
                boolean hot = spot(22, y, HALF - 14, ROW - 3, () -> trader.add(entry.ware(), buy, step(entry.stack())));
                row(22, y, HALF - 14, ROW - 3, hot, false);
                item(entry.stack(), 28, y + 4.5f, 16);
                text(entry.name(), 50, y, ROW - 3, 10.5f, 138, 0xFFFFFFFF, true);
                text(entry.professions(), 194, y, ROW - 3, 9.5f, HALF - 190, SOFT, false);
            }
        });
        if (shown.isEmpty()) r.text.centeredInBox("No villager trades that.", 16, BODY + 38, HALF, 60, 10.5f, SOFT);

        float x = 16 + HALF + 12, w = W - x - 16;
        PageStyle.card(r, x, BODY, w, BOTTOM - BODY, 0);
        List<TraderModule.Target> targets = List.copyOf(trader.targets());
        text("Your list", x + 12, BODY + 8, 18, 12, w - 24, 0xFFFFFFFF, true);
        if (targets.isEmpty()) {
            r.text.drawWrapped("Nothing yet. Click something on the left to add it.", x + 12, BODY + 34, 10.5f, w - 24, SOFT);
        } else {
            list(list, x + 6, BODY + 32, w - 14, BOTTOM - BODY - 54, targets.size() * ROW, top -> {
                for (int i = 0; i < targets.size(); i++) target(targets.get(i), x + 6, top + i * ROW, w - 14);
            });
            text("Left-click changes the amount by 16, right-click by 1", x + 12, BOTTOM - 19, 14, 9, w - 24, SOFT, false);
        }

        float y = H - 41;
        button("Back", 16, y, 80, 28, false, this::onClose);
        button("Pick the chest", 104, y, 120, 28, false, () -> {
            if (!trader.targets().isEmpty()) trader.pickChest();
        });
        if (!targets.isEmpty()) button("Start trading", W - 16 - 150, y, 150, 28, true, trader::begin);
    }

    private void target(TraderModule.Target target, float x, float y, float w) {
        if (y > BOTTOM || y + ROW < BODY) return;
        float h = ROW - 3, right = x + w;
        row(x, y, w, h, false, false);
        ItemStack stack = icons.computeIfAbsent(target.ware, TradeCatalog.Ware::stack);
        item(stack, x + 6, y + 4.5f, 16);
        text((target.buy ? "Buy " : "Sell ") + target.ware.name(), x + 28, y, h, 10.5f, w - 138, 0xFFFFFFFF, true);
        int step = step(stack);
        small("-", right - 104, y + 3.5f, () -> trader.change(target, -step), () -> trader.change(target, -1));
        PageStyle.semibold(r).centeredInBox(Integer.toString(target.amount()), right - 84, y, 36, h, 10.5f, 0xFFFFFFFF);
        small("+", right - 46, y + 3.5f, () -> trader.change(target, step), () -> trader.change(target, 1));
        small("x", right - 23, y + 3.5f, () -> trader.remove(target), null);
    }

    private void small(String text, float x, float y, Runnable click, Runnable rightClick) {
        boolean hot = spot(x, y, 18, 18, click, rightClick);
        r.sdf.roundedRect(x, y, 18, 18, 5, hot ? 0x40FFFFFF : 0x1CFFFFFF);
        PageStyle.semibold(r).centeredInBox(text, x, y, 18, 18, 11, 0xFFFFFFFF);
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.key() == InputConstants.KEY_ESCAPE) {
            onClose();
            return true;
        }
        typed.edited();
        return search.keyPressed(event);
    }

    @Override
    public boolean charTyped(CharacterEvent event) {
        return search.charTyped(event);
    }
}
