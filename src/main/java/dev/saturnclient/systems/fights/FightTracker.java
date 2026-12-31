package dev.saturnclient.systems.fights;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.IncomingPacketEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.systems.bots.EnemyHealth;
import dev.saturnclient.systems.bots.PvpBotModule;
import dev.saturnclient.utils.combat.Targets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundAnimatePacket;
import net.minecraft.network.protocol.game.ClientboundDamageEventPacket;
import net.minecraft.network.protocol.game.ClientboundEntityEventPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerCombatKillPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.world.entity.EntityEvent;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;

/**
 * Follows every fight against another player, with or without a bot, and hands it to {@link FightHistory} once
 * somebody won. It only listens to what the server sends anyway.
 */
public final class FightTracker {
    /** Without a hit on either side for this long, the fight is over without a result. */
    private static final int GIVE_UP = 600;
    /** An enemy counts as part of the fight this long after the last hit. */
    private static final int RECENT = 200;
    /** Duel servers take everybody away right at the kill. After this long without the enemy somebody must have won. */
    private static final int GONE = 60;
    /** Only when the last hit was this short before they disappeared. Otherwise they just walked or pearled away. */
    private static final int SUDDEN = 60;
    private static final int ATTACK_TICKS = 20;
    /** Pots thrown this long before the first hit belong to the fight. */
    private static final int PREPARING = 600;
    /** A jump this far that no pearl explains is the server putting the players back for the next round. */
    private static final double MOVED = 12;
    private static final int PEARL_TICKS = 200;
    private static final float FULL = 20;
    private static final float LAST_HIT = 8;
    private static final float SWORD_HIT = 2.2f;
    private static final float BIG_HIT = 7;
    private static final float CRIT_BONUS = 0.9f;
    private static final float REGENERATION = 0.02f;

    private static final FightTracker INSTANCE = new FightTracker();

    /** What the HUD shows, until its key is pressed. */
    private final FightTally report = new FightTally();
    private final FightTally tally = new FightTally();
    private final FightTally before = new FightTally();
    private final LosingMoment losing = new LosingMoment();
    /** Entity ids of the enemies in this fight, with the tick of the last hit on either side. */
    private final Map<Integer, Integer> foes = new HashMap<>();
    private int tick;
    private boolean fighting;
    private int began;
    private int lastExchange;
    private int botTicks;
    private String mode = "";
    private String enemyName = "";
    private int enemy = -1;
    private int missing;
    private boolean moved;
    private int attacked = -1;
    private int attackedAt = -ATTACK_TICKS - 1;
    private int lastUse;
    private int lastPearl = -PEARL_TICKS;
    private float ownHealth;
    private String lastDamage = "";
    private int lastDamageAt;
    private float estimate;
    private float reported;
    private boolean honest;
    private boolean drinking;
    private ClientLevel level;
    private Vec3 position;
    private Fight last;
    private boolean fresh;

    private FightTracker() {
    }

    public static void start() {
        SaturnClient.EVENTS.subscribe(INSTANCE);
    }

    public static FightTally report() {
        return INSTANCE.report;
    }

    /** The last decided fight since the reset, or null. */
    public static Fight last() {
        return INSTANCE.last;
    }

    public static boolean fighting() {
        return INSTANCE.fighting;
    }

    /** Length of the running fight. */
    public static int seconds() {
        return INSTANCE.fighting ? (INSTANCE.tick - INSTANCE.began) / 20 : 0;
    }

    public static void reset() {
        INSTANCE.report.clear();
        INSTANCE.last = null;
    }

    /** Leaves only what belongs to the fight that just began. */
    static void startOver() {
        INSTANCE.report.copy(INSTANCE.tally);
        INSTANCE.last = null;
    }

    /** True once after a new fight began. */
    public static boolean takeFresh() {
        boolean now = INSTANCE.fresh;
        INSTANCE.fresh = false;
        return now;
    }

    @EventHandler
    private void onAttack(AttackEvent event) {
        attacked = event.entityId();
        attackedAt = tick;
    }

