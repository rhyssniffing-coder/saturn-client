package dev.saturnclient.systems.bots;

import dev.saturnclient.systems.bots.BotSupplies.Need;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Survival fighting: totem and shield offhand, buff potions, golden apples and pearl chases. */
public class SmpBotModule extends PvpBotModule {
    private static final double TOTEM_MARGIN = 4;
    private static final int OFFHAND_COOLDOWN = 5;
    private static final int POTION_COOLDOWN = 25;
    private static final int STRONGEST = 3;
    private static final int PEARL_COOLDOWN = 60;
    private static final double MIRROR_DISTANCE = 10;
    /** Closer than this the splash would strengthen the enemy as well. */
    private static final double SPLASH_DISTANCE = 7;
    private static final List<Holder<MobEffect>> BUFFS = List.of(MobEffects.STRENGTH, MobEffects.SPEED,
            MobEffects.FIRE_RESISTANCE, MobEffects.REGENERATION);
    private static final List<Need> KIT = List.of(new Need("buff potions", SmpBotModule::buff, 2, 0, 4, false));
    private static final int REBUFF_TICKS = 60;
    private static final int PEARL_DISTANCE = 18;
    private static final int RUSH_PEARL_DISTANCE = 10;
    private static final Playstyle DEFENSIVE = Playstyle.of("Defensive", "attacks while ahead and leaves the trade when they could come back.", Playstyle.Approach.DEFENSIVE);
    private static final Playstyle AGGRESSIVE = Playstyle.of("Aggressive", "head-on all the time, turns combos into crits and never lets them heal.", Playstyle.Approach.AGGRESSIVE);
    private static final Playstyle SAFE_AGRO = Playstyle.of("Safe-agro", "only goes all in when they are low or far behind, backs off early.", Playstyle.Approach.SAFE_AGRO);
    private static final Playstyle PASSIVE = Playstyle.of("Passive", "lets them come, answers their hits, heals to full and drains their supplies.", Playstyle.Approach.PATIENT);
    private final boolean pearlKit;

    private boolean needsTotem;
    private int offhandReady;
    private int potionReady;
    private int pearlReady;

    public SmpBotModule() {
        this("SMP Bot", "Survival PvP.", true, DEFENSIVE, AGGRESSIVE, SAFE_AGRO, PASSIVE);
    }

    /** {@code pearlKit} is false for kits without ender pearls: no chases or escapes. */
    protected SmpBotModule(String name, String description, boolean pearlKit, Playstyle... styles) {
        super(name, description, true, styles);
        this.pearlKit = pearlKit;
    }

    /** Stays on the enemy with a totem instead of a shield. */
    private boolean rushes() {
        return approach() == Playstyle.Approach.AGGRESSIVE;
    }

    @Override
    protected void started(Minecraft client) {
        needsTotem = false;
        offhandReady = potionReady = pearlReady = 0;
    }

    @Override
    protected boolean carriesPearls() {
        return pearlKit;
    }

    /** False while something else needs the hotbar. */
    protected boolean handsFree() {
        return true;
    }

    @Override
    protected boolean managesTotem() {
        return true;
    }

    @Override
    protected void equip(Minecraft client, BotLoadout loadout, Player target) {
        keepOffhand(client);
        throwPotion(client, target);
    }

    @Override
    protected boolean swings(Minecraft client) {
        return handsFree();
    }

    @Override
    protected boolean hitsAlone(Minecraft client) {
        return true;
    }

    private void keepOffhand(Minecraft client) {
        var player = client.player;
        needsTotem = rushes() || BotMath.latch(needsTotem, health(), style().potion(), TOTEM_MARGIN);
        if (player.tickCount < offhandReady || player.isUsingItem() || itemUse.busy()) return;
        boolean totem = needsTotem || !player.getOffhandItem().is(Items.SHIELD)
                && !BotInventory.owns(client, stack -> stack.is(Items.SHIELD));
        var wanted = totem ? Items.TOTEM_OF_UNDYING : Items.SHIELD;
        if (player.getOffhandItem().is(wanted)) return;
        if (BotInventory.offhand(client, stack -> stack.is(wanted))) offhandReady = player.tickCount + OFFHAND_COOLDOWN;
    }

    private void throwPotion(Minecraft client, Player target) {
        var player = client.player;
        if (player.tickCount < potionReady || itemUse.busy() || !player.onGround()) return;
        if (target == null || player.distanceTo(target) < SPLASH_DISTANCE) return;
        Rotation down = new Rotation(player.getYRot(), 90);
        boolean thrown = false;
        for (var buff : BUFFS) {
            if (thrown) break;
            var current = player.getEffect(buff);
            boolean lasting = current != null && (current.isInfiniteDuration() || current.getDuration() > REBUFF_TICKS);
            // A stronger potion is worth throwing over a weaker one that still runs.
            int least = lasting ? current.getAmplifier() + 1 : 0;
            for (int level = STRONGEST; level >= least && !thrown; level--) {
                int wanted = level;
                thrown = itemUse.begin(client, stack -> BotSupplies.strength(stack, buff) == wanted, down, false);
            }
        }
        if (thrown) potionReady = player.tickCount + POTION_COOLDOWN;
    }

    @Override
    protected void think(Minecraft client, Player target) {
        var player = client.player;
        if (!pearlKit || !presses(target) || retreating() || itemUse.busy() || player.tickCount < pearlReady || !player.onGround()
                || !player.hasLineOfSight(target)) return;
        double distance = player.distanceTo(target);
        double needed = pearledAway(client, target) ? MIRROR_DISTANCE : rushes() ? RUSH_PEARL_DISTANCE : PEARL_DISTANCE;
        if (distance < needed) return;
        Vec3 offset = target.position().subtract(player.getEyePosition());
        float pitch = BotMath.pearlPitch(offset.horizontalDistance(), offset.y);
        if (Float.isNaN(pitch)) return;
        float yaw = RotationUtils.lookAt(player.getEyePosition(), target.position()).yaw();
        if (itemUse.begin(client, stack -> stack.is(Items.ENDER_PEARL), new Rotation(yaw, pitch), false)) {
            pearlReady = player.tickCount + PEARL_COOLDOWN;
            note("pearling to the target");
        }
    }

    private static boolean pearledAway(Minecraft client, Player target) {
        return !client.level.getEntitiesOfClass(ThrownEnderpearl.class, target.getBoundingBox().inflate(32),
                pearl -> pearl.getOwner() == target).isEmpty();
    }

    @Override
    protected List<Need> kit() {
        return KIT;
    }

    @Override
    protected int suitability(Minecraft client) {
        boolean buffs = BotInventory.owns(client, SmpBotModule::buff);
        boolean shieldKit = BotInventory.owns(client, stack -> stack.is(Items.SHIELD)) || client.player.getOffhandItem().is(Items.SHIELD);
        return buffs || shieldKit || BotInventory.owns(client, stack -> stack.is(Items.ENDER_PEARL)) ? 50 : 0;
    }

    private static boolean buff(ItemStack stack) {
        for (var effect : BUFFS) if (BotSupplies.splash(stack, effect)) return true;
        return false;
    }
}
