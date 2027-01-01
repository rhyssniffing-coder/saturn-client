package dev.saturnclient.systems.modules;

import dev.saturnclient.utils.player.InputTaps;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.ModuleToggleEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.settings.BindModeSetting;
import dev.saturnclient.systems.config.ServerConfigsModule;
import dev.saturnclient.systems.bots.AutoBotModule;
import dev.saturnclient.systems.bots.BotQueue;
import dev.saturnclient.systems.bots.BotStatusModule;
import dev.saturnclient.systems.bots.CartBotModule;
import dev.saturnclient.systems.bots.CrystalBotModule;
import dev.saturnclient.systems.bots.DiamondSmpBotModule;
import dev.saturnclient.systems.bots.ElytraMaceBotModule;
import dev.saturnclient.systems.bots.PvpBotModule;
import dev.saturnclient.systems.bots.RocketMaceBotModule;
import dev.saturnclient.systems.bots.SmpBotModule;
import dev.saturnclient.systems.bots.SpearMaceBotModule;
import dev.saturnclient.systems.bots.SwordBotModule;
import dev.saturnclient.systems.fights.FightReportModule;
import dev.saturnclient.systems.fights.FightTracker;
import dev.saturnclient.systems.kits.KitSorterModule;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.systems.modules.client.CycleThemeModule;
import dev.saturnclient.systems.modules.client.CinematicMenuModule;
import dev.saturnclient.systems.modules.client.HudEditorModule;
import dev.saturnclient.systems.modules.client.MacrosModule;
import dev.saturnclient.systems.modules.client.StreamProofModule;
import dev.saturnclient.systems.modules.combat.AimbotModule;
import dev.saturnclient.systems.modules.combat.BowBotModule;
import dev.saturnclient.systems.modules.combat.BacktrackModule;
import dev.saturnclient.systems.modules.combat.FakeLagModule;
import dev.saturnclient.systems.modules.combat.KnockbackDelayModule;
import dev.saturnclient.systems.modules.combat.KnockbackDisplacementModule;
import dev.saturnclient.systems.modules.combat.SprintResetModule;
import dev.saturnclient.systems.modules.combat.AntiBotModule;
import dev.saturnclient.systems.modules.combat.StickyTargetModule;
import dev.saturnclient.systems.modules.combat.AnchorAuraModule;
import dev.saturnclient.systems.modules.combat.AutoAnchorModule;
import dev.saturnclient.systems.modules.combat.SafeAnchorModule;
import dev.saturnclient.systems.modules.combat.AutoCrystalModule;
import dev.saturnclient.systems.modules.combat.CrystalAuraModule;
import dev.saturnclient.systems.modules.combat.AutoMaceModule;
import dev.saturnclient.systems.modules.combat.AutoGAppleModule;
import dev.saturnclient.systems.modules.combat.AutoPotModule;
import dev.saturnclient.systems.modules.combat.DiveMaceModule;
import dev.saturnclient.systems.modules.combat.AutoTrapModule;
import dev.saturnclient.systems.modules.combat.AutoCartModule;
import dev.saturnclient.systems.modules.combat.BreachSwapModule;
import dev.saturnclient.systems.modules.combat.CartAuraModule;
import dev.saturnclient.systems.modules.combat.CartRefillModule;
import dev.saturnclient.systems.modules.combat.SafeCartModule;
import dev.saturnclient.systems.modules.combat.CriticalsModule;
import dev.saturnclient.systems.modules.combat.HoverTotemModule;
import dev.saturnclient.systems.modules.combat.AutoTotemModule;
import dev.saturnclient.systems.modules.combat.KillauraModule;
import dev.saturnclient.systems.modules.combat.KeyPearlModule;
import dev.saturnclient.systems.modules.combat.KeyWindModule;
import dev.saturnclient.systems.modules.combat.ShieldbreakerModule;
import dev.saturnclient.systems.modules.combat.SilentAimModule;
import dev.saturnclient.systems.modules.combat.SpearSwapModule;
import dev.saturnclient.systems.modules.combat.SpearMaceModule;
import dev.saturnclient.systems.modules.combat.TriggerbotModule;
import dev.saturnclient.systems.modules.combat.velocity.VelocityModule;
import dev.saturnclient.systems.modules.combat.BedMacroModule;
import dev.saturnclient.systems.modules.combat.BlockHitModule;
import dev.saturnclient.systems.modules.combat.BurstClickerModule;
import dev.saturnclient.systems.modules.combat.ClickerModule;
import dev.saturnclient.systems.modules.combat.CombatDebugModule;
import dev.saturnclient.systems.modules.combat.CombatLabModule;
import dev.saturnclient.systems.modules.combat.CombatProfileModule;
import dev.saturnclient.systems.modules.combat.RotationPlaceModule;
import dev.saturnclient.systems.modules.combat.StunSlamModule;
import dev.saturnclient.systems.modules.movement.OmnisprintModule;
import dev.saturnclient.systems.modules.movement.ElytraBoostModule;
import dev.saturnclient.systems.modules.movement.ElytraPilotModule;
import dev.saturnclient.systems.modules.movement.NoSlowModule;
import dev.saturnclient.systems.modules.movement.NoWebModule;
import dev.saturnclient.systems.modules.movement.speed.SpeedModule;
import dev.saturnclient.systems.modules.combat.PearlCatchModule;
import dev.saturnclient.systems.modules.combat.PearlGrapplerModule;
import dev.saturnclient.systems.modules.movement.TargetStrafeModule;
import dev.saturnclient.systems.modules.movement.NoJumpDelayModule;
import dev.saturnclient.systems.modules.movement.AutoElyModule;
import dev.saturnclient.systems.modules.movement.ParkourModule;
import dev.saturnclient.systems.modules.movement.SafeWalkModule;
import dev.saturnclient.systems.modules.movement.ScaffoldModule;
import dev.saturnclient.systems.modules.movement.FlyModule;
import dev.saturnclient.systems.modules.movement.LongJumpModule;
import dev.saturnclient.systems.modules.player.AutoArmorModule;
import dev.saturnclient.systems.modules.player.AutoExpModule;
import dev.saturnclient.systems.modules.player.AutoRespawnModule;
import dev.saturnclient.systems.modules.player.AutoMlgModule;
import dev.saturnclient.systems.modules.player.ClutchModule;
import dev.saturnclient.systems.modules.player.FastPlaceModule;
import dev.saturnclient.systems.modules.player.FriendsModule;
import dev.saturnclient.systems.modules.player.AntiBlindModule;
import dev.saturnclient.systems.modules.player.CustomFovModule;
import dev.saturnclient.systems.modules.player.FullBrightModule;
import dev.saturnclient.systems.modules.player.NoSignScreenModule;
import dev.saturnclient.systems.modules.player.AntiResourcePackModule;
import dev.saturnclient.systems.modules.player.OptimizerModule;
import dev.saturnclient.systems.modules.player.MultiActionsModule;
import dev.saturnclient.systems.modules.player.SpinbotModule;
import dev.saturnclient.systems.modules.player.PulseModule;
import dev.saturnclient.systems.modules.player.AutoToolModule;
import dev.saturnclient.systems.modules.player.AntiCrashModule;
import dev.saturnclient.systems.modules.render.CapeModule;
import dev.saturnclient.systems.modules.render.FogModule;
import dev.saturnclient.systems.modules.render.PlaceModule;
import dev.saturnclient.systems.modules.render.TimeModule;
import dev.saturnclient.systems.modules.render.WeatherModule;
import dev.saturnclient.systems.modules.render.DamagePopupsModule;
import dev.saturnclient.systems.modules.render.EffectsModule;
import dev.saturnclient.systems.modules.render.HitEffectsModule;
import dev.saturnclient.systems.modules.render.FakePlayerModule;
import dev.saturnclient.systems.modules.render.KeybindHudModule;
import dev.saturnclient.systems.modules.render.KeystrokesModule;
import dev.saturnclient.systems.modules.render.InventoryHudModule;
import dev.saturnclient.systems.modules.render.ArmorHudModule;
import dev.saturnclient.systems.modules.render.CooldownHudModule;
import dev.saturnclient.systems.modules.render.CoordinatesHudModule;
import dev.saturnclient.systems.modules.movement.InventoryWalkModule;
import dev.saturnclient.systems.modules.render.SpeedGraphModule;
import dev.saturnclient.systems.modules.render.ModuleListModule;
import dev.saturnclient.systems.modules.render.TrajectoryModule;
import dev.saturnclient.systems.modules.render.HandShadersModule;
import dev.saturnclient.systems.modules.render.HandViewModule;
import dev.saturnclient.systems.modules.render.BlockHighlightModule;
import dev.saturnclient.systems.modules.render.FreecamModule;
import dev.saturnclient.systems.modules.render.FreelookModule;
import dev.saturnclient.systems.modules.render.SmoothCameraModule;
import dev.saturnclient.systems.modules.render.SwingAnimationsModule;
import dev.saturnclient.systems.modules.render.NametagsModule;
import dev.saturnclient.systems.modules.render.HealthIndicatorsModule;
import dev.saturnclient.systems.modules.render.RadarModule;
import dev.saturnclient.systems.modules.render.AspectRatioModule;
import dev.saturnclient.systems.modules.render.HitSoundsModule;
import dev.saturnclient.systems.modules.render.JumpCircleModule;
import dev.saturnclient.systems.modules.render.RotationsModule;
import dev.saturnclient.systems.modules.render.ShulkerPreviewModule;
import dev.saturnclient.systems.modules.render.TrailsModule;
import dev.saturnclient.systems.modules.render.ZoomModule;
import dev.saturnclient.systems.modules.render.TargetHudModule;
import dev.saturnclient.systems.modules.render.AmbienceModule;
import dev.saturnclient.systems.modules.render.AnimeSkyModule;
import dev.saturnclient.systems.modules.render.PostProcessingModule;
import dev.saturnclient.systems.modules.render.BrutalModule;
import dev.saturnclient.systems.modules.render.TargetEspModule;
import dev.saturnclient.systems.modules.render.TotemPopChamsModule;
import dev.saturnclient.systems.modules.render.VignetteModule;
import dev.saturnclient.systems.modules.render.WatermarkModule;
import dev.saturnclient.systems.modules.render.WetFloorModule;
import dev.saturnclient.systems.modules.render.SpearChargeDamageModule;
import dev.saturnclient.systems.modules.render.WaypointsModule;
import dev.saturnclient.systems.modules.combat.StunCobModule;
import dev.saturnclient.systems.modules.combat.XbowCartModule;
import dev.saturnclient.systems.modules.player.TeamsModule;
import dev.saturnclient.systems.modules.player.TotemFlowModule;
import dev.saturnclient.systems.modules.player.ArmorAlertModule;
import dev.saturnclient.systems.modules.player.AutoEatModule;
import dev.saturnclient.systems.modules.player.AutoReconnectModule;
import dev.saturnclient.systems.modules.player.VisualRangeModule;
import dev.saturnclient.systems.modules.player.MouseTweaksModule;
import dev.saturnclient.systems.modules.player.ChatWaypointsModule;
import dev.saturnclient.systems.modules.client.DiscordRpcModule;
import dev.saturnclient.systems.modules.render.DynamicIslandModule;
import dev.saturnclient.systems.modules.render.esp.BlockEspModule;
import dev.saturnclient.systems.modules.render.esp.EspModule;
import dev.saturnclient.systems.modules.render.esp.HoleEspModule;
import dev.saturnclient.systems.modules.render.esp.ItemEspModule;
import dev.saturnclient.systems.modules.render.esp.StorageEspModule;
import dev.saturnclient.systems.modules.render.MinimapModule;
import dev.saturnclient.systems.modules.render.CrosshairModule;
import dev.saturnclient.systems.modules.render.ClientUsersModule;
import dev.saturnclient.systems.modules.world.AutoDrainModule;
import dev.saturnclient.systems.modules.world.AutoWebModule;
import dev.saturnclient.systems.modules.world.TimerModule;
import dev.saturnclient.systems.stars.BotUnlock;
import dev.saturnclient.systems.stars.StarBank;
import dev.saturnclient.systems.stars.StarCatcherModule;
import dev.saturnclient.systems.utility.AreaMinerModule;
import dev.saturnclient.systems.utility.BuilderModule;
import dev.saturnclient.systems.utility.ChopperModule;
import dev.saturnclient.systems.utility.FarmerModule;
import dev.saturnclient.systems.utility.OreMinerModule;
import dev.saturnclient.systems.utility.SorterModule;
import dev.saturnclient.systems.utility.TraderModule;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.client.gui.screens.inventory.BookEditScreen;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

