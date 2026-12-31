package dev.saturnclient.systems.bots;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.combat.CriticalHitTiming;
import dev.saturnclient.utils.combat.EnemyRaycast;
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
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The hand to hand part of a fight: when to swing, from how far, and where to stand while the weapon recharges.
 * Every hit is a sprint hit from the edge of the reach, so the enemy flies back before their own swing is ready;
 * a hit turns into a crit when the bot is falling anyway, for example after being knocked up.
 */
final class BotMelee {
    /** COMBO steps out between hits. PRESS never backs off and turns a combo into crits. */
    enum Footwork { COMBO, PRESS }

    static final double REACH = 3;
    private static final int PRIORITY = 5;
    private static final float FULL_CHARGE = 0.95f;
    private static final double EDGE = 0.06;
    /** Sword cooldown of the enemy, from one of their swings to the next. */
    private static final double ENEMY_RECHARGE = 11;
    private static final double SAFE_GAP = 3.35;
    private static final double REACH_MARGIN = 0.25;
    private static final int ENOUGH = 6;
    private static final int COMBO_TICKS = 14;
    /** A jump starts to fall after 6 ticks. */
    private static final int JUMP_LEAD = 7;

    private static final double LEAP_SPEED = 0.3;
    /** A jump falls from its 7th to its 12th tick. */
    private static final double LEAP_EARLIEST = 6;
    private static final double LEAP_LATEST = 9;
    /** From here a crit half a second later is still in reach. */
    private static final double CLOSE = REACH + 0.2;

    private double safeGap = SAFE_GAP;
    private double recharge = ENEMY_RECHARGE;
    private Footwork footwork = Footwork.COMBO;
    private int enemyId = -1;
    private int enemySwing;
    private int lastHit;
    private int comboHits;
    private boolean shieldHit;
    private boolean swung;

    void footwork(Footwork footwork) {
        this.footwork = footwork;
    }

    /** Fits the footwork to what is known about the opponents: how far hits reach and how often people swing in this gamemode. */
    void adapt(BotMemory.Habits habits) {
        safeGap = SAFE_GAP;
        recharge = ENEMY_RECHARGE;
        if (habits != null && habits.reachSeen >= ENOUGH) safeGap = Math.clamp(habits.reach + REACH_MARGIN, 3.1, 3.6);
        if (habits != null && habits.rhythmSeen >= ENOUGH) recharge = Math.clamp(habits.rhythm, 9, 16);
    }

    void reset() {
        enemyId = -1;
        comboHits = 0;
        shieldHit = false;
        swung = false;
    }

    /** Distance from the eyes to the nearest point of the enemy, which is what reach is measured by. */
    static double gap(Vec3 eyes, AABB box) {
        double x = Math.max(Math.max(box.minX - eyes.x, 0), eyes.x - box.maxX);
        double y = Math.max(Math.max(box.minY - eyes.y, 0), eyes.y - box.maxY);
        double z = Math.max(Math.max(box.minZ - eyes.z, 0), eyes.z - box.maxZ);
        return Math.sqrt(x * x + y * y + z * z);
    }

    static double gap(LocalPlayer player, Player target) {
        return gap(player.getEyePosition(), target.getBoundingBox());
    }

    static Rotation aim(LocalPlayer player, Player target) {
        Vec3 eyes = player.getEyePosition().add(player.getDeltaMovement().multiply(1, 0, 1));
        AABB box = target.getBoundingBox().move(WeaponShot.motion(target)).deflate(0.1, 0.2, 0.1);
        Vec3 point = box.contains(eyes) ? box.getCenter() : RotationUtils.nearestPoint(eyes, box);
        // The nearest point is at eye height; a little lower keeps the crosshair on the body when it jumps.
        return RotationUtils.lookAt(eyes, point);
    }

    static void look(Rotation rotation, boolean camera, float speed) {
        if (camera) SaturnClient.ROTATIONS.request(rotation, speed, PRIORITY);
        else SaturnClient.ROTATIONS.requestSilent(rotation, speed, PRIORITY, MoveFix.SILENT);
    }

