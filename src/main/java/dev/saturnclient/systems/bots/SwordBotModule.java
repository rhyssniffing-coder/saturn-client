package dev.saturnclient.systems.bots;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;

/** Sword duels. */
public final class SwordBotModule extends PvpBotModule {
    private static final Playstyle EVASIVE = Playstyle.of("Evasive", "in for a hit, then out of their reach until the next one.", Playstyle.Approach.EVASIVE);
    private static final Playstyle AGGRESSIVE = Playstyle.of("Aggressive", "always on them, trades hits and turns combos into crits.", Playstyle.Approach.AGGRESSIVE);
    private static final Playstyle PATIENT = Playstyle.of("Patient", "lets them come to it, answers hits with crits and does not chase.", Playstyle.Approach.PATIENT);

    public SwordBotModule() {
        super("Sword Bot", "Sword duels.", false, EVASIVE, AGGRESSIVE, PATIENT);
    }

    @Override
    protected void equip(Minecraft client, BotLoadout loadout, Player target) {
    }

    @Override
    protected boolean swings(Minecraft client) {
        return true;
    }

    /** Always possible, so it is what Auto Bot falls back to. */
    @Override
    protected int suitability(Minecraft client) {
        return 40;
    }
}
