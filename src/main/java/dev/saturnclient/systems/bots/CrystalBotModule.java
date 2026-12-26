package dev.saturnclient.systems.bots;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.HeartsSetting;
import dev.saturnclient.systems.bots.BotSupplies.Need;
import dev.saturnclient.systems.modules.combat.AnchorAuraModule;
import dev.saturnclient.systems.modules.combat.CrystalAuraModule;
import dev.saturnclient.systems.modules.combat.SafeAnchorModule;

import net.minecraft.client.Minecraft;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Crystals and anchors with a self-damage budget that shrinks with health; falls back to the sword. */
public final class CrystalBotModule extends PvpBotModule {
    private static final int HEALTH_RESERVE = 4;
    private static final int STAND_TICKS = 10;
    private static final List<Need> KIT = List.of(
            new Need("crystals", stack -> stack.is(Items.END_CRYSTAL), 1, 8, 2, false),
            new Need("obsidian", stack -> stack.is(Items.OBSIDIAN), 1, 8, 1, false),
            new Need("anchors", stack -> stack.is(Items.RESPAWN_ANCHOR), 1, 2, 1, false),
            new Need("glowstone", stack -> stack.is(Items.GLOWSTONE), 1, 4, 1, false));
    private final HeartsSetting selfDamage = addSetting(new HeartsSetting("Self damage limit", 8, 0, 20));
    private final BooleanSetting anchors = addSetting(new BooleanSetting("Use anchors", true));
    private final BooleanSetting safeAnchors = addSetting(new BooleanSetting("Shield anchors", true));

    private final BooleanSetting positioning = addSetting(new BooleanSetting("Pick best position", true));

    private Vec3 stand;
    private int standPlanned;

    public CrystalBotModule() {
        super("Crystal Bot", "Crystal PvP with crystals, anchors, a health-based self damage limit and a sword fallback.", true);
        safeAnchors.visibleWhen(anchors::get);
    }

    @Override
    protected void started(Minecraft client) {
        stand = null;
        standPlanned = client.player.tickCount - STAND_TICKS;
    }

    @Override
    protected List<Need> kit() {
        return KIT;
    }

    @Override
    protected int suitability(Minecraft client) {
        boolean crystals = BotInventory.owns(client, stack -> stack.is(Items.END_CRYSTAL))
                && BotInventory.owns(client, stack -> stack.is(Items.OBSIDIAN));
        boolean anchorKit = anchors.get() && anchorsExplode(client) && BotInventory.owns(client, stack -> stack.is(Items.RESPAWN_ANCHOR))
                && BotInventory.owns(client, stack -> stack.is(Items.GLOWSTONE));
        return crystals ? 80 : anchorKit ? 75 : 0;
    }

    /** Stands where the next crystal hurts the target most and the player least. */
    @Override
    protected Vec3 standPoint(Minecraft client, Player target) {
        if (!positioning.get() || !BotInventory.hotbar(client, Items.END_CRYSTAL)) return null;
        if (client.player.tickCount - standPlanned >= STAND_TICKS) {
            standPlanned = client.player.tickCount;
            stand = CrystalStand.find(client, target);
        }
        if (stand != null) note("standing where crystals hit them harder than me");
        return stand;
    }

    @Override
    protected void equip(Minecraft client, BotLoadout loadout, Player target) {
        int budget = budget(client);
        boolean crystals = BotInventory.hotbar(client, Items.END_CRYSTAL);
        boolean anchorKit = anchorKit(client);
        loadout.set(CrystalAuraModule.class, "Max self damage", budget);
        loadout.set(AnchorAuraModule.class, "Max self damage", budget);
        loadout.use(CrystalAuraModule.class, crystals);
        loadout.use(AnchorAuraModule.class, anchorKit);
        loadout.use(SafeAnchorModule.class, anchorKit && safeAnchors.get());
    }

    /** The sword takes over once the hotbar has nothing left that explodes. */
    @Override
    protected boolean swings(Minecraft client) {
        return !BotInventory.hotbar(client, Items.END_CRYSTAL) && !anchorKit(client);
    }

    @Override
    protected boolean hitsAlone(Minecraft client) {
        return true;
    }

    private boolean anchorKit(Minecraft client) {
        return anchors.get() && anchorsExplode(client) && BotInventory.hotbar(client, Items.RESPAWN_ANCHOR)
                && BotInventory.hotbar(client, Items.GLOWSTONE);
    }

    /** Never spends the last hearts on a blast unless a totem is ready to catch it. */
    private int budget(Minecraft client) {
        if (client.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) return selfDamage.get();
        return Math.clamp((int) health() - HEALTH_RESERVE, 0, selfDamage.get());
    }

    private static boolean anchorsExplode(Minecraft client) {
        return !client.level.environmentAttributes()
                .getValue(EnvironmentAttributes.RESPAWN_ANCHOR_WORKS, client.player.blockPosition());
    }

    @Override
    protected double spacing(Minecraft client, Player target) {
        return BotInventory.hotbar(client, Items.END_CRYSTAL) || BotInventory.hotbar(client, Items.RESPAWN_ANCHOR) ? 4 : 2.7;
    }
}
