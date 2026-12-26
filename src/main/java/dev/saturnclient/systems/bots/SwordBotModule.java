package dev.saturnclient.systems.bots;

import dev.saturnclient.settings.BooleanSetting;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

/** Steps in when the sword is charged, steps out of reach while it recharges. */
public final class SwordBotModule extends PvpBotModule {
    private final BooleanSetting crits = addSetting(new BooleanSetting("Crits", true));

    public SwordBotModule() {
        super("Sword Bot", "Duels with a sword: stays out of reach while recharging, sprint resets, crits and shield breaks.", false);
    }

    @Override
    protected void equip(Minecraft client, BotLoadout loadout, Player target) {
    }

    @Override
    protected boolean swings(Minecraft client) {
        return true;
    }

    @Override
    protected boolean crits() {
        return crits.get();
    }

    /** Always possible, so it is what Auto Bot falls back to. */
    @Override
    protected int suitability(Minecraft client) {
        return 40;
    }
}
