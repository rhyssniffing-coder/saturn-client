package dev.saturnclient.systems.modules.render;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.hud.HudPlacement;

import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.resources.Identifier;

import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Local waypoints keyed by server address (or singleplayer) and dimension identifier. Import and
 * export use a local JSON file; no network requests are made.
 */
public final class WaypointsModule extends Module {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final long MAX_FILE_BYTES = 1_048_576L;

    private final BooleanSetting showHud = addSetting(new BooleanSetting("Show HUD", true));
    private final IntSetting maxShown = addSetting(new IntSetting("Max shown", 8, 1, 16));
    private final ActionSetting addHere = addSetting(new ActionSetting("Add here", () -> pendingAdd = true));
    private final ActionSetting removeNearest = addSetting(new ActionSetting("Remove nearest", () -> pendingRemove = true));
    private final ActionSetting exportJson = addSetting(new ActionSetting("Export JSON", () -> pendingExport = true));
    private final ActionSetting importJson = addSetting(new ActionSetting("Import JSON", () -> pendingImport = true));

    private final Path file;
    private final Path exportFile;
    private final Map<String, Map<String, List<Waypoint>>> points = new TreeMap<>();

    private boolean pendingAdd;
    private boolean pendingRemove;
    private boolean pendingExport;
    private boolean pendingImport;

    public WaypointsModule() {
        super("Waypoints", "Beta, local only: per-server/dimension waypoints with local JSON import/export.",
                Category.RENDER);
        Path directory = FabricLoader.getInstance().getGameDir().resolve("Saturn Client");
        file = directory.resolve("waypoints.json").toAbsolutePath().normalize();
        exportFile = directory.resolve("waypoints-export.json").toAbsolutePath().normalize();
        load();
    }

    @Override
    protected void onEnable() {
        load();
    }

    @Override
    public void tick(Minecraft client) {
        if (client.player == null || client.level == null) return;
        if (pendingAdd) {
            pendingAdd = false;
            addCurrent(client);
        }
        if (pendingRemove) {
            pendingRemove = false;
            removeNearest(client);
        }
        if (pendingExport) {
            pendingExport = false;
            write(exportFile, root());
        }
        if (pendingImport) {
            pendingImport = false;
            read(exportFile, true);
        }
    }

    private void addCurrent(Minecraft client) {
        String scope = scope(client);
        String dimension = dimension(client);
        var list = points.computeIfAbsent(scope, ignored -> new TreeMap<>())
                .computeIfAbsent(dimension, ignored -> new ArrayList<>());
        String name = "Waypoint " + (list.size() + 1);
        list.add(new Waypoint(name, client.player.getX(), client.player.getY(), client.player.getZ()));
        save();
    }

    private void removeNearest(Minecraft client) {
        String scope = scope(client);
        String dimension = dimension(client);
        var dimensions = points.get(scope);
        if (dimensions == null) return;
        var list = dimensions.get(dimension);
        if (list == null || list.isEmpty()) return;
        var nearest = list.stream().min(Comparator.comparingDouble(point -> distance(client, point)));
        nearest.ifPresent(point -> {
            list.remove(point);
            if (list.isEmpty()) dimensions.remove(dimension);
            if (dimensions.isEmpty()) points.remove(scope);
            save();
        });
    }

    private static String scope(Minecraft client) {
        ServerData server = client.getCurrentServer();
        return server == null || server.ip == null || server.ip.isBlank() ? "singleplayer" : server.ip;
    }

    private static String dimension(Minecraft client) {
        Identifier identifier = client.level.dimension().identifier();
        return identifier.toString();
    }

    private static double distance(Minecraft client, Waypoint point) {
        double dx = point.x() - client.player.getX();
        double dy = point.y() - client.player.getY();
        double dz = point.z() - client.player.getZ();
        return Math.sqrt(dx * dx + dy * dy + dz * dz);
    }

    private void save() {
        write(file, root());
    }

