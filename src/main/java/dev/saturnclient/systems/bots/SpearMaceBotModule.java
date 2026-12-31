package dev.saturnclient.systems.bots;

import dev.saturnclient.systems.bots.BotSupplies.Need;

import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;

import java.util.List;

/** Launches on wind charges, lunges onto the enemy with the spear in the air and smashes with the mace on the way down. */
public final class SpearMaceBotModule extends PvpBotModule {
    private static final List<Need> KIT = List.of(new Need("wind charges", stack -> stack.is(Items.WIND_CHARGE), 1, 4, 1, false));
    private static final double LUNGE_LAUNCH_RANGE = 11;
    private static final double LAUNCH_RANGE = 5;
    private static final int EMPTY = 12;
    private static final Playstyle AGGRESSIVE = Playstyle.of("Aggressive", "launches again and again so they never get to breathe.", Playstyle.Approach.EVASIVE);
    private static final Playstyle HIT_AND_RUN = Playstyle.of("Hit and run", "one smash, gets away, heals and comes back from range.", Playstyle.Approach.HIT_AND_RUN);
    private static final Playstyle OPPORTUNIST = Playstyle.of("Opportunist", "fights on the ground and launches when they eat, get hit or are low.", Playstyle.Approach.OPPORTUNIST);

    public SpearMaceBotModule() {
        super("Spear Mace Bot", "Mace smashes from wind charges.", true, AGGRESSIVE, HIT_AND_RUN, OPPORTUNIST);
    }

    @Override
    protected void equip(Minecraft client, BotLoadout loadout, Player target) {
        mace.lunging(true);
        mace.spearing(true);
    }

    @Override
    protected boolean swings(Minecraft client) {
        return true;
    }

    @Override
    protected void think(Minecraft client, Player target) {
        if (style() == OPPORTUNIST && !opening(target)) return;
        if (pearlCatch(client, target)) return;
        if (!canWindLaunch(client)) return;
        double distance = client.player.distanceTo(target);
        // With a lunge spear the flight itself covers the distance.
        double far = mace.canLunge(client) ? LUNGE_LAUNCH_RANGE : LAUNCH_RANGE;
        if (distance <= far && target.getY() - client.player.getY() < 3 && windLaunch(client)) note("launching with a wind charge");
    }

    @Override
    protected boolean staysFull() {
        return true;
    }

    /** Every lunge costs food, and without it there are no more lunges and no healing. */
    @Override
    protected String errand(Minecraft client) {
        return client.player.getFoodData().getFoodLevel() <= EMPTY && BotMeal.carried(client) ? "eat a steak" : null;
    }

    @Override
    protected List<Need> kit() {
        return KIT;
    }

    @Override
    protected int suitability(Minecraft client) {
        if (!BotInventory.owns(client, stack -> stack.is(Items.MACE)) || !BotInventory.owns(client, stack -> stack.is(Items.WIND_CHARGE))) return 0;
        return BotInventory.owns(client, stack -> stack.has(DataComponents.KINETIC_WEAPON)) ? 72 : 60;
    }

    @Override
    protected boolean fallsOnPurpose() {
        return true;
    }
}
