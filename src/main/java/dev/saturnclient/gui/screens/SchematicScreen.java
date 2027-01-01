package dev.saturnclient.gui.screens;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.systems.utility.BuilderModule;
import dev.saturnclient.systems.utility.Schematic;

import com.mojang.blaze3d.Blaze3D;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** The schematics on this computer, and what the chosen one is made of. */
public final class SchematicScreen extends WorkScreen {
    private static final int SOFT = 0xFFB9BDD6, GREEN = 0xFF7EE8A0, RED = 0xFFFF8A94;
    private static final float LIST = 214, ROW = 26, BODY = 48, BOTTOM = H - 52;

    private final Scroll files = new Scroll(), materials = new Scroll();
    private List<String> names = List.of();
    private String chosen = "";
    private Schematic schematic;
    private String problem = "";
    private boolean loading;

    private SchematicScreen(Screen current) {
        super("Auto Builder", current);
        refresh();
        String last = SaturnClient.MODULES.get(BuilderModule.class).file();
        if (names.contains(last)) choose(last);
        else if (!names.isEmpty()) choose(names.getFirst());
    }

    public static void open() {
        if (needsWorld()) return;
        var gui = Minecraft.getInstance().gui;
        if (!(gui.screen() instanceof SchematicScreen)) gui.setScreen(new SchematicScreen(gui.screen()));
    }

    private void refresh() {
        names = Schematic.files();
    }

    private void choose(String name) {
        chosen = name;
        schematic = null;
        problem = "";
        loading = true;
        materials.top();
        CompletableFuture.supplyAsync(() -> {
            try {
                return Schematic.read(name);
            } catch (IOException failed) {
                throw new java.util.concurrent.CompletionException(failed);
            }
        }).whenCompleteAsync((read, failed) -> {
            if (!chosen.equals(name)) return;
            loading = false;
            schematic = read;
            if (failed != null) problem = failed.getCause() instanceof IOException known ? known.getMessage() : "This file could not be read.";
        }, Minecraft.getInstance());
    }

    @Override
    public void onFilesDrop(List<Path> dropped) {
        String last = null;
        for (Path file : dropped) {
            if (!Schematic.isSchematic(file)) continue;
            try {
                Files.createDirectories(Schematic.folder());
                Path copy = Schematic.folder().resolve(file.getFileName().toString());
                if (!Files.exists(copy)) Files.copy(file, copy);
                last = file.getFileName().toString();
            } catch (IOException failed) {
                problem = "Could not copy " + file.getFileName() + ".";
            }
        }
        refresh();
        if (last != null) choose(last);
        else if (problem.isEmpty()) problem = "Only .litematic files work here.";
    }

    @Override
    void draw() {
        hint("Pick a schematic, then place it in the world");
        PageStyle.card(r, 16, BODY, LIST, BOTTOM - BODY, 0);
        if (names.isEmpty()) {
            r.text.drawWrapped("No schematics yet. Drop .litematic files into this window, or put them into the schematics folder.",
                    28, BODY + 14, 10.5f, LIST - 24, SOFT);
        } else {
            list(files, 22, BODY + 6, LIST - 14, BOTTOM - BODY - 12, names.size() * ROW, top -> {
                for (int i = 0; i < names.size(); i++) {
                    String name = names.get(i);
                    float y = top + i * ROW;
                    if (y > BOTTOM || y + ROW < BODY) continue;
                    row(22, y, LIST - 14, ROW - 3, spot(22, y, LIST - 14, ROW - 3, () -> choose(name)), name.equals(chosen));
                    text(name.substring(0, name.length() - ".litematic".length()), 31, y, ROW - 3, 10.5f, LIST - 32, 0xFFFFFFFF, true);
                }
            });
        }
        float x = 16 + LIST + 12, w = W - x - 16;
        PageStyle.card(r, x, BODY, w, BOTTOM - BODY, 0);
        if (schematic != null) details(x + 14, w - 28);
        else if (names.isEmpty() && problem.isEmpty()) dropHere(x + 14, BODY + 14, w - 28, BOTTOM - BODY - 28);
        else r.text.centeredInBox(!problem.isEmpty() ? problem : loading ? "Reading the file..." : "", x, BODY, w, BOTTOM - BODY, 11, problem.isEmpty() ? SOFT : RED);

        float y = H - 41;
        button("Back", 16, y, 80, 28, false, this::onClose);
        button("Open folder", 104, y, 110, 28, false, this::openFolder);
        if (schematic != null) {
            button("Place it in the world", W - 16 - 170, y, 170, 28, true, () -> SaturnClient.MODULES.get(BuilderModule.class).use(chosen, schematic));
        }
    }

