package dev.saturnclient.systems.modules;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.BindModeSetting;
import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.Setting;

import net.minecraft.client.Minecraft;

import java.util.ArrayList;
import java.util.List;

public abstract class Module {
    private final String name;
    private final String description;
    private final Category category;
    private final List<Setting<?>> settings = new ArrayList<>();
    private List<Setting<?>> settingsSnapshot = List.of();
    private final BindModeSetting bindMode = new BindModeSetting();
    private final BindSetting bind = new BindSetting();
    private boolean enabled;

    protected Module(String name, String description) {
        this(name, description, Category.RENDER);
    }

    protected Module(String name, String description, Category category) {
        this.name = name;
        this.description = description;
        this.category = category;
        updateSettings();
    }

    public Category category() {
        return category;
    }

    protected <T extends Setting<?>> T addSetting(T setting) {
        settings.add(setting);
        updateSettings();
        return setting;
    }

    private void updateSettings() {
        List<Setting<?>> all = new ArrayList<>(settings);
        List<Setting<?>> raycast = new ArrayList<>();
        all.removeIf(setting -> setting.name().equals("Raycast") && raycast.add(setting));
        all.addAll(raycast);
        all.add(bindMode);
        all.add(bind);
        settingsSnapshot = List.copyOf(all);
    }

    public BindSetting bind() {
        return bind;
    }

    public BindModeSetting bindMode() {
        return bindMode;
    }

    public String name() {
        return name;
    }

    public long delayRemaining() {
        return -1;
    }

    public long delayLimit() {
        return -1;
    }

    public String description() {
        return description;
    }

    public List<Setting<?>> settings() {
        return settingsSnapshot;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void toggle() {
        setEnabled(!enabled);
    }

    public void setEnabled(boolean enabled) {
        if (this.enabled == enabled || enabled && locked()) {
            return;
        }
        this.enabled = enabled;
        if (enabled) {
            onEnable();
            if (this.enabled && !alwaysListening()) SaturnClient.EVENTS.subscribe(this);
        } else {
            if (!alwaysListening()) SaturnClient.EVENTS.unsubscribe(this);
            onDisable();
        }
        if (this.enabled == enabled && announcesToggle()) {
            SaturnClient.MODULES.notifyToggle(this, enabled);
        }
    }

    /** True while the module still has to be unlocked in the shooting star game; it cannot be switched on until then. */
    public boolean locked() {
        return false;
    }

    protected boolean announcesToggle() {
        return true;
    }

    protected void onEnable() {
    }

    protected boolean alwaysListening() {
        return false;
    }

    protected void onDisable() {
    }

    public void tick(Minecraft client) {
    }

    public void tickInput(Minecraft client) {
    }

    /** Called after settings have been restored from a config file. */
    public void onConfigLoaded() {
    }

    /**
     * True when this module's toggle bind is also used as an in-game action bind,
     * in which case it must not toggle the module.
     */
    public boolean toggleBindBlocked() {
        return false;
    }

    /**
     * True when this module must keep ticking while no world is loaded
     * (menus, disconnect screens). ModuleManager skips the normal tick loop
     * when {@code client.player == null}, so modules that need to run there
     * (AutoReconnect, DiscordRPC) override this.
     */
    public boolean runsWithoutPlayer() {
        return false;
    }
}
