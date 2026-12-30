package dev.saturnclient.systems.bots;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.bots.BotSupplies.Need;
import dev.saturnclient.systems.modules.combat.AnchorAuraModule;
import dev.saturnclient.systems.modules.combat.CrystalAuraModule;
import dev.saturnclient.systems.modules.combat.SafeAnchorModule;
import dev.saturnclient.utils.combat.MeleeWeapons;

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
    /** Away from crystals this long means the sword has been in the hand long enough to be charged. */
    private static final int APPROACH_TICKS = 13;
    private static final int KNOCK_TICKS = 30;
    /** With the enemy in reach and nowhere to put a crystal for this long, the sword makes the room. */
    private static final int STALL_TICKS = 8;
    private static final double KNOCK_RANGE = 5;
    private static final List<Need> KIT = List.of(
            new Need("crystals", stack -> stack.is(Items.END_CRYSTAL), 1, 8, 2, false),
            new Need("obsidian", stack -> stack.is(Items.OBSIDIAN), 1, 8, 1, false),
            new Need("anchors", stack -> stack.is(Items.RESPAWN_ANCHOR), 1, 2, 1, false),
            new Need("glowstone", stack -> stack.is(Items.GLOWSTONE), 1, 4, 1, false));
    private static final Playstyle TACTICAL = Playstyle.of("Tactical", "picks its spots, opens with a knock-up and regroups when totems run low.", Playstyle.Approach.EVASIVE);
    private static final Playstyle AGGRESSIVE = Playstyle.of("Aggressive", "constant pressure, trades its own health and totems for theirs.", Playstyle.Approach.AGGRESSIVE);
    private static final Playstyle DEFENSIVE = new Playstyle("Defensive", "keeps more distance, takes no risky blasts and saves its totems.", Playstyle.Approach.DEFENSIVE, 12, 15, 80, 4);
    /** Without a totem left to refill, the next pop is the last one. */
    private static final int LAST_TOTEM_RETREAT = 14;

    private Vec3 stand;
    private int nearAt;
    private int blastAt;
    private int knockSince = -1;
    private int standPlanned;

    public CrystalBotModule() {
        super("Crystal Bot", "Crystals and anchors.", true, DEFENSIVE, TACTICAL, AGGRESSIVE);
    }

    @Override
    protected void started(Minecraft client) {
        stand = null;
        standPlanned = client.player.tickCount - STAND_TICKS;
        nearAt = blastAt = client.player.tickCount;
        knockSince = -1;
    }

    @Override
    protected List<Need> kit() {
        return KIT;
    }

    @Override
    protected int suitability(Minecraft client) {
        boolean crystals = BotInventory.owns(client, stack -> stack.is(Items.END_CRYSTAL))
                && BotInventory.owns(client, stack -> stack.is(Items.OBSIDIAN));
        boolean anchorKit = anchorsExplode(client) && BotInventory.owns(client, stack -> stack.is(Items.RESPAWN_ANCHOR))
                && BotInventory.owns(client, stack -> stack.is(Items.GLOWSTONE));
        return crystals ? 80 : anchorKit ? 75 : 0;
    }

    /** Stands where the next crystal hurts the target most and the player least. */
    @Override
    protected Vec3 standPoint(Minecraft client, Player target) {
        if (knockSince >= 0 || !BotInventory.hotbar(client, Items.END_CRYSTAL)) return null;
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
        // Loot from an earlier fight next to a living enemy is no reason to hold back.
        loadout.set(CrystalAuraModule.class, "Pause on kill", false);
        chooseWeapon(client, target, crystals || anchorKit);
        boolean blasts = knockSince < 0;
        loadout.use(CrystalAuraModule.class, crystals && blasts);
        loadout.use(AnchorAuraModule.class, anchorKit && blasts);
        loadout.use(SafeAnchorModule.class, anchorKit && style() != AGGRESSIVE);
    }

    /**
     * The sword opens every exchange: a sprint hit sends the enemy into the air, where a crystal under them does the
     * most damage. It also takes over for one hit when the enemy leaves no room for a crystal, for example by
     * circling at arm's length.
     */
    private void chooseWeapon(Minecraft client, Player target, boolean explosives) {
        var player = client.player;
        int now = player.tickCount;
        if (target == null || !explosives || style() == AGGRESSIVE || retreating() || !BotInventory.hotbar(client, MeleeWeapons::isWeapon)) {
            knockSince = -1;
            blastAt = now;
            return;
        }
        double gap = BotMelee.gap(player, target);
        if (knockSince >= 0) {
            if (melee.sinceHit(player) > now - knockSince && now - knockSince <= KNOCK_TICKS && gap < KNOCK_RANGE) {
                note("knocking them up for a crystal");
                return;
            }
            knockSince = -1;
            blastAt = now;
        }
        boolean near = gap < KNOCK_RANGE - 1;
        if (SaturnClient.MODULES.get(CrystalAuraModule.class).potential(client) > 0
                || SaturnClient.MODULES.get(AnchorAuraModule.class).potential(client) > 0 || !near) blastAt = now;
        boolean opener = near && now - nearAt >= APPROACH_TICKS && target.onGround() && target.hurtTime == 0;
        if (gap < KNOCK_RANGE) nearAt = now;
        if (opener || now - blastAt >= STALL_TICKS) knockSince = now;
    }

    /** The sword also takes over once the hotbar has nothing left that explodes. */
    @Override
    protected boolean swings(Minecraft client) {
        return knockSince >= 0 || !BotInventory.hotbar(client, Items.END_CRYSTAL) && !anchorKit(client);
    }

    @Override
    protected boolean hitsAlone(Minecraft client) {
        return true;
    }

    private boolean anchorKit(Minecraft client) {
        return anchorsExplode(client) && BotInventory.hotbar(client, Items.RESPAWN_ANCHOR)
                && BotInventory.hotbar(client, Items.GLOWSTONE);
    }

    @Override
    protected int retreatAt() {
        boolean refill = Minecraft.getInstance().player.getInventory().getNonEquipmentItems().stream().anyMatch(stack -> stack.is(Items.TOTEM_OF_UNDYING));
        return refill || style() == AGGRESSIVE ? super.retreatAt() : LAST_TOTEM_RETREAT;
    }

    /** Never spends the last hearts on a blast unless a totem is ready to catch it. */
    private int budget(Minecraft client) {
        int limit = style() == AGGRESSIVE ? 14 : style() == DEFENSIVE ? 4 : 8;
        if (client.player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) return limit;
        return Math.clamp((int) health() - HEALTH_RESERVE, 0, limit);
    }

    private static boolean anchorsExplode(Minecraft client) {
        return !client.level.environmentAttributes()
                .getValue(EnvironmentAttributes.RESPAWN_ANCHOR_WORKS, client.player.blockPosition());
    }

    @Override
    protected double spacing(Minecraft client, Player target) {
        return BotInventory.hotbar(client, Items.END_CRYSTAL) || BotInventory.hotbar(client, Items.RESPAWN_ANCHOR) ? style() == DEFENSIVE ? 4.6 : 4 : 2.7;
    }
}