    private JsonObject root() {
        var scopes = new JsonObject();
        for (var scope : points.entrySet()) {
            var dimensions = new JsonObject();
            for (var dimension : scope.getValue().entrySet()) {
                var array = new JsonArray();
                for (var point : dimension.getValue()) {
                    var entry = new JsonObject();
                    entry.addProperty("name", point.name());
                    entry.addProperty("x", point.x());
                    entry.addProperty("y", point.y());
                    entry.addProperty("z", point.z());
                    array.add(entry);
                }
                dimensions.add(dimension.getKey(), array);
            }
            scopes.add(scope.getKey(), dimensions);
        }
        var root = new JsonObject();
        root.addProperty("version", 1);
        root.add("scopes", scopes);
        return root;
    }

    private void load() {
        points.clear();
        read(file, false);
    }

    private void read(Path path, boolean merge) {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) return;
        try {
            if (Files.size(path) > MAX_FILE_BYTES) throw new IOException("Waypoint file is too large");
            var root = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            var scopes = root.getAsJsonObject("scopes");
            if (scopes == null) return;
            if (!merge) points.clear();
            for (var scope : scopes.entrySet()) {
                if (!scope.getValue().isJsonObject()) continue;
                var dimensions = scope.getValue().getAsJsonObject();
                for (var dimension : dimensions.entrySet()) {
                    if (!dimension.getValue().isJsonArray()) continue;
                    var list = points.computeIfAbsent(scope.getKey(), ignored -> new TreeMap<>())
                            .computeIfAbsent(dimension.getKey(), ignored -> new ArrayList<>());
                    for (var element : dimension.getValue().getAsJsonArray()) {
                        if (!element.isJsonObject()) continue;
                        var entry = element.getAsJsonObject();
                        String name = string(entry, "name");
                        if (name == null || name.isBlank()) continue;
                        var point = new Waypoint(name, number(entry, "x"), number(entry, "y"), number(entry, "z"));
                        if (merge && list.contains(point)) continue;
                        list.add(point);
                    }
                }
            }
            if (merge) save();
        } catch (IOException | RuntimeException error) {
            LoggerFactory.getLogger(WaypointsModule.class).error("Could not load waypoints from {}", path, error);
        }
    }

    private void write(Path path, JsonObject root) {
        try {
            Files.createDirectories(path.getParent());
            Path temporary = Files.createTempFile(path.getParent(), ".waypoints-", ".tmp");
            try {
                Files.writeString(temporary, GSON.toJson(root));
                try {
                    Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } catch (AtomicMoveNotSupportedException ignored) {
                    Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temporary);
            }
        } catch (IOException error) {
            LoggerFactory.getLogger(WaypointsModule.class).error("Could not save waypoints to {}", path, error);
        }
    }

    private static String string(JsonObject object, String key) {
        var value = object.get(key);
        return value != null && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()
                ? value.getAsString() : null;
    }

    private static double number(JsonObject object, String key) {
        var value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsDouble() : 0;
    }

    private void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!isEnabled() || !showHud.get() || client.player == null || client.level == null
                || client.gui.hud.isHidden()) return;
        var dimensions = points.get(scope(client));
        if (dimensions == null) return;
        var list = dimensions.get(dimension(client));
        if (list == null || list.isEmpty()) return;
        var shown = new ArrayList<Waypoint>(list);
        shown.sort(Comparator.comparingDouble(point -> distance(client, point)));
        float scale = HudPlacement.scale(client);
        int color = 0xFFFFD479;
        var pose = graphics.pose();
        pose.pushMatrix();
        try {
            pose.scale(scale);
            int y = 6;
            graphics.text(client.font, "Waypoints - local", 10, y, color, true);
            y += client.font.lineHeight + 6;
            for (int index = 0; index < Math.min(shown.size(), maxShown.get()); index++) {
                var point = shown.get(index);
                String label = String.format(Locale.ROOT, "%s  %d, %d, %d  %.0fm", point.name(),
                        Math.round(point.x()), Math.round(point.y()), Math.round(point.z()), distance(client, point));
                graphics.fill(6, y, 2, client.font.lineHeight, color);
                graphics.text(client.font, label, 10, y, color, true);
                y += client.font.lineHeight + 2;
            }
        } finally {
            pose.popMatrix();
        }
    }

    @EventHandler(priority = 40)
    private void onOverlayRender(OverlayRenderEvent event) {
        render(event.client(), event.graphics());
    }

    private record Waypoint(String name, double x, double y, double z) {
    }
}
