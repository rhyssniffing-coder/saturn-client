package dev.saturnclient.systems.bots;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

import java.util.List;

/** A bot that does work instead of fighting. The Bots page lists these under Utility. */
public interface UtilityBot {
    /** Picture in the row of bots and the tool the figure holds. An item, because stacks cannot be made outside a world. */
    Item tool();

    /** What the figure holds in its other hand; empty for nothing. */
    default Item offhand() {
        return Items.AIR;
    }

    /** Short lines shown above the settings, such as progress or missing materials. Read every frame, so keep it cheap. */
    default List<String> status() {
        return List.of();
    }
}
