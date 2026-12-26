package dev.saturnclient.systems.bots;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.HeartsSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.PercentSetting;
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
    private final HeartsSetting totemHealth = addSetting(new HeartsSetting("Totem health", 12, 2, 20));
    private final PercentSetting gappleHealth = addSetting(new PercentSetting("Gapple health", 65));
    private final BooleanSetting shield = addSetting(new BooleanSetting("Shield when healthy", true));
    private final BooleanSetting potions = addSetting(new BooleanSetting("Buff potions", true));
    private final IntSetting buffTimer = addSetting(new IntSetting("Rebuff seconds", 3, 1, 10));
    private final BooleanSetting pearls = new BooleanSetting("Pearl chase", true);
    private final IntSetting pearlDistance = new IntSetting("Pearl distance", 18, 10, 40);
    private final boolean pearlKit;

    private boolean needsTotem;
    private int offhandReady;
    private int potionReady;
    private int pearlReady;

    public SmpBotModule() {
        this("SMP Bot", "Survival PvP: totem or shield by health, golden apples, buff potions, pearl chases and sword fighting.", true);
    }

    /** {@code pearlKit} is false for kits without ender pearls: no pearl settings, chases or escapes. */
    protected SmpBotModule(String name, String description, boolean pearlKit) {
        super(name, description, true);
        this.pearlKit = pearlKit;
        if (pearlKit) {
            addSetting(pearls);
            addSetting(pearlDistance);
        }
        buffTimer.visibleWhen(potions::get);
        pearlDistance.visibleWhen(pearls::get);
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
    protected int healPercent() {
        return gappleHealth.get();
    }

    @Override
    protected void equip(Minecraft client, BotLoadout loadout, Player target) {
        keepOffhand(client);
        if (potions.get()) throwPotion(client, target);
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
        needsTotem = !shield.get() || BotMath.latch(needsTotem, health(), totemHealth.get(), TOTEM_MARGIN);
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
            boolean lasting = current != null && (current.isInfiniteDuration() || current.getDuration() > buffTimer.get() * 20);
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
        if (!pearlKit || !pearls.get() || retreating() || itemUse.busy() || player.tickCount < pearlReady || !player.onGround()
                || !player.hasLineOfSight(target)) return;
        double distance = player.distanceTo(target);
        double needed = pearledAway(client, target) ? MIRROR_DISTANCE : pearlDistance.get();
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
