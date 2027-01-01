package dev.saturnclient.systems.bots;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.IncomingPacketEvent;
import dev.saturnclient.events.InputEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.settings.Setting;
import dev.saturnclient.systems.bots.BotSupplies.Need;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.combat.AutoGAppleModule;
import dev.saturnclient.systems.modules.combat.TriggerbotModule;
import dev.saturnclient.systems.modules.combat.CriticalsModule;
import dev.saturnclient.systems.modules.combat.SprintResetModule;
import dev.saturnclient.systems.modules.combat.ShieldbreakerModule;
import dev.saturnclient.systems.modules.combat.StunSlamModule;
import dev.saturnclient.systems.modules.combat.AutoMaceModule;
import dev.saturnclient.systems.modules.combat.SpearMaceModule;
import dev.saturnclient.systems.modules.combat.SpearSwapModule;
import dev.saturnclient.systems.modules.combat.BlockHitModule;
import dev.saturnclient.systems.modules.combat.ClickerModule;
import dev.saturnclient.systems.modules.combat.SilentAimModule;
import dev.saturnclient.systems.modules.combat.AimbotModule;
import dev.saturnclient.systems.modules.combat.KillauraModule;
import dev.saturnclient.systems.modules.player.AutoEatModule;
import dev.saturnclient.systems.modules.player.TeamsModule;
import dev.saturnclient.systems.modules.player.TotemFlowModule;
import dev.saturnclient.systems.stars.BotUnlock;
import dev.saturnclient.utils.combat.MeleeWeapons;
import dev.saturnclient.utils.combat.TargetFinder;
import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.projectile.WeaponShot;
import dev.saturnclient.utils.rotation.Rotation;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Shared brain of the PvP bots: picks a target, walks to it, keeps the right spacing, backs off to heal and restock,
 * and runs Saturn's own combat modules for the fighting. One bot runs at a time. It carries on after a death and in
 * the next world, because duel servers move players to a new world for every match.
 */
public abstract class PvpBotModule extends Module implements AdvancedSettings {
    private static final double KEEP_TARGET_BONUS = 4;
    private static final double ATTACKER_BONUS = 6;
    private static final double HEALTH_WEIGHT = 0.4;
    private static final int ATTACKER_MEMORY = 100;
    private static final double PATH_DISTANCE = 6;
    private static final double RETREAT_MARGIN = 6;
    /** Running from someone who keeps up only loses the fight, so the bot turns around after this long. */
    private static final int RUN_TICKS = 80;
    private static final int STAND_TICKS = 100;
    private static final double FINISH_LEAD = 3;
    private static final double CLOSE_FIGHT = 4.5;
    /** Eating takes 32 ticks without a single hit, so never twice in a row with the enemy in reach. */
    private static final int BITE_COOLDOWN = 100;
    /** Toe to toe, an apple is only worth it from here on. */
    private static final int BITE_HEALTH = 8;
    /** An enemy this low is worth chasing for every playstyle. */
    private static final int FINISH_HEALTH = 5;
    /** Leaving a losing trade only makes sense while there is something to heal. */
    private static final int TRADE_HEALTH = 13;
    private static final int OPENING_TICKS = 12;
    private static final int OPENING_PATIENCE = 100;
    private static final int RESET_TICKS = 45;
    private static final double RESET_DISTANCE = 10;
    private static final double RESET_FALL = 2.5;
    /** Letting them come: stands its ground from this distance on, and goes in itself when nothing happens. */
    private static final double HOLD_DISTANCE = 4.5;
    private static final int HOLD_PATIENCE = 120;
    private static final int TURN_SPEED = 30;
    private static final int HIT_TURN_SPEED = 45;
    private static final int MAX_DROP = 3;
    private static final int REGEAR_POTS = 2;
    private static final int AIM_RANGE = 5;
    private static final int LAUNCH_COOLDOWN = 30;
    private static final double LUNGE_CHASE = 5.5;
    private static final int CATCH_COOLDOWN = 60;
    private static final double CATCH_RANGE = 5;
    private static final double CATCH_LIMIT = 16;
    private static final int PEARL_TICKS = 22;
    private static final double WAIT_DISTANCE = 7;
    private static final double WIND_SPEED = 1.5;
    private static final double WIND_FLIGHT = 5;
    /** Shorter falls do next to no damage. */
    private static final double CATCH_FALL = 4;
    /** Switching, aiming and the flight of the charge, in ticks. */
    private static final int CATCH_TICKS = 3;
    private static final double LEAD_TICKS = 3;
    private static final double MAX_CHASE_LEAD = 10;
    private static final double RUN_SPEED = 0.28;
    private static final double AIM_DEAD_ON = 0.06;
    private static final int STRAFE_MIN_TICKS = 8;
    private static final int STRAFE_MAX_TICKS = 20;
    private static final int COVER_TICKS = 15;
    private static final double PEARL_AWAY_DISTANCE = 9;
    private static final int PEARL_AWAY_COOLDOWN = 160;
    private static final int PEARL_SEARCH_TICKS = 10;
    /** An enemy already being fought stays the target this far, or a pearl to safety would end the fight. */
    private static final double CHASE_RANGE = 64;
    /** A pearl landing costs 5 health. */
    private static final float PEARL_HEALTH = 6;
    /** Pearling onto somebody who eats, runs or is nearly dead pays off from here on; closer it is quicker to walk. */
    private static final double PEARL_ON_THEM = 7;
    /** Every combo knocks them 6 blocks away, and running after that keeps the combo going better than a pearl. */
    private static final double PEARL_CHASE = 9;
    private static final double PEARL_LIMIT = 48;
    private static final double JUGGLE_FROM = 4.5;
    private static final double JUGGLE_LIMIT = 16;
    private static final double PEARL_MISS = 3;
    private static final int AGGRO_COOLDOWN = 50;
    /** With only a stack of 16 left, the pearls have to last. */
    private static final int AGGRO_SAVING_COOLDOWN = 120;
    private static final int FEW_PEARLS = 16;
    private static final int PEARL_LEAD = 14;
    private static final double RUNNING_AWAY = 0.12;
    /** Below 6 hearts, or 4 hearts behind, they have to heal soon. */
    private static final int WEAK = 12;
    private static final int FAR_BEHIND = 8;
    private static final int LAST_HITS = 5;
    /** An enemy who was in reach this recently got away by a pearl, a blast or a big hit. */
    private static final int JUST_LEFT = 40;
    private static final double IN_REACH = 5;
    private static final int PRESSURE_LEAD = 6;
    /** After losing a totem a pearl is for getting away. */
    private static final int AFTER_POP = 60;
    private static final int HUNT_TICKS = 400;
    private static final double HUNT_DONE = 5;
    private static final double TELEPORTED = 40;
    /** Sprinting stops at 6. */
    private static final int HUNGRY = 14;
    private static final int NOT_FULL = 19;
    /** A meal that does not start within this time is not going to; then the fight goes on for a while first. */
    private static final int MEAL_START = 30;
    private static final int MEAL_PAUSE = 200;
    private static final double MEAL_DISTANCE = 12;
    private static final double MEAL_LEAST = 6;
    private static final int KNOWN_FIGHTS = 3;
    private static final String ADAPTIVE = "Adaptive";
    private static final int POTION_COOLDOWN = 12;
    private static final int SUPPLY_TICKS = 5;
    private static final int REGEAR_RETREAT_TICKS = 100;
    private static final int REGEAR_FIGHT_TICKS = 400;
    private static final double REGEAR_DISTANCE = 16;
    private static final double REGEAR_HIDDEN_DISTANCE = 8;
    private static final double THREAT_DISTANCE = 5;
    private static final double AIM_FROM = 6;
    /** Modules that would swing, jump or change the slot in the middle of the bot's own hits. */
    private static final List<Class<? extends Module>> OWN_HITS = List.of(KillauraModule.class, TriggerbotModule.class,
            CriticalsModule.class, SprintResetModule.class, ShieldbreakerModule.class,
            StunSlamModule.class, AutoMaceModule.class, SpearMaceModule.class, SpearSwapModule.class, BlockHitModule.class,
            ClickerModule.class, SilentAimModule.class, AimbotModule.class);
    private static final int THREAT_RANGE = 48;
    private static final Set<Class<? extends Module>> REGEAR_MODULES = Set.of(TotemFlowModule.class, AutoGAppleModule.class);
    private static PvpBotModule active;

