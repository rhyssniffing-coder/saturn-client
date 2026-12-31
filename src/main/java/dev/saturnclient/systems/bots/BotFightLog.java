package dev.saturnclient.systems.bots;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.config.SafeFiles;
import dev.saturnclient.systems.modules.combat.KillauraModule;
import dev.saturnclient.utils.player.SlotSelection;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

/**
 * Writes one small text file per fight to "Saturn Client/bot-fights" in the game folder: what the bot did and why,
 * the hits, and how it ended. Only the newest files are kept. Other players are never named.
 */
final class BotFightLog {
    private static final Logger LOGGER = LoggerFactory.getLogger(BotFightLog.class);
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS");
    private static final String SUFFIX = ".txt";
    private static final int KEPT_FILES = 30;
    private static final int MAX_LINES = 600;
    /** The last seconds matter the most, so these lines are kept for them when a fight is very long. */
    private static final int LAST_LINES = 150;
    private static final int SNAPSHOT_TICKS = 40;
    private static final int QUIET_TICKS = 200;
    private static final int SHORTEST_FIGHT = 40;
    private static final float NOTICEABLE = 0.5f;

    private final List<String> lines = new ArrayList<>();
    private final Map<String, Integer> time = new LinkedHashMap<>();
    private String bot;
    private String kit;
    private boolean running;
    private int ticks;
    private int quiet;
    private int swings;
    private int hitsTaken;
    private int attackTicks;
    private int slotTicks;
    private int eatingTicks;
    private float dealt;
    private float taken;
    private float ownHealth;
    private float enemyHealth;
    private int enemyId;
    private int totems;
    private int skipped;
    private String lastState = "";
    private String lastHit = "nothing recorded";

    /** Called once per tick after the bot decided what to do. {@code target} is null while nobody is in range. */
    void tick(Minecraft client, String name, Player target, String doing, String why, boolean hit) {
        var player = client.player;
        if (!running) {
            if (target == null) return;
            start(client, name, target);
        }
        ticks++;
        time.merge(plain(doing), 1, Integer::sum);
        if (SaturnClient.MODULES.get(KillauraModule.class).isEnabled()) attackTicks++;
        if (SlotSelection.isOwned()) slotTicks++;
        if (player.isUsingItem()) eatingTicks++;
        own(player, hit);
        if (target != null) enemy(target);
        String state = plain(doing) + (why.isEmpty() ? "" : ": " + why);
        if (!shape(state).equals(shape(lastState))) line(state);
        lastState = state;
        if (ticks % SNAPSHOT_TICKS == 0) snapshot(player, target);
        quiet = target == null ? quiet + 1 : 0;
        if (quiet >= QUIET_TICKS) end("the enemy was gone for 10 seconds");
    }

    private void start(Minecraft client, String name, Player target) {
        running = true;
        bot = name;
        lines.clear();
        time.clear();
        ticks = quiet = swings = hitsTaken = attackTicks = slotTicks = eatingTicks = skipped = 0;
        dealt = taken = 0;
        ownHealth = health(client.player);
        enemyId = target.getId();
        enemyHealth = health(target);
        totems = totems(client.player);
        lastState = "";
        lastHit = "nothing recorded";
        kit = kit(client.player);
    }

    private void own(LocalPlayer player, boolean hit) {
        float now = health(player);
        if (hit) {
            hitsTaken++;
            var source = player.getLastDamageSource();
            lastHit = source == null ? "unknown" : source.getMsgId();
            line(String.format(Locale.ROOT, "  hit by %s, %.1f -> %.1f health", lastHit, ownHealth, now));
        }
        if (now < ownHealth) taken += ownHealth - now;
        ownHealth = now;
        int left = totems(player);
        if (left < totems) line("  totem used, " + left + " left");
        totems = left;
    }

    private void enemy(Player target) {
        float now = health(target);
        if (target.getId() != enemyId) {
            line("  switched to another enemy");
            enemyId = target.getId();
        } else if (now < enemyHealth) {
            dealt += enemyHealth - now;
            if (enemyHealth - now >= NOTICEABLE) line(String.format(Locale.ROOT, "  enemy %.1f -> %.1f health", enemyHealth, now));
        }
        enemyHealth = now;
    }

    private void snapshot(LocalPlayer player, Player target) {
        line(String.format(Locale.ROOT, "  [%.1f health, holding %s, offhand %s%s]", health(player), item(player.getMainHandItem()),
                item(player.getOffhandItem()), target == null ? ", no enemy" : String.format(Locale.ROOT,
                        ", enemy %.1f health at %.1f blocks%s", health(target), player.distanceTo(target),
                        player.hasLineOfSight(target) ? "" : " out of sight")));
    }

