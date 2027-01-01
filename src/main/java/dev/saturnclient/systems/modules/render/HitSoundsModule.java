package dev.saturnclient.systems.modules.render;

import net.minecraft.world.entity.LivingEntity;
import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import net.minecraft.sounds.SoundEvent;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * Plays a click on every landed hit and a chime when a player you hit dies, so
 * you can keep your eyes on the fight instead of the health bars.
 */
public final class HitSoundsModule extends Module {
    private static final long KILL_WINDOW_MS = 2000;

    private final BooleanSetting hitSound = addSetting(new BooleanSetting("Hit sound", true));
    private final ModeSetting hitChoice = addSetting(new ModeSetting("Hit sound type", "Orb", "Orb", "Ping", "Click", "Bell", "Pling", "Crystal", "Bass"));
    private final IntSetting hitPitch = addSetting(new IntSetting("Hit pitch", 160, 50, 200) {
        @Override
        protected String formatValue(int value) {
            return String.format(java.util.Locale.ROOT, "%.2fx", value / 100.0);
        }
    });
    private final BooleanSetting critPitch = addSetting(new BooleanSetting("Higher on critical hits", true));
    private final BooleanSetting killSound = addSetting(new BooleanSetting("Kill sound", true));
    private final ModeSetting killChoice = addSetting(new ModeSetting("Kill sound type", "Level up", "Level up", "Totem", "Firework", "Thunder", "Bell"));
    private final BooleanSetting playersOnly = addSetting(new BooleanSetting("Players only", true));
    private final IntSetting volume = addSetting(new IntSetting("Volume", 60, 0, 100));

    private final List<KillWatch> watches = new ArrayList<>();

    private record KillWatch(int entityId, long at) {
    }

    private static SoundEvent hit(String choice) {
        return switch (choice) {
            case "Ping" -> SoundEvents.ARROW_HIT_PLAYER;
            case "Click" -> SoundEvents.UI_BUTTON_CLICK.value();
            case "Bell" -> SoundEvents.NOTE_BLOCK_BELL.value();
            case "Pling" -> SoundEvents.NOTE_BLOCK_PLING.value();
            case "Crystal" -> SoundEvents.AMETHYST_BLOCK_CHIME;
            case "Bass" -> SoundEvents.NOTE_BLOCK_BASS.value();
            default -> SoundEvents.EXPERIENCE_ORB_PICKUP;
        };
    }

    private static SoundEvent kill(String choice) {
        return switch (choice) {
            case "Totem" -> SoundEvents.TOTEM_USE;
            case "Firework" -> SoundEvents.FIREWORK_ROCKET_BLAST;
            case "Thunder" -> SoundEvents.LIGHTNING_BOLT_THUNDER;
            case "Bell" -> SoundEvents.BELL_BLOCK;
            default -> SoundEvents.PLAYER_LEVELUP;
        };
    }

    /** As vanilla decides it: a strong hit while falling, not sprinting and with nothing in the way. */
    private static boolean critical(net.minecraft.client.player.LocalPlayer player) {
        return player.fallDistance > 0 && !player.onGround() && !player.onClimbable() && !player.isInWater()
                && !player.isPassenger() && !player.isSprinting() && !player.hasEffect(net.minecraft.world.effect.MobEffects.BLINDNESS);
    }

    public HitSoundsModule() {
        super("Hit Sounds", "Plays a sound of your choice on each hit and another one when your target dies.", Category.RENDER);
        hitChoice.visibleWhen(hitSound::get);
        hitPitch.visibleWhen(hitSound::get);
        critPitch.visibleWhen(hitSound::get);
        killChoice.visibleWhen(killSound::get);
    }

    @EventHandler
    private void onAttack(AttackEvent event) {
        if (!isEnabled() || client(event) == null) return;
        var client = event.client();
        var entity = client.level == null ? null : client.level.getEntity(event.entityId());
        if (entity == null || !entity.isAlive()) return;
        if (playersOnly.get() && !(entity instanceof Player)) return;
        float volume = this.volume.get() / 100f;
        if (hitSound.get() && client.player != null) {
            float pitch = hitPitch.get() / 100f;
            if (critPitch.get() && critical(client.player)) pitch *= 1.25f;
            client.player.playSound(hit(hitChoice.get()), volume, Math.clamp(pitch, 0.5f, 2));
        }
        if (killSound.get() && entity instanceof LivingEntity) {
            // One watch per target, or a combo would ring once for every hit.
            watches.removeIf(watch -> watch.entityId() == entity.getId());
            watches.add(new KillWatch(entity.getId(), System.currentTimeMillis()));
        }
    }

    @Override
    public void tick(Minecraft client) {
        if (watches.isEmpty() || client.level == null) {
            watches.clear();
            return;
        }
        long now = System.currentTimeMillis();
        float vol = volume.get() / 100f;
        List<KillWatch> remaining = new ArrayList<>();
        for (KillWatch watch : watches) {
            if (now - watch.at() > KILL_WINDOW_MS) continue;
            var entity = client.level.getEntity(watch.entityId());
            if (!(entity instanceof LivingEntity target)) continue; // left view, not killed
            boolean died = target.isDeadOrDying();
            if (died && killSound.get() && client.player != null) {
                client.player.playSound(kill(killChoice.get()), vol, killChoice.get().equals("Level up") ? 1.25f : 1);
            } else if (!died) {
                remaining.add(watch);
            }
        }
        watches.clear();
        watches.addAll(remaining);
    }

    private static Minecraft client(AttackEvent event) {
        return event.client();
    }
}
