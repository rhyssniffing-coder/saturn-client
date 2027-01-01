package dev.saturnclient.systems.modules.render.esp;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.renderer.EspProjection;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.WorldBoxes;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.client.StreamProofModule;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Shows things in the world through walls. The subclasses say what; this class draws it and keeps it cheap. */
public abstract class WorldEspModule extends Module {
    /** More than this is a wall of color and costs frames. The nearest ones win. */
    private static final int MOST_SHOWN = 600, MOST_TRACERS = 60, MOST_LABELS = 60;
    private static final float LABEL_SIZE = 8;

    /** {@code label} may be null. */
    protected record Mark(AABB box, int color, String label) {
    }

    private BooleanSetting tracers;
    private PercentSetting fill;
    private IntSetting range;
    private ClientLevel seen;
    private List<Mark> shown = List.of();

    protected WorldEspModule(String name, String description) {
        super(name, description, Category.RENDER);
    }

    /** Called by subclasses after their own settings, so these come last in the menu. */
    protected final void addShared(int defaultRange, int mostRange) {
        range = addSetting(new IntSetting("Range", defaultRange, 8, mostRange) {
            @Override
            protected String formatValue(int value) {
                return value + " blocks";
            }
        });
        fill = addSetting(new PercentSetting("Fill", 18));
        tracers = addSetting(new BooleanSetting("Tracers", false));
    }

    protected final int range() {
        return range.get();
    }

    /** Looks at the world; runs every tick. */
    protected abstract void scan(Minecraft client, ClientLevel level);

    /** Everything to show right now, in any order. Runs every tick after {@link #scan}. */
    protected abstract List<Mark> marks(Minecraft client, ClientLevel level);

    /** Things that move between ticks, asked for in every frame. */
    protected void moving(Minecraft client, float partialTick, List<Mark> marks) {
    }

    protected abstract void forget();

    @Override
    public final void tick(Minecraft client) {
        if (client.player == null || client.level == null) return;
        if (client.level != seen) {
            forget();
            seen = client.level;
        }
        scan(client, client.level);
        shown = nearest(client, marks(client, client.level));
    }

    @Override
    protected void onDisable() {
        forget();
        seen = null;
        shown = List.of();
    }

    private record Far(Mark mark, double distance) {
    }

    private List<Mark> nearest(Minecraft client, List<Mark> marks) {
        Vec3 eyes = client.gameRenderer.mainCamera().position();
        double limit = (double) range() * range();
        var sorted = new ArrayList<Far>();
        for (Mark mark : marks) {
            double distance = mark.box().distanceToSqr(eyes);
            if (distance <= limit) sorted.add(new Far(mark, distance));
        }
        sorted.sort(Comparator.comparingDouble(Far::distance));
        return sorted.stream().limit(MOST_SHOWN).map(Far::mark).toList();
    }

    private boolean visible(Minecraft client) {
        return isEnabled() && client.player != null && client.level != null && client.level == seen
                && !client.gui.hud.isHidden() && !StreamProofModule.hideEsp();
    }

    private List<Mark> now(Minecraft client) {
        var all = new ArrayList<Mark>();
        moving(client, client.getDeltaTracker().getGameTimeDeltaPartialTick(false), all);
        if (all.isEmpty()) return shown;
        var marks = new ArrayList<>(nearest(client, all));
        marks.addAll(shown);
        return marks;
    }

    public static void submit(PoseStack pose, LevelRenderState state, SubmitNodeCollector collector) {
        var client = Minecraft.getInstance();
        if (state.cameraRenderState.isPanoramicMode) return;
        var boxes = new WorldBoxes();
        for (Module module : SaturnClient.MODULES.modules()) {
            if (!(module instanceof WorldEspModule esp) || !esp.visible(client)) continue;
            int alpha = Math.round(255 * esp.fill.get() / 100f) << 24;
            int lines = esp.tracers.get() ? MOST_TRACERS : 0;
            for (Mark mark : esp.now(client)) {
                int color = mark.color() & 0xFFFFFF;
                boxes.box(mark.box(), color | 0xFF000000, alpha == 0 ? 0 : color | alpha);
                if (lines-- > 0) boxes.tracer(mark.box().getCenter(), color | 0xB0000000);
            }
        }
        boxes.draw(client, pose, state, collector);
    }

    @EventHandler(priority = 20)
    private void onOverlayRender(OverlayRenderEvent event) {
        var client = event.client();
        if (!visible(client)) return;
        var labelled = now(client).stream().filter(mark -> mark.label() != null).limit(MOST_LABELS).toList();
        if (labelled.isEmpty()) return;
        var camera = client.gameRenderer.mainCamera();
        var matrix = camera.getViewRotationProjectionMatrix(new Matrix4f());
        try (var renderer = new Renderer2D(event.graphics())) {
            for (Mark mark : labelled) {
                var bounds = EspProjection.project(mark.box(), camera.position(), matrix, event.graphics().guiWidth(), event.graphics().guiHeight());
                if (bounds == null) continue;
                float width = renderer.text.measure(mark.label(), LABEL_SIZE).width();
                renderer.text.draw(mark.label(), bounds.x() + (bounds.width() - width) / 2, bounds.y() - LABEL_SIZE - 4, LABEL_SIZE,
                        mark.color() | 0xFF000000, true);
            }
        }
    }

    /** Goes through the loaded chunks around the player a few at a time, over and over. */
    protected static final class ChunkWalk {
        private int at;

        /** The next loaded chunk within {@code blocks}, or null when this one is not loaded. */
        LevelChunk next(Minecraft client, ClientLevel level, int blocks) {
            int radius = (blocks + 15) / 16, side = radius * 2 + 1;
            if (at >= side * side) at = 0;
            int x = SectionPos.blockToSectionCoord(client.player.getBlockX()) + at % side - radius;
            int z = SectionPos.blockToSectionCoord(client.player.getBlockZ()) + at / side - radius;
            at++;
            return level.hasChunk(x, z) ? level.getChunk(x, z) : null;
        }

        void restart() {
            at = 0;
        }

        /** Chunks per tick for going around once in about two seconds. */
        static int pace(int blocks) {
            int side = (blocks + 15) / 16 * 2 + 1;
            return side * side / 40 + 1;
        }
    }
}