    private final BotGuard guard = new BotGuard();
    private final BotCatch caught = new BotCatch();
    private final BotMeal meal = new BotMeal();
    protected final BotItemUse itemUse = new BotItemUse();
    private final BotDig dig = new BotDig();
    protected final BotMelee melee = new BotMelee();
    protected final BotMace mace = new BotMace();
    private final Map<String, Playstyle> playstyles = new LinkedHashMap<>();
    private final boolean totems;
    private final ModeSetting playstyle;
    private final IntSetting range;
    private final BooleanSetting move;
    private final BooleanSetting camera;
    private final BooleanSetting aggroPearl;
    private final BooleanSetting learn;
    private final BotStudy study = new BotStudy();
    private final BotFightLog fight = new BotFightLog();

    private final BotNavigator navigator = new BotNavigator();
    private final BotSupplies supplies = new BotSupplies();
    private final BotRegear regear = new BotRegear();
    private BotLoadout loadout;
    private LocalPlayer player;
    private ClientLevel level;
    private Player target;
    private Vec3 direction = Vec3.ZERO;
    private boolean jump;
    private boolean retreating;
    private boolean lowHealth;
    private int lowSince;
    private int lastBite;
    private int side = 1;
    private int sideSince;
    private int launchReady;
    private int openingAt;
    private int resetUntil;
    private boolean dove;
    private int held;
    private int catchReady;
    private int caughtAt;
    private Player attacker;
    private int attackedAt;
    private boolean hitNow;
    private int lastHurtTime;
    private int aggroReady;
    private boolean eats;
    private int mealSince;
    private int mealReady;
    private int inReachAt;
    private volatile int poppedAt;
    private UUID rival;
    private Vec3 lastSeen;
    private int lastSeenAt;
    private Vec3 lastPosition = Vec3.ZERO;
    private Vec3 cover;
    private int coverPlanned;
    private int pearlReady;
    private int potionReady;
    private String leaving;
    private int regearRetreatSince;
    private String doing = "";
    private String why = "";
    private boolean healthy = true;

    /**
     * {@code totems} keeps a totem in the offhand for bots that do not manage it themselves. The first playstyle is the
     * default.
     */
    protected PvpBotModule(String name, String description, boolean totems, Playstyle... styles) {
        super(name, description, Category.BOTS);
        this.totems = totems;
        for (Playstyle style : styles) playstyles.put(style.name(), style);
        var names = new ArrayList<>(playstyles.keySet());
        names.add(ADAPTIVE);
        playstyle = addSetting(new ModeSetting("Playstyle", styles[0].name(), names.toArray(String[]::new)));
        range = addSetting(new IntSetting("Target range", 32, 4, 64));
        move = addSetting(new BooleanSetting("Auto move", true));
        camera = addSetting(new BooleanSetting("Turn camera", true));
        aggroPearl = addSetting(new BooleanSetting("Aggro pearl", true));
        learn = addSetting(new BooleanSetting("Learn from fights", true));
    }

    @Override
    public boolean advanced(Setting<?> setting) {
        return setting == aggroPearl || setting == learn;
    }

    private boolean adaptive() {
        return playstyle.get().equals(ADAPTIVE);
    }

    protected final Playstyle style() {
        // A config from another version can hold a name that is gone.
        if (adaptive()) return List.copyOf(playstyles.values()).get(study.choose("playstyle", playstyles.size()));
        Playstyle style = playstyles.get(playstyle.get());
        return style != null ? style : playstyles.values().iterator().next();
    }

    @Override
    public String description() {
        // The base constructor may ask before the playstyles are there.
        if (playstyle == null) return super.description();
        if (adaptive()) return super.description() + " Adaptive: remembers every opponent and picks the playstyle that works best against them.";
        return super.description() + " " + style().name() + ": " + style().about();
    }

    /** Turns the running bot off, and Auto Bot with it, and hands back everything it borrowed. */
    public static void stopActive() {
        AutoBotModule.stopRunning();
        if (active != null) active.setEnabled(false);
    }

    /** True from switching a bot or Auto Bot on until it is switched off, also between fights. */
    public static boolean running() {
        return active != null || AutoBotModule.running();
    }

    static PvpBotModule active() {
        return active;
    }

    /** False after the bot stopped because of an error of its own. */
    final boolean healthy() {
        return healthy;
    }

    @Override
    public boolean locked() {
        return BotUnlock.locked(this);
    }

    /** How well this bot fits what the player carries and where they stand; 0 when it cannot fight at all. */
    protected abstract int suitability(Minecraft client);

    /** True while the bot is in the middle of something a switch to another bot would break. */
    protected boolean busy(Minecraft client) {
        return itemUse.busy() || regear.busy() || SlotSelection.isOwned() || !client.player.onGround();
    }

    /** What the bot is doing and the reason, for the thoughts display. */
    final String doing() {
        return doing;
    }

    final String why() {
        String problem = loadout == null ? null : loadout.problem();
        return problem != null ? problem : why;
    }

    private void say(String doing, String why) {
        this.doing = doing;
        this.why = why;
    }

    /** Replaces the reason shown for the current tick. */
    protected final void note(String reason) {
        why = reason;
    }

    /** Items of this bot's kit to keep in the hotbar and to restock, most important first. */
    protected List<Need> kit() {
        return List.of();
    }

    /** True for bots that dive on purpose, so only lava, fire and the void count as danger in the air. */
    protected boolean fallsOnPurpose() {
        return false;
    }

    /** A spot this bot would rather fight from, or null to just keep its distance. */
    protected Vec3 standPoint(Minecraft client, Player target) {
        return null;
    }

    /** Called with the rest of the input, for bots that use items over several ticks. */
    protected void act(Minecraft client) {
    }

    /** Chooses which modules run this tick. {@code target} is null while no enemy is in range. */
    protected abstract void equip(Minecraft client, BotLoadout loadout, Player target);

    /** Distance between the two players this bot wants to fight at. */
    protected double spacing(Minecraft client, Player target) {
        return 2.7;
    }

    /** Extra behaviour while a target is present, before movement is decided. */
    protected void think(Minecraft client, Player target) {
    }

    protected void started(Minecraft client) {
    }

    protected void stopped(Minecraft client) {
    }

    /** True for bots that swing by themselves this tick instead of leaving it to KillAura. */
    protected boolean swings(Minecraft client) {
        return false;
    }

    /** True while the player's own attack modules stay off, also in the moments the bot itself does not hit. */
    protected boolean hitsAlone(Minecraft client) {
        return swings(client);
    }

    protected final Playstyle.Approach approach() {
        return style().approach();
    }

