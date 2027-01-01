package dev.saturnclient;

import dev.saturnclient.audio.SaturnSounds;
import dev.saturnclient.events.EventBus;
import dev.saturnclient.systems.modules.ModuleManager;
import dev.saturnclient.utils.network.UpdateChecker;
import dev.saturnclient.systems.config.ConfigManager;
import dev.saturnclient.systems.friends.Friends;
import dev.saturnclient.systems.themes.UserThemes;
import dev.saturnclient.utils.combat.CombatTargets;
import dev.saturnclient.utils.combat.CriticalHitTiming;
import dev.saturnclient.utils.rotation.RotationManager;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.ClientTooltipComponentCallback;
import dev.saturnclient.renderer.ContainerTooltip;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.Identifier;

public class SaturnClient implements ClientModInitializer {
    public static final String MOD_ID = "saturnclient";
    public static final EventBus EVENTS = new EventBus();
    public static final ModuleManager MODULES = new ModuleManager();
    public static final ConfigManager CONFIGS = new ConfigManager(MODULES, FabricLoader.getInstance().getGameDir());
    public static final Friends FRIENDS = new Friends(FabricLoader.getInstance().getGameDir());
    public static final RotationManager ROTATIONS = new RotationManager();
    public static final CombatTargets TARGETS = new CombatTargets();

    @Override
    public void onInitializeClient() {
        SaturnSounds.registerAll();
        UpdateChecker.start();
        MODULES.init();
        CONFIGS.init();
        FRIENDS.init();
        UserThemes.load();
        ClientLifecycleEvents.CLIENT_STARTED.register(client -> CONFIGS.loadAutosave());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> CONFIGS.autosave());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> {
            CONFIGS.autosave();
            UserThemes.settle(true);
        });
        ClientTooltipComponentCallback.EVENT.register(data -> data instanceof ContainerTooltip picture ? picture : null);
        ClientTickEvents.START_CLIENT_TICK.register(this::startTick);
        ClientTickEvents.END_CLIENT_TICK.register(this::endTick);
    }

    private void startTick(Minecraft client) {
        CriticalHitTiming.resetSprint();
        ROTATIONS.beginInputTick();
        MODULES.beforeTick(client);
    }

    private void endTick(Minecraft client) {
        ROTATIONS.beginTick();
        MODULES.tick(client);
        ROTATIONS.apply(client);
        MODULES.afterTick(client);
        CONFIGS.tickAutosave();
    }

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(MOD_ID, path);
    }
}
