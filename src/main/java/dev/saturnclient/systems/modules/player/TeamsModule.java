package dev.saturnclient.systems.modules.player;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.PlayerTeam;

/** Team detection used to spare teammates: name color, [tag] suffix, or scoreboard team. */
public final class TeamsModule extends Module {
    private final BooleanSetting colorCheck = addSetting(new BooleanSetting("Color check", true));
    private final BooleanSetting nameCheck = addSetting(new BooleanSetting("Name tag check", false));
    private final BooleanSetting scoreboardCheck = addSetting(new BooleanSetting("Scoreboard check", true));

    public TeamsModule() {
        super("Teams", "Detects teammates by name color, tag, or scoreboard team.", Category.PLAYER);
    }

    /**
     * True when {@code entity} is a player that should be spared because the
     * module is enabled and one of the active checks matches. Wired into
     * {@code Targets.attackable} / {@code AttackUtils.canAttack} so every
     * combat module respects teammates.
     */
    public boolean blocks(Entity entity) {
        return isEnabled() && isOnSameTeam(entity);
    }

    public boolean isOnSameTeam(Entity entity) {
        if (!(entity instanceof Player player) || MinecraftHolder.client().player == null) {
            return false;
        }
        Player self = MinecraftHolder.client().player;
        if (colorCheck.get()) {
            String playerName = player.getDisplayName().getString();
            String selfName = self.getDisplayName().getString();
            if (playerName.length() > 1 && selfName.length() > 1
                    && playerName.startsWith("\u00a7") && selfName.startsWith("\u00a7")
                    && playerName.charAt(1) == selfName.charAt(1)) {
                return true;
            }
        }
        if (nameCheck.get()) {
            String playerName = player.getDisplayName().getString();
            int bracket = playerName.lastIndexOf('[');
            if (bracket != -1 && self.getDisplayName().getString().endsWith(playerName.substring(bracket))) {
                return true;
            }
        }
        if (scoreboardCheck.get()) {
            var scoreboard = MinecraftHolder.client().level.getScoreboard();
            PlayerTeam playerTeam = scoreboard.getPlayersTeam(player.getScoreboardName());
            PlayerTeam selfTeam = scoreboard.getPlayersTeam(self.getScoreboardName());
            return playerTeam != null && playerTeam.equals(selfTeam);
        }
        return false;
    }

    private static final class MinecraftHolder {
        static net.minecraft.client.Minecraft client() {
            return net.minecraft.client.Minecraft.getInstance();
        }
    }
}
