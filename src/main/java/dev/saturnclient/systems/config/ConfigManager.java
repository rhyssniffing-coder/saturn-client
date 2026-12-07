package dev.saturnclient.systems.config;

import dev.saturnclient.settings.BindModeSetting;
import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ColorSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.Setting;
import dev.saturnclient.settings.StringSetting;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.systems.modules.movement.ElytraBoostModule;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.ModuleManager;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.systems.modules.render.WatermarkModule;
import dev.saturnclient.systems.modules.render.DynamicIslandModule;
import dev.saturnclient.systems.modules.render.WaypointsModule;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.awt.Color;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

public final class ConfigManager {
    /** Version 2 adds the per-game-version namespace marker; version 1 files are still readable. */
    private static final int CONFIG_VERSION = 2;
    private static final DateTimeFormatter BACKUP_STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Logger LOGGER = LoggerFactory.getLogger(ConfigManager.class);

    private final ModuleManager manager;
    /** Original Saturn data directory, kept readable for config continuity. */
    private final Path directory;
    /** Active game-version namespace under {@code configs/}. */
    private final Path versionDirectory;
    private final Path backupDirectory;
    private final String gameVersion;

    public ConfigManager(ModuleManager manager, Path gameDirectory) {
        this(manager, gameDirectory, detectGameVersion());
    }

    public ConfigManager(ModuleManager manager, Path gameDirectory, String gameVersion) {
        this.manager = manager;
        Path base = gameDirectory.resolve("Saturn Client").toAbsolutePath().normalize();
        directory = base.resolve("configs");
        this.gameVersion = namespace(gameVersion);
        versionDirectory = directory.resolve(this.gameVersion);
        backupDirectory = directory.resolve("backups").resolve(this.gameVersion);
    }

    private static String detectGameVersion() {
        String override = System.getProperty("saturn.game.version");
        if (override != null && !override.isBlank()) return override;
        try {
            var minecraft = FabricLoader.getInstance().getModContainer("minecraft");
            if (minecraft.isPresent()) {
                String friendly = minecraft.get().getMetadata().getVersion().getFriendlyString();
                if (friendly != null && !friendly.isBlank()) return friendly;
            }
        } catch (RuntimeException | LinkageError ignored) {
            // Configs still work outside a running Fabric game; use the "unknown" namespace.
        }
        return "unknown";
    }

    private static String namespace(String raw) {
        String value = raw == null ? "" : raw.strip();
        if (value.isEmpty()) return "unknown";
        StringBuilder result = new StringBuilder(value.length());
        for (int i = 0; i < value.length(); i++) {
            char character = value.charAt(i);
            result.append(Character.isLetterOrDigit(character) || character == '.' || character == '-' || character == '_'
                    ? character : '_');
        }
        String cleaned = result.toString();
        return cleaned.length() <= 64 ? cleaned : cleaned.substring(0, 64);
    }

    public String gameVersion() {
        return gameVersion;
    }

    public void init() {
        try {
            Files.createDirectories(versionDirectory);
            Files.createDirectories(backupDirectory);
        } catch (IOException error) {
            LOGGER.error("Could not create the Saturn Client config directory", error);
        }
    }

    public List<String> list() throws IOException {
        Files.createDirectories(versionDirectory);
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(configNames(versionDirectory));
        names.addAll(configNames(directory));
        return List.copyOf(names);
    }

    private static List<String> configNames(Path source) throws IOException {
        if (!Files.isDirectory(source)) return List.of();
        try (var files = Files.list(source)) {
            return files.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .map(path -> path.getFileName().toString()).filter(name -> name.endsWith(".json"))
                    .map(name -> name.substring(0, name.length() - 5)).toList();
        }
    }

    public void save(String name) throws IOException {
        String valid = validatedName(name);
        Path target = versionDirectory.resolve(valid + ".json");
        backupBeforeUpgrade(target, valid);
        save(target);
    }

    public void autosave() {
        try {
            backupBeforeUpgrade(autosaveFile(), "autosave");
            save(autosaveFile());
        } catch (IOException | RuntimeException error) {
            LOGGER.error("Could not autosave the Saturn Client config", error);
        }
    }

