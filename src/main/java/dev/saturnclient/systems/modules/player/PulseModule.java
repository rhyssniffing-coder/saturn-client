package dev.saturnclient.systems.modules.player;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.HudPopAnimation;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.SpringAnimation;
import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.MillisecondsSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.client.StreamProofModule;
import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.utils.hud.HudPlacement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;

/**
 * Local-only list. It reads entities already present in the client's loaded world and never
 * sends network requests or scans anything outside the current game server.
 */
public final class PulseModule extends Module implements PlacedHudElement {
    private static final int SCAN_TICKS = 5;
    private static final float ROW_HEIGHT = 19;
    private static final float BOX_HEIGHT = 16;
    private static final float LEAN = HudStyle.lean(BOX_HEIGHT);
    private static final float DISTANCE_WIDTH = 34;
    private static final float PADDING = 7;
    private static final float FONT_SIZE = 11;
    private static final float MAX_NAME = 130;
    private static final String EMPTY = "NOBODY  NEARBY";
    private final ModeSetting filter = addSetting(new ModeSetting("Filter", "Players", "All", "Players", "Living"));
    private final IntSetting radius = addSetting(new IntSetting("Radius", 64, 8, 128));
    private final IntSetting maxEntries = addSetting(new IntSetting("Max entries", 8, 1, 32));
    private final BooleanSetting continuous = addSetting(new BooleanSetting("Continuous", true));
    private final MillisecondsSetting lifetime = addSetting(new MillisecondsSetting("Lifetime", 2000, 500, 10000));
    private final ActionSetting pulseNow = addSetting(new ActionSetting("Pulse now", () -> pendingPulse = true));
    private final BooleanSetting showDistance = addSetting(new BooleanSetting("Show distance", true));
    private final HudPlacement placement = new HudPlacement(0, 0.8f, false).withCenterSnap();
    private final SpringAnimation visibility = new SpringAnimation();
    private final SpringAnimation widthMotion = new SpringAnimation();
    private final FrameClock clock = new FrameClock();
    private final List<Contact> contacts = new ArrayList<>();
    private boolean pendingPulse;
    private int ticks;

    private record Contact(String name, int count, double distance, boolean friend, long time) {
    }

    public PulseModule() {
        super("Nearby List", "Lists who and what is around you with the distance. Move it in the HUD editor.", Category.PLAYER);
        filter.labelled("Show");
        continuous.labelled("Keep up to date");
        pulseNow.labelled("Look around once").visibleWhen(() -> !continuous.get());
        lifetime.labelled("Keep the list for").visibleWhen(() -> !continuous.get());
    }

    @Override
    public void tick(Minecraft client) {
        if (client.player == null || client.level == null) {
            contacts.clear();
            return;
        }
        if (pendingPulse || continuous.get() && ++ticks % SCAN_TICKS == 0) {
            pendingPulse = false;
            scan(client);
        }
        if (!continuous.get()) {
            long now = System.nanoTime();
            contacts.removeIf(contact -> (now - contact.time()) / 1_000_000L >= lifetime.get());
        }
    }

    private void scan(Minecraft client) {
        long now = System.nanoTime();
        double reach = radius.get();
        var found = new LinkedHashMap<String, Contact>();
        var entities = new ArrayList<Entity>();
        for (Entity entity : client.level.entitiesForRendering()) {
            if (entity != client.player && entity.isAlive() && shown(entity) && entity.distanceTo(client.player) <= reach) entities.add(entity);
        }
        entities.sort(Comparator.comparingDouble(entity -> entity.distanceToSqr(client.player)));
        for (Entity entity : entities) {
            boolean player = entity instanceof Player;
            String name = entity.getName().getString();
            // Twenty cows are one line, each player has an own one.
            String key = player ? "player:" + entity.getId() : name;
            Contact same = found.get(key);
            int amount = entity instanceof ItemEntity item ? item.getItem().getCount() : 1;
            if (same != null) {
                found.put(key, new Contact(name, same.count() + amount, same.distance(), false, now));
            } else if (found.size() < maxEntries.get()) {
                found.put(key, new Contact(name, amount, entity.distanceTo(client.player),
                        player && SaturnClient.FRIENDS.isFriend((Player) entity), now));
            }
        }
        contacts.clear();
        contacts.addAll(found.values());
    }

    private boolean shown(Entity entity) {
        if (entity instanceof Player player && (player.isSpectator() || Targets.bot(player))) return false;
        return switch (filter.get()) {
            case "Players" -> entity instanceof Player;
            case "Living" -> entity instanceof LivingEntity;
            default -> true;
        };
    }

