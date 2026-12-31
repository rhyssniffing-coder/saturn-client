package dev.saturnclient.systems.bots;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.IncomingPacketEvent;
import dev.saturnclient.systems.bots.BotSupplies.Need;
import dev.saturnclient.systems.modules.combat.ShieldbreakerModule;
import dev.saturnclient.utils.combat.ShieldStates;
import dev.saturnclient.utils.combat.TargetFinder;
import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.projectile.WeaponShot;
import dev.saturnclient.utils.rotation.MoveFix;
import dev.saturnclient.utils.rotation.RotationUtils;
import dev.saturnclient.utils.world.BlockPlacement;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.FluidTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * SMP fighting for the diamond kit. Webs hold the enemy after a shield break, against
 * walls and when the bot has to get away, and the armor is mended whenever it is safe.
 */
public final class DiamondSmpBotModule extends SmpBotModule {
    private static final int ROTATION_PRIORITY = 8;
    private static final double REACH = 3;
    private static final int STUN_WINDOW = 20;
    /** Web them anyway if the second hit has not popped them up by now. */
    private static final int POP_WAIT = 7;
    private static final double POP_SPEED = 0.1;
    /** Hurt time counts down from 10, so by now the knockback has reached them. */
    private static final int POPPED_HURT_TIME = 7;
    private static final int MAX_LEAD_TICKS = 6;
    private static final int HIT_WINDOW = 10;
    private static final int WEB_COOLDOWN = 12;
    private static final int HIT_WEB_COOLDOWN = 60;
    /** Beyond the reach of a sword, within the reach of a placement. */
    private static final double RUSH_FROM = 3.2;
    private static final double WEB_RANGE = 4.8;
    private static final double RUSH_SPEED = 0.15;
    /** Later than this they finish the apple before the first hit. */
    private static final int EATEN_TICKS = 16;
    private static final int DRAIN_MEMORY = 200;
    private static final int DRAIN_LIMIT = 2;
    private static final double RETREAT_WEB_RANGE = 4.5;
    private static final double WALL_REACH = 0.35;
    private static final double SOUND_RANGE_SQR = 9;
    private static final int BUBBLE_AFTER = 25;
    private static final int BUBBLE_TICKS = 160;
    private static final int BUBBLE_COOLDOWN = 400;
    private static final double BUBBLE_RANGE = 3.5;
    private static final int MEND_WEB_TICKS = 40;
    private static final int CENTER_TICKS = 15;
    private static final double CENTERED = 0.15;
    private static final double MEND_DANGER = 6;
    private static final double MEND_DANGER_IN_SIGHT = 11;
    private static final List<Need> WEBS = List.of(
            new Need("cobwebs", stack -> stack.is(Items.COBWEB), 1, 4, 2, false),
            new Need("experience bottles", stack -> stack.is(Items.EXPERIENCE_BOTTLE), 1, 0, 2, false));
    private static final Playstyle DEFENSIVE = Playstyle.of("Defensive", "attacks while ahead and leaves the trade when they could come back.", Playstyle.Approach.DEFENSIVE);
    private static final Playstyle AGGRESSIVE = Playstyle.of("Aggressive", "head-on all the time, turns combos into crits and never lets them heal.", Playstyle.Approach.AGGRESSIVE);
    private static final Playstyle SAFE_AGRO = Playstyle.of("Safe-agro", "only goes all in when they are low or far behind, backs off early.", Playstyle.Approach.SAFE_AGRO);
    private static final Playstyle PASSIVE = Playstyle.of("Passive", "lets them run into its webs, answers their hits and mends early.", Playstyle.Approach.PATIENT);

    private final BotPlace place = new BotPlace();
    private final BotMend mend = new BotMend();
    /** Where a shield broke. Written on the network thread, read once on the game thread. */
    private volatile Vec3 brokenShield;
    private int stunnedAt;
    private int attackedAt;
    private int attackedId;
    private int webbedAt;
    private int retreatSince;
    private int bubbleSince;
    private int bubbleReady;
    private boolean bubbling;
    private boolean breaking;
    /** Still putting the two webs down before mending. */
    private boolean webbingIn;
    private boolean mendWebbed;
    private int mendSince;
    private boolean mining;

