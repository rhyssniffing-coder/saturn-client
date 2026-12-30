package dev.saturnclient.systems.bots;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.mixin.LocalPlayerInputAccess;
import dev.saturnclient.systems.bots.BotSupplies.Need;
import dev.saturnclient.utils.projectile.WeaponShot;
import dev.saturnclient.utils.rotation.Rotation;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Wind-charge takeoff, a planned glide without rockets, then a chestplate swap above the target. */
public final class ElytraMaceBotModule extends PvpBotModule {
    private static final int ROTATION_PRIORITY = 6;
    private static final int SWAP_COOLDOWN = 6;
    /** Closer than this a jump in the chestplate reaches the enemy too. */
    private static final double FLIGHT_DISTANCE = 6;
    private static final int PLAN_TICKS = 3;
    private static final double WALL_MARGIN = 0.4;
    private static final List<Need> KIT = List.of(
            new Need("flight armor", stack -> BotInventory.elytra(stack) || BotInventory.chestplate(stack), 1, 0, 0, false),
            new Need("wind charges", stack -> stack.is(Items.WIND_CHARGE), 1, 4, 1, false));
    private static final double GLIDE_HEIGHT = 2;
    private static final int DIVE_ANGLE = 40;
    private static final int PULL_ANGLE = 25;
    private static final Playstyle AGGRESSIVE = Playstyle.of("Aggressive", "short hops on top of them, one after the other.", Playstyle.Approach.AGGRESSIVE);
    private static final Playstyle HIT_AND_RUN = Playstyle.of("Hit and run", "one dive, gets away on foot and flies back in from range.", Playstyle.Approach.HIT_AND_RUN);
    private static final Playstyle OPPORTUNIST = Playstyle.of("Opportunist", "fights on the ground and takes off when they eat, get hit or are low.", Playstyle.Approach.OPPORTUNIST);

    private GlidePlanner.Plan plan;
    private int planned;
    private int swapReady;
    private boolean deploy;
    private boolean startedInChestplate;

    public ElytraMaceBotModule() {
        super("Elytra Mace Bot", "Elytra mace without rockets.", true, AGGRESSIVE, HIT_AND_RUN, OPPORTUNIST);
    }

    @Override
    protected void started(Minecraft client) {
        plan = null;
        swapReady = 0;
        deploy = false;
        startedInChestplate = !BotInventory.wearingElytra(client);
    }

    @Override
    protected void stopped(Minecraft client) {
        if (startedInChestplate && BotInventory.wearingElytra(client) && !client.player.isFallFlying()) {
            BotInventory.wear(client, BotInventory::chestplate);
        }
    }

    @Override
    protected void equip(Minecraft client, BotLoadout loadout, Player target) {
        deploy = false;
        // An elytra protects from nothing, so it comes off for every fight on foot.
        if (client.player.onGround() && BotInventory.wearingElytra(client) && target != null
                && (client.player.distanceTo(target) < FLIGHT_DISTANCE || retreating())) swap(client, false);
    }

    @Override
    protected boolean swings(Minecraft client) {
        return true;
    }

    @Override
    protected void think(Minecraft client, Player target) {
        var player = client.player;
        Vec3 offset = target.position().subtract(player.position());
        double horizontal = offset.horizontalDistance();
        double above = -offset.y;
        if (player.isFallFlying()) {
            glide(client, target, horizontal, above);
            return;
        }
        plan = null;
        if (player.onGround() && style() == OPPORTUNIST && !opening(target)) return;
        if (player.onGround() && style() != AGGRESSIVE && pearlCatch(client, target)) return;
        if (player.onGround()) {
            takeOff(client, horizontal);
            return;
        }
        double rise = player.getDeltaMovement().y;
        boolean aligned = horizontal <= releaseRadius(client) && rise <= 0;
        if (aligned && above >= 1) {
            // Falling onto the target: the smash needs the elytra off.
            note("dropping onto the target");
            if (BotInventory.wearingElytra(client)) swap(client, false);
        } else if (above >= GLIDE_HEIGHT && horizontal > Math.max(FLIGHT_DISTANCE, releaseRadius(client)) && BotInventory.flightArmor(client)) {
            if (!BotInventory.wearingElytra(client)) swap(client, true);
            else deploy = rise < 0.1;
        }
    }