    /** How the bot moves in and out between its own hits. */
    private BotMelee.Footwork footwork() {
        boolean presses = approach() == Playstyle.Approach.AGGRESSIVE || ledByLead() && presses(target)
                || approach() == Playstyle.Approach.PATIENT && health(target) <= FINISH_HEALTH;
        return study.footwork(presses ? BotMelee.Footwork.PRESS : BotMelee.Footwork.COMBO);
    }

    private boolean ledByLead() {
        return approach() == Playstyle.Approach.SAFE_AGRO || approach() == Playstyle.Approach.DEFENSIVE;
    }

    /** Whether the playstyle goes after this enemy right now, or leaves it to them to come closer. */
    protected final boolean presses(Player target) {
        double lead = health() - health(target);
        return switch (approach()) {
            // Below 6 hearts, or 4 hearts behind, an enemy cannot afford a trade any more.
            case SAFE_AGRO -> lead >= 0 && (health(target) <= 12 || lead >= 8);
            case DEFENSIVE -> lead >= 0;
            case PATIENT -> health(target) <= FINISH_HEALTH;
            default -> true;
        };
    }

    /**
     * For {@link Playstyle.Approach#OPPORTUNIST}: the enemy is busy, in the air after a hit or nearly dead. Without an
     * opening for a while it goes in anyway.
     */
    protected final boolean opening(Player target) {
        int now = player.tickCount;
        if (target.hurtTime > 0 || BotMelee.open(target) || health(target) <= FINISH_HEALTH) openingAt = now;
        boolean open = now - openingAt < OPENING_TICKS || now - openingAt > OPENING_PATIENCE;
        if (now - openingAt > OPENING_PATIENCE + OPENING_TICKS || openingAt > now) openingAt = now;
        return open;
    }

    /** For {@link Playstyle.Approach#HIT_AND_RUN}: the big hit is over, get away before the next one. */
    protected final void reset() {
        if (approach() == Playstyle.Approach.HIT_AND_RUN) resetUntil = player.tickCount + RESET_TICKS;
    }

    protected static float health(Player other) {
        return BotVitals.health(other);
    }

    /** The playstyle keeps the pressure up all the time. */
    protected final boolean aggressive() {
        return style().name().equals("Aggressive");
    }

    /** Health at which the bot backs off to heal. */
    protected int retreatAt() {
        return style().retreat();
    }

    protected boolean strafes() {
        return true;
    }

    /** True while the bot stands still and turns the camera itself. */
    protected boolean concentrates() {
        return false;
    }

    /** Jump key for flight control; walking jumps are handled here already. */
    protected boolean extraJump(Minecraft client) {
        return false;
    }

    protected boolean managesTotem() {
        return false;
    }

    @Override
    protected void onEnable() {
        var client = Minecraft.getInstance();
        if (active != null && active != this) active.setEnabled(false);
        if (client.player == null || client.level == null) {
            setEnabled(false);
            return;
        }
        active = this;
        healthy = true;
        loadout = new BotLoadout(this);
        begin(client);
    }

    /** Starts over with the current player, whose tick count begins at 0 after a respawn. */
    private void begin(Minecraft client) {
        player = client.player;
        level = client.level;
        clearPlan();
        supplies.reset();
        melee.reset();
        guard.reset();
        dig.stop(Minecraft.getInstance());
        regear.reset();
        mealReady = launchReady = catchReady = pearlReady = aggroReady = potionReady = resetUntil = held = 0;
        BotVitals.reset();
        lastSeen = null;
        lastPosition = player.position();
        openingAt = player.tickCount;
        dove = false;
        attacker = null;
        leaving = null;
        lastHurtTime = 0;
        sideSince = coverPlanned = 0;
        inReachAt = poppedAt = -AFTER_POP;
        meal.reset();
        lastBite = player.tickCount - BITE_COOLDOWN;
        regearRetreatSince = player.tickCount - REGEAR_FIGHT_TICKS - REGEAR_RETREAT_TICKS;
        say("Starting", "");
        started(client);
    }

    @Override
    protected void onDisable() {
        var client = Minecraft.getInstance();
        fight.end("the bot was switched off");
        study.end(null);
        guard.lower(client);
        caught.finish(client);
        itemUse.finish(client);
        mace.finish(client);
        dig.stop(client);
        regear.stop(client);
        if (loadout != null) {
            if (client.player != null && client.player == player) stopped(client);
            loadout.release();
            loadout = null;
        }
        clearPlan();
        player = null;
        level = null;
        attacker = null;
        if (active == this) active = null;
    }

    private void clearPlan() {
        target = null;
        direction = Vec3.ZERO;
        jump = false;
        retreating = lowHealth = false;
        cover = null;
        navigator.reset();
    }

    @Override
    public void tick(Minecraft client) {
        healthy = false;
        boolean moved = client.player != player || client.level != level;
        if (!player.isAlive()) {
            fight.died(player);
            study.end(false);
        } else if (moved) {
            fight.end("moved to another world or respawned, last seen: " + doing);
            study.end(null);
        }
        if (moved) {
            release(client);
            begin(client);
        }
        if (player.isAlive()) {
            Player before = target;
            update(client);
            log(client, before);
        } else idle(client, "Waiting", "for the respawn");
        healthy = true;
    }

    private void log(Minecraft client, Player before) {
        // Between fights there is nothing to log, and a dead enemy is no longer chosen as the target.
        if (before != null && before.isDeadOrDying() && target != before) {
            fight.enemyDied();
            if (before.getUUID().equals(study.enemy())) study.end(true);
            lastSeen = null;
        }
        if (isEnabled()) fight.tick(client, name(), target, doing, why(), hitNow);
    }

    private void release(Minecraft client) {
        guard.lower(client);
        caught.finish(client);
        itemUse.finish(client);
        mace.finish(client);
        dig.stop(client);
        regear.stop(client);
        loadout.restart();
    }

    /** Keeps still with every borrowed module off. */
    private void idle(Minecraft client, String doing, String why) {
        paused(client);
        release(client);
        clearPlan();
        say(doing, why);
    }

    /** False in lobbies and before the kit arrives. */
    private boolean armed(Minecraft client) {
        if (!BotInventory.owns(client, stack -> MeleeWeapons.isWeapon(stack) || stack.is(Items.END_CRYSTAL)
                || stack.is(Items.RESPAWN_ANCHOR) || stack.is(Items.TNT_MINECART))) return false;
        // Lobbies hand out swords as menu buttons, but no armor to go with them.
        return client.gameMode.getPlayerMode() != GameType.ADVENTURE || !player.getItemBySlot(EquipmentSlot.CHEST).isEmpty()
                || !player.getItemBySlot(EquipmentSlot.LEGS).isEmpty();
    }