    void attacked() {
        if (running) swings++;
    }

    /** The bot died. */
    void died(LocalPlayer player) {
        if (!running) return;
        var source = player.getLastDamageSource();
        end("DIED to " + (source == null ? lastHit : source.getMsgId()) + " while: " + lastState);
    }

    void enemyDied() {
        end("WON, the enemy died");
    }

    void end(String result) {
        if (!running) return;
        running = false;
        if (ticks < SHORTEST_FIGHT && swings == 0 && hitsTaken == 0) return;
        line("END " + result);
        String text = summary(result) + String.join("\n", lines) + "\n";
        String stamp = LocalDateTime.now().format(STAMP);
        Path folder = FabricLoader.getInstance().getGameDir().resolve("Saturn Client").resolve("bot-fights");
        Path file = folder.resolve(stamp + "-" + bot.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-") + SUFFIX);
        CompletableFuture.runAsync(() -> save(folder, file, text));
    }

    private String summary(String result) {
        var text = new StringBuilder();
        text.append(bot).append("\nResult: ").append(result);
        text.append(String.format(Locale.ROOT, "%nLength: %.1f s", ticks / 20f));
        text.append(String.format(Locale.ROOT, "%nAttacks sent: %d, damage seen on enemies: %.1f", swings, dealt));
        text.append(String.format(Locale.ROOT, "%nHits taken: %d, health lost: %.1f, last hit: %s", hitsTaken, taken, lastHit));
        text.append(String.format(Locale.ROOT, "%nKillAura on %d%%, hotbar busy %d%%, using an item %d%%",
                share(attackTicks), share(slotTicks), share(eatingTicks)));
        text.append("\nKit at the start: ").append(kit).append("\nTime spent:");
        time.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .forEach(entry -> text.append(String.format(Locale.ROOT, "%n  %5.1f s  %s", entry.getValue() / 20f, entry.getKey())));
        if (skipped > 0) text.append("\n(").append(skipped).append(" lines from the middle left out)");
        return text.append("\n\n").toString().replace("\r\n", "\n");
    }

    private int share(int part) {
        return ticks == 0 ? 0 : Math.round(part * 100f / ticks);
    }

    private void line(String text) {
        if (lines.size() >= MAX_LINES) {
            lines.remove(MAX_LINES - LAST_LINES);
            skipped++;
        }
        lines.add(String.format(Locale.ROOT, "%6.2f  %s", ticks / 20f, text));
    }

    /** "Fighting Name" and "Carting Name" without the name. */
    private static String plain(String doing) {
        for (String verb : List.of("Fighting", "Carting")) if (doing.startsWith(verb + " ")) return verb;
        return doing;
    }

    /** Distances and counters change all the time and would fill the file. */
    private static String shape(String state) {
        return state.replaceAll("[0-9]+([.][0-9]+)?", "#");
    }

    private static float health(Player player) {
        return player instanceof LocalPlayer ? player.getHealth() + player.getAbsorptionAmount() : BotVitals.health(player);
    }

    private static int totems(LocalPlayer player) {
        int count = player.getOffhandItem().is(Items.TOTEM_OF_UNDYING) ? player.getOffhandItem().getCount() : 0;
        for (var stack : player.getInventory().getNonEquipmentItems()) if (stack.is(Items.TOTEM_OF_UNDYING)) count += stack.getCount();
        return count;
    }

    private static String item(ItemStack stack) {
        return stack.isEmpty() ? "nothing" : BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
    }

    private static String kit(LocalPlayer player) {
        Map<String, Integer> counts = new TreeMap<>();
        for (var stack : player.getInventory().getNonEquipmentItems()) if (!stack.isEmpty()) counts.merge(item(stack), stack.getCount(), Integer::sum);
        List<String> parts = new ArrayList<>();
        counts.forEach((name, count) -> parts.add(count > 1 ? count + " " + name : name));
        return String.join(", ", parts) + "; offhand " + item(player.getOffhandItem());
    }

    private static synchronized void save(Path folder, Path file, String text) {
        try {
            SafeFiles.write(file, text);
            List<Path> logs;
            try (var found = Files.list(folder)) {
                logs = found.filter(path -> path.getFileName().toString().endsWith(SUFFIX))
                        .sorted(Comparator.comparing((Path path) -> path.getFileName().toString()).reversed()).toList();
            }
            for (Path old : logs.subList(Math.min(KEPT_FILES, logs.size()), logs.size())) Files.deleteIfExists(old);
        } catch (IOException error) {
            LOGGER.warn("Could not save the bot fight log", error);
        }
    }
}