    public DiamondSmpBotModule() {
        super("Diamond SMP", "Diamond SMP with webs and pearls.", DEFENSIVE, AGGRESSIVE, SAFE_AGRO, PASSIVE);
    }

    @Override
    protected void started(Minecraft client) {
        super.started(client);
        place.finish(client);
        mine(client, false);
        mend.reset();
        int past = client.player.tickCount - BUBBLE_COOLDOWN;
        brokenShield = null;
        stunnedAt = attackedAt = webbedAt = retreatSince = past;
        bubbleReady = 0;
        bubbling = breaking = webbingIn = mendWebbed = false;
    }

    @Override
    protected void stopped(Minecraft client) {
        place.finish(client);
        mine(client, false);
        mend.finish(client);
    }

    @Override
    protected void paused(Minecraft client) {
        place.finish(client);
        mine(client, false);
        webbingIn = false;
        if (mend.busy() || mend.undressed()) mend.finish(client);
    }

    @Override
    protected List<Need> kit() {
        List<Need> kit = new ArrayList<>(WEBS);
        kit.addAll(super.kit());
        return kit;
    }

    @Override
    protected int suitability(Minecraft client) {
        if (!BotInventory.owns(client, stack -> stack.is(Items.COBWEB))) return 0;
        boolean diamond = client.player.getItemBySlot(EquipmentSlot.CHEST).is(Items.DIAMOND_CHESTPLATE);
        return diamond || !BotInventory.owns(client, stack -> stack.is(Items.ENDER_PEARL)) ? 60 : 45;
    }

    @Override
    protected boolean busy(Minecraft client) {
        return super.busy(client) || place.busy() || mend.busy() || bubbling || breaking;
    }

    @Override
    protected boolean mayRefill() {
        return super.mayRefill() && !place.busy();
    }

    @Override
    protected boolean handsFree() {
        return !place.busy();
    }

    private int mendAt() {
        return style() == PASSIVE ? 100 : style() == AGGRESSIVE ? 30 : 60;
    }

    private int spareWebs() {
        return style() == PASSIVE ? 4 : 6;
    }

    @Override
    protected String errand(Minecraft client) {
        return mend.wanted(client, mendAt()) ? "mend" : null;
    }

    @Override
    protected void equip(Minecraft client, BotLoadout loadout, Player target) {
        // The hit that breaks the shield does no damage, so a second one lands at once and pops them up for the web.
        loadout.set(ShieldbreakerModule.class, "Stun", true);
        super.equip(client, loadout, target);
        if (target == null) place.finish(client);
    }

    @Override
    protected boolean chore(Minecraft client, Player threat) {
        breaking = false;
        if (!retreating()) retreatSince = client.player.tickCount;
        return mending(client, threat) || bubble(client, threat) || !inReach(client, threat) && breakOut(client);
    }

    /** Hitting back beats cutting a web while the enemy stands next to it. */
    private static boolean inReach(Minecraft client, Player threat) {
        return threat != null && TargetFinder.hitboxDistanceSqr(client.player.getEyePosition(), threat) <= REACH * REACH
                && client.player.hasLineOfSight(threat);
    }

    private boolean mending(Minecraft client, Player threat) {
        var player = client.player;
        if (!mend.busy()) {
            // The server may not have accepted every piece in one go.
            if (mend.undressed()) mend.dress(client);
            if (!quiet(threat) || !player.onGround() || player.isInWater() || inWeb(client)
                    || place.busy() || itemUse.busy() || !mend.wanted(client, mendAt())) return false;
            mend.begin(client);
            mendSince = player.tickCount;
            webbingIn = mendWebbed = webs(client) >= 2;
        }
        boolean covered = web(client, player.blockPosition()) && web(client, player.blockPosition().above());
        double distance = threat == null ? Double.POSITIVE_INFINITY : player.distanceTo(threat);
        boolean danger = distance < MEND_DANGER || distance < MEND_DANGER_IN_SIGHT && player.hasLineOfSight(threat);
        if (hitNow() || danger && !covered) {
            stopMending(client);
            return false;
        }
        doing("Mending");
        if (webbingIn) {
            note("putting two webs down first");
            if (webIn(client)) return true;
            webbingIn = false;
        }
        note((covered ? "inside webs, " : mendWebbed ? "webs did not hold, " : "") + mend.status(client));
        // With the enemy close the armor goes back on, and mending goes on for as long as the webs hold.
        if (danger) mend.dress(client);
        mend.tick(client, itemUse, !danger);
        return mend.busy();
    }

