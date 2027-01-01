package dev.saturnclient.systems.config;

import java.util.Comparator;
import java.io.UncheckedIOException;
import dev.saturnclient.settings.BindModeSetting;
import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ColorSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.Setting;
import dev.saturnclient.settings.StringSetting;
import dev.saturnclient.systems.bots.BotLoadout;
import dev.saturnclient.systems.bots.PvpBotModule;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.systems.modules.combat.CombatDebugModule;
import dev.saturnclient.systems.modules.combat.CombatLabModule;
import dev.saturnclient.systems.modules.combat.CombatProfileModule;
import dev.saturnclient.systems.modules.combat.SprintResetModule;
import dev.saturnclient.systems.modules.combat.velocity.VelocityModule;
import dev.saturnclient.systems.modules.player.AntiCrashModule;
import dev.saturnclient.systems.modules.player.AntiResourcePackModule;
import dev.saturnclient.systems.modules.player.AutoReconnectModule;
import dev.saturnclient.systems.modules.player.ChatWaypointsModule;
import dev.saturnclient.systems.modules.player.FriendsModule;
import dev.saturnclient.systems.modules.movement.ElytraBoostModule;
import dev.saturnclient.systems.modules.movement.ElytraPilotModule;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.ModuleManager;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.systems.modules.client.DiscordRpcModule;
import dev.saturnclient.systems.modules.client.MacrosModule;
import dev.saturnclient.systems.modules.client.StreamProofModule;
import dev.saturnclient.systems.modules.render.WatermarkModule;
import dev.saturnclient.systems.modules.render.DynamicIslandModule;
import dev.saturnclient.systems.modules.render.WaypointsModule;
import dev.saturnclient.renderer.Theme;
import dev.saturnclient.systems.stars.StarCatcherModule;
import dev.saturnclient.systems.themes.ConfigTheme;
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
import java.util.Set;
import java.util.TreeSet;

