package dev.saturnclient.systems.modules.player;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.Targets;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Tells you when a player enters or leaves your render distance. */
public final class VisualRangeModule extends Module {
    /** Server bots give themselves away only after a moment, so a newcomer is announced after this many ticks. */
    private static final int SETTLE_TICKS = 5;
    private final BooleanSetting leave = addSetting(new BooleanSetting("Leave alerts", true));
    private final BooleanSetting ignoreFriends = addSetting(new BooleanSetting("Ignore friends", true));
    private final BooleanSetting ignoreBots = addSetting(new BooleanSetting("Ignore server bots", true));
    private final BooleanSetting sound = addSetting(new BooleanSetting("Sound", true));
    private final IntSetting quiet = addSetting(new IntSetting("Same player again after", 20, 0, 120) {
        @Override
        protected String formatValue(int value) {
            return value == 0 ? "Always" : value + "s";
        }
    });
    private final Map<UUID, String> seen = new HashMap<>();
    private final Map<UUID, Long> announced = new HashMap<>();
    private final Set<UUID> told = new HashSet<>();
    private ClientLevel level;

    public VisualRangeModule() {
        super("Visual Range", "Announces players entering or leaving your render distance, in chat and with a sound.", Category.PLAYER);
    }

    @Override
    protected void onDisable() {
        seen.clear();
        announced.clear();
        told.clear();
        level = null;
    }

    @Override
    public void tick(Minecraft client) {
        if (client.player == null || client.level == null) {
            seen.clear();
            return;
        }
        if (level != client.level) {
            // Changing world is not everybody leaving.
            level = client.level;
            seen.clear();
            told.clear();
        }
        Set<UUID> now = new HashSet<>();
        for (Player player : client.level.players()) {
            if (player == client.player || player.tickCount < SETTLE_TICKS
                    || ignoreFriends.get() && SaturnClient.FRIENDS.isFriend(player)
                    || ignoreBots.get() && Targets.bot(player)) {
                continue;
            }
            now.add(player.getUUID());
            if (seen.putIfAbsent(player.getUUID(), player.getScoreboardName()) == null && due(player.getUUID())) {
                chat(client, Component.literal(player.getScoreboardName()).withStyle(ChatFormatting.GREEN)
                        .append(Component.literal(" came into view, " + Math.round(client.player.distanceTo(player)) + " blocks away")
                                .withStyle(ChatFormatting.GRAY)));
                if (sound.get()) client.player.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 0.5f, 0.7f);
            }
        }
        seen.entrySet().removeIf(entry -> {
            if (now.contains(entry.getKey())) return false;
            if (told.remove(entry.getKey()) && leave.get()) {
                chat(client, Component.literal(entry.getValue()).withStyle(ChatFormatting.RED)
                        .append(Component.literal(" left your view").withStyle(ChatFormatting.GRAY)));
            }
            return true;
        });
    }

    /** Someone walking along the edge of your view must not fill the chat. */
    private boolean due(UUID id) {
        long now = System.nanoTime();
        Long last = announced.get(id);
        if (last != null && now - last < quiet.get() * 1_000_000_000L) return false;
        announced.put(id, now);
        told.add(id);
        return true;
    }

    private static void chat(Minecraft client, Component message) {
        client.player.sendSystemMessage(message);
    }
}
