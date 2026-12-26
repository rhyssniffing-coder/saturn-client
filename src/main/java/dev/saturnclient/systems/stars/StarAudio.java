package dev.saturnclient.systems.stars;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.stars.StarMixer.Sound;

import it.unimi.dsi.fastutil.floats.FloatArrayList;
import net.minecraft.client.Minecraft;
import net.minecraft.client.sounds.JOrbisAudioStream;
import net.minecraft.sounds.SoundSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

import java.io.IOException;
import java.util.Locale;

/**
 * Sound output of the shooting star game. It has its own mixer because Minecraft's sound engine can neither
 * keep music layers in step nor slow a song down when a streak ends.
 */
public final class StarAudio {
    private static final Logger LOGGER = LoggerFactory.getLogger(StarAudio.class);
    private static final int BLOCK = 441;
    private static final int BUFFER = BLOCK * 5;
    /** Steps of the F minor pentatonic scale, which fits every chord of the music. */
    private static final int[] SCALE = {0, 3, 5, 7, 10};

    private static StarAudio active;
    private static boolean unavailable;

    private final StarMixer mixer = new StarMixer();
    private volatile boolean open = true;
    /** No sounds or no output device: commands are dropped until the next visit to the title screen tries again. */
    private volatile boolean silent;
    private volatile boolean loaded;

    private StarAudio() {
    }

    /** Loads the sounds in the background; call it when the game could start. */
    public static synchronized void open() {
        if (active != null) return;
        active = new StarAudio();
        Thread thread = new Thread(active::run, "Saturn Client star game audio");
        thread.setDaemon(true);
        thread.setPriority(Thread.MAX_PRIORITY);
        thread.start();
    }

    public static synchronized void close() {
        if (active != null) active.open = false;
        active = null;
    }

    private static synchronized StarMixer mixer() {
        return active == null || active.silent ? null : active.mixer;
    }

    /** False while the sounds are still being loaded. */
    public static synchronized boolean ready() {
        return active == null || active.silent || active.loaded;
    }

    /** Follows Minecraft's own sliders; call it every frame while the game is on screen. */
    public static void volume(float share) {
        StarMixer mixer = mixer();
        if (mixer != null) mixer.volume(share * Minecraft.getInstance().options.getFinalSoundSourceVolume(SoundSource.UI));
    }

    public static void play(Sound sound, double rate, float gain) {
        StarMixer mixer = mixer();
        if (mixer != null) mixer.play(sound, rate, gain);
    }

    public static void music(int layers) {
        StarMixer mixer = mixer();
        if (mixer != null) mixer.music(layers);
    }

    /** The streak is over: the record is grabbed and the sad sound plays. */
    public static void lose(float gain) {
        StarMixer mixer = mixer();
        if (mixer == null) return;
        mixer.crash();
        mixer.play(Sound.LOSE, 1, gain);
    }

    /** Fades out sounds that are still ringing, such as the long one for unlocking every bot. */
    public static void hush() {
        StarMixer mixer = mixer();
        if (mixer != null) mixer.hush();
    }

    /** Runs the music down like a grabbed record, without any other sound. */
    public static void crash() {
        StarMixer mixer = mixer();
        if (mixer != null) mixer.crash();
    }

    public static void fadeOut() {
        StarMixer mixer = mixer();
        if (mixer != null) mixer.fadeOut();
    }

    /**
     * One caught star. Every catch steps up the scale. Several octaves sound together and the low ones fade in while
     * the high ones fade out, so the pitch keeps climbing however long the streak gets.
     */
    public static void caught(int streak, float heat) {
        StarMixer mixer = mixer();
        if (mixer == null) return;
        int step = streak - 1;
        double center = Math.min(.6, step * .08 - .6);
        float loud = .42f + .5f * heat;
        for (int octave = -2; octave <= 2; octave++) {
            double pitch = SCALE[step % SCALE.length] / 12.0 + octave, distance = pitch - center;
            float share = (float) Math.exp(-distance * distance * 1.6);
            if (share > .06f) mixer.play(Sound.CATCH, Math.pow(2, pitch), loud * share);
        }
        mixer.play(Sound.PUNCH, 1 + heat * .25, .15f + .6f * heat);
        if (streak >= 10) mixer.play(Sound.SHIMMER, 1, .12f + .3f * heat);
    }

    private void run() {
        try {
            for (Sound sound : Sound.values()) mixer.load(sound, read(sound.name().toLowerCase(Locale.ROOT)));
            for (int i = 0; i < StarMixer.LAYERS; i++) mixer.loadLayer(i, read("music_" + (i + 1)));
        } catch (IOException | RuntimeException error) {
            LOGGER.error("Could not load the star game sounds", error);
            silent = true;
            return;
        }
        loaded = true;
        AudioFormat format = new AudioFormat(StarMixer.RATE, 16, 2, true, false);
        try (SourceDataLine line = (SourceDataLine) AudioSystem.getLine(new DataLine.Info(SourceDataLine.class, format))) {
            line.open(format, BUFFER * 4);
            line.start();
            unavailable = false;
            play(line);
        } catch (LineUnavailableException | IllegalArgumentException | SecurityException error) {
            // The game works without sound; say so once.
            if (!unavailable) LOGGER.warn("No sound output for the star game: {}", error.getMessage());
            unavailable = true;
            silent = true;
        }
    }

    private void play(SourceDataLine line) {
        float[] samples = new float[BLOCK * 2];
        byte[] bytes = new byte[BLOCK * 4];
        while (open || !mixer.idle()) {
            if (mixer.idle()) {
                try {
                    Thread.sleep(4);
                } catch (InterruptedException interrupted) {
                    return;
                }
                continue;
            }
            mixer.mix(samples, BLOCK);
            for (int i = 0; i < samples.length; i++) {
                int value = Math.round(samples[i] * Short.MAX_VALUE);
                bytes[i * 2] = (byte) value;
                bytes[i * 2 + 1] = (byte) (value >> 8);
            }
            line.write(bytes, 0, bytes.length);
        }
        line.drain();
    }

    private static StarMixer.Clip read(String name) throws IOException {
        var id = SaturnClient.id("stars/" + name + ".ogg");
        try (var stream = new JOrbisAudioStream(Minecraft.getInstance().getResourceManager().open(id))) {
            FloatArrayList samples = new FloatArrayList();
            while (stream.readChunk(samples::add)) {
                // Keeps reading until the file ends.
            }
            float[] read = samples.toFloatArray();
            if (stream.getFormat().getChannels() == 2) return new StarMixer.Clip(read);
            float[] stereo = new float[read.length * 2];
            for (int i = 0; i < read.length; i++) stereo[i * 2] = stereo[i * 2 + 1] = read[i];
            return new StarMixer.Clip(stereo);
        }
    }
}
