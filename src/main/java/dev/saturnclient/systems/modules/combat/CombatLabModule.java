package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.CombatLabState;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

/**
 * Beta Combat Lab panel: source-tagged local events and their timing.
 * Diagnostics only; no bypass claim.
 */
public final class CombatLabModule extends Module {
    private static final int BACKGROUND = 0xB00B1018;
    private static final int ACCENT = 0xFF7D8CFF;
    private static final int TEXT = 0xFFE7ECF5;
    private static final int MUTED = 0xFF9AA5B1;
    private static final int HISTORY_SHOWN = 5;

    private final BooleanSetting showHistory = addSetting(new BooleanSetting("Show history", true));
    private final ActionSetting clearLog = addSetting(new ActionSetting("Clear log", CombatLabState::clear));

    public CombatLabModule() {
        super("Combat Lab", "Beta diagnostics: source, action, phase, target, slot, restore and recent events; no bypass claimed.", Category.COMBAT);
    }

    private void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!isEnabled() || client.gui.hud.isHidden()) {
            return;
        }
        var snapshot = CombatLabState.snapshot();
        var latest = snapshot.latest();
        int historyCount = showHistory.get() ? Math.min(HISTORY_SHOWN, snapshot.history().size()) : 0;
        int lines = 6 + (historyCount > 0 ? historyCount + 1 : 0);
        try (var renderer = new Renderer2D(graphics)) {
            float x = 8;
            float y = 8;
            float width = 286;
            float line = 11f;
            renderer.fill(x, y, width, 16 + lines * line, BACKGROUND);
            renderer.text.draw("Combat Lab", x + 8, y + 6, 10, ACCENT);
            float row = y + 22;
            draw(renderer, "Source " + latest.source(), x + 8, row, TEXT);
            row += line;
            draw(renderer, "Action " + latest.action(), x + 8, row, TEXT);
            row += line;
            draw(renderer, "Phase  " + latest.phase(), x + 8, row, TEXT);
            row += line;
            draw(renderer, "Target " + latest.target(), x + 8, row, TEXT);
            row += line;
            draw(renderer, "Slot   " + (latest.slot() < 0 ? "-" : latest.slot())
                    + "   Restore " + latest.restore(), x + 8, row, TEXT);
            row += line;
            draw(renderer, "Time   " + ago(latest.timeNanos()), x + 8, row, TEXT);
            row += line;
            if (historyCount > 0) {
                draw(renderer, "History", x + 8, row, ACCENT);
                row += line;
                for (int index = 0; index < historyCount; index++) {
                    var entry = snapshot.history().get(index);
                    draw(renderer, entry.source() + " " + entry.action() + " / " + entry.phase()
                            + " " + ago(entry.timeNanos()), x + 8, row, MUTED);
                    row += line;
                }
            }
        }
    }

    private static String ago(long timeNanos) {
        if (timeNanos <= 0) {
            return "-";
        }
        long millis = Math.max(0, (System.nanoTime() - timeNanos) / 1_000_000L);
        return millis + " ms ago";
    }

    private void draw(Renderer2D renderer, String text, float x, float y, int color) {
        renderer.text.draw(text, x, y, 8, color);
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 40)
    private void onOverlayRender(OverlayRenderEvent event) {
        render(event.client(), event.graphics());
    }
}