    private void stopMending(Minecraft client) {
        webbingIn = false;
        place.finish(client);
        itemUse.finish(client);
        mend.finish(client);
    }

    /** Steps to the middle of the block, so that no part sticks out, and webs it. Returns false when done or stuck. */
    private boolean webIn(Minecraft client) {
        var player = client.player;
        int age = player.tickCount - mendSince;
        BlockPos feet = player.blockPosition();
        Vec3 center = Vec3.atBottomCenterOf(feet).subtract(player.position());
        if (!web(client, feet) && age < CENTER_TICKS && center.horizontalDistance() > CENTERED) {
            walk(center);
            return true;
        }
        BlockPos next = nextOwnWeb(client);
        if (next == null || age > MEND_WEB_TICKS || webs(client) == 0 && !place.busy()) {
            place.finish(client);
            return false;
        }
        webSelf(client, next);
        return true;
    }

    private static BlockPos nextOwnWeb(Minecraft client) {
        BlockPos feet = client.player.blockPosition();
        return !web(client, feet) ? feet : !web(client, feet.above()) ? feet.above() : null;
    }

    private void webSelf(Minecraft client, BlockPos cell) {
        if (!place.busy() && client.level.getBlockState(cell).canBeReplaced()) {
            place.begin(client, BlockPlacement.find(client, cell, Items.COBWEB, client.player.getEyePosition(), false));
        }
        place.tick(client);
    }

    /** Two webs on the own spot: nobody can hit through them while the bot eats. */
    private boolean bubble(Minecraft client, Player threat) {
        var player = client.player;
        int age = player.tickCount - bubbleSince;
        if (!bubbling) {
            if (!retreating() || threat == null || player.tickCount < bubbleReady || !player.onGround()
                    || player.tickCount - retreatSince < BUBBLE_AFTER || player.distanceTo(threat) > BUBBLE_RANGE
                    || trapped(client, threat) || threat.getMainHandItem().has(DataComponents.KINETIC_WEAPON)
                    || player.isInWater() || webs(client) < 2 || place.busy() || itemUse.busy() || inWeb(client)) return false;
            bubbling = true;
            bubbleSince = player.tickCount;
            age = 0;
        }
        BlockPos next = nextOwnWeb(client);
        boolean lost = next != null && !place.busy() && (webs(client) == 0 || age > BUBBLE_AFTER);
        if (!retreating() || lost || age > BUBBLE_TICKS) {
            bubbling = false;
            bubbleReady = player.tickCount + BUBBLE_COOLDOWN;
            place.finish(client);
            return false;
        }
        doing("Healing in a web bubble");
        note(next == null ? "nobody can hit through the webs" : "webbing the own spot");
        if (next != null) webSelf(client, next);
        return true;
    }

    /** Cuts the webs the bot is stuck in with the sword. */
    private boolean breakOut(Minecraft client) {
        var player = client.player;
        if (place.busy() || itemUse.busy() || player.isUsingItem() || SlotSelection.isOwned()) return false;
        BlockPos stuck = null;
        for (BlockPos cell : BlockPos.betweenClosed(player.getBoundingBox().deflate(1.0e-3))) {
            // From the top: the web around the head is in the way of everything below.
            if (web(client, cell) && (stuck == null || cell.getY() > stuck.getY())) stuck = cell.immutable();
        }
        if (stuck == null) return false;
        breaking = true;
        holdWeapon(client);
        doing("Stuck in a web");
        note("cutting it");
        SaturnClient.ROTATIONS.requestExact(RotationUtils.lookAt(player.getEyePosition(), Vec3.atCenterOf(stuck)),
                ROTATION_PRIORITY, MoveFix.SILENT);
        return true;
    }

    @Override
    protected void act(Minecraft client) {
        if (place.tickInput(client) && !bubbling && !webbingIn) webbedAt = client.player.tickCount;
        mine(client, breaking && client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && web(client, hit.getBlockPos()));
    }

