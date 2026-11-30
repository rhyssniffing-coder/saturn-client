package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.events.TickBoundaryEvent;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.CombatLabState;
import dev.saturnclient.utils.combat.WeaponStateDocumentation;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Beta Combat Lab panel: last action, tick phase, target, slot and restore
 * state. Local diagnostics only; no bypass claim.
 */
public final class CombatLabModule extends Module {
    private static final int BACKGROUND = 0xB00B1018;
    private static final int ACCENT = 0xFF7D8CFF;
    private static final int TEXT = 0xFFE7ECF5;
    private static final int MUTED = 0xFF9AA5B1;

    private final BooleanSetting showHistory = addSetting(new BooleanSetting("Show history", true));
    private final ModeSetting docs = addSetting(new ModeSetting("Docs", "Off", "Off", "AutoMace", "SpearSwap", "DiveMace"));
    private long boundaries;

    public CombatLabModule() {
        super("Combat Lab", "Shows last action, tick phase, target, slot and restore state for local beta debugging.", Category.COMBAT);
    }

    private void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!isEnabled() || client.gui.hud.isHidden()) {
            return;
        }
        var snapshot = CombatLabState.snapshot();
        var latest = snapshot.latest();
        try (var renderer = new Renderer2D(graphics)) {
            float x = 8;
            float y = 8;
            float width = 286;
            float line = 11f;
            int lines = 7;
            if (showHistory.get()) {
                lines += Math.min(4, snapshot.history().size()) + 1;
            }
            if (!docs.get().equals("Off")) {
                lines += 6;
            }
            renderer.fill(x, y, width, 16 + lines * line, BACKGROUND);
            renderer.text.draw("Combat Lab", x + 8, y + 6, 10, ACCENT);
            float row = y + 22;
            draw(renderer, "Last  " + latest.action(), x + 8, row, TEXT);
            row += line;
            draw(renderer, "Phase " + latest.phase() + "   tick " + latest.tick()
                    + "   boundary " + latest.boundary(), x + 8, row, TEXT);
            row += line;
            draw(renderer, "Target " + latest.target(), x + 8, row, TEXT);
            row += line;
            draw(renderer, "Slot   " + (latest.slot() < 0 ? "-" : latest.slot())
                    + "   restore " + latest.restore(), x + 8, row, TEXT);
            row += line;
            draw(renderer, "Owner  " + (SlotSelection.isOwned() ? "held" : "free"), x + 8, row, MUTED);
            row += line;
            if (showHistory.get() && !snapshot.history().isEmpty()) {
                row += line * 0.5f;
                draw(renderer, "History", x + 8, row, ACCENT);
                row += line;
                for (int index = 0; index < Math.min(4, snapshot.history().size()); index++) {
                    var entry = snapshot.history().get(index);
                    draw(renderer, entry.tick() + "  " + entry.action() + " / " + entry.phase(), x + 8, row, MUTED);
                    row += line;
                }
            }
            if (!docs.get().equals("Off")) {
                row += line * 0.5f;
                draw(renderer, docs.get() + " state machine", x + 8, row, ACCENT);
                row += line;
                for (String text : stateLines()) {
                    draw(renderer, text, x + 8, row, MUTED);
                    row += line;
                }
            }
        }
    }

    private void draw(Renderer2D renderer, String text, float x, float y, int color) {
        renderer.text.draw(text, x, y, 8, color);
    }

    private java.util.List<String> stateLines() {
        return switch (docs.get()) {
            case "AutoMace" -> WeaponStateDocumentation.autoMace();
            case "SpearSwap" -> WeaponStateDocumentation.spear();
            case "DiveMace" -> WeaponStateDocumentation.diveMace();
            default -> java.util.List.of();
        };
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 150)
    private void onPreTick(PreTickEvent event) {
        CombatLabState.tick(event.client().player == null ? 0 : event.client().player.tickCount);
    }

    @EventHandler(priority = 50)
    private void onTickBoundary(TickBoundaryEvent event) {
        CombatLabState.boundary(++boundaries);
        if (SlotSelection.isOwned()) {
            CombatLabState.report("Tick boundary", CombatLabState.Phase.RESTORE, "-", -1, "slot owned");
        }
    }

    @EventHandler(priority = 40)
    private void onOverlayRender(OverlayRenderEvent event) {
        render(event.client(), event.graphics());
    }
}
