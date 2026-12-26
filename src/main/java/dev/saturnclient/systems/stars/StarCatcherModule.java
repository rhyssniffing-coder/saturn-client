package dev.saturnclient.systems.stars;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.gui.screens.BotTutorial;
import dev.saturnclient.gui.screens.LeaderboardScreen;
import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.PercentSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.client.CinematicMenuModule;
import dev.saturnclient.systems.modules.client.ClickGuiModule;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;

/** Settings of the shooting star game; the game itself runs on the title screen. */
public final class StarCatcherModule extends Module {
    private final BooleanSetting music = addSetting(new BooleanSetting("Music", true));
    private final PercentSetting volume = addSetting(new PercentSetting("Volume", 80));

    public StarCatcherModule() {
        super("Star Catcher", "Click the shooting stars on the title screen to earn points and unlock the bots. Long streaks multiply your points.",
                Category.CLIENT);
        addSetting(new ActionSetting("Play", StarCatcherModule::openTitleScreen));
        addSetting(new ActionSetting("Leaderboard", LeaderboardScreen::open));
        addSetting(new ActionSetting("Watch the tutorial", BotTutorial::start));
        setEnabled(true);
    }

    public static StarCatcherModule shared() {
        return SaturnClient.MODULES.get(StarCatcherModule.class);
    }

    /** 0..1. */
    public float volume() {
        return volume.get() / 100f;
    }

    public boolean music() {
        return music.get();
    }

    /** Makes sure the stars are there and closes the menu. In a world the player has to leave first. */
    public static void openTitleScreen() {
        Minecraft client = Minecraft.getInstance();
        shared().setEnabled(true);
        SaturnClient.MODULES.get(CinematicMenuModule.class).showStars();
        if (client.level == null) {
            client.gui.setScreen(new TitleScreen());
            return;
        }
        SaturnClient.MODULES.get(ClickGuiModule.class).setEnabled(false);
        client.player.sendSystemMessage(Component.literal("Star Catcher runs on the title screen. Leave this world to play.")
                .withStyle(ChatFormatting.YELLOW));
    }
}