    private void update(Minecraft client) {
        direction = Vec3.ZERO;
        hitNow = false;
        mace.track(player);
        guard.watch(player, target);
        jump = false;
        if (client.gameMode == null) return;
        Player threat = TargetFinder.nearest(client, true, other -> player.distanceTo(other) <= THREAT_RANGE, player::distanceToSqr);
        // Before the screen check: the open shulker box is a screen.
        regear.tick(client, threat != null && player.distanceTo(threat) < THREAT_DISTANCE && player.hasLineOfSight(threat));
        if (!Gameplay.canAct(client)) {
            if (regear.busy()) say("Regearing", regear.status());
            else paused(client);
            if (!regear.busy()) say("Paused", "a screen is open or the game is in the background");
            return;
        }
        if (!armed(client)) {
            idle(client, "Waiting for a kit", "no weapon in the inventory");
            return;
        }
        noticeAttacker();
        if (!player.onGround()) dove |= mace.fallen() > RESET_FALL || player.isFallFlying();
        else if (dove) {
            dove = false;
            reset();
        }
        target = chooseTarget(client);
        say(target == null ? "Looking for a target" : "Fighting " + target.getName().getString(),
                target == null ? nobody(client) : "");
        if (!managesTotem()) {
            loadout.set(TotemFlowModule.class, "Replace items below", 40);
            loadout.use(TotemFlowModule.class, totems);
        }
        study(client);
        updateRetreat(client);
        eatApples(client);
        eatMeals(client);
        if (!regear.busy()) manageSupplies(client, threat);
        if (regear.busy()) {
            restock(client);
            return;
        }
        if (chore(client, threat)) {
            loadout.rest(REGEAR_MODULES);
            navigator.reset();
            itemUse.tick();
            return;
        }
        aimSettings();
        if (hitsAlone(client)) loadout.block(OWN_HITS);
        else loadout.unblock();
        equip(client, loadout, target);
        if (fallsOnPurpose() && target != null) blowAway(client);
        splashHeal(client);
        if (fallsOnPurpose()) catchFall(client);
        if (target != null) {
            SaturnClient.TARGETS.report(target);
            holdWeapon(client);
            if (!eats) {
                pearlOntoThem(client);
                think(client, target);
            }
            if (!isEnabled()) return;
        }
        if (!player.isFallFlying()) {
            if (target != null && move.get() && !concentrates()) planMovement(client);
            else {
                navigator.reset();
                dig.stop(client);
                if (target == null && move.get()) hunt();
            }
            if (move.get() && !player.onGround() && !player.isInWater()) steerInAir(client);
        }
        itemUse.tick();
        caught.tick(client);
        if (target != null && (guard.running() || guard.raised())) {
            // Running needs the camera ahead to sprint; a shield only covers the side it faces.
            Vec3 eyes = player.getEyePosition();
            Rotation face = RotationUtils.lookAt(eyes, guard.running() && direction != Vec3.ZERO ? eyes.add(direction) : target.getEyePosition());
            BotMelee.look(face, camera.get(), 180);
            return;
        }
        if (target == null) {
            if (direction != Vec3.ZERO) BotMelee.look(RotationUtils.lookAt(player.getEyePosition(), player.getEyePosition().add(direction)), camera.get(), TURN_SPEED);
            return;
        }
        if (swings(client)) {
            melee.footwork(footwork());
            melee.watch(player, target, hitNow && attacker == target);
            if (mace.planLunge(client, target)) {
                note("lunging onto the enemy");
                return;
            }
            mace.aim(client, target, camera.get());
            if (!retreating() && !concentrates() && BotMelee.gap(player, target) < AIM_FROM) {
                BotMelee.look(BotMelee.aim(player, target), camera.get(), HIT_TURN_SPEED);
                return;
            }
        }
        if (camera.get() && !concentrates()) turnCamera(client);
    }

    /** Everything but healing waits while the shulker box is out. */
    private void restock(Minecraft client) {
        itemUse.finish(client);
        loadout.rest(REGEAR_MODULES);
        say("Regearing", regear.status());
        Vec3 goal = regear.goal(client);
        if (goal == null) {
            navigator.reset();
            return;
        }
        Vec3 offset = goal.subtract(player.position());
        direction = offset.horizontalDistance() > 1.5 ? navigator.towards(player, level, goal, MAX_DROP)
                : navigator.safe(player, level, BotNavigator.flat(offset), MAX_DROP);
        jump = navigator.wantsJump(player, level);
    }

    @Override
    public void tickInput(Minecraft client) {
        if (client.player != player || player == null || !Gameplay.canAct(client) || client.gameMode == null) {
            itemUse.finish(client);
            guard.lower(client);
            return;
        }
        regear.tickInput(client);
        if (regear.busy()) {
            guard.lower(client);
            return;
        }
        // A shield stops a whole smash, so with one at hand there is no need to run.
        boolean raise = target != null && !itemUse.busy() && guard.dived(player, target);
        if (guard.hold(client, raise)) {
            note("shield up against their mace");
            return;
        }
        itemUse.tickInput(client);
        caught.tickInput(client);
        mace.restore(client);
        if (target != null && swings(client) && !mace.lunge(client) && !mace.strike(client, target) && !mace.diving(player)) {
            melee.strike(client, target, !retreating() && study.crits(), mace);
        }
        act(client);
    }

    private void noticeAttacker() {
        hitNow = player.hurtTime > lastHurtTime;
        lastHurtTime = player.hurtTime;
        if (!hitNow) return;
        var source = player.getLastDamageSource();
        if (source != null && source.getEntity() instanceof Player other && other != player) {
            attacker = other;
            attackedAt = player.tickCount;
        }
    }

    private boolean attackedBy(Player other) {
        return other == attacker && player.tickCount - attackedAt < ATTACKER_MEMORY;
    }

    /** Lowest score wins: close, weak, already being fought, or hitting us right now. */
    private double targetScore(Player other) {
        return player.distanceTo(other) + health(other) * HEALTH_WEIGHT
                - (attackedBy(other) ? ATTACKER_BONUS : 0) - (other == target ? KEEP_TARGET_BONUS : 0);
    }

    private Player chooseTarget(Minecraft client) {
        double limit = range.get();
        return TargetFinder.nearest(client, true, other -> player.distanceTo(other)
                <= (other.getUUID().equals(rival) ? Math.max(limit, CHASE_RANGE) : limit), this::targetScore);
    }

    /** Why there is no target, naming the nearest player that Saturn is told to leave alone. */
    private String nobody(Minecraft client) {
        Player nearest = null;
        for (Player other : level.players()) {
            if (other == player || !other.isAlive() || player.distanceTo(other) > range.get()) continue;
            if (nearest == null || player.distanceToSqr(other) < player.distanceToSqr(nearest)) nearest = other;
        }
        if (nearest == null) return "nobody within " + range.get() + " blocks";
        String reason = SaturnClient.FRIENDS.isFriend(nearest) ? "on your friends list"
                : nearest.isSpectator() ? "a spectator"
                : Targets.bot(nearest) ? "filtered out by AntiBot"
                : SaturnClient.MODULES.get(TeamsModule.class).blocks(nearest) ? "on your team" : "not a valid target";
        return "ignoring " + nearest.getName().getString() + ", " + reason;
    }

    /** What the fight depends on in KillAura, whatever the player set it to for their own use. */
    private void aimSettings() {
        loadout.set(KillauraModule.class, "Range", AIM_RANGE);
        loadout.set(KillauraModule.class, "FOV", 360);
        loadout.set(KillauraModule.class, "Silent", true);
        loadout.set(KillauraModule.class, "Aim mode", "Multipoint");
        loadout.set(KillauraModule.class, "Weapon Only", true);
        loadout.set(KillauraModule.class, "Players", true);
        loadout.set(KillauraModule.class, "Hostile mobs", false);
        loadout.set(KillauraModule.class, "Animals", false);
        loadout.set(KillauraModule.class, "Priority", "Closest");
    }

    private List<Need> needs() {
        var needs = new ArrayList<>(kit());
        // Without a weapon in the hotbar KillAura does nothing at all.
        needs.addFirst(new Need("weapons", MeleeWeapons::isWeapon, 1, 0, 0, false));
        needs.add(new Need("healing potions", PvpBotModule::healingPotion, 3, REGEAR_POTS, 14, true));
        needs.add(new Need("golden apples", PvpBotModule::gapple, 1, 1, 1, false));
        needs.add(new Need("totems", stack -> stack.is(Items.TOTEM_OF_UNDYING), 0, 0, 5, false));
        if (carriesPearls()) needs.add(new Need("pearls", stack -> stack.is(Items.ENDER_PEARL), 1, 1, 1, false));
        return needs;
    }

