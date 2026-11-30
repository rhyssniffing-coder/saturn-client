package dev.saturnclient.systems.modules.player;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.MillisecondsSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.hud.HudPlacement;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Local-only scanner. It reads entities already present in the client's loaded world and never
 * sends network requests or scans anything outside the current game server.
 */
public final class PulseModule extends Module {
    private final ModeSetting filter = addSetting(new ModeSetting("Filter", "All", "All", "Players", "Living"));
    private final IntSetting radius = addSetting(new IntSetting("Radius", 32, 8, 128));
    private final IntSetting maxEntries = addSetting(new IntSetting("Max entries", 12, 1, 32));
    private final MillisecondsSetting lifetime = addSetting(new MillisecondsSetting("Lifetime", 2000, 500, 10000));
    private final BooleanSetting continuous = addSetting(new BooleanSetting("Continuous", false));
    private final ActionSetting pulseNow = addSetting(new ActionSetting("Pulse now", () -> pendingPulse = true));
    private final BooleanSetting showDistance = addSetting(new BooleanSetting("Show distance", true));

    private final List<Contact> contacts = new ArrayList<>();
    private boolean pendingPulse;

    public PulseModule() {
        super("Pulse", "Beta, local only: reports nearby entities from loaded world data; no network scanning.",
                Category.PLAYER);
    }

    @Override
    public void tick(Minecraft client) {
        if (!isEnabled() || client.player == null || client.level == null) return;
        if (continuous.get() || pendingPulse) {
            pendingPulse = false;
            scan(client);
        }
        long now = System.nanoTime();
        contacts.removeIf(contact -> (now - contact.time()) / 1_000_000L >= lifetime.get());
    }

    private void scan(Minecraft client) {
        long now = System.nanoTime();
        var found = new ArrayList<Contact>();
        double maxDistance = radius.get();
        for (Entity entity : client.level.entitiesForRendering()) {
            if (entity == client.player || !entity.isAlive() || !shown(entity)) continue;
            double distance = entity.distanceTo(client.player);
            if (distance > maxDistance) continue;
            found.add(new Contact(entity.getName().getString(), distance, now));
        }
        found.sort(Comparator.comparingDouble(Contact::distance));
        contacts.clear();
        contacts.addAll(found.subList(0, Math.min(found.size(), maxEntries.get())));
    }

    private boolean shown(Entity entity) {
        return switch (filter.get()) {
            case "Players" -> entity instanceof Player;
            case "Living" -> entity instanceof LivingEntity;
            default -> true;
        };
    }

    @Override
    protected void onDisable() {
        contacts.clear();
        pendingPulse = false;
    }

    private void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!isEnabled() || contacts.isEmpty() || client.gui.hud.isHidden()) return;
        float scale = HudPlacement.scale(client);
        int color = 0xFF8AB4FF;
        int lineHeight = client.font.lineHeight + 2;
        var pose = graphics.pose();
        pose.pushMatrix();
        try {
            pose.scale(scale);
            int y = 6;
            graphics.text(client.font, "Pulse - local only", 10, y, color, true);
            y += lineHeight + 2;
            for (var contact : contacts) {
                String text = showDistance.get()
                        ? String.format(Locale.ROOT, "%s  %.1fm", contact.name(), contact.distance())
                        : contact.name();
                graphics.fill(6, y, 2, client.font.lineHeight, color);
                graphics.text(client.font, text, 10, y, color, true);
                y += lineHeight;
            }
        } finally {
            pose.popMatrix();
        }
    }

    @EventHandler(priority = 40)
    private void onOverlayRender(OverlayRenderEvent event) {
        render(event.client(), event.graphics());
    }

    private record Contact(String name, double distance, long time) {
    }
}
