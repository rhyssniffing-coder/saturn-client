package dev.saturnclient.systems.modules.client;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.audio.MenuAudioManager;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.ObservatoryArt;
import dev.saturnclient.renderer.ObservatoryPalette;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;

import net.minecraft.client.gui.GuiGraphicsExtractor;

import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ColorSetting;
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
    private static final String OBSERVATORY = "Observatory";

    private final ModeSetting backgroundMode = addSetting(new ModeSetting("Background", CINEMATIC,
            CINEMATIC, ORBIT, VANILLA));
    private final ModeSetting scene = addSetting(new ModeSetting("Scene", OBSERVATORY, OBSERVATORY));
    private final ModeSetting skyTheme = addSetting(new ModeSetting("Sky theme", "Nebula", ObservatoryPalette.THEMES));
    private final ColorSetting customNebulaA = addSetting(new ColorSetting("Custom nebula A", 0xFF8B45F0));
    private final ColorSetting customNebulaB = addSetting(new ColorSetting("Custom nebula B", 0xFF22D3EE));
    private final ColorSetting customNebulaC = addSetting(new ColorSetting("Custom nebula C", 0xFF3B2BB8));
    private final BooleanSetting shootingStars = addSetting(new BooleanSetting("Shooting stars", true));
    private final BooleanSetting aurora = addSetting(new BooleanSetting("Aurora", true));
    private final BooleanSetting constellations = addSetting(new BooleanSetting("Constellations", true));
    private final PercentSetting starDensity = addSetting(new PercentSetting("Star density", 100));
    private final BooleanSetting skinPreview = addSetting(new BooleanSetting("Skin preview", true));
    private final BooleanSetting parallax = addSetting(new BooleanSetting("Parallax", true));
    private final BooleanSetting lowMotion = addSetting(new BooleanSetting("Low motion", false));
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
    private final BooleanSetting engineAudio = addSetting(new BooleanSetting("Engine audio", false));
    private final BooleanSetting doorAudio = addSetting(new BooleanSetting("Door audio", false));
    private final BooleanSetting footstepAudio = addSetting(new BooleanSetting("Footstep audio", false));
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
    private final ActionSetting lowMotionPreset = addSetting(new ActionSetting("Apply low motion", this::applyLowMotion));

    {
        musicVolume.visibleWhen(music::get);
        loopMusic.visibleWhen(music::get);
        engineVolume.visibleWhen(engineAudio::get);
        thunderVolume.visibleWhen(thunderAudio::get);
        rainVolume.visibleWhen(rainAudio::get);
        parallax.visibleWhen(() -> !lowMotion());
        skyTheme.visibleWhen(this::observatorySelected);
        shootingStars.visibleWhen(this::observatorySelected);
        aurora.visibleWhen(this::observatorySelected);
        constellations.visibleWhen(this::observatorySelected);
        starDensity.visibleWhen(this::observatorySelected);
        skinPreview.visibleWhen(this::observatorySelected);
        customNebulaA.visibleWhen(() -> observatorySelected() && "Custom".equals(skyTheme.get()));
        customNebulaB.visibleWhen(() -> observatorySelected() && "Custom".equals(skyTheme.get()));
        customNebulaC.visibleWhen(() -> observatorySelected() && "Custom".equals(skyTheme.get()));
    }

    private boolean observatorySelected() {
        return OBSERVATORY.equals(scene.get());
    }

    private void applyLowMotion() {
        lowMotion.setValue(true);
        parallax.setValue(false);
        thunderAudio.setValue(false);
        rainAudio.setValue(false);
        grain.setValue(0);
    }

    private final Random random = new Random();
    private final FrameClock clock = new FrameClock();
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
    }

    @Override
    protected void onDisable() {
        weatherClock = 0;
        thunderPulse = 0;
        MenuAudioManager.stop();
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
        return false;
    }

    /** Observatory is the only title scene. */
    public boolean proceduralScene() {
        return customMenu();
    }

    public String scene() {
        return OBSERVATORY;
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
        return customMenu() && ORBIT.equals(backgroundMode.get());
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

    public void renderBackground(GuiGraphicsExtractor graphics, float x, float y, float width, float height) { }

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
        return false;
    }

    public float busProgress() {
        return 0;
    }

    public float engineLoad() {
        return 0;
    }

    public int engineVolume() {
        return engineVolume.get();
    }

    public boolean loopMusic() {
        return loopMusic.get();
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

    /** True when the Observatory title screen is the active scene. */
    public boolean observatory() {
        return proceduralScene() && observatorySelected();
    }

    public String skyTheme() {
        return skyTheme.get();
    }

    /** Title screen "Themes" button: steps to the next sky theme. */
    public void cycleSkyTheme() {
        skyTheme.cycle();
    }

    public int customColorA() {
        return customNebulaA.get();
    }

    public int customColorB() {
        return customNebulaB.get();
    }

    public int customColorC() {
        return customNebulaC.get();
    }

    public boolean shootingStars() {
        return shootingStars.get();
    }

    public boolean aurora() {
        return aurora.get();
    }

    public boolean constellations() {
        return constellations.get();
    }

    public int starDensity() {
        return Math.max(10, starDensity.get());
    }

    public boolean skinPreview() {
        return skinPreview.get();
    }

}