    /** Holds the attack key: the game resets block breaking in every tick the key is up. */
    private void mine(Minecraft client, boolean down) {
        if (down || mining) client.options.keyAttack.setDown(down);
        mining = down;
    }

    @Override
    protected void think(Minecraft client, Player target) {
        noticeShield(client, target);
        if (!place.busy() && !itemUse.busy() && !SlotSelection.isOwned() && webs(client) > 0) chooseWeb(client, target);
        place.tick(client);
    }

    private void noticeShield(Minecraft client, Player target) {
        Vec3 sound = brokenShield;
        if (sound == null) return;
        brokenShield = null;
        double distance = target.position().distanceToSqr(sound);
        // Both players stand close together, and it may have been the own shield.
        if (distance < SOUND_RANGE_SQR && distance < client.player.position().distanceToSqr(sound)) stunnedAt = client.player.tickCount;
    }

    private void chooseWeb(Minecraft client, Player target) {
        int now = client.player.tickCount;
        if (now - webbedAt < DRAIN_MEMORY && web(client, source(client, target.blockPosition(), FluidTags.WATER), "draining their water with a web")) return;
        if (web(client, source(client, client.player.blockPosition(), FluidTags.LAVA), "covering lava with a web")) return;
        // One web is enough: a second one would only shield them from our hits.
        if (now - webbedAt < WEB_COOLDOWN || trapped(client, target)) return;
        double distance = client.player.distanceTo(target);
        BlockPos feet = landing(client, target);
        if (retreating()) {
            if (distance < RETREAT_WEB_RANGE && webFeet(client, target, feet, "webbing them to get away")) return;
            return;
        }
        int sinceBreak = now - stunnedAt;
        boolean stunned = sinceBreak < STUN_WINDOW;
        boolean popped = target.hurtTime > 0 && (WeaponShot.motion(target).y > POP_SPEED || target.hurtTime <= POPPED_HURT_TIME);
        if (stunned && !popped && sinceBreak < POP_WAIT) {
            note("shield broken, hitting again to pop them up");
            return;
        }
        boolean spare = webs(client) > spareWebs();
        if ((stunned || spare) && (target.onGround() || stunned) && againstWall(client, target)
                && web(client, target.blockPosition().above(), "head web, they are against a wall")) return;
        if (stunned && webFeet(client, target, feet, "stun web, they are popped up with no shield")) return;
        if (distance < WEB_RANGE && shieldDown(client)
                && webFeet(client, target, feet, "my shield is down, webbing them")) return;
        if (style() != AGGRESSIVE && distance < WEB_RANGE && BotMelee.open(target) && target.getTicksUsingItem() < EATEN_TICKS
                && webFeet(client, target, feet, "webbing them while they eat")) return;
        Vec3 inward = client.player.position().subtract(target.position()).multiply(1, 0, 1).normalize();
        if (style() == PASSIVE && spare && now - webbedAt > HIT_WEB_COOLDOWN && distance > RUSH_FROM && distance < WEB_RANGE
                && target.onGround() && target.hurtTime == 0 && WeaponShot.motion(target).dot(inward) > RUSH_SPEED
                && webFeet(client, target, feet, "webbing the floor in front of them")) return;
        boolean landed = target.getId() == attackedId && now - attackedAt < HIT_WINDOW && target.hurtTime > 0;
        if (style() != AGGRESSIVE && spare && landed && now - webbedAt > HIT_WEB_COOLDOWN && !ShieldStates.INSTANCE.isUsingItem(target)) {
            webFeet(client, target, feet, "webbing them after a hit");
        }
    }

    /** Ground-level block they will be in once the web arrives: knockback carries them on, and ping adds to it. */
    private static BlockPos landing(Minecraft client, Player target) {
        double lead = Math.min(MAX_LEAD_TICKS, 2 + Targets.latencyTicks(client));
        Vec3 motion = WeaponShot.motion(target);
        // Knockback fades quickly, so the path is shorter than speed times ticks.
        double path = (1 - Math.pow(0.91, lead)) / (1 - 0.91);
        BlockPos cell = BlockPos.containing(target.getX() + motion.x * path, target.getY() + 0.1, target.getZ() + motion.z * path);
        for (int down = 0; down < 2 && client.level.getBlockState(cell.below()).canBeReplaced(); down++) cell = cell.below();
        return cell;
    }

