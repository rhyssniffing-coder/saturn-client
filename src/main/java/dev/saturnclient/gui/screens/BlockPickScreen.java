package dev.saturnclient.gui.screens;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.systems.modules.render.esp.BlockEspModule;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;

/** Picks the blocks for Block ESP: every block on the left, the chosen ones on the right. */
public final class BlockPickScreen extends WorkScreen {
    private static final int SOFT = 0xFFB9BDD6;
    private static final float HALF = 288, ROW = 28, BODY = 48, BOTTOM = H - 52;

    /** Blocks with the same name, such as standing and wall signs, are one entry. */
    private record Entry(List<Block> blocks, ItemStack stack, String name) {
        Block first() {
            return blocks.getFirst();
        }
    }

    private final BlockEspModule module = SaturnClient.MODULES.get(BlockEspModule.class);
    private final Scroll all = new Scroll(), list = new Scroll();
    private final AnimatedInput typed = new AnimatedInput();
    private final EditBox search;
    private final List<Entry> blocks = new ArrayList<>();
    private final LinkedHashSet<Block> chosen = new LinkedHashSet<>(module.wanted());
    private List<Entry> shown = List.of();

    private BlockPickScreen(Screen current) {
        super("Block ESP", current);
        var byName = new TreeMap<String, List<Block>>();
        for (Block block : BuiltInRegistries.BLOCK) {
            if (!block.defaultBlockState().isAir()) byName.computeIfAbsent(block.getName().getString(), name -> new ArrayList<>()).add(block);
        }
        byName.forEach((name, same) -> blocks.add(new Entry(same, new ItemStack(same.getFirst()), name)));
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
        if (!(gui.screen() instanceof BlockPickScreen)) gui.setScreen(new BlockPickScreen(gui.screen()));
    }

    private void filter() {
        String wanted = search.getValue().toLowerCase(Locale.ROOT).strip();
        shown = blocks.stream().filter(entry -> entry.name().toLowerCase(Locale.ROOT).contains(wanted)).toList();
        all.top();
    }

    private void toggle(Entry entry) {
        if (entry.blocks().stream().anyMatch(chosen::contains)) entry.blocks().forEach(chosen::remove);
        else chosen.addAll(entry.blocks());
        module.choose(chosen);
    }

    @Override
    void draw() {
        hint("Pick the blocks to show through walls");
        PageStyle.card(r, 16, BODY, HALF, BOTTOM - BODY, 0);
        r.sdf.roundedRect(24, BODY + 8, HALF - 16, 24, 8, 0x1AFFFFFF);
        typed.draw(r, search, "Search", true, 34, BODY + 11, HALF - 36, 18, SaturnStyle.accent(), delta);
        list(all, 22, BODY + 38, HALF - 14, BOTTOM - BODY - 44, shown.size() * ROW, top -> {
            for (int i = 0; i < shown.size(); i++) row(shown.get(i), 22, top + i * ROW, HALF - 14, shown.get(i).blocks().stream().anyMatch(chosen::contains));
        });
        if (shown.isEmpty()) r.text.centeredInBox("No block has that name.", 16, BODY + 38, HALF, 60, 10.5f, SOFT);

        float x = 16 + HALF + 12, w = W - x - 16;
        PageStyle.card(r, x, BODY, w, BOTTOM - BODY, 0);
        List<Entry> picked = blocks.stream().filter(entry -> entry.blocks().stream().anyMatch(chosen::contains)).toList();
        text("Shown through walls", x + 12, BODY + 8, 18, 12, w - 24, 0xFFFFFFFF, true);
        if (picked.isEmpty()) {
            r.text.drawWrapped("Nothing yet. Click a block on the left to add it.", x + 12, BODY + 34, 10.5f, w - 24, SOFT);
        } else {
            list(list, x + 6, BODY + 32, w - 14, BOTTOM - BODY - 54, picked.size() * ROW, top -> {
                for (int i = 0; i < picked.size(); i++) row(picked.get(i), x + 6, top + i * ROW, w - 14, false);
            });
            text("Click a block to remove it", x + 12, BOTTOM - 19, 14, 9, w - 24, SOFT, false);
        }

        float y = H - 41;
        button("Back", 16, y, 80, 28, false, this::onClose);
        if (!picked.isEmpty()) button("Clear", 104, y, 80, 28, false, () -> {
            chosen.clear();
            module.choose(chosen);
        });
        if (!module.isEnabled()) button("Switch on", W - 16 - 120, y, 120, 28, true, () -> module.setEnabled(true));
    }

    private void row(Entry entry, float x, float y, float w, boolean picked) {
        if (y > BOTTOM || y + ROW < BODY) return;
        float h = ROW - 3;
        row(x, y, w, h, spot(x, y, w, h, () -> toggle(entry)), picked);
        // Some blocks, such as portals, have no item.
        if (entry.stack().isEmpty()) r.sdf.roundedRect(x + 8, y + 6.5f, 12, 12, 3, BlockEspModule.color(entry.first()) | 0xFF000000);
        else item(entry.stack(), x + 6, y + 4.5f, 16);
        text(entry.name(), x + 28, y, h, 10.5f, w - 50, 0xFFFFFFFF, true);
        r.sdf.roundedRect(x + w - 15, y + h / 2 - 4, 8, 8, 4, BlockEspModule.color(entry.first()) | 0xFF000000);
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