    /** False while the hotbar must stay as it is. */
    protected boolean mayRefill() {
        return !itemUse.busy();
    }

    private void manageSupplies(Minecraft client, Player threat) {
        if (player.tickCount % SUPPLY_TICKS != 0 || !mayRefill()) return;
        var needs = needs();
        if (supplies.refill(client, needs)) return;
        leaving = null;
        boolean quiet = quiet(threat);
        String reason = quiet ? null : errand(client);
        var plan = regear.ready(client) ? BotSupplies.regear(client, needs) : null;
        if (plan != null) {
            if (quiet) {
                if (player.onGround() && !player.isInWater()) regear.begin(client, plan.slot(), needs);
                return;
            }
            if (plan.need().urgent()) reason = "regear";
        }
        if (reason == null || !move.get()) return;
        // Runs for a while, then fights on, so a faster enemy cannot chase the bot forever.
        int since = player.tickCount - regearRetreatSince;
        if (since >= REGEAR_FIGHT_TICKS + REGEAR_RETREAT_TICKS || since < 0) {
            regearRetreatSince = player.tickCount;
            since = 0;
        }
        if (since < REGEAR_RETREAT_TICKS) leaving = reason;
    }

    /** Nobody is near enough to interrupt a regear or a mend. */
    protected final boolean quiet(Player threat) {
        double distance = threat == null ? Double.POSITIVE_INFINITY : player.distanceTo(threat);
        return distance > REGEAR_DISTANCE || distance > REGEAR_HIDDEN_DISTANCE && !player.hasLineOfSight(threat);
    }

    /** What this bot wants to get away from the fight for, as in "Leaving to ...", or null. */
    protected String errand(Minecraft client) {
        return null;
    }

    /** Something the bot does instead of fighting this tick. Return true while it is at it. */
    protected boolean chore(Minecraft client, Player threat) {
        return false;
    }

    /** Called instead of everything else while a screen is open or the game is in the background. */
    protected void paused(Minecraft client) {
    }

    /** False for kits without pearls. */
    protected boolean carriesPearls() {
        return true;
    }

    /** Walks away from a point, or towards it, unless that leads over an edge, for use in {@link #think}. */
    protected final void stepFrom(Vec3 point, boolean away) {
        Vec3 way = away ? player.position().subtract(point) : point.subtract(player.position());
        direction = navigator.safe(player, level, BotNavigator.flat(way), MAX_DROP);
    }

    /** Walks this way for the rest of the tick, for use in {@link #chore}. */
    protected final void walk(Vec3 way) {
        direction = BotNavigator.flat(way);
    }

    /** Who the bot is fighting, or null. */
    protected final Player target() {
        return target;
    }

    protected final BotStudy study() {
        return study;
    }

    protected final boolean hitNow() {
        return hitNow;
    }

    protected final void doing(String text) {
        doing = text;
    }

    private void updateRetreat(Minecraft client) {
        boolean canHeal = gapple(player.getOffhandItem()) || BotInventory.hotbar(client,
                stack -> gapple(stack) || healingPotion(stack));
        boolean losing = style().behind() > 0 && target != null && health() <= TRADE_HEALTH && health(target) - health() >= style().behind();
        lowHealth = canHeal && (losing || BotMath.latch(lowHealth, health(), leaveAt(), RETREAT_MARGIN));
        if (!lowHealth) lowSince = player.tickCount;
        // One or two hits from dying, they do not get the time to heal, even when the bot is hardly better off.
        boolean finishing = target != null && (health(target) + FINISH_LEAD <= health() || health(target) <= LAST_HITS && health() >= health(target) + 2);
        retreating = lowHealth && !finishing && BotMath.runs(player.tickCount - lowSince, RUN_TICKS, STAND_TICKS);
    }

    private double leaveAt() {
        return retreatAt() <= 0 ? 0 : retreatAt() + study.caution();
    }

    /** Follows the fight for the bots' memory, and starts a new chapter for every new opponent. */
    private void study(Minecraft client) {
        if (player.position().distanceTo(lastPosition) > TELEPORTED && lastSeen != null && lastSeen.distanceTo(player.position()) > CHASE_RANGE) lastSeen = null;
        lastPosition = player.position();
        BotVitals.watch(client, target, mace.smash(player));
        if (target == null) return;
        if (!target.getUUID().equals(study.enemy())) {
            study.end(null);
            study.begin(target, name(), learn.get(), retreatAt());
            var habits = study.known();
            if (habits != null && habits.fights >= KNOWN_FIGHTS && habits.dives >= habits.fights) guard.expect(player, target);
        }
        rival = target.getUUID();
        lastSeen = target.position();
        lastSeenAt = player.tickCount;
        if (player.distanceTo(target) < IN_REACH) inReachAt = player.tickCount;
        study.watch(player, target, hitNow && attacker == target, guard.dived(player, target));
        study.pearl(player, target, pearledTo());
        melee.adapt(study.known());
        String recap = study.recap();
        if (recap != null) note(recap);
    }

    /** Runs to where the enemy was last seen, instead of waiting for them to come back healed. */
    private void hunt() {
        int age = player.tickCount - lastSeenAt;
        if (lastSeen == null || age < 0 || age > HUNT_TICKS) return;
        double distance = lastSeen.subtract(player.position()).horizontalDistance();
        if (distance < HUNT_DONE) {
            lastSeen = null;
            return;
        }
        direction = navigator.towards(player, level, lastSeen, MAX_DROP);
        jump = navigator.wantsJump(player, level);
        if (direction != Vec3.ZERO) say("Chasing", "running to where they were last seen, " + (int) distance + " blocks");
    }

    /** Food keeps the health coming back and pays for sprinting and lunges: eats whenever there is room for it. */
    private void eatMeals(Minecraft client) {
        double distance = target == null ? Double.POSITIVE_INFINITY : player.distanceTo(target);
        // Once the steak is in the mouth, it takes a closer enemy to put it away again.
        boolean room = distance > (meal.out() || leaving != null ? MEAL_LEAST : MEAL_DISTANCE) || !player.hasLineOfSight(target);
        int hungry = staysFull() ? NOT_FULL : HUNGRY;
        int now = player.tickCount;
        if (!eats || player.isUsingItem()) mealSince = now;
        else if (now - mealSince > MEAL_START) mealReady = now + MEAL_PAUSE;
        eats = now >= mealReady && room && (target == null || !guard.falling(player, target)) && !itemUse.busy() && !catching() && player.onGround()
                && (player.getFoodData().getFoodLevel() < hungry || player.isUsingItem()) && meal.serve(client);
        if (eats) {
            note("eating to keep the food bar full");
        } else if (!player.isUsingItem()) meal.clear(client);
        loadout.set(AutoEatModule.class, "Hunger", hungry);
        loadout.set(AutoEatModule.class, "Allow gapples", false);
        loadout.set(AutoEatModule.class, "Pause in combat", false);
        loadout.use(AutoEatModule.class, eats);
    }

    /** For bots whose attacks use up food: tops it up at every chance instead of when it runs low. */
    protected boolean staysFull() {
        return false;
    }

