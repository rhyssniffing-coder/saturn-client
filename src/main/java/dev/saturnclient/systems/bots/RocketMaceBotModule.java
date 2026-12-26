package dev.saturnclient.systems.bots;

import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.bots.BotSupplies.Need;
import dev.saturnclient.systems.modules.combat.DiveMaceModule;
import dev.saturnclient.systems.modules.combat.KillauraModule;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;

import java.util.List;

/** Rocket dives through Saturn's DiveMace, with a ground fight for when the kit runs out. */
public final class RocketMaceBotModule extends PvpBotModule {
    private static final List<Need> KIT = List.of(
            new Need("flight armor", stack -> BotInventory.elytra(stack) || BotInventory.chestplate(stack), 1, 0, 0, false),
            new Need("rockets", stack -> stack.is(Items.FIREWORK_ROCKET), 1, 4, 1, false),
            new Need("wind charges", stack -> stack.is(Items.WIND_CHARGE), 1, 4, 1, false));
    private final IntSetting height = addSetting(new IntSetting("Dive height", 12, 5, 15));

    public RocketMaceBotModule() {
        super("Rocket Mace Bot", "Rocket-boosted elytra dives with a mace smash and re-equip; wind charge mace or sword without rockets.", true);
    }

    @Override
    protected void equip(Minecraft client, BotLoadout loadout, Player target) {
        boolean dives = canDive(client);
        loadout.set(DiveMaceModule.class, "Height", height.get());
        loadout.use(DiveMaceModule.class, dives);
        loadout.use(KillauraModule.class, dives && client.player.onGround() && !itemUse.busy());
    }

    /** Dives belong to DiveMace, everything else to the bot's own hits. */
    @Override
    protected boolean swings(Minecraft client) {
        return !canDive(client);
    }

    @Override
    protected void think(Minecraft client, Player target) {
        boolean dives = canDive(client);
        if (dives) note(client.player.isFallFlying() ? "flying the dive" : "taking off with a rocket");
        if (!dives && canWindLaunch(client) && client.player.distanceTo(target) <= 5 && windLaunch(client)) note("launching with a wind charge");
    }

    private boolean canDive(Minecraft client) {
        var player = client.player;
        if (!BotInventory.hotbar(client, Items.MACE) || !BotInventory.flightArmor(client)) return false;
        // Mid-air without rockets left, the dive still finishes with what is in flight.
        if (player.isFallFlying()) return true;
        boolean rockets = BotInventory.hotbar(client, Items.FIREWORK_ROCKET)
                || player.getOffhandItem().is(Items.FIREWORK_ROCKET);
        return rockets && (!player.onGround() || headroom());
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