    /** Keeps track of the enemy; call once per tick while there is one. */
    void watch(LocalPlayer player, Player target, boolean hitByTarget) {
        if (target.getId() != enemyId) {
            reset();
            enemyId = target.getId();
            enemySwing = lastHit = player.tickCount - 100;
        }
        boolean swinging = target.isSwinging();
        if (hitByTarget || swinging && !swung) enemySwing = player.tickCount;
        if (hitByTarget) comboHits = 0;
        swung = swinging;
    }

    private static int ticksToCharge(LocalPlayer player) {
        return (int) Math.ceil((FULL_CHARGE - player.getAttackStrengthScale(0.5f)) * player.getCurrentItemAttackStrengthDelay());
    }

    /** True while the enemy cannot hit back: still flying from the last hit or out of charge. */
    private boolean helpless(LocalPlayer player, Player target) {
        return player.tickCount - lastHit < COMBO_TICKS && comboHits > 0 && !target.onGround();
    }

    /**
     * Speed towards the enemy, from -1 for backing off to 1 for running in. With a charged weapon the first swing
     * wins, so it goes straight in; otherwise it stays just outside the enemy's reach and arrives on time.
     */
    double approach(LocalPlayer player, Player target) {
        double gap = gap(player, target);
        int wait = ticksToCharge(player);
        Vec3 toMe = BotNavigator.flat(player.position().subtract(target.position()));
        double closing = Math.max(0, WeaponShot.motion(target).dot(toMe));
        if (open(target)) return gap > 2 ? 1 : gap < 1.2 ? -0.4 : 0;
        if (rising(player)) return 1;
        if (wait <= 0) return gap > 2.4 ? 1 : gap < 1.6 ? -0.4 : 0.35;
        if (footwork == Footwork.PRESS) return gap > 2.2 ? 1 : gap < 1.4 ? -0.4 : 0;
        double enemyReady = recharge - (player.tickCount - enemySwing);
        // Arrive at the edge of the reach in the tick the weapon is ready.
        double arrive = REACH - EDGE + wait * (0.26 + closing);
        if (gap > arrive + 0.3) return 1;
        if (enemyReady > wait || helpless(player, target)) return gap > REACH - 0.2 ? 0.6 : gap < 2.2 ? -0.7 : 0;
        return gap < safeGap ? -1 : 0;
    }

    /** Answers a hit once the knockback stops carrying it up, which also makes the answer a crit. */
    private boolean rising(LocalPlayer player) {
        return player.hurtTime > 0 && ticksToCharge(player) <= 0
                && (player.onGround() ? player.hurtTime >= player.hurtDuration - 1 : player.fallDistance <= 0);
    }

    /** A combo leaves the time to jump: every further hit can be a crit. */
    private boolean chainsCrits(LocalPlayer player, Player target) {
        // A jump at someone in a web ends inside the same web.
        if (target.level().getBlockState(target.blockPosition()).is(Blocks.COBWEB)) return false;
        return open(target) || footwork == Footwork.PRESS && comboHits >= 2 && helpless(player, target);
    }

    /** Eating, drinking or drawing a bow: for a second or two they cannot hit back. */
    static boolean open(Player target) {
        return target.isUsingItem() && !target.isBlocking() && !target.getUseItem().is(Items.SHIELD);
    }

    int sinceHit(LocalPlayer player) {
        return player.tickCount - lastHit;
    }

    /** Jumps so that the weapon is ready on the way down: against an enemy who cannot hit back every hit can be a crit. */
    boolean pounces(LocalPlayer player, Player target) {
        return leapsIn(player, target) || chainsCrits(player, target) && player.onGround() && gap(player, target) < REACH && ticksToCharge(player) <= JUMP_LEAD;
    }

    /** Jumped in time, a run at somebody far away ends in a falling crit instead of an even trade. */
    private boolean leapsIn(LocalPlayer player, Player target) {
        if (!player.onGround() || !player.isSprinting() || player.isUsingItem() || target.isBlocking()
                || target.level().getBlockState(target.blockPosition()).is(Blocks.COBWEB)) return false;
        double closing = WeaponShot.motion(target).dot(BotNavigator.flat(player.position().subtract(target.position())));
        double contact = (gap(player, target) - REACH) / Math.max(0.15, LEAP_SPEED + closing);
        return contact >= LEAP_EARLIEST && contact <= LEAP_LATEST && ticksToCharge(player) <= contact;
    }