    /** Shown until there is a first file: a place to drop one. */
    private void dropHere(float x, float y, float w, float h) {
        int accent = SaturnStyle.accent();
        boolean hot = spot(x, y, w, h, this::openFolder);
        r.sdf.roundedRect(x, y, w, h, 12, SaturnStyle.alpha(accent, hot ? 0x24 : 0x12));
        int edge = SaturnStyle.alpha(SaturnStyle.mix(accent, 0xFFFFFFFF, .25f), hot ? 0xE0 : 0x80);
        float dash = 9, gap = 7, round = 12;
        for (float at = round; at < w - round; at += dash + gap) {
            float to = Math.min(w - round, at + dash);
            r.sdf.roundLine(x + at, y, x + to, y, 1.3f, edge);
            r.sdf.roundLine(x + at, y + h, x + to, y + h, 1.3f, edge);
        }
        for (float at = round; at < h - round; at += dash + gap) {
            float to = Math.min(h - round, at + dash);
            r.sdf.roundLine(x, y + at, x, y + to, 1.3f, edge);
            r.sdf.roundLine(x + w, y + at, x + w, y + to, 1.3f, edge);
        }
        float cx = x + w / 2, cy = y + h / 2 - 26;
        r.sdf.roundLine(cx, cy - 15, cx, cy + 8, 3, 0xFFFFFFFF);
        r.sdf.roundLine(cx - 9, cy - 1, cx, cy + 8, 3, 0xFFFFFFFF);
        r.sdf.roundLine(cx + 9, cy - 1, cx, cy + 8, 3, 0xFFFFFFFF);
        r.sdf.roundLine(cx - 15, cy + 17, cx + 15, cy + 17, 3, SaturnStyle.mix(accent, 0xFFFFFFFF, .3f));
        PageStyle.semibold(r).centeredInBox("Drop a .litematic file here", x, cy + 30, w, 20, 14, 0xFFFFFFFF);
        r.text.centeredInBox("or click to open the folder and put it there", x, cy + 50, w, 16, 10.5f, SOFT);
    }

    private void openFolder() {
        try {
            Files.createDirectories(Schematic.folder());
            Blaze3D.openPath(Schematic.folder());
        } catch (IOException failed) {
            problem = "Could not open the folder.";
        }
    }

    private void details(float x, float w) {
        text(schematic.name(), x, BODY + 9, 18, 14, w, 0xFFFFFFFF, true);
        String about = schematic.width() + " x " + schematic.length() + ", " + schematic.height() + " high, " + number(schematic.count()) + " blocks"
                + (schematic.author().isBlank() ? "" : ", by " + schematic.author());
        text(about, x, BODY + 28, 14, 10, w, SOFT, false);

        boolean creative = minecraft.player != null && minecraft.player.getAbilities().instabuild;
        int kinds = schematic.materials().size(), ready = 0;
        for (var entry : schematic.materials().entrySet()) if (creative || have(entry.getKey()) >= entry.getValue()) ready++;
        text("Materials", x, BODY + 50, 14, 11.5f, w, 0xFFFFFFFF, true);
        textRight(creative ? "creative, nothing needed" : ready == kinds ? "you have everything" : ready + " of " + kinds + " ready", x + w, BODY + 50, 14, 10, ready == kinds ? GREEN : SOFT);
        int lost = schematic.impossible().values().stream().mapToInt(Integer::intValue).sum();
        float top = BODY + 70, bottom = BOTTOM - (lost > 0 ? 28 : 10);
        list(materials, x - 4, top, w + 4, bottom - top, kinds * ROW, start -> {
            int i = 0;
            for (Map.Entry<Item, Integer> entry : schematic.materials().entrySet()) {
                float y = start + i++ * ROW;
                if (y > bottom || y + ROW < top) continue;
                int have = have(entry.getKey()), need = entry.getValue();
                boolean enough = creative || have >= need;
                var stack = new ItemStack(entry.getKey());
                row(x - 4, y, w + 4, ROW - 3, false, false);
                item(stack, x + 1, y + 3.5f, 16);
                text(stack.getHoverName().getString(), x + 25, y, ROW - 3, 10.5f, w - 125, 0xFFFFFFFF, true);
                textRight(creative ? number(need) : number(Math.min(have, need)) + " / " + number(need), x + w - 8, y, ROW - 3, 10.5f, enough ? GREEN : have > 0 ? 0xFFFFD479 : RED);
            }
        });
        if (lost > 0) {
            var first = schematic.impossible().keySet().iterator().next();
            text(number(lost) + " blocks it cannot place, such as " + first.getName().getString() + ", are left for you.", x, BOTTOM - 23, 14, 9.5f, w, SOFT, false);
        }
    }

    private int have(Item material) {
        return minecraft.player == null ? 0 : BuilderModule.carried(minecraft.player, material);
    }

    private static String number(int value) {
        return String.format(java.util.Locale.ROOT, "%,d", value);
    }
}
