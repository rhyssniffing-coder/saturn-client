package dev.saturnclient.systems.modules.render;

import net.minecraft.world.entity.LivingEntity;
import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.client.Minecraft;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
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
    private final BooleanSetting killSound = addSetting(new BooleanSetting("Kill sound", true));
    private final BooleanSetting playersOnly = addSetting(new BooleanSetting("Players only", true));
    private final IntSetting volume = addSetting(new IntSetting("Volume", 60, 0, 100));

    private final List<KillWatch> watches = new ArrayList<>();

    private record KillWatch(int entityId, long at) {
    }

    public HitSoundsModule() {
        super("Hit Sounds", "Plays a sound on each hit and a chime when your target dies.", Category.RENDER);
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
            client.player.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, volume, 1.6f);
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
                client.player.playSound(SoundEvents.PLAYER_LEVELUP, vol, 1.25f);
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
