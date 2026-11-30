package dev.saturnclient.audio;

import dev.saturnclient.renderer.FramePack;
import dev.saturnclient.systems.modules.client.CinematicMenuModule;

import javazoom.jl.decoder.Decoder;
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

/** Pure-Java menu audio: optional explicit soundtrack, scheduled thunder, and bus soundscape. */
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
            try {
                stream = openMusic();
            } catch (IOException unreadable) {
                LOGGER.warn("Could not read cinematic menu music", unreadable);
                return;
            }
            if (stream == null) return;
            LOGGER.info("Starting cinematic menu music");
            ScaledAudioDevice device = new ScaledAudioDevice(module);
            AdvancedPlayer player = null;
            try (stream) {
                player = new AdvancedPlayer(stream, device);
                musicPlayer = player;
                musicDevice = device;
                player.play();
            } catch (IOException | JavaLayerException playback) {
                LOGGER.warn("Cinematic menu music stopped", playback);
            } finally {
                if (player != null) player.close();
                device.close();
                musicPlayer = null;
                musicDevice = null;
            }
            if (!running || !module.loopMusic()) return;
        }
    }

    /**
     * Music is opt-in and never auto-detected. A future song must be named
     * explicitly and the Music setting turned on before anything is played.
     */
    private InputStream openMusic() throws IOException {
        if (!module.musicEnabled()) return null;
        Path pack = FramePack.resolvePack(module.framePackFolder());
        List<Path> candidates = List.of(
                pack.resolve("menu.mp3"),
                pack.resolve("menu_music.mp3"));
        for (Path path : candidates) {
            if (Files.isRegularFile(path)) {
                LOGGER.info("Cinematic menu music: {}", path);
                return Files.newInputStream(path);
            }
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
        float low = 0;
        float rumble = 0;
        float thunder = 0;
        float lastPulse = 0;
        float enginePhase = 0;
        float footPhase = 0;
        float door = 0;
        float lastBusProgress = 0;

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

                    float busProgress = module.busProgress();
                    if (busProgress < lastBusProgress - 0.5f) lastBusProgress = 0;
                    if (lastBusProgress < 0.34f && busProgress >= 0.34f) door = 1;
                    if (lastBusProgress < 0.58f && busProgress >= 0.58f) door = 0.7f;
                    lastBusProgress = busProgress;
                    door *= 0.9997f;

                    float busGain = module.engineVolume() / 100f;
                    float engine = module.engineLoad();
                    enginePhase += (42 + engine * 38) * (float) (Math.PI * 2 / SAMPLE_RATE);
                    float engineWave = (float) Math.sin(enginePhase) * 0.6f
                            + (float) Math.sin(enginePhase * 0.5f) * 0.3f + white * 0.1f;
                    float engineSample = module.engineEnabled() ? engineWave * engine * busGain * 0.32f : 0;

                    float walking = busProgress > 0.40f && busProgress < 0.66f ? 1 : 0;
                    float footSample = 0;
                    if (walking > 0 && module.footstepEnabled()) {
                        footPhase += 3.2f * (float) (Math.PI * 2 / SAMPLE_RATE);
                        float beat = (footPhase / (float) (Math.PI * 2)) % 1f;
                        float foot = (float) Math.exp(-beat * 10);
                        footSample = ((float) Math.sin(enginePhase * 2.5f) * 0.6f + white * 0.4f)
                                * foot * busGain * 0.06f;
                    } else {
                        footPhase = 0;
                    }
                    float doorSample = module.doorEnabled() ? white * door * busGain * 0.05f : 0;
                    float rainSample = module.rainAudioEnabled() ? white * 0.035f : 0;

                    float thunderGain = module.thunderVolume() / 100f * 0.85f;
                    float boom = module.thunderEnabled()
                            ? (rumble * 2f + low * thunder * 0.45f) * thunder * thunderGain : 0;
                    float sample = Math.clamp((boom + engineSample + doorSample + footSample + rainSample) * ambientGain, -1, 1);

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

    /** Applies the live music-volume setting to decoded MP3 samples before playback. */
    private static final class ScaledAudioDevice extends AudioDeviceBase {
        private final CinematicMenuModule module;
        private SourceDataLine line;
        private byte[] output = new byte[0];

        private ScaledAudioDevice(CinematicMenuModule module) {
            this.module = module;
        }

        @Override
        protected void openImpl() {
            // JLayer calls this before decoding the first frame, so the decoder
            // still reports 0 Hz / 0 channels. Open the line on the first write.
        }

        private void openLine() throws JavaLayerException {
            Decoder decoder = getDecoder();
            int frequency = decoder.getOutputFrequency();
            int channels = decoder.getOutputChannels();
            if (frequency <= 0 || channels <= 0) return;
            AudioFormat format = new AudioFormat(frequency, 16, channels, true, false);
            DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
            try {
                line = (SourceDataLine) AudioSystem.getLine(info);
                line.open(format);
                line.start();
                LOGGER.info("Menu music line opened: {} Hz, {} channel(s)", frequency, channels);
            } catch (LineUnavailableException | IllegalArgumentException unavailable) {
                LOGGER.warn("Could not open menu music line", unavailable);
                throw new JavaLayerException("Could not open menu music line", unavailable);
            }
        }

        @Override
        protected void writeImpl(short[] buffer, int offset, int length) throws JavaLayerException {
            if (line == null) openLine();
            if (line == null) return;
            int bytes = length * 2;
            if (output.length < bytes) output = new byte[bytes];
            float gain = module.musicEnabled() ? module.musicVolume() / 100f : 0;
            for (int i = 0; i < length; i++) {
                int value = Math.round(buffer[offset + i] * gain);
                value = Math.clamp(value, Short.MIN_VALUE, Short.MAX_VALUE);
                output[i * 2] = (byte) value;
                output[i * 2 + 1] = (byte) (value >> 8);
            }
            line.write(output, 0, bytes);
        }

        @Override
        protected void closeImpl() {
            if (line == null) return;
            line.stop();
            line.close();
            line = null;
        }

        @Override
        protected void flushImpl() {
            if (line != null) line.flush();
        }

        @Override
        public int getPosition() {
            return line == null ? 0 : line.getFramePosition();
        }
    }
}
