package dev.saturnclient.systems.bots;

import dev.saturnclient.systems.bots.BotSupplies.Need;
import dev.saturnclient.systems.modules.combat.DiveMaceModule;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;

import java.util.List;

/** Rocket dives through Saturn's DiveMace, with a ground fight for when the kit runs out. */
public final class RocketMaceBotModule extends PvpBotModule {
    private static final List<Need> KIT = List.of(
            new Need("flight armor", stack -> BotInventory.elytra(stack) || BotInventory.chestplate(stack), 1, 0, 0, false),
            new Need("rockets", stack -> stack.is(Items.FIREWORK_ROCKET), 1, 4, 1, false),
            new Need("wind charges", stack -> stack.is(Items.WIND_CHARGE), 1, 4, 1, false));
    /** The pearl is in the air for about this long. */
    private static final int CATCH_TICKS = 18;
    private static final int DROP_TICKS = 80;
    private static final Playstyle AGGRESSIVE = Playstyle.of("Aggressive", "low, fast dives without a break.", Playstyle.Approach.AGGRESSIVE);
    private static final Playstyle HIT_AND_RUN = Playstyle.of("Hit and run", "one high dive, gets away and comes back for the next.", Playstyle.Approach.HIT_AND_RUN);
    private static final Playstyle OPPORTUNIST = Playstyle.of("Opportunist", "fights on the ground and dives when they eat, get hit or are low.", Playstyle.Approach.OPPORTUNIST);
    private static final int TAKEOFF_TICKS = 40;
    private static final int DRESS_TICKS = 6;
    /** Taking off takes half a second without armor: out of their reach, or while they still fly back from a hit. */
    private static final double TAKEOFF_DISTANCE = 5;
    private static final int JUST_HIT = 5;
    private static final int TAKEOFF_PATIENCE = 50;

    private int cleared;
    private int caughtAt;
    private int dressReady;
    private int groundedSince;

    public RocketMaceBotModule() {
        super("Rocket Mace Bot", "Elytra dives with rockets.", true, AGGRESSIVE, HIT_AND_RUN, OPPORTUNIST);
    }

    @Override
    protected void started(Minecraft client) {
        caughtAt = client.player.tickCount - DROP_TICKS;
        cleared = client.player.tickCount - TAKEOFF_TICKS;
        dressReady = 0;
        groundedSince = client.player.tickCount;
    }

    @Override
    protected void equip(Minecraft client, BotLoadout loadout, Player target) {
        if (!client.player.onGround() || groundedSince > client.player.tickCount) groundedSince = client.player.tickCount;
        boolean dives = canDive(client);
        loadout.set(DiveMaceModule.class, "Height", style() == HIT_AND_RUN ? 15 : 12);
        loadout.use(DiveMaceModule.class, dives);
        // An elytra protects from nothing, so it comes off for every fight on foot.
        int now = client.player.tickCount;
        if (!dives && client.player.onGround() && BotInventory.wearingElytra(client) && target != null
                && (now >= dressReady || now < dressReady - DRESS_TICKS)) {
            dressReady = now + DRESS_TICKS;
            BotInventory.wear(client, BotInventory::chestplate);
        }
    }

    /** A sword hit on the way down takes the damage out of the smash, so nothing else may swing during a dive. */
    @Override
    protected boolean hitsAlone(Minecraft client) {
        return true;
    }

    /** Dives belong to DiveMace, everything else to the bot's own hits. */
    @Override
    protected boolean swings(Minecraft client) {
        return !canDive(client);
    }

    @Override
    protected void think(Minecraft client, Player target) {
        boolean caught = style() != AGGRESSIVE && clear(client, target) && pearlCatch(client, target);
        if (caught) caughtAt = client.player.tickCount;
        if (caught || falling(client)) return;
        boolean dives = canDive(client);
        if (dives) note(client.player.isFallFlying() ? "flying the dive" : "taking off with a rocket");
        if (!dives && canWindLaunch(client) && client.player.distanceTo(target) <= 5 && windLaunch(client)) note("launching with a wind charge");
    }

    /** From the pearl catch until the bot is back on the ground: that dive needs no rockets. */
    private boolean falling(Minecraft client) {
        int age = client.player.tickCount - caughtAt;
        return age >= 0 && (age < CATCH_TICKS || age < DROP_TICKS && !client.player.onGround());
    }

    /** Whether the playstyle wants a dive now. Once it does, there is time to get off the ground. */
    private boolean clear(Minecraft client, Player target) {
        int now = client.player.tickCount;
        if (style() == HIT_AND_RUN && client.player.onGround() && retreating()) return false;
        if (style() != OPPORTUNIST || now - cleared < TAKEOFF_TICKS) return true;
        if (!opening(target)) return false;
        cleared = now;
        return true;
    }

    @Override
    protected boolean fliesIn(Minecraft client) {
        return canDive(client);
    }

    private boolean canDive(Minecraft client) {
        var player = client.player;
        if (falling(client) || itemUse.steady()) return false;
        if (!BotInventory.hotbar(client, Items.MACE) || !BotInventory.flightArmor(client)) return false;
        // Mid-air without rockets left, the dive still finishes with what is in flight.
        if (player.isFallFlying()) return true;
        if (target() == null || !clear(client, target())) return false;
        boolean rockets = BotInventory.hotbar(client, Items.FIREWORK_ROCKET)
                || player.getOffhandItem().is(Items.FIREWORK_ROCKET);
        return rockets && (!player.onGround() || headroom() && takesOff(player, target()));
    }

    /** Whether this is a moment in which the enemy cannot hit the bot out of its takeoff. */
    private boolean takesOff(LocalPlayer player, Player target) {
        if (BotMelee.gap(player, target) > TAKEOFF_DISTANCE || target.hurtTime >= JUST_HIT && hitLately(player) || BotMelee.open(target)) return true;
        return player.tickCount - groundedSince > TAKEOFF_PATIENCE;
    }

    private boolean hitLately(LocalPlayer player) {
        return melee.sinceHit(player) <= JUST_HIT + 2;
    }

    @Override
    protected List<Need> kit() {
        return KIT;
    }

    @Override
    protected int suitability(Minecraft client) {
        return BotInventory.owns(client, stack -> stack.is(Items.MACE)) && BotInventory.flightArmor(client)
                && (BotInventory.owns(client, stack -> stack.is(Items.FIREWORK_ROCKET)) || client.player.getOffhandItem().is(Items.FIREWORK_ROCKET))
                && BotInventory.openSky(client) ? 90 : 0;
    }

    @Override
    protected boolean fallsOnPurpose() {
        return true;
    }
}
