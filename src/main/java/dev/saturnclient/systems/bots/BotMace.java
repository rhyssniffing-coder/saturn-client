package dev.saturnclient.systems.bots;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.combat.ShieldBlockUtils;
import dev.saturnclient.utils.player.AttributeSwap;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.projectile.WeaponShot;
import dev.saturnclient.utils.rotation.MoveFix;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;

/**
 * The part of a mace fight that happens in the air: steers the fall onto where the enemy will be, waits for the
 * last tick in reach because every block fallen adds damage, and hits with the mace straight out of the sword slot.
 * A raised shield gets the axe first in the same tick.
 */
final class BotMace {
    /** Falls shorter than this do no smash damage. */
    static final double SMASH_FALL = 1.5;
    private static final int PRIORITY = 9;
    private static final double GRAVITY = 0.08;
    private static final double AIR_DRAG = 0.98;
    private static final double SIDE_DRAG = 0.91;
    private static final int MAX_FALL_TICKS = 80;
    private static final double REACH = 2.95;
    /** A spear hits from up to 4.5 blocks away, and the hit still counts after a swap in the same tick. */
    private static final double SPEAR_REACH = 4.4;

    /** Lunge pushes this much per level along the look direction. */
    private static final double LUNGE_PER_LEVEL = 0.458;
    private static final int LUNGE_FOOD = 7;
    private static final int CHASE_FOOD = 12;
    private static final int LUNGE_COOLDOWN = 13;
    private static final int LUNGE_TICKS = 4;
    private static final double LUNGE_TOLERANCE = 4;
    private static final double BEHIND = 1.6;

    private static final int SPEAR_CHARGE_TICKS = 24;
    private static final double STEERED_MISS = 1.5;
    private boolean reach;
    private boolean holding;
    private boolean lunging;
    private Rotation lunge;
    private int lungeSince;
    private int lungeReady;
    private int originalSlot = -1;
    /** Half a set of armor; below that a swap is not worth it. */
    private static final int BREACH_ARMOR = 8;
    private int restoreTick;
    private static final int SMASH_ANSWER_TICKS = 12;
    private double smashFall;
    private int smashedAt = -SMASH_ANSWER_TICKS;
    private double fallen;
    private double lastY = Double.NaN;

    /** Ticks until eyes at this height, moving at this speed, come within reach of something at {@code floor}. */
    static int ticksToFall(double height, double speed, double floor) {
        double y = height;
        double v = speed;
        for (int tick = 0; tick < MAX_FALL_TICKS; tick++) {
            if (v <= 0 && y <= floor) return tick;
            y += v;
            v = (v - GRAVITY) * AIR_DRAG;
        }
        return MAX_FALL_TICKS;
    }

    /** Sideways distance a flight covers in {@code ticks} without steering, per block per tick of speed. */
    static double glide(int ticks) {
        return (1 - Math.pow(SIDE_DRAG, ticks)) / (1 - SIDE_DRAG);
    }

    /** Where the enemy is expected when the bot comes down on them. */
    static Vec3 meeting(LocalPlayer player, Player target, int ticks) {
        Vec3 motion = WeaponShot.motion(target).multiply(1, 0, 1);
        // People change direction, so only the first part of a long fall counts as known movement.
        return target.position().add(motion.scale(Math.min(ticks, 8)));
    }

    static int landing(LocalPlayer player, Player target) {
        return ticksToFall(player.getEyeY(), player.getDeltaMovement().y, target.getY() + target.getBbHeight() + 1);
    }

    /** Direction that brings the fall onto the enemy: speeds up while short of it and brakes in time. */
    Vec3 steer(LocalPlayer player, Player target) {
        int ticks = Math.max(1, landing(player, target));
        Vec3 error = miss(player, target, ticks);
        return error.horizontalDistance() < 0.15 ? Vec3.ZERO : BotNavigator.flat(error);
    }