    private void takeOff(Minecraft client, double horizontal) {
        if (horizontal > (style() == HIT_AND_RUN ? 24 : style() == AGGRESSIVE ? 8 : 16) || !canWindLaunch(client)) return;
        if (!BotInventory.wearingElytra(client) && horizontal > Math.max(FLIGHT_DISTANCE, releaseRadius(client))
                && BotInventory.flightArmor(client)) {
            swap(client, true);
            return;
        }
        if (windLaunch(client)) note("taking off with a wind charge");
    }

    private void glide(Minecraft client, Player target, double horizontal, double above) {
        var player = client.player;
        if (horizontal <= releaseRadius(client) && above >= dropHeight() && swap(client, false)) return;
        int age = player.tickCount - planned;
        if (plan == null || age < 0 || age >= PLAN_TICKS) {
            planned = player.tickCount;
            Vec3 position = player.position();
            Vec3 speed = player.getDeltaMovement();
            Vec3 enemy = target.position();
            Vec3 motion = WeaponShot.motion(target);
            var cursor = new BlockPos.MutableBlockPos();
            plan = GlidePlanner.plan(new GlidePlanner.Flight(position.x, position.y, position.z, speed.x, speed.y, speed.z),
                    new GlidePlanner.Goal(enemy.x, enemy.y, enemy.z, motion.x, motion.z, dropHeight()), -PULL_ANGLE, DIVE_ANGLE,
                    (x, y, z) -> {
                        for (int corner = 0; corner < 4; corner++) {
                            cursor.set(Mth.floor(x + (corner % 2 == 0 ? -WALL_MARGIN : WALL_MARGIN)), Mth.floor(y + 0.3),
                                    Mth.floor(z + (corner < 2 ? -WALL_MARGIN : WALL_MARGIN)));
                            if (BotNavigator.harmful(client.level.getBlockState(cursor)) || !BotNavigator.empty(client.level, cursor)) return true;
                        }
                        return false;
                    });
        }
        note(plan.crashes() ? "no clear way, gliding as long as possible" : plan.arrives() ? "gliding in for the smash"
                : plan.pitch() < 0 ? "gaining height" : "building speed");
        SaturnClient.ROTATIONS.requestSilent(new Rotation(Mth.wrapDegrees(plan.yaw()), plan.pitch()), 25, ROTATION_PRIORITY);
    }

    private int dropHeight() {
        return style() == HIT_AND_RUN ? 5 : style() == AGGRESSIVE ? 2 : 3;
    }

    /** Start the drop early enough that the remaining glide speed carries the player onto the target. */
    private static double releaseRadius(Minecraft client) {
        return GlidePlanner.releaseRadius(client.player.getDeltaMovement().horizontalDistance());
    }

    private boolean swap(Minecraft client, boolean elytra) {
        if (client.player.tickCount < swapReady) return false;
        swapReady = client.player.tickCount + SWAP_COOLDOWN;
        return elytra ? BotInventory.wear(client, BotInventory::elytra) : BotInventory.wear(client, BotInventory::chestplate);
    }

    /** Gliding starts on a fresh jump press, so the key is only pressed when the last sent input had it released. */
    @Override
    protected boolean extraJump(Minecraft client) {
        return deploy && !((LocalPlayerInputAccess) client.player).saturn$lastSentInput().jump();
    }

    @Override
    protected List<Need> kit() {
        return KIT;
    }

    @Override
    protected int suitability(Minecraft client) {
        return BotInventory.owns(client, stack -> stack.is(Items.MACE)) && BotInventory.owns(client, stack -> stack.is(Items.WIND_CHARGE))
                && BotInventory.flightArmor(client) && BotInventory.openSky(client) ? 70 : 0;
    }

    @Override
    protected boolean fallsOnPurpose() {
        return true;
    }
}
