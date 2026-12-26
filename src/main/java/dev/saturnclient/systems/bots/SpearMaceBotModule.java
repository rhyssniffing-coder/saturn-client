package dev.saturnclient.systems.bots;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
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
    private final BooleanSetting windLaunch = addSetting(new BooleanSetting("Wind charge launch", true));
    private final IntSetting launchRange = addSetting(new IntSetting("Launch range", 5, 2, 10));
    private final BooleanSetting spear = addSetting(new BooleanSetting("Spear lunge", true));

    public SpearMaceBotModule() {
        super("Spear Mace Bot", "Launches with wind charges, lunges over with the spear, smashes with the mace; sword in between.", true);
        launchRange.visibleWhen(windLaunch::get);
    }

    @Override
    protected void equip(Minecraft client, BotLoadout loadout, Player target) {
        mace.lunging(spear.get());
    }

    @Override
    protected boolean swings(Minecraft client) {
        return true;
    }

    @Override
    protected void think(Minecraft client, Player target) {
        if (!windLaunch.get() || !canWindLaunch(client)) return;
        double distance = client.player.distanceTo(target);
        // With a lunge spear the flight itself covers the distance.
        double far = mace.canLunge(client) ? LUNGE_LAUNCH_RANGE : launchRange.get();
        if (distance <= far && target.getY() - client.player.getY() < 3 && windLaunch(client)) note("launching with a wind charge");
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
