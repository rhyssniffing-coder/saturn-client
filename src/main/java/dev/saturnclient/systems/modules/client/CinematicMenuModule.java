package dev.saturnclient.systems.modules.client;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.audio.MenuAudioManager;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.FramePack;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.settings.SecondsSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

/** Controls the animated bus-stop main menu and its shared shader/audio layer. */
public final class CinematicMenuModule extends Module {
    private static final String CINEMATIC = "Cinematic";
    private static final String ORBIT = "Orbit";
    private static final String VANILLA = "Vanilla";
    private static final String FRAME_PACK_SCENE = "Frame pack";

    private final ModeSetting backgroundMode = addSetting(new ModeSetting("Background", CINEMATIC,
            CINEMATIC, ORBIT, VANILLA));
    private final ModeSetting scene = addSetting(new ModeSetting("Scene", FRAME_PACK_SCENE,
            FRAME_PACK_SCENE, "Static gradient", "Rain", "Snow", "Dust", "Stars", "Void"));
    private final BooleanSetting parallax = addSetting(new BooleanSetting("Parallax", true));
    private final BooleanSetting lowMotion = addSetting(new BooleanSetting("Low motion", false));
    private final ModeSetting framePack = addSetting(new ModeSetting("Frame pack", "Bus Stop",
            "Bus Stop", "Cinematic").onChanged(choice -> reload()));
    private final IntSetting targetFps = addSetting(new IntSetting("Target FPS", 60, 15, 60));
    private final BooleanSetting busEvents = addSetting(new BooleanSetting("Bus events", true));
    private final IntSetting busIntervalMin = addSetting(new IntSetting("Bus interval min", 30, 10, 120));
    private final IntSetting busIntervalMax = addSetting(new IntSetting("Bus interval max", 60, 10, 180));
    private final IntSetting glassOpacity = addSetting(new IntSetting("Glass opacity", 40, 0, 100));
    private final IntSetting blurRadius = addSetting(new IntSetting("Blur radius", 8, 0, 24));
    private final IntSetting grain = addSetting(new IntSetting("Grain", 3, 0, 16));
    private final IntSetting hoverGlow = addSetting(new IntSetting("Hover glow", 80, 0, 100));
    private final IntSetting hoverBloom = addSetting(new IntSetting("Hover bloom", 12, 0, 24));
    private final BooleanSetting audio = addSetting(new BooleanSetting("Audio", true));
    private final BooleanSetting masterMute = addSetting(new BooleanSetting("Master mute", false));
    private final BooleanSetting music = addSetting(new BooleanSetting("Music", false));
    private final BooleanSetting loopMusic = addSetting(new BooleanSetting("Loop music", true));
    private final PercentSetting musicVolume = addSetting(new PercentSetting("Music volume", 70));
    private final BooleanSetting engineAudio = addSetting(new BooleanSetting("Engine audio", true));
    private final BooleanSetting doorAudio = addSetting(new BooleanSetting("Door audio", true));
    private final BooleanSetting footstepAudio = addSetting(new BooleanSetting("Footstep audio", true));
    private final BooleanSetting thunderAudio = addSetting(new BooleanSetting("Thunder audio", true));
    private final BooleanSetting rainAudio = addSetting(new BooleanSetting("Rain audio", false));
    private final PercentSetting ambientVolume = addSetting(new PercentSetting("Ambient volume", 100));
    private final PercentSetting engineVolume = addSetting(new PercentSetting("Engine volume", 22));
    private final PercentSetting rainVolume = addSetting(new PercentSetting("Rain volume", 18));
    private final PercentSetting thunderVolume = addSetting(new PercentSetting("Thunder volume", 12));
    private final SecondsSetting thunderInterval = addSetting(new SecondsSetting("Thunder interval", 4200, 300, 9000));
    private final BooleanSetting skySaturn = addSetting(new BooleanSetting("Sky Saturn", true));
    private final BooleanSetting serverListBackground = addSetting(new BooleanSetting("Server list background", true));
    private final BooleanSetting earphoneSlider = addSetting(new BooleanSetting("Earphone slider", true));
    private final PercentSetting earphoneX = addSetting(new PercentSetting("Earphone X", 62));
    private final PercentSetting earphoneY = addSetting(new PercentSetting("Earphone Y", 42));
    private final ActionSetting reload = addSetting(new ActionSetting("Reload frames", this::reload));
    private final ActionSetting lowMotionPreset = addSetting(new ActionSetting("Apply low motion", this::applyLowMotion));

