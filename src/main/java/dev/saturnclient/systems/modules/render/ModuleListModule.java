package dev.saturnclient.systems.modules.render;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.HudPopAnimation;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.SpringAnimation;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.renderer.ThemeColors;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.hud.HudElement;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.utils.hud.HudPlacement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class ModuleListModule extends Module implements PlacedHudElement {
    private static final Set<String> HIDDEN_MODES = Set.of("Rotation", "Movefix mode");
    private static final float FONT_SIZE = 11.5f;
    private static final float MODE_SIZE = 9.5f;
    private static final float BOX_HEIGHT = 17;
    private static final float GAP = 2;
    private static final float ROW_HEIGHT = BOX_HEIGHT + GAP;
    private static final float PADDING = 6;
    private static final float RADIUS = HudStyle.RADIUS;
    private static final float BAR_WIDTH = 4;
    private static final float LEAN = HudStyle.lean(BOX_HEIGHT);
    private static final float SLIDE_TIME = 0.16f;
    private static final Set<String> EMPTY_CHOICES = Set.of("off", "none", "disabled");
    private final BooleanSetting modes = addSetting(new BooleanSetting("Show mode", true));
    private final BooleanSetting background = addSetting(new BooleanSetting("Background", true));
    private final BooleanSetting accentBar = addSetting(new BooleanSetting("Accent bar", true));
    private final BooleanSetting border = addSetting(new BooleanSetting("Border", false));
    private final BooleanSetting menuModules = addSetting(new BooleanSetting("Menu modules", false));
    private final HudPlacement placement = new HudPlacement(1, 0, false);
    private final FrameClock clock = new FrameClock();
    private final HudPopAnimation pop = new HudPopAnimation();
    private static final String[] PLACEHOLDERS = {"Your modules", "Show here"};
    private final Map<Object, Entry> entries = new IdentityHashMap<>();

    public ModuleListModule() {
        super("Module List", "Lists enabled modules on the HUD.", Category.RENDER);
    }

    @Override
    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (client.player == null || client.level == null || client.gui.hud.isHidden()
                || !isEnabled() && !pop.exiting()) {
            clear();
            return;
        }
        if (!HudPlacement.canDrag(client) || !isEnabled()) stopDragging();
        boolean dragging = placement.isDragging();
        float delta = clock.nextDelta();
        entries.keySet().removeIf(key -> key instanceof Module module && !listed(module));
        boolean preview = false;
        if (isEnabled()) {
            boolean settled = entries.entrySet().stream().anyMatch(item -> item.getKey() instanceof Module
                    && !item.getValue().leaving && item.getValue().space() > 0.5f);
            for (var module : SaturnClient.MODULES.modules()) {
                if (module.isEnabled() && listed(module)) {
                    entries.computeIfAbsent(module, ignored -> {
                        var created = entry();
                        if (!settled) created.space.reset(1);
                        return created;
                    });
                }
            }
            preview = HudPlacement.canDrag(client) && SaturnClient.MODULES.modules().stream()
                    .noneMatch(module -> module.isEnabled() && listed(module));
            if (!preview && SaturnClient.MODULES.modules().stream().anyMatch(module -> module.isEnabled() && listed(module))) {
                entries.keySet().removeIf(key -> key instanceof String);
            }
            if (preview) {
                for (var placeholder : PLACEHOLDERS) entries.computeIfAbsent(placeholder, ignored -> entry());
            }
        }
        for (var item : entries.entrySet()) {
            float target = shown(item.getKey(), preview) ? 1 : 0;
            item.getValue().leaving = target == 0;
            if (dragging) item.getValue().visibility.reset(target);
            else linear(item.getValue().visibility, target, 1 / SLIDE_TIME, delta);
        }
        boolean showing = preview;
        entries.entrySet().removeIf(item -> !shown(item.getKey(), showing) && item.getValue().visibility.value() == 0);
        if (entries.isEmpty()) {
            clear();
            return;
        }
        var pose = graphics.pose();
        pose.pushMatrix();
        float scale = placement.renderScale(client);
        pose.scale(scale);
        try (var renderer = new Renderer2D(graphics, TextRenderer.Font.INTER)) {
            var rows = new ArrayList<Row>();
            float width = 0;
            float height = 0;
            for (var item : entries.entrySet()) {
                String name = HudStyle.caps(item.getKey() instanceof Module module ? module.name() : (String) item.getKey());
                String suffix = item.getKey() instanceof Module module ? mode(module) : "";
                float nameWidth = HudStyle.heavy(renderer, name).measure(name, FONT_SIZE).width() + PADDING * 2 + LEAN;
                float suffixWidth = suffix.isEmpty() ? 0 : renderer.text.measure(suffix, MODE_SIZE).width() + PADDING * 2;
                float rowWidth = nameWidth + suffixWidth + barWidth();
                width = Math.max(width, rowWidth);
                var spacing = item.getValue();
                float spaceTarget = spacing.leaving ? 0 : 1;
                if (dragging) spacing.space.reset(spaceTarget);
                else linear(spacing.space, spaceTarget, 1 / SLIDE_TIME, delta);
                height += ROW_HEIGHT * spacing.space();
                rows.add(new Row(name, suffix, nameWidth, suffixWidth, rowWidth, item.getValue()));
            }
            height = Math.max(BOX_HEIGHT, height - GAP);
            Comparator<Row> order = Comparator.comparingDouble(Row::width).reversed().thenComparing(Row::name);
            rows.sort(placement.lowerHalf() ? order.reversed() : order);
            placement.updateAnchored(client, width, height, BOX_HEIGHT);
            pop.apply(renderer, placement.x(), placement.y(), width, height);
            boolean left = placement.alignLeft();
            float originX = placement.x();
            float originY = placement.y();
            float offset = 0;
            int primary = background.get() ? SaturnStyle.accent() : HudStyle.accent();
            int secondary = background.get() ? SaturnStyle.secondary() : HudStyle.secondary();
            int ink = HudStyle.on(SaturnStyle.mix(primary, secondary, 0.5f));
            float phase = ThemeColors.wavePhase();
            for (var row : rows) {
                float amount = Math.clamp(row.entry().visibility.value(), 0, 1);
                float slide = (1 - amount) * row.width();
                float x = left ? originX - slide : originX + width - row.width() + slide;
                float rowY = originY + offset;
                offset += ROW_HEIGHT * row.entry().space();
                int color = ThemeColors.wave(primary, secondary, rowY - originY, phase);
                float clipLeft = originX - 1;
                try (var clip = amount < 1 ? renderer.clips.push(clipLeft, rowY, width + 3, ROW_HEIGHT) : null;
                     var fade = renderer.pushOpacity(FrameClock.smoothStep(Math.clamp(amount * 1.6f, 0, 1)))) {
                    // The name block sits at the screen edge, the mode hangs off its inner side.
                    float nameX = left ? x + barWidth() : x + row.suffixWidth();
                    float suffixX = left ? nameX + row.nameWidth() - LEAN : x;
                    boolean blocks = background.get();
                    if (blocks) {
                        if (row.suffixWidth() > 0) {
                            HudStyle.solid(renderer, suffixX, rowY, row.suffixWidth() + LEAN, BOX_HEIGHT, HudStyle.dark());
                        }
                        HudStyle.solid(renderer, nameX, rowY, row.nameWidth(), BOX_HEIGHT, color);
                    }
                    if (accentBar.get()) {
                        HudStyle.slab(renderer, left ? x : x + row.width() - BAR_WIDTH - LEAN, rowY, BAR_WIDTH + LEAN - 1, BOX_HEIGHT,
                                blocks ? ink : color);
                    }
                    if (border.get()) {
                        renderer.fill(x, rowY + BOX_HEIGHT - 1, row.width() - LEAN, 1, blocks ? ink : color, false);
                    }
                    var heavy = HudStyle.heavy(renderer, row.name());
                    heavy.draw(row.name(), nameX + PADDING + LEAN / 2, heavy.topInBox(rowY, BOX_HEIGHT, FONT_SIZE), FONT_SIZE,
                            blocks ? ink : color, !blocks);
                    if (row.suffixWidth() > 0) {
                        renderer.text.draw(row.suffix(), suffixX + PADDING + LEAN / 2, renderer.text.topInBox(rowY, BOX_HEIGHT, MODE_SIZE),
                                MODE_SIZE, SaturnStyle.text(), !blocks);
                    }
                }
            }
        } finally {
            pose.popMatrix();
        }
    }

    private float barWidth() {
        return accentBar.get() ? BAR_WIDTH : 0;
    }

    private static void linear(SpringAnimation animation, float target, float rate, float delta) {
        float value = animation.value();
        float step = rate * delta;
        animation.reset(Math.abs(target - value) <= step ? target : value + Math.signum(target - value) * step);
    }

    private Entry entry() {
        var entry = new Entry();
        if (pop.opening()) {
            entry.visibility.reset(1);
            entry.space.reset(1);
        }
        return entry;
    }

    /** Menu settings such as Cinematic Menu say nothing about the fight, so they stay out unless they are wanted. */
    private boolean listed(Module module) {
        if (module.category() == Category.RENDER || module instanceof ClickGuiModule) return false;
        return menuModules.get() || module.category() != Category.CLIENT && !(module instanceof HudElement)
                && !(module instanceof dev.saturnclient.systems.modules.player.FriendsModule);
    }

    private static boolean shown(Object key, boolean preview) {
        return key instanceof Module module ? module.isEnabled() : preview;
    }

    private String mode(Module module) {
        if (!modes.get()) return "";
        ModeSetting primary = null;
        for (var setting : module.settings()) {
            if (!(setting instanceof ModeSetting mode) || !setting.isVisible() || HIDDEN_MODES.contains(setting.name())
                    || EMPTY_CHOICES.contains(mode.selectedChoice().toLowerCase(Locale.ROOT))) continue;
            if (setting.name().equals("Mode")) return mode.selectedChoice();
            if (primary == null && setting.name().toLowerCase(Locale.ROOT).endsWith("mode")) primary = mode;
        }
        return primary == null ? "" : primary.selectedChoice();
    }

    private void clear() {
        entries.clear();
        placement.clearSize();
        clock.reset();
        stopDragging();
    }

    @Override
    public float cornerRadius() {
        return RADIUS;
    }

    @Override
    public HudPlacement placement() {
        return placement;
    }

    @Override
    protected void onEnable() {
        clear();
        pop.reset();
    }

    @Override
    protected void onDisable() {
        pop.close();
        stopDragging();
    }

    private static final class Entry {
        private final SpringAnimation visibility = new SpringAnimation();
        private final SpringAnimation space = new SpringAnimation();
        private boolean leaving;

        float space() {
            return Math.clamp(space.value(), 0, 1);
        }
    }

    private record Row(String name, String suffix, float nameWidth, float suffixWidth, float width, Entry entry) {
    }
}