public class ModuleManager {
    private boolean initialized;
    private final Map<Class<? extends Module>, Module> modulesByClass = new HashMap<>();
    private final List<Module> modules = new ArrayList<>();
    private List<Module> modulesSnapshot = List.of();
    private final Map<Module, BindState> bindStates = new IdentityHashMap<>();

    public void init() {
        if (initialized) {
            return;
        }
        SaturnClient.EVENTS.subscribe(this);
        var velocity = new VelocityModule();
        var esp = new EspModule();
        var criticals = new CriticalsModule();
        var shieldBreaker = new ShieldbreakerModule();
        var spearSwap = new SpearSwapModule();
        var autoMace = new AutoMaceModule();
        var autoCrystal = new AutoCrystalModule();
        var autoDrain = new AutoDrainModule();
        var autoWeb = new AutoWebModule();
        var spinbot = new SpinbotModule();
        var omnisprint = new OmnisprintModule();
        var rotationVisuals = new RotationsModule();
        var clickGui = new ClickGuiModule(this);
        var cycleTheme = new CycleThemeModule(this);
        var targetHud = new TargetHudModule();
        var watermark = new DynamicIslandModule();
        register(new AntiBotModule());
        register(new StickyTargetModule());
        register(new AimbotModule());
        register(new BowBotModule());
        register(new KillauraModule());
        register(new BacktrackModule());
        register(new FakeLagModule());
        register(new KnockbackDelayModule());
        register(new KnockbackDisplacementModule());
        register(new SprintResetModule());
        register(new AutoGAppleModule());
        register(new AutoPotModule());
        register(criticals);
        register(shieldBreaker);
        register(new BreachSwapModule());
        register(spearSwap);
        register(autoMace);
        register(new DiveMaceModule());
        register(new SpearMaceModule());
        register(velocity);
        register(new AutoAnchorModule());
        register(new AnchorAuraModule());
        register(new SafeAnchorModule());
        register(autoCrystal);
        register(new CrystalAuraModule());
        register(autoDrain);
        register(autoWeb);
        register(new AutoTrapModule());
        register(new CartAuraModule());
        register(new AutoCartModule());
        register(new SafeCartModule());
        register(new CartRefillModule());
        register(new HoverTotemModule());
        register(new AutoTotemModule());
        register(new TriggerbotModule());
        register(new SilentAimModule());
        register(new CombatProfileModule());
        register(new BedMacroModule());
        register(new StunSlamModule());
        register(new RotationPlaceModule());
        register(new BlockHitModule());
        register(new ClickerModule());
        register(new BurstClickerModule());
        register(new CombatDebugModule());
        register(new CombatLabModule());
        register(spinbot);
        register(new FriendsModule());
        register(new AutoMlgModule());
        register(new AutoExpModule());
        register(new AutoArmorModule());
        register(new AutoRespawnModule());
        register(new ClutchModule());
        register(new FullBrightModule());
        register(new CustomFovModule());
        register(new AntiBlindModule());
        register(new NoSignScreenModule());
        register(omnisprint);
        register(new SpeedModule());
        register(new NoSlowModule());
        register(new NoWebModule());
        register(new InventoryWalkModule());
        register(new ElytraBoostModule());
        register(new PearlCatchModule());
        register(new PearlGrapplerModule());
        register(new KeyPearlModule());
        register(new KeyWindModule());
        register(new TargetStrafeModule());
        register(new AutoElyModule());
        register(new ElytraPilotModule());
        register(new NoJumpDelayModule());
        register(new ParkourModule());
        register(new SafeWalkModule());
        register(new ScaffoldModule());
        register(new FlyModule());
        register(new LongJumpModule());
        register(new FastPlaceModule());
        register(new OptimizerModule());
        register(new AntiResourcePackModule());
        register(new MultiActionsModule());
        register(new PulseModule());
        register(new AutoToolModule());
        register(new AntiCrashModule());
        register(new TimerModule());
        register(rotationVisuals);
        register(esp);
        register(new StorageEspModule());
        register(new BlockEspModule());
        register(new ItemEspModule());
        register(new HoleEspModule());
        register(new HandShadersModule());
        register(new BlockHighlightModule());
        register(new SwingAnimationsModule());
        register(new HandViewModule());
        register(new FreelookModule());
        register(new FreecamModule());
        register(new SmoothCameraModule());
        register(new NametagsModule());
        register(new HealthIndicatorsModule());
        register(new RadarModule());
        register(new FakePlayerModule());
        register(new AspectRatioModule());
        register(new ZoomModule());
        register(new JumpCircleModule());
        register(new TrailsModule());
        register(new ShulkerPreviewModule());
        register(new HitSoundsModule());
        register(new FogModule());
        register(new PlaceModule());
        register(new TimeModule());
        register(new WeatherModule());
        register(new CapeModule());
        register(new TrajectoryModule());
        register(watermark);
        register(new WatermarkModule());
        register(targetHud);
        register(new TargetEspModule());
        register(new HitEffectsModule());
        register(new TotemPopChamsModule());
        register(new DamagePopupsModule());
        register(new VignetteModule());
        register(new BrutalModule());
        register(new AmbienceModule());
        register(new AnimeSkyModule());
        register(new WetFloorModule());
        register(new SpearChargeDamageModule());
        register(new WaypointsModule());
        register(new StunCobModule());
        register(new XbowCartModule());
        register(new TeamsModule());
        register(new TotemFlowModule());
        register(new ArmorAlertModule());
        register(new AutoEatModule());
        register(new AutoReconnectModule());
        register(new VisualRangeModule());
        register(new MouseTweaksModule());
        register(new KitSorterModule());
        register(new ChatWaypointsModule());
        register(new DiscordRpcModule());
        register(new MinimapModule());
        register(new CrosshairModule());
        register(new ClientUsersModule());
        register(new PostProcessingModule());
        register(new EffectsModule());
        register(new KeybindHudModule());
        register(new FightReportModule());
        register(new KeystrokesModule());
        register(new InventoryHudModule());
        register(new ArmorHudModule());
        register(new CooldownHudModule());
        register(new CoordinatesHudModule());
        register(new SpeedGraphModule());
        register(new ModuleListModule());
        register(clickGui);
        register(cycleTheme);
        register(new StreamProofModule());
        register(new ServerConfigsModule());
        register(new MacrosModule());
        register(new CinematicMenuModule());
        register(new StarCatcherModule());
        register(new HudEditorModule(this));
        // In the order they unlock.
        register(new AutoBotModule());
        register(new BotStatusModule());
        register(new SwordBotModule());
        register(new CrystalBotModule());
        register(new ElytraMaceBotModule());
        register(new RocketMaceBotModule());
        register(new SpearMaceBotModule());
        register(new CartBotModule());
        register(new DiamondSmpBotModule());
        register(new SmpBotModule());
        // The bots that work instead of fight. They are free from the start.
        register(new BuilderModule());
        register(new AreaMinerModule());
        register(new TraderModule());
        register(new OreMinerModule());
        register(new FarmerModule());
        register(new ChopperModule());
        register(new SorterModule());
        FightTracker.start();
        initialized = true;
    }

