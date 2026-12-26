package dev.saturnclient.systems.modules.player;

import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.settings.BooleanSetting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Tells you when a player enters or leaves your render distance. */
public final class VisualRangeModule extends Module {
    private final BooleanSetting leave = addSetting(new BooleanSetting("Leave alerts", true));
    private final BooleanSetting ignoreFriends = addSetting(new BooleanSetting("Ignore friends", true));
    private final Map<UUID, String> seen = new HashMap<>();

    public VisualRangeModule() {
        super("Visual Range", "Announces players entering or leaving your render distance.", Category.PLAYER);
    }

    @Override
    protected void onDisable() {
        seen.clear();
    }

    @Override
    public void tick(Minecraft client) {
        if (client.player == null || client.level == null) {
            seen.clear();
            return;
        }
        Set<UUID> now = new HashSet<>();
        for (Player player : client.level.players()) {
            if (player == client.player || (ignoreFriends.get() && SaturnHolder.friends().isFriend(player))) {
                continue;
            }
            now.add(player.getUUID());
            if (seen.putIfAbsent(player.getUUID(), player.getScoreboardName()) == null) {
                chat(client, "\u00a7a[VisualRange]\u00a77 " + player.getScoreboardName()
                        + " entered (" + Math.round(client.player.distanceTo(player)) + "m)");
            }
        }
        seen.keySet().removeIf(uuid -> {
            if (now.contains(uuid)) {
                return false;
            }
            if (leave.get()) {
                chat(client, "\u00a7c[VisualRange]\u00a77 " + seen.get(uuid) + " left");
            }
            return true;
        });
    }

    private static void chat(Minecraft client, String message) {
        if (client.player != null) {
            client.player.sendSystemMessage(Component.literal(message));
        }
    }

    private static final class SaturnHolder {
        static dev.saturnclient.systems.friends.Friends friends() {
            return dev.saturnclient.SaturnClient.FRIENDS;
        }
    }
}