    /** How far the bot would come down from the enemy without any more steering. */
    static Vec3 miss(LocalPlayer player, Player target, int ticks) {
        Vec3 landing = player.position().add(player.getDeltaMovement().multiply(1, 0, 1).scale(glide(ticks)));
        Vec3 error = meeting(player, target, ticks).subtract(landing);
        return new Vec3(error.x, 0, error.z);
    }

    boolean falling(LocalPlayer player) {
        return !player.onGround() && !player.isFallFlying() && !player.isInWater() && player.getDeltaMovement().y < 0;
    }

    /** True while the next hit should be a smash and the sword has to wait. */
    boolean diving(LocalPlayer player) {
        return falling(player) && fallen > 0.8;
    }

    /** Aims at the enemy early, so the camera is already there when the reach is. */
    void aim(Minecraft client, Player target, boolean camera) {
        LocalPlayer player = client.player;
        if (!falling(player) || BotMelee.gap(player, target) > 7) return;
        Vec3 eyes = player.getEyePosition().add(player.getDeltaMovement());
        var box = target.getBoundingBox().move(WeaponShot.motion(target)).deflate(0.12);
        Rotation rotation = RotationUtils.lookAt(eyes, box.contains(eyes) ? box.getCenter() : RotationUtils.nearestPoint(eyes, box));
        if (camera) SaturnClient.ROTATIONS.request(rotation, 180, PRIORITY);
        else SaturnClient.ROTATIONS.requestExact(rotation, PRIORITY, MoveFix.SILENT);
    }

    void lunging(boolean allowed) {
        lunging = allowed;
    }

    /** Dives with the spear in the hand and swaps in the tick of the hit, which reaches further than the mace. */
    void spearing(boolean reach) {
        this.reach = reach;
    }

    /** For covering ground: leaves enough food for the lunges that hit, and for sprinting. */
    boolean lungeReady(Minecraft client) {
        return canLunge(client) && client.player.getFoodData().getFoodLevel() >= CHASE_FOOD && client.player.tickCount >= lungeReady && !SlotSelection.isOwned();
    }

    /** Takes the spear into the hand for a dive that only its reach can still save. */
    private void holdSpear(Minecraft client, Player target) {
        LocalPlayer player = client.player;
        if (holding && (player.onGround() || player.isInWater() || player.isFallFlying())) finish(client);
        if (!reach || player.onGround() || player.isInWater() || player.isFallFlying()) return;
        if (!holding) {
            // Every switch empties the charge, and a smash without one loses most of its Density.
            int ticks = landing(player, target);
            double miss = miss(player, target, ticks).horizontalDistance();
            if (ticks < SPEAR_CHARGE_TICKS || ticks >= MAX_FALL_TICKS || miss > SPEAR_REACH || miss < STEERED_MISS || canLunge(client)) return;
            int slot = spear(player);
            if (slot < 0 || lunge != null || originalSlot >= 0 || SlotSelection.isOwned() || player.isUsingItem()
                    || !SlotSelection.begin(this, player.getInventory())) return;
            originalSlot = player.getInventory().getSelectedSlot();
            holding = true;
            AttributeSwap.swap(client, slot);
        }
    }

    boolean canLunge(Minecraft client) {
        return lunging && client.player.getFoodData().getFoodLevel() >= LUNGE_FOOD && lungeLevel(client) > 0;
    }

    private static int spear(LocalPlayer player) {
        return InventoryUtils.findHotbar(player.getInventory(), stack -> stack.has(DataComponents.PIERCING_WEAPON));
    }

