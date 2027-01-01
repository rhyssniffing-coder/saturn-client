package dev.saturnclient.systems.modules.render;

import dev.saturnclient.renderer.HudStyle;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public final class CooldownHudModule extends ItemTilesHud {
    private static final float TICKS_PER_SECOND = 20;
    private final Map<Identifier, Running> running = new LinkedHashMap<>();

    /** The game only tells how much of a cooldown is left. How long it takes shows from how fast that falls. */
    private static final class Running {
        private ItemStack item;
        private float first, left;
        private int since, length;
    }

    public CooldownHudModule() {
        super("Cooldowns", "Shows pearls, wind charges, shields and other items that are cooling down, with the seconds left.",
                "NO  COOLDOWNS", 1, 0.78f);
    }

    @Override
    public void tick(Minecraft client) {
        if (client.player == null || client.isPaused()) return;
        var player = client.player;
        var inventory = player.getInventory();
        var found = new LinkedHashMap<Identifier, Float>();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack.isEmpty()) continue;
            float left = player.getCooldowns().getCooldownPercent(stack, 0);
            if (left <= 0) continue;
            Identifier id = BuiltInRegistries.ITEM.getKey(stack.getItem());
            if (found.putIfAbsent(id, left) != null) continue;
            Running entry = running.get(id);
            // More left than a moment ago: it was used again.
            if (entry == null || left > entry.left) {
                entry = new Running();
                entry.first = left;
                entry.since = player.tickCount;
                running.put(id, entry);
            } else if (entry.first > left) {
                entry.length = Math.round((player.tickCount - entry.since) / (entry.first - left));
            }
            entry.item = stack;
            entry.left = left;
        }
        running.keySet().retainAll(found.keySet());
    }

    @Override
    List<Tile> tiles(Minecraft client) {
        var tiles = new ArrayList<Tile>();
        for (Running entry : running.values()) {
            float seconds = entry.left * entry.length / TICKS_PER_SECOND;
            String text = entry.length == 0 ? "" : seconds >= 10 ? Integer.toString(Math.round(seconds)) : String.format(Locale.ROOT, "%.1f", seconds);
            tiles.add(new Tile(entry.item, text, entry.left, HudStyle.accent(), false));
        }
        return tiles;
    }

    @Override
    protected void onEnable() {
        super.onEnable();
        running.clear();
    }
}