    /**
     * Aggro pearl: throws a pearl onto the enemy to stay on them. Aggressive playstyles do it whenever there is a gap to
     * close, the others when the enemy is eating, running or nearly dead and must not get away with it.
     */
    private void pearlOntoThem(Minecraft client) {
        int pearls = BotInventory.count(client, stack -> stack.is(Items.ENDER_PEARL));
        if (pearls > 0 && aggroPearl.get() && carriesPearls() && juggles()) {
            Rotation throwing = BotEscape.pearlAt(player, target);
            if (throwing != null && itemUse.begin(client, stack -> stack.is(Items.ENDER_PEARL), throwing, false)) {
                aggroReady = player.tickCount + AGGRO_COOLDOWN;
                note("pearling onto them in the air");
            }
            return;
        }
        if (pearls == 0 || !aggroPearl.get() || !carriesPearls() || fliesIn(client) || retreating() || itemUse.busy() || catching() || pearlFlying()
                || player.tickCount < aggroReady || player.tickCount - poppedAt < AFTER_POP || player.isInWater() || player.isFallFlying() || !player.hasLineOfSight(target)
                || health() <= PEARL_HEALTH && !player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) return;
        double distance = player.distanceTo(target);
        Vec3 escape = pearledTo();
        Vec3 goal = escape != null ? escape : target.position();
        double away = goal.distanceTo(player.position());
        if (Math.max(distance, away) < PEARL_ON_THEM || away > PEARL_LIMIT) return;
        Vec3 inward = BotNavigator.flat(target.position().subtract(player.position()));
        boolean gone = player.tickCount - inReachAt < JUST_LEFT;
        boolean running = WeaponShot.motion(target).dot(inward) > RUNNING_AWAY && target.hurtTime == 0;
        boolean weak = health() >= health(target) && (health(target) <= WEAK || health() - health(target) >= FAR_BEHIND);
        String reason = escape != null && (aggressive() || weak || presses(target)) ? "pearling after them"
                : BotMelee.open(target) && approach() != Playstyle.Approach.PATIENT ? "aggro pearl, no time for them to heal"
                : distance < PEARL_CHASE || target.hurtTime > 0 && !gone ? null
                : gone && health() - health(target) >= PRESSURE_LEAD ? "aggro pearl, keeping the pressure up"
                : weak ? "aggro pearl, they are weak"
                : aggressive() && (running || distance >= study.pearlFrom()) ? "aggro pearl" : null;
        if (reason == null || escape != null && away < PEARL_ON_THEM) return;
        Rotation throwing = BotEscape.pearlOnto(level, player, goal, escape != null ? Vec3.ZERO : WeaponShot.motion(target).multiply(1, 0, 1), PEARL_LEAD, PEARL_MISS);
        if (throwing == null || !itemUse.beginSteady(client, stack -> stack.is(Items.ENDER_PEARL), throwing)) return;
        aggroReady = player.tickCount + (pearls <= FEW_PEARLS ? AGGRO_SAVING_COOLDOWN : AGGRO_COOLDOWN);
        note(reason);
    }

    /** Whether the bot is about to close the gap in another way, which a pearl would only interrupt. */
    protected boolean fliesIn(Minecraft client) {
        return false;
    }

    /** A smash just sent them flying: a pearl straight at them brings the next hit before they land. */
    private boolean juggles() {
        double distance = player.distanceTo(target);
        return mace.smash(player) > 0 && !target.onGround() && target.getDeltaMovement().y > -0.5 && distance > JUGGLE_FROM && distance < JUGGLE_LIMIT
                && !player.isFallFlying() && !retreating() && !itemUse.busy() && !catching() && health() > PEARL_HEALTH
                && player.tickCount >= aggroReady && player.hasLineOfSight(target);
    }

    /** Where a pearl the enemy threw comes down, or null. */
    private Vec3 pearledTo() {
        for (var pearl : level.getEntitiesOfClass(ThrownEnderpearl.class, target.getBoundingBox().inflate(48))) {
            if (pearl.getOwner() == target) return BotEscape.landing(level, player, pearl.position(), pearl.getDeltaMovement());
        }
        return null;
    }

    /** Eats early at a distance; toe to toe only when it is needed, and with time to hit back in between. */
    private void eatApples(Minecraft client) {
        if (player.isUsingItem() && gapple(player.getUseItem())) lastBite = player.tickCount;
        boolean close = target != null && !retreating && player.distanceTo(target) < CLOSE_FIGHT && player.hasLineOfSight(target);
        boolean biting = lastBite == player.tickCount;
        boolean diving = target != null && guard.falling(player, target);
        // An apple started on the way down costs the smash, and the smash heals nobody but ends fights.
        boolean smashing = !biting && fallsOnPurpose() && target != null && !player.onGround() && player.getDeltaMovement().y < -0.3;
        loadout.use(AutoGAppleModule.class, !diving && !smashing && (biting || !close || player.tickCount - lastBite >= BITE_COOLDOWN));
        float max = Math.max(1, player.getMaxHealth());
        int low = Math.clamp(Math.round(BITE_HEALTH / max * 100), 0, 95);
        int below = close ? low : Math.max(low, style().apples());
        loadout.set(AutoGAppleModule.class, "Eat Below", below);
        loadout.set(AutoGAppleModule.class, "Eat Threshold", Math.min(100, below + 15));
        // "Full Health" would keep eating for as long as the enemy keeps hitting.
        loadout.set(AutoGAppleModule.class, "Eat Until", "Eat One");
        loadout.set(AutoGAppleModule.class, "Respect Absorption", true);
        loadout.set(AutoGAppleModule.class, "When Player Away", false);
        if (health() <= BITE_HEALTH) loadout.set(AutoGAppleModule.class, "Eat Enchanted", true);
    }

    private void splashHeal(Minecraft client) {
        if (player.getHealth() > style().potion() || player.tickCount < potionReady || itemUse.busy() || !player.onGround()) return;
        if (itemUse.begin(client, PvpBotModule::healingPotion, new Rotation(player.getYRot(), 90), false)) {
            potionReady = player.tickCount + POTION_COOLDOWN;
        }
    }

    private static boolean healingPotion(ItemStack stack) {
        return BotSupplies.splash(stack, MobEffects.INSTANT_HEALTH);
    }

    protected final float health() {
        return player.getHealth() + player.getAbsorptionAmount();
    }

    protected final boolean turnsCamera() {
        return camera.get();
    }

    protected final boolean retreating() {
        return retreating || leaving != null || resetting();
    }

    private boolean resetting() {
        return target != null && player.tickCount < resetUntil && player.distanceTo(target) < RESET_DISTANCE;
    }

    /** Stands its ground instead of chasing. */
    private boolean holds(double distance) {
        if (approach() != Playstyle.Approach.PATIENT || distance < HOLD_DISTANCE || presses(target)) {
            if (distance < HOLD_DISTANCE) held = 0;
            return false;
        }
        return ++held < HOLD_PATIENCE;
    }