    public void loadAutosave() {
        Path source = autosaveFile();
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
            Path legacy = legacyAutosaveFile();
            if (!Files.isRegularFile(legacy, LinkOption.NOFOLLOW_LINKS)) return;
            source = legacy;
        }
        try {
            load(source, false);
        } catch (IOException | RuntimeException error) {
            LOGGER.error("Could not load the Saturn Client autosave", error);
        }
    }

    private Path autosaveFile() {
        return directory.getParent().resolve("autosave-" + gameVersion + ".json");
    }

    private Path legacyAutosaveFile() {
        return directory.getParent().resolve("autosave.json");
    }

    private void save(Path target) throws IOException {
        var root = new JsonObject();
        root.addProperty("version", CONFIG_VERSION);
        root.addProperty("gameVersion", gameVersion);
        var modules = new JsonObject();
        for (Module module : manager.modules()) {
            var data = new JsonObject();
            data.addProperty("enabled", module.isEnabled());
            var settings = new JsonObject();
            for (var entry : settings(module).entrySet()) {
                Object value = entry.getValue().get();
                settings.add(entry.getKey(), value instanceof Boolean flag ? new JsonPrimitive(flag)
                        : value instanceof Number number ? new JsonPrimitive(number) : new JsonPrimitive(value.toString()));
            }
            data.add("settings", settings);
            if (module instanceof PlacedHudElement hud) data.add("hud", hud.placement().save());
            modules.add(module.getClass().getSimpleName(), data);
        }
        root.add("modules", modules);
        Files.createDirectories(target.getParent());
        Path temporary = Files.createTempFile(target.getParent(), ".saving-", ".tmp");
        try {
            Files.writeString(temporary, GSON.toJson(root));
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    public void load(String name) throws IOException {
        load(resolve(name), true);
    }

    /**
     * Dry-run validation. Parses a config and returns unknown keys and namespace/version mismatches
     * without changing any module state. An empty list means the file matches this build's schema.
     */
    public List<String> validate(String name) throws IOException {
        return validate(resolve(name));
    }

    /** Dry-run validation of the autosave (versioned file first, legacy file as fallback). */
    public List<String> validateAutosave() throws IOException {
        Path source = autosaveFile();
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) {
            Path legacy = legacyAutosaveFile();
            if (!Files.isRegularFile(legacy, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Config not found");
            source = legacy;
        }
        return validate(source);
    }

    private List<String> validate(Path path) throws IOException {
        JsonObject root = readRoot(path);
        try {
            List<String> issues = reportUnknownKeys(root);
            int format = versionOf(root);
            if (format < 1 || format > CONFIG_VERSION) issues.add("Unsupported config version: " + format);
            String stored = storedGameVersion(root);
            if (stored != null && !namespace(stored).equals(gameVersion)) {
                issues.add("Saved for game version " + stored + "; this build uses " + gameVersion);
            }
            return issues;
        } catch (RuntimeException error) {
            throw new IOException("Invalid config: " + error.getMessage(), error);
        }
    }

    private void load(Path path, boolean announce) throws IOException {
        JsonObject root = readRoot(path);
        backupBeforeUpgrade(path, label(path));
        List<LoadPlan> plans = new ArrayList<>();
        try {
            int format = versionOf(root);
            if (format < 1 || format > CONFIG_VERSION) throw new IllegalArgumentException("Unsupported config version");
            String stored = storedGameVersion(root);
            if (stored != null && !namespace(stored).equals(gameVersion)) {
                LOGGER.warn("Config {} was saved for game version {} but is being loaded as {}",
                        path.getFileName(), stored, gameVersion);
            }
            for (String issue : reportUnknownKeys(root)) LOGGER.warn("Config {}: {}", path.getFileName(), issue);

            var moduleElement = root.get("modules");
            if (moduleElement == null || !moduleElement.isJsonObject()) {
                throw new IllegalArgumentException("Missing 'modules' object");
            }
            var modules = moduleElement.getAsJsonObject();
            for (Module module : manager.modules()) {
                boolean renamedIsland = modules.has("DynamicIslandModule");
                boolean legacy = !modules.has("StatsModule") && !renamedIsland;
                String key = module.getClass().getSimpleName();
                if (module instanceof WatermarkModule) key = modules.has("StatsModule") ? "StatsModule" : "WatermarkModule";
                if (module instanceof DynamicIslandModule) key = renamedIsland ? "DynamicIslandModule" : "WatermarkModule";
                if (!modules.has(key) && module instanceof ElytraBoostModule && modules.has("ElytraFlyModule")) key = "ElytraFlyModule";
                if (!modules.has(key)) continue;
                var data = modules.getAsJsonObject(key);
                boolean enabled = bool(data.get("enabled"));
                boolean island = legacy && module instanceof DynamicIslandModule;
                var savedSettings = (island && modules.has("NotificationsModule")
                        ? modules.getAsJsonObject("NotificationsModule") : data).getAsJsonObject("settings");
                List<Runnable> changes = new ArrayList<>();
                for (var entry : settings(module).entrySet()) {
                    if (savedSettings.has(entry.getKey())) changes.add(change(entry.getValue(), savedSettings.get(entry.getKey())));
                }
                // Waypoints used to expose two identically named "Bind" rows, so
                // bind:Bind:1 became the create bind and bind:Bind:2 the module toggle.
                // Both ended up on the same key and pressing it turned the module off.
                // Move the create bind to its new name and drop the conflicting toggle.
                if (module instanceof WaypointsModule) {
                    var current = settings(module);
                    var create = current.get("bind:Create bind:1");
                    var toggle = current.get("bind:Bind:1");
                    if (create != null && !savedSettings.has("bind:Create bind:1")
                            && savedSettings.has("bind:Bind:2")) {
                        changes.add(change(create, savedSettings.get("bind:Bind:2")));
                    }
                    if (toggle != null && savedSettings.has("bind:Bind:2")) {
                        changes.add(change(toggle, new JsonPrimitive(-1)));
                        // That stale toggle is what disabled the module; restore it.
                        enabled = true;
                    }
                }
                if (!(module instanceof DynamicIslandModule) && module instanceof PlacedHudElement hud && data.has("hud")) {
                    var placement = data.getAsJsonObject("hud");
                    float horizontal = number(placement.get("horizontal"), 0, 1);
                    float vertical = number(placement.get("vertical"), -1, 1);
                    float size = number(placement.get("size"), 0.5f, 2.5f);
                    boolean centered = bool(placement.get("centered"));
                    changes.add(() -> hud.placement().restore(horizontal, vertical, size, centered));
                }
                plans.add(new LoadPlan(module, enabled, changes));
            }
        } catch (RuntimeException error) {
            throw new IOException("Invalid config: " + error.getMessage(), error);
        }
        var notifications = manager.get(DynamicIslandModule.class);
        notifications.mute(true);
        try {
            for (var plan : plans) if (!(plan.module() instanceof ClickGuiModule)) plan.module().setEnabled(false);
            for (var plan : plans) for (var change : plan.changes()) change.run();
            for (var plan : plans) if (!(plan.module() instanceof ClickGuiModule)) plan.module().setEnabled(plan.enabled());
            for (var plan : plans) plan.module().onConfigLoaded();
        } finally {
            notifications.mute(false);
        }
        if (!announce) return;
        String file = path.getFileName().toString();
        notifications.configLoaded(file.substring(0, file.length() - 5));
    }

    public void delete(String name) throws IOException {
        String valid = validatedName(name);
        boolean deleted = Files.deleteIfExists(versionDirectory.resolve(valid + ".json"));
        deleted |= Files.deleteIfExists(directory.resolve(valid + ".json"));
        if (!deleted) throw new IOException("Config not found");
    }

    private String validatedName(String input) {
        String name = input.strip();
        if (name.endsWith(".json")) name = name.substring(0, name.length() - 5);
        if (!name.matches("[A-Za-z0-9][A-Za-z0-9 _.-]{0,63}") || name.endsWith(".")) {
            throw new IllegalArgumentException("Use 1–64 letters, numbers, spaces, dots, dashes or underscores");
        }
        return name;
    }

    private Path resolve(String input) {
        String valid = validatedName(input);
        Path current = versionDirectory.resolve(valid + ".json");
        if (Files.isRegularFile(current, LinkOption.NOFOLLOW_LINKS)) return current;
        Path legacy = directory.resolve(valid + ".json");
        return Files.isRegularFile(legacy, LinkOption.NOFOLLOW_LINKS) ? legacy : current;
    }

    private static JsonObject readRoot(Path path) throws IOException {
        if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) throw new IOException("Config not found");
        if (Files.size(path) > 1_048_576) throw new IOException("Config is too large");
        try {
            var parsed = JsonParser.parseString(Files.readString(path));
            if (!parsed.isJsonObject()) throw new IllegalArgumentException("Root must be an object");
            return parsed.getAsJsonObject();
        } catch (RuntimeException error) {
            throw new IOException("Invalid config: " + error.getMessage(), error);
        }
    }

    private static int versionOf(JsonObject root) {
        return root.has("version") ? integer(root.get("version")) : 1;
    }

    private static String storedGameVersion(JsonObject root) {
        if (!root.has("gameVersion") || !root.get("gameVersion").isJsonPrimitive()) return null;
        String value = root.get("gameVersion").getAsString();
        return value == null || value.isBlank() ? null : value;
    }

    /** Copies legacy-namespace or older-schema files before they are upgraded. */
    private void backupBeforeUpgrade(Path source, String label) throws IOException {
        if (!Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS)) return;
        boolean legacy = source.equals(legacyAutosaveFile())
                || (source.getParent() != null && source.getParent().equals(directory));
        if (!legacy && versionOf(readRoot(source)) >= CONFIG_VERSION) return;
        Files.createDirectories(backupDirectory);
        Path target = backupDirectory.resolve(label + "-" + LocalDateTime.now().format(BACKUP_STAMP) + ".json");
        Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        LOGGER.info("Backed up {} before config upgrade", source.getFileName());
    }

    private static String label(Path path) {
        String name = path.getFileName().toString();
        if (name.endsWith(".json")) name = name.substring(0, name.length() - 5);
        return name.startsWith("autosave") ? "autosave" : name;
    }

    /** Reports keys this build does not know about; known legacy aliases are accepted. */
    private List<String> reportUnknownKeys(JsonObject root) {
        List<String> issues = new ArrayList<>();
        for (var entry : root.entrySet()) {
            switch (entry.getKey()) {
                case "version", "gameVersion", "modules" -> { }
                default -> issues.add("Unknown root key: " + entry.getKey());
            }
        }
        var element = root.get("modules");
        if (element == null || !element.isJsonObject()) {
            issues.add("Missing 'modules' object");
            return issues;
        }
        Map<String, Module> known = knownModules();
        for (var entry : element.getAsJsonObject().entrySet()) {
            Module module = known.get(entry.getKey());
            if (module == null) {
                issues.add("Unknown module key: " + entry.getKey());
                continue;
            }
            if (!entry.getValue().isJsonObject()) {
                issues.add("Module '" + entry.getKey() + "' is not an object");
                continue;
            }
            var data = entry.getValue().getAsJsonObject();
            for (var field : data.entrySet()) {
                switch (field.getKey()) {
                    case "enabled" -> { }
                    case "settings" -> {
                        if (!field.getValue().isJsonObject()) {
                            issues.add("Module '" + entry.getKey() + "' has a non-object 'settings' value");
                        } else {
                            for (var setting : field.getValue().getAsJsonObject().entrySet()) {
                                if (!settings(module).containsKey(setting.getKey())) {
                                    issues.add("Unknown setting: " + entry.getKey() + "." + setting.getKey());
                                }
                            }
                        }
                    }
                    case "hud" -> {
                        if (!field.getValue().isJsonObject()) {
                            issues.add("Module '" + entry.getKey() + "' has a non-object 'hud' value");
                        } else {
                            for (var placement : field.getValue().getAsJsonObject().entrySet()) {
                                switch (placement.getKey()) {
                                    case "horizontal", "vertical", "size", "centered" -> { }
                                    default -> issues.add("Unknown hud key: " + entry.getKey() + ".hud." + placement.getKey());
                                }
                            }
                        }
                    }
                    default -> issues.add("Unknown module key: " + entry.getKey() + "." + field.getKey());
                }
            }
        }
        return issues;
    }

    private Map<String, Module> knownModules() {
        Map<String, Module> result = new LinkedHashMap<>();
        for (Module module : manager.modules()) result.put(module.getClass().getSimpleName(), module);
        alias(result, "StatsModule", WatermarkModule.class);
        alias(result, "NotificationsModule", DynamicIslandModule.class);
        alias(result, "ElytraFlyModule", ElytraBoostModule.class);
        return result;
    }

    private void alias(Map<String, Module> target, String name, Class<? extends Module> type) {
        for (Module module : manager.modules()) {
            if (type.isInstance(module)) {
                target.putIfAbsent(name, module);
                return;
            }
        }
    }

    private static Map<String, Setting<?>> settings(Module module) {
        Map<String, Setting<?>> result = new LinkedHashMap<>();
        Map<String, Integer> counts = new HashMap<>();
        for (var setting : module.settings()) {
            String type = setting instanceof BindModeSetting ? "bind-mode" : setting instanceof BindSetting ? "bind"
                    : setting instanceof ColorSetting ? "color" : setting instanceof IntSetting ? "number"
                    : setting instanceof BooleanSetting ? "boolean" : setting instanceof ModeSetting ? "mode"
                    : setting instanceof StringSetting ? "string" : null;
            if (type == null) continue;
            String key = type + ":" + setting.name();
            int occurrence = counts.merge(key, 1, Integer::sum);
            result.put(key + ":" + occurrence, setting);
        }
        return result;
    }

    private static Runnable change(Setting<?> setting, JsonElement value) {
        if (setting instanceof BooleanSetting flag) {
            boolean enabled = bool(value);
            return () -> flag.setValue(enabled);
        }
        if (setting instanceof BindModeSetting bindMode) {
            var mode = BindModeSetting.Mode.valueOf(value.getAsString());
            return () -> bindMode.select(mode);
        }
        if (setting instanceof ModeSetting mode) {
            String choice = value.getAsString();
            if (!mode.choices().contains(choice)) return () -> { };
            return () -> mode.selectChoice(choice);
        }
        if (setting instanceof StringSetting text) {
            if (!value.isJsonPrimitive()) throw new IllegalArgumentException("Expected a string");
            String stored = value.getAsString();
            return () -> text.setValue(stored);
        }
        int number = integer(value);
        if (setting instanceof ColorSetting color) {
            float[] hsv = Color.RGBtoHSB((number >>> 16) & 255, (number >>> 8) & 255, number & 255, null);
            return () -> color.select(hsv[0], hsv[1], hsv[2]);
        }
        if (setting instanceof IntSetting slider) return () -> slider.restore(number);
        if (setting instanceof BindSetting bind) {
            if (number < -33) throw new IllegalArgumentException("Invalid keybind");
            return () -> bind.bind(number);
        }
        throw new IllegalArgumentException("Unsupported setting");
    }

    private static int integer(JsonElement value) {
        return value.getAsBigDecimal().intValueExact();
    }

    private static boolean bool(JsonElement value) {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isBoolean()) {
            throw new IllegalArgumentException("Expected a boolean");
        }
        return value.getAsBoolean();
    }

    private static float number(JsonElement value, float minimum, float maximum) {
        float number = value.getAsFloat();
        if (!Float.isFinite(number) || number < minimum || number > maximum) {
            throw new IllegalArgumentException("Invalid placement value");
        }
        return number;
    }

    private record LoadPlan(Module module, boolean enabled, List<Runnable> changes) {
    }
}