    public <T extends Module> T get(Class<T> type) {
        Module module = modulesByClass.get(type);
        if (module == null) {
            throw new IllegalArgumentException("Module is not registered: " + type.getSimpleName());
        }
        return type.cast(module);
    }

    public void beforeTick(Minecraft client) {
        SaturnClient.EVENTS.post(new PreTickEvent(client));
    }

    public void afterTick(Minecraft client) {
        get(RotationsModule.class).capture(client);
        get(ClickGuiModule.class).tickAnimations();
    }

    @EventHandler(priority = 140)
    private void onSlotReset(PreTickEvent event) {
        SlotSelection.resetForInventory(event.client().player == null ? null : event.client().player.getInventory());
    }

    @EventHandler(priority = 230)
    private void onBinds(PreTickEvent event) {
        handleBinds(event.client());
    }

    public void register(Module module) {
        for (Module existing : modules) {
            if (existing.name().equalsIgnoreCase(module.name())) {
                LoggerFactory.getLogger(ModuleManager.class).error("Module {} is registered twice; {} was ignored",
                        module.name(), module.getClass().getSimpleName());
                return;
            }
        }
        modules.add(module);
        modulesByClass.put(module.getClass(), module);
        modulesSnapshot = List.copyOf(modules);
        if (module.alwaysListening()) SaturnClient.EVENTS.subscribe(module);
    }