    @Override
    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!isEnabled() && visibility.value() == 0 || client.player == null || client.level == null
                || client.gui.hud.isHidden() || StreamProofModule.hideHud()) {
            hide();
            return;
        }
        boolean editing = HudPlacement.canDrag(client);
        if (!editing || !isEnabled()) stopDragging();
        float delta = clock.nextDelta();
        boolean showing = isEnabled() && (editing || !contacts.isEmpty());
        float reveal = Math.clamp(visibility.update(showing ? 1 : 0, 20, 0.85f, delta), 0, 1);
        if (!showing && reveal <= 0.001f) {
            hide();
            return;
        }
        var pose = graphics.pose();
        pose.pushMatrix();
        pose.scale(placement.renderScale(client));
        try (var renderer = new Renderer2D(graphics)) {
            float distance = showDistance.get() ? DISTANCE_WIDTH : 8;
            float names = 0;
            for (var contact : contacts) names = Math.max(names, Math.min(MAX_NAME, renderer.text.measure(text(contact), FONT_SIZE).width()));
            float target = contacts.isEmpty() ? HudStyle.emptyWidth(renderer, EMPTY, BOX_HEIGHT)
                    : distance + names + PADDING * 2 + LEAN * 2;
            if (widthMotion.value() == 0) widthMotion.reset(target);
            float width = widthMotion.update(target, 26, 1, delta);
            float height = Math.max(BOX_HEIGHT, contacts.size() * ROW_HEIGHT - (ROW_HEIGHT - BOX_HEIGHT));
            placement.updateAnchored(client, width, height, BOX_HEIGHT);
            float x = placement.x();
            float y = placement.y();
            renderer.opacity(reveal);
            HudPopAnimation.pop(pose, reveal, x, y, width, height, placement.touchedEdges());
            if (contacts.isEmpty()) HudStyle.empty(renderer, EMPTY, x, y, BOX_HEIGHT);
            boolean left = placement.alignLeft();
            float rowY = y;
            for (var contact : contacts) {
                row(renderer, contact, x, rowY, width, distance, left);
                rowY += ROW_HEIGHT;
            }
        } finally {
            pose.popMatrix();
        }
    }

    private void row(Renderer2D renderer, Contact contact, float x, float y, float width, float distance, boolean left) {
        String name = text(contact);
        float nameWidth = renderer.text.measure(name, FONT_SIZE).width();
        float size = FONT_SIZE * Math.min(1, MAX_NAME / Math.max(1, nameWidth));
        float nameBlock = Math.min(MAX_NAME, nameWidth) + PADDING * 2 + LEAN;
        float block = distance + LEAN;
        float blockX = left ? x : x + width - block;
        float nameX = left ? blockX + block - LEAN + 2 : blockX - nameBlock + LEAN - 2;
        int accent = contact.friend() ? SaturnStyle.good() : SaturnStyle.accent();
        // The closer, the fuller the block.
        float near = 1 - (float) Math.clamp(contact.distance() / radius.get(), 0, 1);
        HudStyle.solid(renderer, nameX, y, nameBlock, BOX_HEIGHT, HudStyle.dark());
        int fill = SaturnStyle.mix(HudStyle.base(), accent, 0.35f + 0.65f * near);
        HudStyle.solid(renderer, blockX, y, block, BOX_HEIGHT, fill);
        if (showDistance.get()) {
            String text = Integer.toString((int) Math.round(contact.distance()));
            HudStyle.heavy(renderer, text).centeredInBox(text, blockX, y, block, BOX_HEIGHT, 11, HudStyle.on(fill));
        }
        renderer.text.draw(name, nameX + PADDING + LEAN / 2, renderer.text.topInBox(y, BOX_HEIGHT, size), size,
                contact.friend() ? SaturnStyle.good() : SaturnStyle.text());
    }

    private static String text(Contact contact) {
        return contact.count() > 1 ? contact.count() + "\u00d7 " + contact.name() : contact.name();
    }

    private void hide() {
        visibility.reset(0);
        widthMotion.reset(0);
        placement.clearSize();
        stopDragging();
        clock.reset();
    }

    @Override
    public HudPlacement placement() {
        return placement;
    }

    @Override
    public float cornerRadius() {
        return HudStyle.RADIUS;
    }

    @Override
    public boolean visibleForDragging() {
        return isEnabled() && visibility.value() > 0.001f;
    }

    @Override
    protected void onEnable() {
        ticks = -1;
        pendingPulse = true;
    }

    @Override
    protected void onDisable() {
        stopDragging();
        pendingPulse = false;
    }
}
