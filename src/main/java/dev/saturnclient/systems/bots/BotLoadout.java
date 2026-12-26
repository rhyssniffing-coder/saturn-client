package dev.saturnclient.systems.bots;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.Setting;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.render.DynamicIslandModule;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Modules and settings a running bot borrows. Everything is handed back on {@link #release()}: modules the player
 * already had on stay on, and a setting the player edits while the bot runs keeps the edited value.
 */
public final class BotLoadout {
    private static final Logger LOGGER = LoggerFactory.getLogger(BotLoadout.class);
    private static final int GIVE_UP_AFTER = 4;
    private static final long GIVE_UP_WINDOW_NANOS = 5_000_000_000L;
    private static BotLoadout active;

    private final Module owner;
    private final Set<Module> borrowed = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Map<Module, SwitchedOff> interrupted = new IdentityHashMap<>();
    private final Map<Setting<?>, Override> overrides = new IdentityHashMap<>();

    private final Set<Module> blocked = Collections.newSetFromMap(new IdentityHashMap<>());
    private final Set<String> reported = new HashSet<>();
    private String problem;

    private record Override(Object original, Object written) {
    }

    private record SwitchedOff(long since, int times) {
    }

    BotLoadout(Module owner) {
        this.owner = owner;
        active = this;
    }

    /**
     * Keeps a module on while {@code wanted}. Its own key may switch it off by accident, for example when KillAura
     * is bound to the key of the sword slot, so it comes back on. Only a module that keeps going off, which is what
     * one with errors does, is left alone.
     */
    void use(Class<? extends Module> type, boolean wanted) {
        Module module = SaturnClient.MODULES.get(type);
        if (!wanted) {
            if (borrowed.remove(module)) toggle(module, false);
            return;
        }
        if (module.isEnabled()) return;
        if (borrowed.remove(module) && gaveUp(module)) return;
        if (interrupted.containsKey(module) && interrupted.get(module).times() >= GIVE_UP_AFTER) return;
        borrowed.add(module);
        toggle(module, true);
    }

    /** Switches modules the player has on off for now, because they would work against the bot. */
    void block(List<Class<? extends Module>> types) {
        for (var type : types) {
            Module module = SaturnClient.MODULES.get(type);
            if (!module.isEnabled()) continue;
            if (!borrowed.remove(module)) blocked.add(module);
            toggle(module, false);
        }
    }

    void unblock() {
        for (Module module : blocked) toggle(module, true);
        blocked.clear();
    }

    /** Counts how often a borrowed module was switched off by something else in a short time. */
    private boolean gaveUp(Module module) {
        long now = System.nanoTime();
        SwitchedOff last = interrupted.get(module);
        SwitchedOff next = last == null || now - last.since() > GIVE_UP_WINDOW_NANOS
                ? new SwitchedOff(now, 1) : new SwitchedOff(last.since(), last.times() + 1);
        interrupted.put(module, next);
        if (next.times() < GIVE_UP_AFTER) return false;
        problem = module.name() + " keeps switching off, so the bot fights without it";
        LOGGER.warn("{}: {}", owner.name(), problem);
        return true;
    }

    /** A new life or a new world: everything borrowed goes off and past problems are forgotten. */
    void restart() {
        rest(Set.of());
        unblock();
        interrupted.clear();
        problem = null;
    }

    /** Starts a one-shot module that switches itself off when it is done. */
    void fire(Class<? extends Module> type) {
        Module module = SaturnClient.MODULES.get(type);
        if (module.isEnabled()) return;
        borrowed.add(module);
        toggle(module, true);
    }

    void set(Class<? extends Module> type, String name, Object value) {
        for (Setting<?> setting : SaturnClient.MODULES.get(type).settings()) {
            if (!setting.name().equals(name)) continue;
            Override previous = overrides.get(setting);
            Object current = setting.get();
            if (previous != null && !previous.written().equals(current)) return;
            if (current.equals(value)) return;
            if (!write(setting, value)) {
                broken(type, name, value);
                return;
            }
            overrides.put(setting, new Override(previous == null ? current : previous.original(), setting.get()));
            return;
        }
        broken(type, name, value);
    }

    /** Turns every borrowed module off for now, except the ones in {@code keep}. */
    void rest(Set<Class<? extends Module>> keep) {
        for (Module module : new ArrayList<>(borrowed)) {
            if (keep.contains(module.getClass())) continue;
            borrowed.remove(module);
            toggle(module, false);
        }
    }

    /** A bot asked for a setting that does not exist: say so once instead of quietly fighting without it. */
    private void broken(Class<? extends Module> type, String name, Object value) {
        String text = owner.name() + " could not set \"" + name + "\" to " + value + " on " + type.getSimpleName();
        if (!reported.add(text)) return;
        LOGGER.error(text);
        problem = text;
        var player = Minecraft.getInstance().player;
        if (player != null) player.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.RED));
    }

    /** The last wrong setting name or value, or null. */
    String problem() {
        return problem;
    }

    void release() {
        for (Module module : new ArrayList<>(borrowed)) toggle(module, false);
        borrowed.clear();
        unblock();
        interrupted.clear();
        overrides.forEach((setting, override) -> {
            if (override.written().equals(setting.get())) write(setting, override.original());
        });
        overrides.clear();
        if (active == this) active = null;
    }

    static void toggle(Module module, boolean enabled) {
        if (module.isEnabled() == enabled) return;
        var island = SaturnClient.MODULES.get(DynamicIslandModule.class);
        island.mute(true);
        try {
            module.setEnabled(enabled);
        } finally {
            island.mute(false);
        }
    }

    /** Returns false when the setting cannot hold the value. */
    private static boolean write(Setting<?> setting, Object value) {
        if (setting instanceof BooleanSetting flag && value instanceof Boolean enabled) flag.setValue(enabled);
        else if (setting instanceof IntSetting number && value instanceof Integer amount) number.restore(amount);
        else if (setting instanceof ModeSetting mode && value instanceof String choice && mode.choices().contains(choice)) mode.selectChoice(choice);
        else return false;
        return true;
    }

    /** The enabled state a config should store: bots and the modules they borrow are never saved as on. */
    public static boolean savedEnabled(Module module) {
        if (module instanceof AutoBotModule) return false;
        BotLoadout loadout = active;
        if (loadout != null && (module == loadout.owner || loadout.borrowed.contains(module))) return false;
        return module.isEnabled() || loadout != null && loadout.blocked.contains(module);
    }

    /** The value a config should store: the player's own value, not a bot's temporary one. */
    public static Object savedValue(Setting<?> setting) {
        BotLoadout loadout = active;
        Override override = loadout == null ? null : loadout.overrides.get(setting);
        return override != null && override.written().equals(setting.get()) ? override.original() : setting.get();
    }
}