    /**
     * Jump reset: a jump in the very tick a hit lands takes most of the knockback away. The bot stays next to the enemy,
     * whose weapon now recharges, and comes down on them with a crit.
     */
    boolean resets(LocalPlayer player) {
        return player.onGround() && player.hurtTime >= player.hurtDuration - 1 && player.hurtTime > 0 && player.getDeltaMovement().y > 0.1;
    }

    String thought(LocalPlayer player, Player target) {
        if (open(target)) return "they are busy, landing crits";
        if (rising(player)) return "taking the hit to answer it";
        if (footwork == Footwork.PRESS && ticksToCharge(player) > 0) return "staying on them while the weapon charges";
        if (ticksToCharge(player) > 0) return comboHits > 1 ? "comboing, weapon recharging" : "staying out of reach until the weapon is charged";
        return gap(player, target) > REACH ? "charged, running in for the first hit" : "swinging";
    }

    /** Attacks when the sent rotation really hits. Returns true when it swung. */
    boolean strike(Minecraft client, Player target, boolean crits, BotMace mace) {
        LocalPlayer player = client.player;
        if (player.isHandsBusy() || SlotSelection.isOwned() || !target.isAlive()) return false;
        Rotation sent = SaturnClient.ROTATIONS.serverRotation();
        if (sent == null || EnemyRaycast.trace(client, target, sent) == null || !player.hasLineOfSight(target)) return false;
        if (ShieldBlockUtils.wouldBlockAttack(client, target)) {
            int axe = InventoryUtils.findHotbar(player.getInventory(), stack -> stack.is(ItemTags.AXES));
            if (shieldHit) return false;
            // Without an axe every full hit still wears the shield down.
            if (axe < 0) return player.getAttackStrengthScale(0.5f) >= FULL_CHARGE && hit(client, target, mace);
            // Any axe hit disables a shield, charged or not; the next click pops them up while they cannot block.
            shieldHit = AttributeSwap.attackWithSlot(client, target, axe);
            return shieldHit;
        }
        if (shieldHit) {
            shieldHit = false;
            return hit(client, target, mace);
        }
        if (crits && rising(player) && !player.onGround() && player.getDeltaMovement().y < 0.12) CriticalHitTiming.stopSprint();
        if (player.isUsingItem() || player.getAttackStrengthScale(0.5f) < FULL_CHARGE) return false;
        // Hit back at the top of the knockback instead, if they are still in reach by then.
        if (crits && rising(player) && (player.onGround() || !leaving(player, target) && gap(player, target) < CLOSE)) return false;
        if (crits && CriticalHitTiming.wouldCritical(player, true) && !leaving(player, target)) {
            CriticalHitTiming.stopSprint();
            if (player.isSprinting()) return false;
        } else if (crits && (aboutToFall(player) || chainsCrits(player, target) && !player.onGround() && player.getDeltaMovement().y > 0) && !leaving(player, target)) {
            return false;
        }
        return hit(client, target, mace);
    }

    /** A crit is worth a tick or two, but not the hit itself. */
    private static boolean leaving(LocalPlayer player, Player target) {
        Vec3 eyes = player.getEyePosition().add(player.getDeltaMovement().scale(2));
        return gap(eyes, target.getBoundingBox().move(WeaponShot.motion(target).scale(2))) > REACH - 0.1;
    }

    private static boolean aboutToFall(LocalPlayer player) {
        double rise = player.getDeltaMovement().y;
        return !player.onGround() && rise > 0 && rise < 0.16 && player.fallDistance <= 0;
    }

    private boolean hit(Minecraft client, Player target, BotMace mace) {
        SlotSelection.syncCarriedItem(client);
        if (!mace.breach(client, target) && !AttackUtils.attack(client, target)) return false;
        LocalPlayer player = client.player;
        comboHits = player.tickCount - lastHit < 30 ? comboHits + 1 : 1;
        lastHit = player.tickCount;
        return true;
    }

    int comboHits() {
        return comboHits;
    }
}