    private static boolean gapple(ItemStack stack) {
        return stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE);
    }

    private void planMovement(Minecraft client) {
        Vec3 offset = target.position().subtract(player.position());
        double distance = offset.horizontalDistance();
        Vec3 inward = BotNavigator.flat(offset);
        boolean sight = player.hasLineOfSight(target);
        Vec3 stand = null;
        boolean unexplained = why.isEmpty();
        Vec3 dodge = player.onGround() && !guard.raised() ? guard.dodge(player, target) : Vec3.ZERO;
        if (dodge != Vec3.ZERO) {
            direction = navigator.safe(player, level, dodge, MAX_DROP);
            note("running out from under their mace");
        } else if (eats) {
            direction = navigator.safe(player, level, inward.scale(-1), MAX_DROP);
        } else if (retreating()) {
            backOff(client, inward, distance, sight);
        } else if (pearlFlying() && player.onGround() && distance < WAIT_DISTANCE) {
            // Nothing to win on the ground until the pearl arrives, only a hit to take.
            direction = navigator.safe(player, level, inward.scale(-1), MAX_DROP);
            note("keeping away until the pearl lands");
        } else if (!player.onGround() && !player.isInWater() && airborne()) {
            direction = mace.steer(player, target);
            if (unexplained) note("steering onto the target");
        } else if (sight && Math.abs(offset.y) <= 2 && holds(distance)) {
            note("letting them come");
        } else if (distance > Math.max(PATH_DISTANCE, (swings(client) ? 0 : spacing(client, target) + 1)) || !sight || Math.abs(offset.y) > 2) {
            double lead = Math.min(MAX_CHASE_LEAD, distance / RUN_SPEED * 0.5);
            direction = navigator.towards(player, level, sight ? ahead(lead) : target.position(), MAX_DROP);
            jump = navigator.wantsJump(player, level);
            if (direction == Vec3.ZERO && sight) direction = navigator.safe(player, level, inward, MAX_DROP);
            if (unexplained) note(direction == Vec3.ZERO ? "found no safe way there"
                    : sight ? "closing in, " + (int) distance + " blocks" : "walking around, no line of sight");
        } else if ((stand = standPoint(client, target)) != null) {
            Vec3 step = stand.subtract(player.position());
            if (step.horizontalDistance() > 0.4) {
                direction = navigator.safe(player, level, BotNavigator.flat(step), MAX_DROP);
                if (stand.y - player.getY() > 0.6 && player.horizontalCollision) jump = true;
            }
        } else {
            direction = navigator.safe(player, level, duel(client), MAX_DROP);
        }
        if ((catching() || itemUse.steady()) && player.onGround()) {
            // The pearl takes over the thrower's movement, so both throws go out standing still.
            direction = Vec3.ZERO;
            jump = false;
        }
        if (sight && !eats && !retreating() && player.onGround() && !pearlFlying() && distance > LUNGE_CHASE && mace.lungeReady(client)) jump = true;
        Vec3 climb = dig.tick(client, !retreating() && stand == null && direction == Vec3.ZERO && !sight, inward);
        if (climb != Vec3.ZERO) {
            direction = climb;
            jump |= dig.jump();
        }
        if (climb != Vec3.ZERO || dig.mining()) note("digging out of a hole");
        boolean moving = direction.lengthSqr() > 0;
        if (player.isInWater() || moving && player.onGround() && player.horizontalCollision) jump = true;
        // Knockback looks like being stuck, and a hop in front of the enemy gives away the first hit.
        if (navigator.stuck(player, moving && !player.isUsingItem() && !(sight && distance < PATH_DISTANCE))) {
            side = -side;
            jump = true;
        }
    }

    /** Gets behind something and stays there, throwing a pearl first when the enemy is too close to outrun. */
    private void backOff(Minecraft client, Vec3 inward, double distance, boolean sight) {
        doing = retreating ? "Backing off to heal" : leaving != null ? "Leaving to " + leaving : "Getting away for the next attack";
        if ((retreating || leaving != null) && sight && distance < PEARL_AWAY_DISTANCE && player.onGround() && carriesPearls() && throwPearl(client, true)) {
            note("pearling away");
            return;
        }
        if (!sight && distance > PATH_DISTANCE) {
            cover = null;
            note("behind cover");
            return;
        }
        int age = player.tickCount - coverPlanned;
        if (cover == null || age < 0 || age >= COVER_TICKS) {
            cover = BotEscape.cover(level, player, target, MAX_DROP);
            coverPlanned = player.tickCount;
        }
        if (cover != null) direction = navigator.towards(player, level, cover, MAX_DROP);
        jump = navigator.wantsJump(player, level);
        note("running to cover");
        if (direction == Vec3.ZERO) {
            direction = navigator.safe(player, level, inward.scale(-1), MAX_DROP);
            note(direction == Vec3.ZERO ? "cornered" : "no cover, keeping away");
        }
    }

    private boolean throwPearl(Minecraft client, boolean fromEnemy) {
        if (itemUse.busy() || player.tickCount < pearlReady || BotItemUse.find(client, stack -> stack.is(Items.ENDER_PEARL)) < 0) return false;
        if (health() <= PEARL_HEALTH && !player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)) return false;
        Rotation throwing = fromEnemy ? BotEscape.pearlAway(level, player, target) : BotEscape.pearlToSafety(level, player);
        if (throwing == null || !(fromEnemy && player.onGround() ? itemUse.beginSteady(client, stack -> stack.is(Items.ENDER_PEARL), throwing)
                : itemUse.begin(client, stack -> stack.is(Items.ENDER_PEARL), throwing, false))) {
            pearlReady = player.tickCount + (fromEnemy ? PEARL_SEARCH_TICKS : 2);
            return false;
        }
        pearlReady = player.tickCount + PEARL_AWAY_COOLDOWN;
        return true;
    }

    /** Keeps jumps, knockback and falls out of lava, the void and deadly drops. */
    private void steerInAir(Minecraft client) {
        // A mace smash cancels the fall, so a deep drop onto the target is fine.
        boolean smash = fallsOnPurpose() || target != null && BotInventory.hotbar(client, Items.MACE)
                && target.position().subtract(player.position()).horizontalDistance() < 4;
        Vec3 way = BotEscape.steer(client, direction, smash);
        if (way == null) {
            doing = "Falling into danger";
            note(throwPearl(client, false) ? "pearling to safe ground" : "no safe landing in reach");
        } else if (way != direction) {
            direction = way;
            note("steering to a safe landing");
        }
    }

    /** Where the target will be in {@code ticks} if it keeps moving the way it does now. */
    private Vec3 ahead(double ticks) {
        return target.position().add(WeaponShot.motion(target).multiply(ticks, 0, ticks));
    }

    /** High enough, or falling far enough, for the landing to matter more than the footwork. */
    private boolean airborne() {
        if (!BotInventory.hotbar(Minecraft.getInstance(), Items.MACE)) return false;
        return mace.fallen() > 1 || player.getY() - target.getY() > 1.5;
    }

    private Vec3 duel(Minecraft client) {
        if (swings(client)) {
            Vec3 inward = BotNavigator.flat(target.position().subtract(player.position()));
            double radial = melee.approach(player, target);
            if (melee.pounces(player, target)) jump = true;
            chooseSide(inward);
            // Straight in for the hit, sideways while waiting for the next one.
            double around = strafes() ? side * (radial >= 1 ? 0.15 : 0.7) : 0;
            if (why.isEmpty()) note(melee.thought(player, target));
            return BotNavigator.flat(new Vec3(inward.x * radial - inward.z * around, 0, inward.z * radial + inward.x * around));
        }
        Vec3 offset = ahead(LEAD_TICKS).subtract(player.position());
        Vec3 inward = BotNavigator.flat(offset);
        double wanted = spacing(client, target);
        double error = offset.horizontalDistance() - wanted;
        double radial = Math.abs(error) < 0.15 ? 0 : Math.clamp(error * 1.6, -1, 1);
        if (strafes()) chooseSide(inward);
        double around = strafes() ? side * 0.7 : 0;
        if (why.isEmpty()) note((radial > 0.3 ? "stepping in" : radial < -0.3 ? "stepping back" : "holding distance")
                + ", " + String.format(Locale.ROOT, "%.1f", wanted) + " blocks");
        return BotNavigator.flat(new Vec3(inward.x * radial - inward.z * around, 0, inward.z * radial + inward.x * around));
    }

    /** Strafes out of the way the target is aiming; turns around when hit, blocked, or followed for too long. */
    private void chooseSide(Vec3 inward) {
        int held = player.tickCount - sideSince;
        if (held >= 0 && held < STRAFE_MIN_TICKS) return;
        Vec3 aim = BotNavigator.flat(target.getLookAngle());
        int open = BotMath.strafeSide(aim.x, aim.z, -inward.x, -inward.z, AIM_DEAD_ON);
        boolean followed = open == 0 && held >= STRAFE_MAX_TICKS;
        int next = hitNow || player.horizontalCollision || followed || held < 0 ? -side : open != 0 ? open : side;
        if (next == side) return;
        side = next;
        sideSince = player.tickCount;
    }

    private void turnCamera(Minecraft client) {
        Vec3 eyes = player.getEyePosition();
        boolean walking = direction.lengthSqr() > 0 && (retreating() || player.distanceTo(target) > PATH_DISTANCE);
        Vec3 point = walking ? eyes.add(direction.scale(4)) : lookPoint(client, target);
        var view = new Rotation(player.getYRot(), player.getXRot());
        Rotation next = RotationUtils.snapToSensitivity(
                RotationUtils.stepTowards(view, RotationUtils.lookAt(eyes, point), TURN_SPEED), view);
        player.setYRot(next.yaw());
        player.setXRot(next.pitch());
    }

    protected Vec3 lookPoint(Minecraft client, Player target) {
        return target.getEyePosition();
    }

    /** Best sword, else axe, else mace. Longest-lasting material wins, which ranks netherite above diamond. */
    protected void holdWeapon(Minecraft client) {
        if (SlotSelection.isOwned() || player.isUsingItem() || player.isHandsBusy()) return;
        var inventory = player.getInventory();
        int best = -1;
        int bestScore = -1;
        for (int slot = 0; slot < 9; slot++) {
            ItemStack stack = inventory.getItem(slot);
            int score = stack.is(ItemTags.SWORDS) ? 20_000 + stack.getMaxDamage()
                    : stack.is(ItemTags.AXES) ? 10_000 + stack.getMaxDamage() : stack.is(Items.MACE) ? 1 : -1;
            if (score > bestScore) {
                bestScore = score;
                best = slot;
            }
        }
        if (best >= 0 && best != inventory.getSelectedSlot()) inventory.setSelectedSlot(best);
    }

    /** A wind charge at the feet of an enemy who comes down with a mace throws them off their line. */
    private void blowAway(Minecraft client) {
        if (itemUse.busy() || catching() || !player.onGround() || !guard.dived(player, target) || !BotInventory.hotbar(client, Items.WIND_CHARGE)) return;
        Vec3 eyes = player.getEyePosition();
        double flight = target.position().distanceTo(eyes) / WIND_SPEED;
        Vec3 motion = WeaponShot.motion(target);
        if (motion.y > 0 || flight > WIND_FLIGHT) return;
        Vec3 feet = target.position().add(motion.scale(flight + 2)).add(0, 0.2, 0);
        if (feet.y < eyes.y + 0.5) return;
        if (itemUse.begin(client, stack -> stack.is(Items.WIND_CHARGE), RotationUtils.lookAt(eyes, feet), false)) note("blowing them away with a wind charge");
    }

    /** After a dive that missed: a wind charge into the ground takes the fall and throws the bot up for another try. */
    private void catchFall(Minecraft client) {
        if (itemUse.busy() || catching() || player.onGround() || player.isInWater() || player.isFallFlying() || mace.fallen() < CATCH_FALL
                || !BotInventory.hotbar(client, Items.WIND_CHARGE)
                || target != null && BotMace.miss(player, target, Math.max(1, BotMace.landing(player, target))).horizontalDistance() < BotMelee.REACH) return;
        double ground = BotEscape.ground(level, player);
        if (ground > -player.getDeltaMovement().y * CATCH_TICKS + 1) return;
        mace.finish(client);
        if (itemUse.begin(client, stack -> stack.is(Items.WIND_CHARGE), new Rotation(player.getYRot(), 90), false)) {
            launchReady = player.tickCount + LAUNCH_COOLDOWN;
            note("catching the fall with a wind charge");
        }
    }

    /** Jumps on a wind charge to gain height for a mace smash. */
    protected final boolean windLaunch(Minecraft client) {
        if (itemUse.busy()) return true;
        if (retreating() || !player.onGround() || player.isInWater() || player.tickCount < launchReady || !headroom()
                || !itemUse.begin(client, stack -> stack.is(Items.WIND_CHARGE), new Rotation(player.getYRot(), 90), true)) {
            return false;
        }
        launchReady = player.tickCount + LAUNCH_COOLDOWN;
        return true;
    }

    /** Throws a pearl up and a wind charge into it, which takes the bot to a place high above the enemy. */
    protected final boolean pearlCatch(Minecraft client, Player target) {
        if (catching()) {
            note("pearl catching to get above them");
            return true;
        }
        double distance = player.distanceTo(target);
        if (!player.onGround() || distance < catchRange() || distance > CATCH_LIMIT || retreating() || itemUse.busy() || player.isInWater() || !headroom() || player.tickCount < catchReady
                || health() <= PEARL_HEALTH + 2 || !caught.begin(client, target.position())) return false;
        caughtAt = player.tickCount;
        catchReady = caughtAt + CATCH_COOLDOWN;
        launchReady = player.tickCount + LAUNCH_COOLDOWN;
        note("pearl catching to get above them");
        return true;
    }

    /** The enemy has to be this far away for a pearl catch, or they hit the bot before the pearl is up. */
    protected double catchRange() {
        return CATCH_RANGE;
    }

    private boolean pearlFlying() {
        int age = player.tickCount - caughtAt;
        return catching() || catchReady > 0 && age >= 0 && age < PEARL_TICKS;
    }

    protected final boolean catching() {
        return caught.busy();
    }

    protected final boolean canWindLaunch(Minecraft client) {
        return BotInventory.hotbar(client, Items.WIND_CHARGE) && BotInventory.hotbar(client, Items.MACE) && headroom();
    }

    protected final boolean headroom() {
        return BotInventory.openSky(Minecraft.getInstance());
    }

    @EventHandler
    private void onEntityEvent(IncomingPacketEvent event) {
        var world = level;
        if (world == null || !(event.packet() instanceof ClientboundEntityEventPacket packet) || packet.getEventId() != EntityEvent.PROTECTED_FROM_DEATH) return;
        var entity = packet.getEntity(world);
        if (entity == null) return;
        BotVitals.totem(entity.getId());
        if (entity == player) poppedAt = player.tickCount;
    }

    @EventHandler
    private void onFightAttack(AttackEvent event) {
        fight.attacked();
    }

    /** Runs before the other input listeners, so crit jumps, sprint resets and dives still adjust the result. */
    @EventHandler(priority = -100)
    private void onInput(InputEvent event) {
        var client = event.client();
        Input input = event.input();
        if (client.player != player || player == null || target == null && !regear.busy() && direction == Vec3.ZERO || !Gameplay.canAct(client)) return;
        boolean hop = input.jump() || jump || itemUse.jumpNow() || extraJump(client)
                || target != null && !retreating() && swings(client) && study.resets() && melee.resets(player);
        boolean manual = input.forward() || input.backward() || input.left() || input.right() || input.shift();
        if (manual || direction.lengthSqr() < 1.0e-6) {
            event.input(new Input(input.forward(), input.backward(), input.left(), input.right(), hop,
                    input.shift(), input.sprint()));
            return;
        }
        boolean[] keys = BotNavigator.keys(direction.x, direction.z, player.getYRot());
        event.input(new Input(keys[0], keys[1], keys[2], keys[3], hop, false, keys[0]));
    }
}
