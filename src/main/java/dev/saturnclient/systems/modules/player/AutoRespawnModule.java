package dev.saturnclient.systems.modules.player;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.SecondsSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.DeathScreen;
import net.minecraft.network.chat.Component;

/** Presses Respawn for you. */
public final class AutoRespawnModule extends Module {
    private final SecondsSetting delay = addSetting(new SecondsSetting("Delay", 2, 100));
    private final BooleanSetting tellPlace = addSetting(new BooleanSetting("Tell where you died", true));
    private long diedAt;
    private boolean asked;

    public AutoRespawnModule() {
        super("Auto Respawn", "Respawns you after a death and writes down where you died.", Category.PLAYER);
    }

    @Override
    protected void onEnable() {
        diedAt = 0;
        asked = false;
    }

    @Override
    public void tick(Minecraft client) {
        var player = client.player;
        if (player == null || !(client.gui.screen() instanceof DeathScreen) || !player.isDeadOrDying()) {
            diedAt = 0;
            asked = false;
            return;
        }
        long now = System.nanoTime();
        if (diedAt == 0) {
            diedAt = now;
            if (tellPlace.get()) {
                // The message is only for you; nothing is sent to the server.
                player.sendSystemMessage(Component.literal("You died at " + player.getBlockX() + " " + player.getBlockY()
                        + " " + player.getBlockZ()).withStyle(net.minecraft.ChatFormatting.GRAY));
            }
        }
        // In hardcore the same request would leave you watching, so that stays your own choice.
        if (asked || client.level.getLevelData().isHardcore() || (now - diedAt) / 1.0e9 < delay.seconds()) return;
        asked = true;
        player.respawn();
    }
}