    public List<Module> modules() {
        return modulesSnapshot;
    }

    public void notifyToggle(Module module, boolean enabled) {
        if (!initialized || modulesByClass.get(module.getClass()) != module) return;
        SaturnClient.EVENTS.post(new ModuleToggleEvent(module, enabled));
    }

    public void handleBinds(Minecraft client) {
        InputTaps.tick();
        boolean botRunning = PvpBotModule.running();
        for (Module module : modulesSnapshot) {
            BindState state = bindStates.computeIfAbsent(module, ignored -> new BindState());
            int key = module.bind().get();
            boolean pressed = !module.toggleBindBlocked()
                    && (module.bind().isDown() || InputTaps.tapped(key));
            BindModeSetting.Mode mode = module.bindMode().get();
            if (botRunning && pausedByBots(module)) pauseBind(module, state, pressed);
            else updateBind(module, state, key, mode, pressed, canUseBind(client, module));
        }
    }

    /** While a bot runs, only the bots and the menu answer to their keys. */
    private static boolean pausedByBots(Module module) {
        return module.category() != Category.BOTS && !(module instanceof ClickGuiModule);
    }

    /** Lets go of a held module, and keeps track of the key so it does not fire when the bot stops. */
    private static void pauseBind(Module module, BindState state, boolean pressed) {
        if (state.holdingBind) module.setEnabled(false);
        state.holdingBind = false;
        state.pressed = pressed;
    }

