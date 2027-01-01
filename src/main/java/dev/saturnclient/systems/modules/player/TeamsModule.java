package dev.saturnclient.systems.modules.player;

import net.minecraft.network.chat.TextColor;
import net.minecraft.network.chat.FormattedText;
import net.minecraft.network.chat.Style;
import net.minecraft.ChatFormatting;
import java.util.Optional;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.PlayerTeam;

/** Team detection used to spare teammates: name color, [tag] suffix, or scoreboard team. */
public final class TeamsModule extends Module {
    private static final int NO_COLOR = -1;

    private final BooleanSetting colorCheck = addSetting(new BooleanSetting("Color check", true));
    private final BooleanSetting nameCheck = addSetting(new BooleanSetting("Name tag check", false));
    private final BooleanSetting scoreboardCheck = addSetting(new BooleanSetting("Scoreboard check", true));

    public TeamsModule() {
        super("Teams", "Spots teammates by name color, tag or scoreboard team, so combat modules leave them alone.", Category.COMBAT);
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
            int color = nameColor(player);
            if (color != NO_COLOR && color == nameColor(self)) {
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

    /**
    * Color the player's own name is drawn in, from text styles or old section-sign codes. White and
    * gray are what servers without teams use for everybody, so they never count as a team color.
    */
    private static int nameColor(Player player) {
        String name = player.getScoreboardName();
        int[] found = {NO_COLOR};
        int[] legacy = {NO_COLOR};
        player.getDisplayName().visitWithoutResult((style, text) -> {
            int color = style.getColor() == null ? legacy[0] : style.getColor().getValue();
            int start = text.indexOf(name);
            int end = start < 0 ? text.length() : start;
            for (int i = 0; i + 1 < end; i++) {
                if (text.charAt(i) != '\u00a7') continue;
                var format = ChatFormatting.getByCode(text.charAt(i + 1));
                var parsed = format == null ? null : TextColor.fromLegacyFormat(format);
                if (parsed != null) color = legacy[0] = parsed.getValue();
                else if (format == ChatFormatting.RESET) color = legacy[0] = NO_COLOR;
            }
            if (start < 0) return Optional.empty();
            found[0] = color;
            return FormattedText.STOP_ITERATION;
        }, Style.EMPTY);
        int color = found[0];
        return color == 0xFFFFFF || color == 0xAAAAAA || color == 0x555555 ? NO_COLOR : color;
    }

    private static final class MinecraftHolder {
        static net.minecraft.client.Minecraft client() {
            return net.minecraft.client.Minecraft.getInstance();
        }
    }
}
