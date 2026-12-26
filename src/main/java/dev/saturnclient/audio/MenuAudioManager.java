package dev.saturnclient.audio;

import dev.saturnclient.systems.modules.client.CinematicMenuModule;
import dev.saturnclient.systems.stars.StarGame;

import javazoom.jl.decoder.JavaLayerException;
import javazoom.jl.player.AudioDeviceBase;
import javazoom.jl.player.advanced.AdvancedPlayer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.SourceDataLine;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;

/** Menu audio without bus/frame-pack dependencies. */
public final class MenuAudioManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(MenuAudioManager.class);
    private static final int SAMPLE_RATE = 44100;
    private static MenuAudioManager active;

    private final CinematicMenuModule module;
    private final Random random = new Random();
    private volatile boolean running = true;
    private Thread musicThread;
    private Thread weatherThread;
    private volatile AdvancedPlayer musicPlayer;
    private volatile ScaledAudioDevice musicDevice;
    private volatile SourceDataLine weatherLine;

    private MenuAudioManager(CinematicMenuModule module) {
        this.module = module;
    }

    public static synchronized void start(CinematicMenuModule module) {
        if (active != null || !module.audioEnabled()) return;
        active = new MenuAudioManager(module);
        active.startThreads();
    }

    public static synchronized void stop() {
        MenuAudioManager manager = active;
        active = null;
        if (manager != null) manager.shutdown();
    }

    private void startThreads() {
        weatherThread = new Thread(this::playWeather, "Saturn Client menu weather");
        weatherThread.setDaemon(true);
        weatherThread.start();
        if (module.musicEnabled()) {
            musicThread = new Thread(this::playMusic, "Saturn Client menu music");
            musicThread.setDaemon(true);
            musicThread.start();
        }
    }

    private void playMusic() {
        while (running) {
            InputStream stream;
            try { stream = openMusic(); } catch (IOException e) { LOGGER.warn("Could not read menu music", e); return; }
            if (stream == null) return;
            ScaledAudioDevice device = new ScaledAudioDevice(module);
            AdvancedPlayer player = null;
            long started = System.nanoTime();
            try (stream) {
                player = new AdvancedPlayer(stream, device);
                musicPlayer = player;
                musicDevice = device;
                player.play();
            } catch (IOException | JavaLayerException playback) {
                LOGGER.warn("Menu music stopped", playback);
                return;
            } finally {
                if (player != null) player.close();
                device.close();
                musicPlayer = null;
                musicDevice = null;
            }
            // A file that ends at once is broken; looping it would only burn CPU.
            if (!running || !module.loopMusic() || System.nanoTime() - started < 1_000_000_000L) return;
        }
    }

    private InputStream openMusic() throws IOException {
        if (!module.musicEnabled()) return null;
        Path base = net.minecraft.client.Minecraft.getInstance().gameDirectory.toPath().resolve("Saturn Client").resolve("menu");
        for (Path path : List.of(base.resolve("menu.mp3"), base.resolve("menu_music.mp3"))) {
            if (Files.isRegularFile(path)) return Files.newInputStream(path);
        }
        return null;
    }

    private void playWeather() {
        AudioFormat format = new AudioFormat(SAMPLE_RATE, 16, 2, true, false);
        DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
        SourceDataLine line;
        try {
            line = (SourceDataLine) AudioSystem.getLine(info);
            line.open(format, SAMPLE_RATE / 4);
            line.start();
        } catch (LineUnavailableException | IllegalArgumentException unavailable) {
            return;
        }
        weatherLine = line;
        byte[] output = new byte[4096 * 4];
        int frames = output.length / 4;
        float low = 0, rumble = 0, thunder = 0, lastPulse = 0;
        try {
            while (running) {
                float ambientGain = module.audioEnabled() ? module.ambientVolume() / 100f : 0;
                for (int i = 0; i < frames; i++) {
                    float white = random.nextFloat() * 2 - 1;
                    low = low * 0.997f + white * 0.003f;
                    rumble = rumble * 0.998f + white * 0.002f;
                    float pulse = module.thunderPulse();
                    if (pulse > lastPulse + 0.25f) thunder = 1;
                    lastPulse = pulse;
                    thunder *= 0.9996f;
                    float boom = module.thunderEnabled() ? (rumble * 2f + low * thunder * 0.45f) * thunder * (module.thunderVolume() / 100f * 0.85f) : 0;
                    float rainSample = module.rainAudioEnabled() ? white * 0.07f * (module.rainVolume() / 100f) : 0;
                    float sample = Math.clamp((boom + rainSample) * ambientGain, -1, 1);
                    int value = Math.round(sample * Short.MAX_VALUE);
                    int index = i * 4;
                    output[index] = (byte) value;
                    output[index + 1] = (byte) (value >> 8);
                    output[index + 2] = (byte) value;
                    output[index + 3] = (byte) (value >> 8);
                }
                line.write(output, 0, output.length);
            }
        } finally {
            weatherLine = null;
            line.stop();
            line.close();
        }
    }

    private void shutdown() {
        running = false;
        AdvancedPlayer player = musicPlayer;
        if (player != null) player.stop();
        ScaledAudioDevice device = musicDevice;
        if (device != null) device.close();
        SourceDataLine line = weatherLine;
        if (line != null) line.flush();
        if (musicThread != null) musicThread.interrupt();
        if (weatherThread != null) weatherThread.interrupt();
    }

    private static final class ScaledAudioDevice extends AudioDeviceBase {
        private final CinematicMenuModule module;
        private SourceDataLine line;
        private byte[] output = new byte[0];
        private ScaledAudioDevice(CinematicMenuModule module) { this.module = module; }
        @Override protected void openImpl() { }
        private void openLine() throws JavaLayerException {
            var decoder = getDecoder();
            int frequency = decoder.getOutputFrequency();
            int channels = decoder.getOutputChannels();
            if (frequency <= 0 || channels <= 0) return;
            AudioFormat format = new AudioFormat(frequency, 16, channels, true, false);
            try {
                line = (SourceDataLine) AudioSystem.getLine(new DataLine.Info(SourceDataLine.class, format));
                line.open(format);
                line.start();
            } catch (LineUnavailableException | IllegalArgumentException unavailable) {
                throw new JavaLayerException("Could not open menu music line", unavailable);
            }
        }
        @Override protected void writeImpl(short[] buffer, int offset, int length) throws JavaLayerException {
            if (line == null) openLine();
            if (line == null) return;
            int bytes = length * 2;
            if (output.length < bytes) output = new byte[bytes];
            float gain = module.musicEnabled() ? module.musicVolume() / 100f * StarGame.menuMusicShare() : 0;
            for (int i = 0; i < length; i++) {
                int value = Math.round(buffer[offset + i] * gain);
                value = Math.clamp(value, Short.MIN_VALUE, Short.MAX_VALUE);
                output[i * 2] = (byte) value;
                output[i * 2 + 1] = (byte) (value >> 8);
            }
            line.write(output, 0, bytes);
        }
        @Override protected void closeImpl() { if (line != null) { line.stop(); line.close(); line = null; } }
        @Override protected void flushImpl() { if (line != null) line.flush(); }
        @Override public int getPosition() { return line == null ? 0 : line.getFramePosition(); }
    }
}