    private static int lungeLevel(Minecraft client) {
        int slot = spear(client.player);
        if (slot < 0) return 0;
        return client.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.LUNGE)
                .map(lunge -> EnchantmentHelper.getItemEnchantmentLevel(lunge, client.player.getInventory().getItem(slot))).orElse(0);
    }

    /** Plans a spear lunge when steering alone would come down next to the enemy. Returns true while it aims one. */
    boolean planLunge(Minecraft client, Player target) {
        LocalPlayer player = client.player;
        if (player.tickCount < lungeReady - LUNGE_COOLDOWN) lungeReady = 0;
        if (lunge != null && player.tickCount - lungeSince > LUNGE_TICKS) lunge = null;
        if (lunge == null) {
            if (player.tickCount < lungeReady || SlotSelection.isOwned() || player.isUsingItem() || player.onGround()
                    || player.isFallFlying() || player.isInWater() || !canLunge(client)) return false;
            int ticks = landing(player, target);
            Vec3 miss = miss(player, target, ticks);
            // Behind a shield there is no block, so without an axe the lunge goes past them.
            if (target.isBlocking() && InventoryUtils.findHotbar(player.getInventory(), stack -> stack.is(ItemTags.AXES)) < 0) {
                miss = miss.add(BotNavigator.flat(miss).scale(BEHIND));
            }
            double steerable = 0.012 * ticks * ticks * 0.5;
            if (ticks < 5 || miss.horizontalDistance() < Math.max(1.5, steerable)) return false;
            double reach = LUNGE_PER_LEVEL * lungeLevel(client) * glide(ticks);
            // Looking up shortens the lunge, so it can be exactly as long as it has to be.
            double pitch = Math.toDegrees(Math.acos(Math.min(1, miss.horizontalDistance() / reach)));
            float yaw = (float) Math.toDegrees(Math.atan2(-miss.x, miss.z));
            lunge = new Rotation(yaw, (float) -pitch);
            lungeSince = player.tickCount;
        }
        SaturnClient.ROTATIONS.requestExact(lunge, PRIORITY + 1, MoveFix.SILENT);
        return true;
    }

    /** Returns true in the tick of the lunge. */
    boolean lunge(Minecraft client) {
        LocalPlayer player = client.player;
        if (lunge == null || originalSlot >= 0 || SlotSelection.isOwned()) return false;
        Rotation sent = SaturnClient.ROTATIONS.serverRotation();
        if (sent == null || Math.abs(sent.pitch() - lunge.pitch()) > LUNGE_TOLERANCE
                || Math.abs(RotationUtils.yawDifference(sent.yaw(), lunge.yaw())) > LUNGE_TOLERANCE) return false;
        int slot = spear(player);
        lunge = null;
        if (slot < 0 || player.cannotAttackWithItem(player.getInventory().getItem(slot), 0)
                || !SlotSelection.begin(this, player.getInventory())) return false;
        originalSlot = player.getInventory().getSelectedSlot();
        restoreTick = player.tickCount + 1;
        AttributeSwap.swap(client, slot);
        lungeReady = player.tickCount + LUNGE_COOLDOWN;
        return AttackUtils.piercingAttack(client);
    }

    /** Returns true in the tick of a smash. */
    boolean strike(Minecraft client, Player target) {
        LocalPlayer player = client.player;
        restore(client);
        holdSpear(client, target);
        if (!holding && (originalSlot >= 0 || SlotSelection.isOwned()) || player.isHandsBusy() || !falling(player)
                || fallen <= SMASH_FALL || !target.isAlive()) return false;
        int mace = InventoryUtils.findHotbar(player.getInventory(), stack -> stack.is(Items.MACE));
        if (mace < 0 || BotMelee.gap(player, target) > (holding ? SPEAR_REACH : BotMelee.REACH)) return false;
        if (reachesNextTick(player, target)) return false;
        Rotation sent = SaturnClient.ROTATIONS.serverRotation();
        if (sent == null || !aimedAt(player, target, sent) || !player.hasLineOfSight(target)
                || !AttackUtils.canAttack(client, target)) return false;
        if (player.isUsingItem()) client.gameMode.releaseUsingItem(player);
        int selected = holding ? originalSlot : player.getInventory().getSelectedSlot();
        if (!holding && !SlotSelection.begin(this, player.getInventory())) return false;
        holding = false;
        if (ShieldBlockUtils.wouldBlockAttack(client, target)) {
            int axe = InventoryUtils.findHotbar(player.getInventory(), stack -> stack.is(ItemTags.AXES));
            if (axe >= 0) AttributeSwap.attackWithSlot(client, target, axe);
        }
        boolean hit = AttributeSwap.attackWithSlot(client, target, mace);
        originalSlot = selected;
        restoreTick = player.tickCount + 1;
        smashFall = fallen;
        smashedAt = player.tickCount;
        if (hit) fallen = 0;
        return hit;
    }

    /** The crosshair is on the enemy within reach of what is in the hand; the spear cannot hit anyone up close, the mace can. */
    private boolean aimedAt(LocalPlayer player, Player target, Rotation sent) {
        Vec3 eyes = player.getEyePosition();
        var box = target.getBoundingBox();
        double range = holding ? SPEAR_REACH : BotMelee.REACH;
        return box.contains(eyes) || box.clip(eyes, eyes.add(sent.direction().scale(range))).isPresent();
    }

    /**
     * Breach swap: the hit goes out in the tick of the switch from the sword to the mace, so it has the damage and
     * charge of the sword and Breach takes away most of the armor. False when there is no Breach mace to swap to.
     */
    boolean breach(Minecraft client, Player target) {
        LocalPlayer player = client.player;
        if (originalSlot >= 0 || target.getArmorValue() < BREACH_ARMOR || !player.getMainHandItem().is(ItemTags.SWORDS)) return false;
        int slot = InventoryUtils.findHotbar(player.getInventory(), stack -> breaches(client, stack));
        if (slot < 0 || !SlotSelection.begin(this, player.getInventory())) return false;
        int selected = player.getInventory().getSelectedSlot();
        boolean hit = AttributeSwap.attackWithSlot(client, target, slot);
        originalSlot = selected;
        restoreTick = player.tickCount + 1;
        return hit;
    }

    private static boolean breaches(Minecraft client, ItemStack stack) {
        return stack.is(Items.MACE) && client.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.BREACH)
                .map(breach -> EnchantmentHelper.getItemEnchantmentLevel(breach, stack) > 0).orElse(false);
    }

    /** Falling one more tick makes the hit stronger, as long as the enemy is still in reach by then. */
    private static boolean reachesNextTick(LocalPlayer player, Player target) {
        double speed = player.getDeltaMovement().y;
        if (player.getY() + speed <= target.getY() + 0.3) return false;
        Vec3 eyes = player.getEyePosition().add(player.getDeltaMovement());
        var box = target.getBoundingBox().move(WeaponShot.motion(target));
        // Past the enemy's waist the ground or their next step can take the hit away.
        return player.getY() + speed > target.getY() + 1.2 && BotMelee.gap(eyes, box) < REACH;
    }

    void restore(Minecraft client) {
        if (holding || originalSlot < 0 || client.player != null && client.player.tickCount < restoreTick
                && client.player.tickCount >= restoreTick - 1) return;
        finish(client);
    }

    void finish(Minecraft client) {
        holding = false;
        if (originalSlot < 0) return;
        boolean mine = client.player != null && SlotSelection.owns(this, client.player.getInventory());
        SlotSelection.complete(this, mine ? originalSlot : -1);
        if (mine) SlotSelection.syncCarriedItem(client);
        originalSlot = -1;
    }

    /** The game only tells the server that a smash starts the fall over, so the bot counts for itself. */
    void track(LocalPlayer player) {
        if (player.onGround() || player.isInWater() || player.isFallFlying() || Double.isNaN(lastY)) fallen = 0;
        else fallen += Math.max(0, lastY - player.getY());
        lastY = player.getY();
    }

    /** Height of a smash that just went out, or 0, for telling what it did to the enemy. */
    double smash(LocalPlayer player) {
        int age = player.tickCount - smashedAt;
        return age >= 0 && age < SMASH_ANSWER_TICKS ? smashFall : 0;
    }

    double fallen() {
        return fallen;
    }
}