    private static boolean canUseBind(Minecraft client, Module module) {
        if (!client.getWindow().isFocused()) {
            return false;
        }
        var screen = client.gui.screen();
        if (screen == null) {
            return true;
        }
        if (module instanceof ClickGuiModule gui) {
            return !gui.isBinding() && !gui.isTyping() && (module.isEnabled() || gui.canOpenOver(screen));
        }
        ClickGuiModule clickGui = SaturnClient.MODULES.get(ClickGuiModule.class);
        if (clickGui.isBinding() || clickGui.isTyping()) {
            return false;
        }
        return !(screen instanceof ChatScreen
                || screen instanceof AbstractSignEditScreen || screen instanceof BookEditScreen
                || screen.getFocused() instanceof EditBox);
    }

    private static void updateBind(Module module, BindState state, int key,
                                   BindModeSetting.Mode mode, boolean pressed, boolean canUseBind) {
        if (state.key != key || state.mode != mode) {
            if (state.holdingBind) {
                module.setEnabled(false);
            }
            state.holdingBind = false;
            state.key = key;
            state.mode = mode;
            state.pressed = pressed;
            return;
        }
        if (mode == BindModeSetting.Mode.HOLD) {
            if (state.holdingBind && (!pressed || !Minecraft.getInstance().getWindow().isFocused())) {
                state.holdingBind = false;
                module.setEnabled(false);
            } else if (canUseBind && pressed && !state.pressed) {
                if (module.locked()) {
                    tellLocked(module);
                } else {
                    state.holdingBind = true;
                    module.setEnabled(true);
                }
            }
        } else if (canUseBind && pressed && !state.pressed) {
            if (module.locked()) tellLocked(module);
            else {
                module.toggle();
                if (!(module instanceof ClickGuiModule) && SaturnClient.MODULES.get(ClickGuiModule.class).bindSounds()) {
                    dev.saturnclient.audio.UiSounds.play(module.isEnabled() ? dev.saturnclient.audio.SaturnSounds.TOGGLE_ON
                            : dev.saturnclient.audio.SaturnSounds.TOGGLE_OFF);
                }
            }
        }
        state.pressed = pressed;
    }