    @EventHandler
    private void onPacket(IncomingPacketEvent event) {
        var client = Minecraft.getInstance();
        if (client.player == null || client.level == null) return;
        switch (event.packet()) {
            case ClientboundDamageEventPacket packet -> damage(client, packet);
            case ClientboundAnimatePacket packet -> {
                if (packet.getAction() != ClientboundAnimatePacket.CRITICAL_HIT || packet.getId() != attacked
                        || tick - attackedAt > ATTACK_TICKS || !(client.level.getEntity(attacked) instanceof Player)) return;
                attackedAt = -ATTACK_TICKS - 1;
                report.crit();
                if (fighting) tally.crit();
                else before.crit();
                estimate = Math.max(1, estimate - CRIT_BONUS);
            }
            case ClientboundAddEntityPacket packet -> {
                if (packet.getData() != client.player.getId()) return;
                if (packet.getType() == EntityTypes.ENDER_PEARL) {
                    lastPearl = tick;
                    report.pearl();
                    (fighting ? tally : before).pearl();
                } else if (packet.getType() == EntityTypes.SPLASH_POTION || packet.getType() == EntityTypes.LINGERING_POTION) pot();
                lastUse = tick;
            }
            case ClientboundEntityEventPacket packet -> {
                var entity = packet.getEntity(client.level);
                if (entity == null) return;
                if (packet.getEventId() == EntityEvent.USE_ITEM_COMPLETE && entity == client.player && drinking) pot();
                if (packet.getEventId() == EntityEvent.DEATH && fighting) {
                    if (entity == client.player) decide(false, false);
                    else if (tick - foes.getOrDefault(entity.getId(), -RECENT - 1) <= RECENT) decide(true, false);
                }
            }
            case ClientboundPlayerCombatKillPacket packet -> {
                if (fighting && packet.playerId() == client.player.getId()) decide(false, false);
            }
            case ClientboundSetTitleTextPacket packet -> heard(client, packet.text().getString(), true);
            case ClientboundSetSubtitleTextPacket packet -> heard(client, packet.text().getString(), true);
            case ClientboundSystemChatPacket packet -> {
                if (!packet.overlay()) heard(client, packet.content().getString(), false);
            }
            default -> {
            }
        }
    }

    private void pot() {
        lastUse = tick;
        report.pot();
        (fighting ? tally : before).pot();
    }

    private void damage(Minecraft client, ClientboundDamageEventPacket packet) {
        String type = packet.sourceType().unwrapKey().map(key -> key.identifier().getPath()).orElse("");
        var victim = client.level.getEntity(packet.entityId());
        int cause = packet.sourceCauseId();
        int own = client.player.getId();
        if (victim == client.player) {
            lastDamage = type;
            lastDamageAt = tick;
            if (type.equals("thorns")) return;
            // Servers for old versions do not say who it was.
            var source = client.level.getEntity(cause >= 0 ? cause : enemy);
            if (!(source instanceof Player other) || other == client.player || cause < 0 && !type.startsWith("generic")) return;
            exchange(client, other);
            report.hurt();
            tally.hurt();
            return;
        }
        if (!(victim instanceof Player other) || type.equals("thorns")) return;
        boolean mine = cause == own || cause < 0 && other.getId() == attacked && tick - attackedAt <= ATTACK_TICKS;
        if (!mine || SaturnClient.FRIENDS.isFriend(other) || Targets.bot(other)) return;
        exchange(client, other);
        report.hit(tick);
        tally.hit(tick);
        boolean big = type.equals("mace_smash") || type.contains("explosion");
        estimate = Math.max(1, estimate - (big ? BIG_HIT : SWORD_HIT));
    }

    /** A hit on either side. The first one starts the fight. */
    private void exchange(Minecraft client, Player other) {
        // The last world is gone, so this is somebody new.
        if (fighting && enemy == -1 && tick > began) settle();
        if (!fighting) begin(client);
        missing = 0;
        moved = false;
        foes.put(other.getId(), tick);
        if (other.getId() != enemy) {
            enemy = other.getId();
            enemyName = other.getGameProfile().name();
            estimate = FULL;
            reported = EnemyHealth.of(other);
            honest = false;
        }
        lastExchange = tick;
    }