    private boolean webFeet(Minecraft client, Player target, BlockPos predicted, String reason) {
        return web(client, predicted, reason) || !predicted.equals(target.blockPosition()) && web(client, target.blockPosition(), reason);
    }

    private boolean web(Minecraft client, BlockPos cell, String reason) {
        if (cell == null || !client.level.getBlockState(cell).canBeReplaced()
                || new AABB(cell).intersects(client.player.getBoundingBox().inflate(0.1))) return false;
        if (!place.begin(client, BlockPlacement.find(client, cell, Items.COBWEB, client.player.getEyePosition(), false))) return false;
        note(reason);
        return true;
    }

    /** A single source block someone poured out next to {@code center}; null in lakes, where webs would be wasted. */
    private static BlockPos source(Minecraft client, BlockPos center, TagKey<Fluid> fluid) {
        BlockPos nearest = null;
        int count = 0;
        for (BlockPos cell : BlockPos.betweenClosed(center.offset(-2, -1, -2), center.offset(2, 2, 2))) {
            var state = client.level.getFluidState(cell);
            if (!state.isSource() || !state.is(fluid) || !client.level.getBlockState(cell).canBeReplaced()) continue;
            if (++count > DRAIN_LIMIT) return null;
            if (nearest == null || cell.distSqr(center) < nearest.distSqr(center)) nearest = cell.immutable();
        }
        return nearest;
    }

    private static boolean againstWall(Minecraft client, Player target) {
        BlockPos head = target.blockPosition().above();
        AABB reach = target.getBoundingBox().inflate(WALL_REACH, 0, WALL_REACH);
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockPos wall = head.relative(side);
            if (client.level.getBlockState(wall).isFaceSturdy(client.level, wall, side.getOpposite()) && reach.intersects(new AABB(wall))) return true;
        }
        return false;
    }

    private static boolean shieldDown(Minecraft client) {
        var player = client.player;
        var held = player.getOffhandItem();
        if (held.is(Items.SHIELD)) return player.getCooldowns().isOnCooldown(held);
        int slot = InventoryUtils.findHotbar(player.getInventory(), Items.SHIELD);
        return slot >= 0 && player.getCooldowns().isOnCooldown(player.getInventory().getItem(slot));
    }

    private static boolean trapped(Minecraft client, Player target) {
        return web(client, target.blockPosition()) || web(client, target.blockPosition().above());
    }

    private static boolean inWeb(Minecraft client) {
        for (BlockPos cell : BlockPos.betweenClosed(client.player.getBoundingBox().deflate(1.0e-3))) if (web(client, cell)) return true;
        return false;
    }

    private static boolean web(Minecraft client, BlockPos cell) {
        return client.level.getBlockState(cell).is(Blocks.COBWEB);
    }

    private static int webs(Minecraft client) {
        int webs = 0;
        var inventory = client.player.getInventory();
        for (int slot = 0; slot < 9; slot++) if (inventory.getItem(slot).is(Items.COBWEB)) webs += inventory.getItem(slot).getCount();
        return webs;
    }

    /** A trapped enemy without a shield gets no room; otherwise the SMP spacing applies. */
    @Override
    protected double spacing(Minecraft client, Player target) {
        if (trapped(client, target) && !ShieldStates.INSTANCE.isUsingItem(target)) {
            note("they are webbed, staying on them");
            return 2.6;
        }
        return super.spacing(client, target);
    }

    @EventHandler
    private void onAttack(AttackEvent event) {
        if (event.client().player == null) return;
        attackedId = event.entityId();
        attackedAt = event.client().player.tickCount;
    }

    @EventHandler
    private void onIncoming(IncomingPacketEvent event) {
        if (event.packet() instanceof ClientboundSoundPacket sound && sound.getSound() == SoundEvents.SHIELD_BREAK) {
            brokenShield = new Vec3(sound.getX(), sound.getY(), sound.getZ());
        }
    }
}