    private static void tellLocked(Module module) {
        var player = Minecraft.getInstance().player;
        BotUnlock unlock = BotUnlock.of(module);
        if (player == null || unlock == null) return;
        player.sendSystemMessage(Component.literal(module.name() + " is locked: " + BotUnlock.format(StarBank.points()) + " of "
                + BotUnlock.format(unlock.points) + " star points. Catch shooting stars on the title screen, or enter a code under Bots.").withStyle(ChatFormatting.YELLOW));
    }

    private static class BindState {
        int key = -1;
        BindModeSetting.Mode mode = BindModeSetting.Mode.TOGGLE;
        boolean pressed;
        boolean holdingBind;
    }

    public void tick(Minecraft client) {
        if (client.player == null) {
            // Menus / disconnect screens: only modules that opted in keep running.
            for (Module module : modules) {
                if (module.isEnabled() && module.runsWithoutPlayer()) {
                    ModuleFaults.guard(module, () -> module.tick(client));
                }
            }
            return;
        }
        BotQueue.tick(client);
        for (Module module : modules) {
            if (module.isEnabled()) {
                ModuleFaults.guard(module, () -> module.tick(client));
            }
        }
    }

    public void tickInput(Minecraft client) {
        if (client.player == null) {
            return;
        }
        for (Module module : modulesSnapshot) {
            if (module.isEnabled()) {
                ModuleFaults.guard(module, () -> module.tickInput(client));
            }
        }
    }
}