public final class ConfigManager {
    /** Version 2 adds the per-game-version namespace marker; version 1 files are still readable. */
    private static final int CONFIG_VERSION = 2;
    private static final int AUTOSAVE_INTERVAL_TICKS = 200;
    /** Name of the config that keeps the player's own setup when an online one is loaded over it. */
    public static final String PREVIOUS = "Previous setup";
    /** Most text an online config can have; the server uses the same limit. */
    private static final int MAX_ONLINE = 128 * 1024;
    /**
     * Never part of a public config: who the player's friends are, what protects them or tells others about them, and what
     * only works with texts, which never travel.
     */
    private static final Set<Class<? extends Module>> PERSONAL = Set.of(FriendsModule.class, AutoReconnectModule.class,
            AntiCrashModule.class, AntiResourcePackModule.class, ChatWaypointsModule.class, DiscordRpcModule.class,
            StreamProofModule.class, MacrosModule.class, ServerConfigsModule.class, StarCatcherModule.class,
            CombatDebugModule.class, CombatLabModule.class, CombatProfileModule.class, ElytraPilotModule.class);
    /** Where the chosen theme is in a config. */
    private static final String MENU = ClickGuiModule.class.getSimpleName(), THEME = "mode:Theme:1";
    /** Key numbers go up to this one; mouse buttons are -2 to -33. */
    private static final int LAST_KEY = 511;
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
    private String lastAutosave;
    /** The settings right after an online config was loaded; while they are unchanged there is nothing new to keep. */
    private String lastOnline;
    private int ticksUntilAutosave = AUTOSAVE_INTERVAL_TICKS;
    private boolean autosaveReady;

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
        for (Path earlier : earlierVersions()) names.addAll(configNames(earlier));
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
        saveCopy(name);
        manager.get(ServerConfigsModule.class).used(name);
    }

    /** Saves a backup of the running settings, which does not make it the config in use. */
    public void saveCopy(String name) throws IOException {
        String valid = validatedName(name);
        Path target = versionDirectory.resolve(valid + ".json");
        backupBeforeUpgrade(target, valid);
        save(target);
    }

    public void autosave() {
        // Before the saved settings have been read, everything still holds its default value.
        if (!autosaveReady) return;
        try {
            String content = serialize();
            backupBeforeUpgrade(autosaveFile(), "autosave");
            SafeFiles.write(autosaveFile(), content);
            lastAutosave = content;
        } catch (IOException | RuntimeException error) {
            LOGGER.error("Could not autosave the Saturn Client config", error);
        }
    }

    /** Saves every few seconds while something changed, so a crash loses almost nothing. */
    public void tickAutosave() {
        if (!autosaveReady || --ticksUntilAutosave > 0) return;
        ticksUntilAutosave = AUTOSAVE_INTERVAL_TICKS;
        try {
            if (serialize().equals(lastAutosave)) return;
        } catch (RuntimeException error) {
            LOGGER.error("Could not check the Saturn Client config for changes", error);
            return;
        }
        autosave();
    }

    public void loadAutosave() {
        try {
            restoreAutosave();
        } finally {
            autosaveReady = true;
        }
    }

    private void restoreAutosave() {
        Path source = autosaveFile();
        boolean moved = !Files.isRegularFile(source, LinkOption.NOFOLLOW_LINKS);
        if (moved) {
            source = earlierAutosave();
            if (source == null) return;
            LOGGER.info("No settings for Minecraft {} yet, taking over {}", gameVersion, source.getFileName());
        }
        try {
            load(source, false);
        } catch (IOException | RuntimeException error) {
            LOGGER.error("Could not load the Saturn Client autosave", error);
            if (!moved) SafeFiles.keepUnreadable(source);
        }
    }

    /** The settings last saved on another Minecraft version, so that a game update doesn't reset everything; or null. */
    private Path earlierAutosave() {
        Path newest = null;
        try (var files = Files.list(directory.getParent())) {
            newest = files.filter(path -> path.getFileName().toString().matches("autosave-.+\\.json"))
                    .filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .max(Comparator.comparingLong(ConfigManager::modified)).orElse(null);
        } catch (IOException | UncheckedIOException error) {
            LOGGER.warn("Could not look for settings of earlier game versions", error);
        }
        if (newest != null) return newest;
        Path legacy = legacyAutosaveFile();
        return Files.isRegularFile(legacy, LinkOption.NOFOLLOW_LINKS) ? legacy : null;
    }

    /** The config folders of other Minecraft versions, the one used last first. */
    private List<Path> earlierVersions() {
        try (var folders = Files.list(directory)) {
            return folders.filter(path -> Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS))
                    .filter(path -> !path.equals(versionDirectory) && !path.getFileName().toString().equals("backups"))
                    .sorted(Comparator.comparingLong(ConfigManager::modified).reversed()).toList();
        } catch (IOException | UncheckedIOException error) {
            return List.of();
        }
    }

    private static long modified(Path path) {
        try {
            return Files.getLastModifiedTime(path).toMillis();
        } catch (IOException unreadable) {
            return 0;
        }
    }

    private Path autosaveFile() {
        return directory.getParent().resolve("autosave-" + gameVersion + ".json");
    }

    private Path legacyAutosaveFile() {
        return directory.getParent().resolve("autosave.json");
    }

    private void save(Path target) throws IOException {
        SafeFiles.write(target, serialize());
    }

    private String serialize() {
        var root = new JsonObject();
        root.addProperty("version", CONFIG_VERSION);
        root.addProperty("gameVersion", gameVersion);
        var modules = new JsonObject();
        for (Module module : manager.modules()) {
            var data = new JsonObject();
            data.addProperty("enabled", BotLoadout.savedEnabled(module));
            var settings = new JsonObject();
            for (var entry : settings(module).entrySet()) {
                Object value = BotLoadout.savedValue(entry.getValue());
                settings.add(entry.getKey(), value instanceof Boolean flag ? new JsonPrimitive(flag)
                        : value instanceof Number number ? new JsonPrimitive(number) : new JsonPrimitive(value.toString()));
            }
            data.add("settings", settings);
            if (module instanceof PlacedHudElement hud) data.add("hud", hud.placement().save());
            modules.add(module.getClass().getSimpleName(), data);
        }
        root.add("modules", modules);
        if (manager.get(ClickGuiModule.class).theme() == Theme.CUSTOM) {
            JsonObject theme = ConfigTheme.save();
            if (theme != null) root.add("theme", theme);
        }
        return GSON.toJson(root);
    }

    /** Folder of everything Saturn keeps on disk. */
    Path folder() {
        return directory.getParent();
    }

    /** One saved config as text for the server, with only the parts that may leave this computer. */
    String export(String name, boolean shared) throws IOException {
        JsonObject root = portable(readRoot(resolve(name)), shared);
        if (root.getAsJsonObject("modules").isEmpty()) throw new IOException("This config has nothing to share");
        String text = root.toString();
        if (text.length() > MAX_ONLINE) throw new IOException("Config is too large");
        return text;
    }

    /** When a config on this computer was last saved, in milliseconds, or 0. */
    public long savedAt(String name) {
        try {
            return Files.getLastModifiedTime(resolve(name)).toMillis();
        } catch (IOException | IllegalArgumentException missing) {
            return 0;
        }
    }

    /** Puts one of the player's own online configs on this computer, without applying it. */
    void keep(String name, String text) throws IOException {
        JsonObject root = readOnline(text, true);
        SafeFiles.write(versionDirectory.resolve(validatedName(name) + ".json"), GSON.toJson(root));
    }

    /**
     * Applies a downloaded config. Its text comes from a stranger, so it goes through the same filter as an upload:
     * only known modules and settings, with values this build offers. Gives false when its theme had no room.
     */
    boolean loadOnline(String text, String label, boolean own, String author, ConfigTheme.Pictures pictures) throws IOException {
        JsonObject root = readOnline(text, own);
        keepPrevious();
        boolean themed = true;
        if (root.get("theme") instanceof JsonObject theme) {
            themed = ConfigTheme.use(theme, own ? "" : author, pictures);
            root.remove("theme");
            if (!themed) root.getAsJsonObject("modules").getAsJsonObject(MENU).getAsJsonObject("settings").remove(THEME);
        }
        restore(root, label);
        lastOnline = serialize();
        manager.get(ServerConfigsModule.class).replaced();
        manager.get(DynamicIslandModule.class).configLoaded(label);
        return themed;
    }

    private JsonObject readOnline(String text, boolean own) throws IOException {
        if (text.length() > MAX_ONLINE) throw new IOException("Config is too large");
        JsonObject root;
        try {
            root = portable(JsonParser.parseString(text).getAsJsonObject(), !own);
        } catch (RuntimeException error) {
            throw new IOException("Invalid config: " + error.getMessage(), error);
        }
        if (root.getAsJsonObject("modules").isEmpty()) throw new IOException("Nothing in this config fits this version");
        return root;
    }

    private void keepPrevious() throws IOException {
        String now = serialize();
        if (now.equals(lastOnline)) return;
        Path target = versionDirectory.resolve(PREVIOUS + ".json");
        if (Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS) && !Files.readString(target).equals(now)) {
            Files.createDirectories(backupDirectory);
            Files.copy(target, backupDirectory.resolve(PREVIOUS + "-" + LocalDateTime.now().format(BACKUP_STAMP) + ".json"),
                    StandardCopyOption.REPLACE_EXISTING);
        }
        SafeFiles.write(target, now);
    }

    /**
     * Copies the parts of a config that may travel. Text settings never do. A shared config is the whole setup with
     * keybinds, HUD, visuals and theme, except for what is personal. It never starts a bot, and the key that opens the menu
     * stays the player's own, so that nobody loses their menu.
     */
    private JsonObject portable(JsonObject root, boolean shared) {
        var modules = new JsonObject();
        if (root.get("modules") instanceof JsonObject saved) {
            for (Module module : manager.modules()) {
                String key = module.getClass().getSimpleName();
                if (shared && PERSONAL.contains(module.getClass()) || !(saved.get(key) instanceof JsonObject data)
                        || !(data.get("enabled") instanceof JsonPrimitive enabled) || !enabled.isBoolean()) continue;
                var settings = new JsonObject();
                if (data.get("settings") instanceof JsonObject values) {
                    for (var entry : settings(module).entrySet()) {
                        JsonPrimitive value = shared && module instanceof ClickGuiModule && bind(entry.getValue()) ? null
                                : portable(entry.getValue(), values.get(entry.getKey()), shared);
                        if (value != null) settings.add(entry.getKey(), value);
                    }
                }
                var copy = new JsonObject();
                boolean bot = module.category() == Category.BOTS && !(module instanceof PlacedHudElement);
                copy.addProperty("enabled", enabled.getAsBoolean() && !(shared && bot));
                copy.add("settings", settings);
                if (data.get("hud") instanceof JsonObject hud) copy.add("hud", hud);
                modules.add(key, copy);
            }
        }
        var result = new JsonObject();
        result.addProperty("version", CONFIG_VERSION);
        String version = storedGameVersion(root);
        result.addProperty("gameVersion", version == null ? gameVersion : namespace(version));
        result.add("modules", modules);
        if (modules.get(MENU) instanceof JsonObject menu && menu.getAsJsonObject("settings").get(THEME) instanceof JsonPrimitive chosen
                && chosen.getAsString().equals(Theme.CUSTOM.title)) {
            JsonObject theme = ConfigTheme.portable(root.get("theme"));
            if (theme != null) result.add("theme", theme);
            else if (shared) menu.getAsJsonObject("settings").remove(THEME);
        }
        return result;
    }

    private static boolean bind(Setting<?> setting) {
        return setting instanceof BindSetting || setting instanceof BindModeSetting;
    }

    /** The value when it may travel and is one this setting can have, otherwise null. */
    private static JsonPrimitive portable(Setting<?> setting, JsonElement element, boolean shared) {
        if (!(element instanceof JsonPrimitive value) || setting instanceof StringSetting) return null;
        if (setting instanceof BooleanSetting) return value.isBoolean() ? value : null;
        if (setting instanceof ModeSetting mode) return mode.accepts(value.getAsString()) ? value : null;
        try {
            if (setting instanceof BindModeSetting) return new JsonPrimitive(BindModeSetting.Mode.valueOf(value.getAsString()).name());
            int number = integer(value);
            if (setting instanceof BindSetting && (number < -33 || number > LAST_KEY)) return null;
            // Sliders accept typed values beyond their ends; from a stranger that could freeze the game.
            if (shared && setting instanceof IntSetting slider) number = Math.clamp(number, slider.min(), slider.max());
            return new JsonPrimitive(number);
        } catch (RuntimeException unusable) {
            return null;
        }
    }

    public void load(String name) throws IOException {
        load(resolve(name), true);
        manager.get(ServerConfigsModule.class).used(name);
    }

    /** Loads the config of the server that was just joined; what was set before stays in "Previous setup". */
    void loadForServer(String name) throws IOException {
        keepPrevious();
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
        String file = path.getFileName().toString();
        if (!restore(root, file)) SafeFiles.keepUnreadable(path);
        if (announce) manager.get(DynamicIslandModule.class).configLoaded(file.substring(0, file.length() - 5));
    }

    /** Applies a config; false when some values couldn't be read and kept what they were. */
    private boolean restore(JsonObject root, String label) throws IOException {
        List<LoadPlan> plans = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        try {
            int format = versionOf(root);
            if (format < 1 || format > CONFIG_VERSION) throw new IllegalArgumentException("Unsupported config version");
            String stored = storedGameVersion(root);
            if (stored != null && !namespace(stored).equals(gameVersion)) {
                LOGGER.warn("Config {} was saved for game version {} but is being loaded as {}",
                        label, stored, gameVersion);
            }
            for (String issue : reportUnknownKeys(root)) LOGGER.warn("Config {}: {}", label, issue);

            var moduleElement = root.get("modules");
            if (moduleElement == null || !moduleElement.isJsonObject()) {
                throw new IllegalArgumentException("Missing 'modules' object");
            }
            var modules = moduleElement.getAsJsonObject();
            for (Module module : manager.modules()) {
                // Which config belongs to which server is not part of a config; only the start of the game brings its switch back.
                if (module instanceof ServerConfigsModule && autosaveReady) continue;
                boolean renamedIsland = modules.has("DynamicIslandModule");
                boolean legacy = !modules.has("StatsModule") && !renamedIsland;
                String key = module.getClass().getSimpleName();
                if (module instanceof WatermarkModule) key = modules.has("StatsModule") ? "StatsModule" : "WatermarkModule";
                if (module instanceof DynamicIslandModule) key = renamedIsland ? "DynamicIslandModule" : "WatermarkModule";
                if (!modules.has(key) && module instanceof ElytraBoostModule && modules.has("ElytraFlyModule")) key = "ElytraFlyModule";
                if (!modules.has(key)) continue;
                if (!modules.get(key).isJsonObject()) {
                    skipped.add(key);
                    continue;
                }
                var data = modules.getAsJsonObject(key);
                boolean enabled = module.isEnabled();
                try {
                    enabled = bool(data.get("enabled"));
                } catch (RuntimeException error) {
                    skipped.add(key + ".enabled");
                }
                // A config must never make you take off.
                if (module instanceof ElytraPilotModule) enabled = false;
                boolean island = legacy && module instanceof DynamicIslandModule;
                var settingsOwner = island && modules.has("NotificationsModule")
                        && modules.get("NotificationsModule").isJsonObject()
                        ? modules.getAsJsonObject("NotificationsModule") : data;
                JsonObject savedSettings = new JsonObject();
                if (settingsOwner.has("settings") && settingsOwner.get("settings").isJsonObject()) {
                    savedSettings = settingsOwner.getAsJsonObject("settings");
                } else {
                    skipped.add(key + ".settings");
                }
                enabled = adoptRetired(module, modules, savedSettings, enabled);
                List<Runnable> changes = new ArrayList<>();
                for (var entry : settings(module).entrySet()) {
                    if (!savedSettings.has(entry.getKey())) continue;
                    try {
                        changes.add(change(entry.getValue(), savedSettings.get(entry.getKey())));
                    } catch (RuntimeException error) {
                        // One bad value keeps its default; everything else still loads.
                        skipped.add(key + "." + entry.getKey());
                    }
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
                        try {
                            changes.add(change(create, savedSettings.get("bind:Bind:2")));
                        } catch (RuntimeException error) {
                            skipped.add(key + ".bind:Bind:2");
                        }
                    }
                    if (toggle != null && savedSettings.has("bind:Bind:2")) {
                        changes.add(change(toggle, new JsonPrimitive(-1)));
                        // That stale toggle is what disabled the module; restore it.
                        enabled = true;
                    }
                }
                if (!(module instanceof DynamicIslandModule) && module instanceof PlacedHudElement hud && data.has("hud")) {
                    try {
                        var placement = data.getAsJsonObject("hud");
                        float horizontal = number(placement.get("horizontal"), 0, 1);
                        float vertical = number(placement.get("vertical"), -1, 1);
                        float size = number(placement.get("size"), 0.5f, 2.5f);
                        boolean centered = bool(placement.get("centered"));
                        changes.add(() -> hud.placement().restore(horizontal, vertical, size, centered));
                    } catch (RuntimeException error) {
                        skipped.add(key + ".hud");
                    }
                }
                plans.add(new LoadPlan(module, enabled, changes));
            }
        } catch (RuntimeException error) {
            throw new IOException("Invalid config: " + error.getMessage(), error);
        }
        if (!skipped.isEmpty()) {
            LOGGER.warn("Config {}: kept defaults for unreadable values {}", label, skipped);
        }
        // The own themes have their own file, which the start of the game already read.
        if (autosaveReady && root.get("theme") instanceof JsonObject theme) ConfigTheme.use(theme, "", null);
        var notifications = manager.get(DynamicIslandModule.class);
        PvpBotModule.stopActive();
        notifications.mute(true);
        try {
            for (var plan : plans) if (!(plan.module() instanceof ClickGuiModule)) apply(plan, () -> plan.module().setEnabled(false));
            for (var plan : plans) for (var change : plan.changes()) apply(plan, change);
            for (var plan : plans) if (!(plan.module() instanceof ClickGuiModule)) apply(plan, () -> plan.module().setEnabled(plan.enabled()));
            for (var plan : plans) apply(plan, plan.module()::onConfigLoaded);
        } finally {
            notifications.mute(false);
        }
        return skipped.isEmpty();
    }

    /** One module that fails to start must not stop the rest of the config from loading. */
    private static void apply(LoadPlan plan, Runnable step) {
        try {
            step.run();
        } catch (RuntimeException | LinkageError error) {
            LOGGER.error("Could not restore module {}", plan.module().name(), error);
        }
    }

    public void delete(String name) throws IOException {
        String valid = validatedName(name);
        boolean deleted = Files.deleteIfExists(versionDirectory.resolve(valid + ".json"));
        deleted |= Files.deleteIfExists(directory.resolve(valid + ".json"));
        if (!deleted) deleted = Files.deleteIfExists(resolve(valid));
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
        if (Files.isRegularFile(legacy, LinkOption.NOFOLLOW_LINKS)) return legacy;
        for (Path folder : earlierVersions()) {
            Path earlier = folder.resolve(valid + ".json");
            if (Files.isRegularFile(earlier, LinkOption.NOFOLLOW_LINKS)) return earlier;
        }
        return current;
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
        if (!legacy) {
            try {
                if (versionOf(readRoot(source)) >= CONFIG_VERSION) return;
            } catch (IOException | RuntimeException error) {
                SafeFiles.keepUnreadable(source);
                return;
            }
        }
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

    /**
     * Two modules were merged into the ones that already did the same job: Tap Timing into Sprint Reset, and
     * Middle Click Friend into Friends. If the old one was on, its job carries on in the new place.
     */
    private static boolean adoptRetired(Module module, JsonObject modules, JsonObject settings, boolean enabled) {
        if (module instanceof SprintResetModule && !enabled && retiredOn(modules, "TapTimingModule")) {
            if (modules.getAsJsonObject("TapTimingModule").get("settings") instanceof JsonObject old) {
                for (var entry : old.entrySet()) {
                    if (!entry.getKey().startsWith("bind") || !settings.has(entry.getKey())) settings.add(entry.getKey(), entry.getValue());
                }
            }
            return true;
        }
        // Velocity's Jump Reset does the same job now; a Velocity that is already on keeps its own setup.
        if (module instanceof VelocityModule && !enabled && retiredOn(modules, "AutoJumpResetModule")) {
            settings.addProperty("mode:Mode:1", "Jump Reset");
            settings.addProperty("boolean:Only while sprinting:1", false);
            settings.addProperty("mode:Jump cooldown:1", "Ticks");
            if (modules.getAsJsonObject("AutoJumpResetModule").get("settings") instanceof JsonObject old) {
                Map.of("number:Chance:1", "number:Chance:1",
                        "number:Delay (ticks):1", "number:Jump delay:1",
                        "number:Cooldown (ticks):1", "number:Ticks until jump:1",
                        "boolean:Only From Players:1", "boolean:Only from players:1",
                        "boolean:Only While Looking At Target:1", "boolean:Only while looking at them:1",
                        "boolean:Cancel In Fire:1", "boolean:Not while burning:1",
                        "bind:Bind:1", "bind:Bind:1").forEach((from, to) -> {
                    if (old.has(from)) settings.add(to, old.get(from));
                });
            }
            return true;
        }
        if (module instanceof FriendsModule && !settings.has("boolean:Middle click:1") && retiredOn(modules, "MiddleClickFriendModule")) {
            settings.addProperty("boolean:Middle click:1", true);
            return true;
        }
        return enabled;
    }

    private static boolean retiredOn(JsonObject modules, String key) {
        return modules.get(key) instanceof JsonObject data && data.get("enabled") instanceof JsonPrimitive flag
                && flag.isBoolean() && flag.getAsBoolean();
    }

    /** Reports keys this build does not know about; known legacy aliases are accepted. */
    private List<String> reportUnknownKeys(JsonObject root) {
        List<String> issues = new ArrayList<>();
        for (var entry : root.entrySet()) {
            switch (entry.getKey()) {
                case "version", "gameVersion", "modules", "theme" -> { }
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
            if (entry.getKey().equals("TapTimingModule") || entry.getKey().equals("AutoJumpResetModule") || entry.getKey().equals("MiddleClickFriendModule")) continue;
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
            if (!mode.accepts(choice)) return () -> { };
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
