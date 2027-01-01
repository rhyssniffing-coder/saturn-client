package dev.saturnclient.systems.config;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import net.minecraft.client.Minecraft;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Remembers which config was used on which server and loads it again on the next visit. */
public final class ServerConfigsModule extends Module {
    private static final Logger LOGGER = LoggerFactory.getLogger(ServerConfigsModule.class);

    private final Map<String, String> configs = new TreeMap<>();
    /** The config the running settings came from, so joining again does not undo what was changed since. */
    private String current = "";
    private String server = "";
    private boolean read;

    public ServerConfigsModule() {
        super("Server Configs", "Loads the config you last used on a server when you join it again. Load or save a config while you play there to set it.", Category.CLIENT);
        addSetting(new ActionSetting("Forget this server", this::forget));
    }

    /** Called after the player loaded or saved a config by hand. */
    void used(String config) {
        read();
        current = config;
        String here = address(Minecraft.getInstance());
        if (isEnabled() && !here.isEmpty()) configs.put(here, config);
        write();
    }

    /** Called when an online config was loaded: it has no file here, so this server must not bring the old one back. */
    void replaced() {
        read();
        current = "";
        configs.remove(address(Minecraft.getInstance()));
        write();
    }

    private void forget() {
        read();
        if (configs.remove(address(Minecraft.getInstance())) != null) write();
    }

    @EventHandler(priority = 240)
    private void onPreTick(PreTickEvent event) {
        String here = event.client().player == null ? "" : address(event.client());
        if (here.equals(server)) return;
        server = here;
        if (!here.isEmpty()) joined(here);
    }

    private void joined(String here) {
        read();
        String config = configs.get(here);
        if (config == null || config.equals(current)) return;
        try {
            if (!SaturnClient.CONFIGS.list().contains(config)) {
                configs.remove(here);
            } else {
                SaturnClient.CONFIGS.loadForServer(config);
                current = config;
            }
            write();
        } catch (IOException | RuntimeException error) {
            LOGGER.warn("Could not load the config {} for this server", config, error);
        }
    }

    /** The address as typed in the server list; worlds of your own and LAN worlds have none that stays the same. */
    private static String address(Minecraft client) {
        var data = client.getCurrentServer();
        return data == null || data.ip == null || data.isLan() ? "" : data.ip.strip().toLowerCase(Locale.ROOT);
    }

    private static Path file() {
        return SaturnClient.CONFIGS.folder().resolve("server-configs.json");
    }

    private void read() {
        if (read) return;
        read = true;
        if (!Files.isRegularFile(file())) return;
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file(), StandardCharsets.UTF_8)).getAsJsonObject();
            if (root.has("current")) current = root.get("current").getAsString();
            for (var entry : root.getAsJsonObject("servers").entrySet()) configs.put(entry.getKey(), entry.getValue().getAsString());
        } catch (IOException | RuntimeException error) {
            LOGGER.warn("Could not read which config belongs to which server", error);
            SafeFiles.keepUnreadable(file());
        }
    }

    private void write() {
        var servers = new JsonObject();
        configs.forEach(servers::addProperty);
        var root = new JsonObject();
        root.addProperty("current", current);
        root.add("servers", servers);
        try {
            SafeFiles.write(file(), root.toString());
        } catch (IOException error) {
            LOGGER.warn("Could not save which config belongs to which server", error);
        }
    }
}
