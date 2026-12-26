package dev.saturnclient.systems.stars;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Mixes the sounds of the game: four music layers that always run in step, plus one-shots at any pitch.
 * Commands may come from any thread; {@link #mix} runs on one. No Minecraft code in here.
 */
public final class StarMixer {
    public static final int RATE = 44100;
    public static final int BPM = 150;
    public static final int LAYERS = 4;
    private static final float[] LEVEL = {.78f, .85f, .92f, 1};
    private static final int MAX_VOICES = 40;
    private static final float STOP_SECONDS = .75f;

    public enum Sound {
        CATCH, PUNCH, SHIMMER, GOLD, TIER, DROP, LOSE, UNLOCK, UNLOCK_ALL, LOCKED, CHIP, CARD, WIN, BIG_WIN, BUST, EXPLODE
    }

    /** Interleaved stereo samples. */
    public record Clip(float[] samples) {
        int frames() {
            return samples.length / 2;
        }
    }

    private static final class Voice {
        final Clip clip;
        final float gain;
        final double rate;
        double at;

        Voice(Clip clip, double rate, float gain) {
            this.clip = clip;
            this.rate = rate;
            this.gain = gain;
        }
    }

    private final Map<Sound, Clip> sounds = new EnumMap<>(Sound.class);
    private final Clip[] layers = new Clip[LAYERS];
    private final ConcurrentLinkedQueue<Runnable> commands = new ConcurrentLinkedQueue<>();
    private final List<Voice> voices = new ArrayList<>();
    private final float[] layerGain = new float[LAYERS];
    private final float[] layerTarget = new float[LAYERS];
    private volatile float volume = 1;
    private float smoothVolume = 1;
    private boolean playing;
    private boolean stopping;
    private boolean fading;
    private boolean hushing;
    private float hush = 1;
    private double at;
    private double speed = 1;
    private int wanted;
    private int applied;
    private float level;
    private float fade = 1;

    public void load(Sound sound, Clip clip) {
        commands.add(() -> sounds.put(sound, clip));
    }

    public void loadLayer(int layer, Clip clip) {
        commands.add(() -> layers[layer] = clip);
    }

    public void volume(float value) {
        volume = Math.clamp(value, 0, 1);
    }

    /** Plays a sound once; {@code rate} 2 is an octave up. */
    public void play(Sound sound, double rate, float gain) {
        commands.add(() -> {
            Clip clip = sounds.get(sound);
            if (clip == null || gain <= 0) return;
            hushing = false;
            hush = 1;
            if (voices.size() >= MAX_VOICES) voices.removeFirst();
            voices.add(new Voice(clip, Math.clamp(rate, .1, 8), gain));
        });
    }

    /** Number of music layers, 1 to 4. Starts the music at its first beat; more layers join on the next beat. */
    public void music(int count) {
        commands.add(() -> {
            wanted = Math.clamp(count, 1, LAYERS);
            if (playing && !stopping && !fading) return;
            playing = true;
            stopping = fading = false;
            at = 0;
            speed = 1;
            fade = 1;
            java.util.Arrays.fill(layerGain, 0);
            applyLayers();
            System.arraycopy(layerTarget, 0, layerGain, 0, LAYERS);
            level = LEVEL[applied - 1];
        });
    }

    /** Runs the music down like a record that is grabbed by hand. */
    public void crash() {
        commands.add(() -> stopping = playing);
    }

    public void fadeOut() {
        commands.add(() -> fading = playing);
    }

    /** Fades out the one-shots that are still sounding. */
    public void hush() {
        commands.add(() -> hushing = !voices.isEmpty());
    }

    private void applyLayers() {
        applied = wanted;
        for (int i = 0; i < LAYERS; i++) layerTarget[i] = i < applied ? 1 : 0;
    }

    /** True when nothing is playing and nothing is waiting. */
    public boolean idle() {
        return commands.isEmpty() && voices.isEmpty() && !playing;
    }

    /** Fills {@code out} with interleaved stereo in -1..1. */
    public void mix(float[] out, int frames) {
        for (Runnable command = commands.poll(); command != null; command = commands.poll()) command.run();
        java.util.Arrays.fill(out, 0, frames * 2, 0);
        if (playing) mixMusic(out, frames);
        // Every voice fades in the same way within this block.
        float from = hush, step = hushing ? 1 / (.3f * RATE) : 0;
        voices.removeIf(voice -> mixVoice(voice, out, frames, from, step));
        if (hushing) {
            hush = Math.max(0, hush - step * frames);
            if (hush == 0) {
                voices.clear();
                hushing = false;
                hush = 1;
            }
        }
        for (int i = 0; i < frames; i++) {
            smoothVolume += (volume - smoothVolume) * .002f;
            // Soft limit: loud moments get dense instead of crackling.
            out[i * 2] = (float) Math.tanh(out[i * 2]) * smoothVolume;
            out[i * 2 + 1] = (float) Math.tanh(out[i * 2 + 1]) * smoothVolume;
        }
    }

    private void mixMusic(float[] out, int frames) {
        if (layers[0] == null) return;
        int length = layers[0].frames();
        double beat = RATE * 60.0 / BPM;
        for (int i = 0; i < frames; i++) {
            if (stopping) {
                speed -= 1 / (STOP_SECONDS * RATE);
                if (speed <= 0) {
                    playing = stopping = false;
                    return;
                }
            }
            if (fading) {
                fade -= 1 / (.6f * RATE);
                if (fade <= 0) {
                    playing = fading = false;
                    return;
                }
            }
            double before = at;
            at += speed;
            if (wanted != applied && (int) (before / beat) != (int) (at / beat)) applyLayers();
            if (at >= length) at -= length;
            int a = (int) at, b = a + 1 >= length ? 0 : a + 1;
            float part = (float) (at - a), left = 0, right = 0;
            level += (LEVEL[applied - 1] - level) * .0002f;
            for (int k = 0; k < LAYERS; k++) {
                layerGain[k] += (layerTarget[k] - layerGain[k]) * .002f;
                if (layerGain[k] < .0005f || layers[k] == null || layers[k].frames() < length) continue;
                float[] s = layers[k].samples;
                left += (s[a * 2] + (s[b * 2] - s[a * 2]) * part) * layerGain[k];
                right += (s[a * 2 + 1] + (s[b * 2 + 1] - s[a * 2 + 1]) * part) * layerGain[k];
            }
            float gain = level * fade * (stopping ? (float) Math.min(1, speed * 3) : 1);
            out[i * 2] += left * gain;
            out[i * 2 + 1] += right * gain;
        }
    }

    /** Returns true when the voice has ended. */
    private static boolean mixVoice(Voice voice, float[] out, int frames, float level, float step) {
        float[] s = voice.clip.samples;
        int last = voice.clip.frames() - 1;
        for (int i = 0; i < frames; i++) {
            int a = (int) voice.at;
            if (a >= last) return true;
            float part = (float) (voice.at - a), gain = voice.gain * Math.max(0, level - step * i);
            out[i * 2] += (s[a * 2] + (s[a * 2 + 2] - s[a * 2]) * part) * gain;
            out[i * 2 + 1] += (s[a * 2 + 1] + (s[a * 2 + 3] - s[a * 2 + 1]) * part) * gain;
            voice.at += voice.rate;
        }
        return false;
    }
}