    {
        musicVolume.visibleWhen(music::get);
        loopMusic.visibleWhen(music::get);
        engineVolume.visibleWhen(engineAudio::get);
        thunderVolume.visibleWhen(thunderAudio::get);
        rainVolume.visibleWhen(() -> FRAME_PACK_SCENE.equals(scene.get()) || "Rain".equals(scene.get()));
        parallax.visibleWhen(() -> !lowMotion());
    }

    private void applyLowMotion() {
        lowMotion.setValue(true);
        parallax.setValue(false);
        scene.selectChoice("Static gradient");
        thunderAudio.setValue(false);
        rainAudio.setValue(false);
        grain.setValue(0);
    }

    private final Random random = new Random();
    private final FrameClock clock = new FrameClock();
    private final FrameClock renderClock = new FrameClock();
    private FramePack ambient = FramePack.load("bus_stop", "frames");
    private FramePack bus = FramePack.load("bus_stop", "bus_frames");
    private float eventClock;
    private float busPhase;
    private volatile float busProgress;
    private float busAlpha;
    private boolean previewClip;
    private int nextEvent = nextInterval();
    private volatile boolean busActive;
    private float weatherClock;
    private float thunderPulse;
    private int nextThunder = nextThunderInterval();

    public CinematicMenuModule() {
        super("CinematicMenu", "Replaces the main menu with an animated Saturn bus-stop scene, shader GUI, and interactive audio.",
                Category.CLIENT);
        setEnabled(true);
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @Override
    protected void onEnable() {
        reload();
    }

    @Override
    protected void onDisable() {
        ambient.close();
        bus.close();
        ambient = FramePack.load("", "frames");
        bus = FramePack.load("", "frames");
        busActive = false;
        busAlpha = 0;
        busProgress = 0;
        previewClip = false;
        weatherClock = 0;
        thunderPulse = 0;
        renderClock.reset();
        MenuAudioManager.stop();
    }

    private void reload() {
        ambient.close();
        bus.close();
        String folder = framePackFolder();
        ambient = FramePack.load(folder, "frames");
        bus = FramePack.load(folder, "bus_frames");
        previewClip = Files.isRegularFile(packPath().resolve("preview.txt"));
        eventClock = 0;
        busPhase = 0;
        busProgress = 0;
        busAlpha = 0;
        busActive = false;
        nextEvent = nextInterval();
        weatherClock = 0;
        thunderPulse = 0;
        nextThunder = nextThunderInterval();
        renderClock.reset();
    }

    @EventHandler
    private void tick(PreTickEvent event) {
        if (!isEnabled()) return;
        float delta = clock.nextDelta();
        weatherClock += delta;
        thunderPulse = Math.max(0, thunderPulse - delta * 1.6f);
        if (weatherClock >= nextThunder) {
            thunderPulse = 1;
            weatherClock = 0;
            nextThunder = nextThunderInterval();
        }
    }

    /**
     * Frame playback is driven from the render loop, not the 20 TPS game tick.
     * Without this, a 60 fps sequence is only swapped about 20 times a second
     * and the preview looks choppy even though every frame decoded cleanly.
     */
    private void advanceVisuals(float delta, int fps) {
        ambient.tick(delta, fps);
        bus.tick(delta, fps);

        // A baked preview clip already contains the bus. Use its own loop position
        // for engine/door/footstep audio instead of drawing a second bus overlay.
        if (previewClip && ambient.loaded()) {
            busActive = true;
            busAlpha = 0;
            busProgress = ambient.progress();
            return;
        }

        if (!busEvents.get() || !ambient.loaded() || !bus.loaded()) {
            busActive = false;
            busAlpha = 0;
            return;
        }
        eventClock += delta;
        if (!busActive && eventClock >= nextEvent) {
            busActive = true;
            busPhase = 0;
            busProgress = 0;
            bus.reset();
        }
        if (busActive) {
            float duration = Math.max(1f, bus.durationSeconds(fps));
            busPhase += delta;
            float fade = Math.min(0.6f, duration * 0.12f);
            busAlpha = Math.max(0, Math.min(1,
                    Math.min(busPhase / fade, (duration - busPhase) / fade)));
            busProgress = Math.min(1, busPhase / duration);
            if (busPhase >= duration) {
                busActive = false;
                busAlpha = 0;
                busProgress = 0;
                eventClock = 0;
                nextEvent = nextInterval();
            }
        }
    }

    private int nextInterval() {
        int min = Math.min(busIntervalMin.get(), busIntervalMax.get());
        int max = Math.max(busIntervalMin.get(), busIntervalMax.get());
        return min + random.nextInt(max - min + 1);
    }

    private int nextThunderInterval() {
        return (int) Math.round(thunderIntervalSeconds() * (0.7 + random.nextDouble() * 0.6));
    }

    public boolean customMenu() {
        return isEnabled() && !VANILLA.equals(backgroundMode.get());
    }

    /** True whenever the bus-stop background is selected, even if frames are still loading. */
    public boolean cinematicSelected() {
        return customMenu() && CINEMATIC.equals(backgroundMode.get());
    }

    public boolean cinematic() {
        return cinematicSelected() && FRAME_PACK_SCENE.equals(scene.get()) && ambient.loaded();
    }

    /** True when one of the original procedural scenes replaces the frame pack. */
    public boolean proceduralScene() {
        return customMenu() && !FRAME_PACK_SCENE.equals(scene.get());
    }

    public String scene() {
        return scene.get();
    }

    public boolean parallax() {
        return parallax.get() && !lowMotion();
    }

    public boolean lowMotion() {
        if (lowMotion.get()) return true;
        try {
            return SaturnClient.MODULES.get(ClickGuiModule.class).reduceMotion();
        } catch (RuntimeException missing) {
            return false;
        }
    }

    public boolean orbit() {
        return customMenu() && (ORBIT.equals(backgroundMode.get()) || !ambient.loaded());
    }

    public boolean skySaturn() {
        return customMenu() && skySaturn.get();
    }

    public boolean serverListBackground() {
        return customMenu() && serverListBackground.get();
    }

    public boolean earphoneSlider() {
        return customMenu() && earphoneSlider.get();
    }

    public void renderBackground(GuiGraphicsExtractor graphics, float x, float y, float width, float height) {
        if (!cinematic()) return;
        advanceVisuals(renderClock.nextDelta(), targetFps.get());
        ambient.render(graphics, x, y, width, height);
        if (!previewClip && busActive && busAlpha > 0.01f) {
            try (Renderer2D renderer = new Renderer2D(graphics)) {
                bus.render(renderer, x, y, width, height, SaturnStyle.alpha(0xFFFFFF, busAlpha));
            }
        }
    }

    public int glassOpacity() {
        return Math.round(255 * glassOpacity.get() / 100f);
    }

    public int blurRadius() {
        return blurRadius.get();
    }

    public int grain() {
        return grain.get();
    }

    public int hoverGlow() {
        return hoverGlow.get();
    }

    public int hoverBloom() {
        return hoverBloom.get();
    }

    public boolean audioEnabled() {
        return isEnabled() && audio.get() && !masterMute.get();
    }

    public boolean musicEnabled() {
        return audioEnabled() && music.get();
    }

    public boolean engineEnabled() {
        return audioEnabled() && engineAudio.get();
    }

    public boolean doorEnabled() {
        return audioEnabled() && doorAudio.get();
    }

    public boolean footstepEnabled() {
        return audioEnabled() && footstepAudio.get();
    }

    public boolean thunderEnabled() {
        return audioEnabled() && thunderAudio.get();
    }

    public boolean rainAudioEnabled() {
        return audioEnabled() && rainAudio.get();
    }

    public int ambientVolume() {
        return ambientVolume.get();
    }

    public boolean busActive() {
        return isEnabled() && busEvents.get() && busActive;
    }

    /** 0..1 through the bus clip; the render script stops the bus at 0.32 and departs at 0.64. */
    public float busProgress() {
        return busProgress;
    }

    /** Engine intensity: approach, low idle while passengers exit, then pull away. */
    public float engineLoad() {
        if (!busActive()) return 0;
        if (busProgress < 0.32f) return 0.25f + 0.75f * (busProgress / 0.32f);
        if (busProgress < 0.64f) return 0.12f + 0.03f * (float) Math.sin(busProgress * 97);
        if (busProgress < 0.90f) return 0.18f + 0.82f * ((busProgress - 0.64f) / 0.26f);
        return Math.max(0, 0.9f * (1 - (busProgress - 0.90f) / 0.10f));
    }

    public int engineVolume() {
        return engineVolume.get();
    }

    public boolean loopMusic() {
        return loopMusic.get();
    }

    public String framePackFolder() {
        return "Cinematic".equals(framePack.get()) ? "cinematic" : "bus_stop";
    }

    private Path packPath() {
        return FramePack.resolvePack(framePackFolder());
    }

    public double thunderIntervalSeconds() {
        return thunderInterval.seconds();
    }

    public float thunderPulse() {
        return thunderPulse;
    }

    public int musicVolume() {
        return musicVolume.get();
    }

    /** Visual rain density only; the menu rain sound has been removed. */
    public int rainVolume() {
        return rainVolume.get();
    }

    public int thunderVolume() {
        return thunderVolume.get();
    }

    public int earphoneX() {
        return earphoneX.get();
    }

    public int earphoneY() {
        return earphoneY.get();
    }

    public void setMusicVolume(int value) {
        musicVolume.setValue(value);
    }
}