    private void begin(Minecraft client) {
        fighting = fresh = true;
        began = tick;
        botTicks = missing = 0;
        moved = false;
        foes.clear();
        enemy = -1;
        tally.clear();
        losing.clear();
        // Buffs come before the first hit.
        if (tick - lastUse <= PREPARING) {
            for (int i = 0; i < before.pots(); i++) tally.pot();
            for (int i = 0; i < before.pearls(); i++) tally.pearl();
        }
        before.clear();
        ownHealth = health(client);
        mode = Gamemode.of(client.player);
    }

    private void heard(Minecraft client, String text, boolean title) {
        if (!fighting || tick - lastExchange > RECENT || enemyName.isEmpty()) return;
        String own = client.player.getGameProfile().name();
        Boolean won = title ? Verdict.title(text, own, enemyName) : Verdict.chat(text, own, enemyName);
        if (won != null) decide(won, false);
    }

    @EventHandler
    private void onTick(PreTickEvent event) {
        var client = event.client();
        tick++;
        var player = client.player;
        drinking = player != null && player.isUsingItem() && player.getUseItem().is(Items.POTION);
        if (!fighting) {
            position = player == null ? null : player.position();
            level = client.level;
            if (tick - lastUse > PREPARING) before.clear();
            return;
        }
        if (PvpBotModule.running()) botTicks++;
        if (player != null && client.level == level) {
            if (position != null && position.distanceTo(player.position()) > MOVED && tick - lastPearl > PEARL_TICKS) moved = true;
            watchHealth(client);
        } else if (level != null) {
            // Another world: nobody from the fight is here any more.
            foes.clear();
            enemy = -1;
        }
        position = player == null ? null : player.position();
        level = client.level;
        if (!fighting) return;
        var other = client.level != null && client.level.getEntity(enemy) instanceof Player found ? found : null;
        if (other != null) watchEnemy(other);
        missing = other == null || moved ? missing + 1 : 0;
        // Titles and chat had their time to say who won.
        if (missing >= GONE) settle();
        else if (tick - lastExchange > GIVE_UP) end();
    }

    private void watchHealth(Minecraft client) {
        // The health after a new round has begun says nothing about the last one.
        if (moved) return;
        float now = health(client);
        if (now < ownHealth) losing.lost(tick, ownHealth - now, tick - lastDamageAt <= 5 ? lastDamage : "");
        ownHealth = now;
        if (client.player.isDeadOrDying()) decide(false, false);
    }

    private void watchEnemy(Player other) {
        if (moved) return;
        float now = EnemyHealth.of(other);
        if (now != reported) honest = true;
        reported = now;
        estimate = Math.min(FULL, estimate + REGENERATION);
        if (other.isDeadOrDying()) decide(true, false);
    }

    /** Ends a fight in which nobody was seen dying. */
    private void settle() {
        Boolean won = lastExchange + SUDDEN + GONE >= tick ? guess() : null;
        if (won == null) end();
        else decide(won, true);
    }

    /** Null when the health at the end does not tell. */
    private Boolean guess() {
        float theirs = honest ? reported : estimate;
        if (Math.min(ownHealth, theirs) > LAST_HIT || Math.abs(ownHealth - theirs) < 1) return null;
        return ownHealth > theirs;
    }

    private void decide(boolean won, boolean guessed) {
        if (!fighting) return;
        var fight = new Fight();
        fight.time = System.currentTimeMillis();
        fight.mode = mode;
        fight.won = won;
        fight.guessed = guessed;
        int length = Math.max(1, (guessed ? lastExchange : tick) - began);
        fight.bot = botTicks * 2 > length;
        fight.seconds = Math.max(1, length / 20);
        fight.hits = tally.hits();
        fight.taken = tally.taken();
        fight.combo = tally.combo();
        fight.crits = tally.crits();
        fight.pots = tally.pots();
        fight.pearls = tally.pearls();
        var moment = won ? null : losing.worst();
        if (moment != null) {
            fight.lostAt = Math.max(0, moment.tick() - began) / 20;
            fight.lostTo = moment.cause();
            fight.lostHealth = Math.round(moment.health() * 10) / 10f;
        }
        end();
        last = fight;
        FightHistory.shared().add(fight);
    }

    private void end() {
        fighting = false;
        foes.clear();
        enemy = -1;
        enemyName = "";
    }

    private static float health(Minecraft client) {
        return client.player.getHealth() + client.player.getAbsorptionAmount();
    }
}
