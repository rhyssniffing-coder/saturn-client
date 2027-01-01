package dev.saturnclient.systems.modules.render.esp;

import dev.saturnclient.gui.screens.BlockPickScreen;
import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.StringSetting;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Shows the blocks you pick, such as ores or obsidian. */
public final class BlockEspModule extends WorldEspModule {
    private static final int MOST_PER_CHUNK = 2000;
    private static final Map<Block, Integer> COLORS = Map.ofEntries(
            Map.entry(Blocks.DIAMOND_ORE, 0x4DE8E8), Map.entry(Blocks.DEEPSLATE_DIAMOND_ORE, 0x4DE8E8),
            Map.entry(Blocks.EMERALD_ORE, 0x3DF07A), Map.entry(Blocks.DEEPSLATE_EMERALD_ORE, 0x3DF07A),
            Map.entry(Blocks.GOLD_ORE, 0xFFD94D), Map.entry(Blocks.DEEPSLATE_GOLD_ORE, 0xFFD94D), Map.entry(Blocks.NETHER_GOLD_ORE, 0xFFD94D),
            Map.entry(Blocks.IRON_ORE, 0xE8B89A), Map.entry(Blocks.DEEPSLATE_IRON_ORE, 0xE8B89A),
            Map.entry(Blocks.REDSTONE_ORE, 0xFF4040), Map.entry(Blocks.DEEPSLATE_REDSTONE_ORE, 0xFF4040),
            Map.entry(Blocks.LAPIS_ORE, 0x4D74FF), Map.entry(Blocks.DEEPSLATE_LAPIS_ORE, 0x4D74FF),
            Map.entry(Blocks.ANCIENT_DEBRIS, 0xC77B62), Map.entry(Blocks.OBSIDIAN, 0x7A4DD6), Map.entry(Blocks.NETHER_PORTAL, 0xB04DFF));

    private final StringSetting chosen = addSetting(new StringSetting("Blocks", "diamond_ore, deepslate_diamond_ore, ancient_debris"));
    private final ChunkWalk walk = new ChunkWalk();
    private final Map<Long, List<BlockPos>> found = new HashMap<>();
    private String parsedFrom;
    private Set<Block> wanted = Set.of();

    public BlockEspModule() {
        super("Block ESP", "Shows the blocks you pick through walls, such as ores.");
        addSetting(new ActionSetting("Pick blocks", BlockPickScreen::open));
        addShared(64, 160);
    }

    /** The blocks to look for, in the order they were added. */
    public Set<Block> wanted() {
        if (chosen.get().equals(parsedFrom)) return wanted;
        parsedFrom = chosen.get();
        var blocks = new LinkedHashSet<Block>();
        for (String part : parsedFrom.toLowerCase(java.util.Locale.ROOT).split("[,;]")) {
            Identifier id = Identifier.tryParse(part.strip().replace(' ', '_'));
            if (id != null) BuiltInRegistries.BLOCK.getOptional(id).filter(block -> !block.defaultBlockState().isAir()).ifPresent(blocks::add);
        }
        wanted = Collections.unmodifiableSet(blocks);
        found.clear();
        walk.restart();
        return wanted;
    }

    public void choose(Collection<Block> blocks) {
        chosen.setValue(blocks.stream().map(block -> {
            Identifier id = BuiltInRegistries.BLOCK.getKey(block);
            return id.getNamespace().equals(Identifier.DEFAULT_NAMESPACE) ? id.getPath() : id.toString();
        }).collect(Collectors.joining(", ")));
    }

    public static int color(Block block) {
        Integer known = COLORS.get(block);
        // A color of its own for every other block, the same one each time.
        return known != null ? known : java.awt.Color.HSBtoRGB((BuiltInRegistries.BLOCK.getKey(block).hashCode() & 0xFFFF) / 65536f, .6f, 1);
    }

    @Override
    protected void forget() {
        found.clear();
        walk.restart();
    }

    @Override
    protected void scan(Minecraft client, ClientLevel level) {
        if (wanted().isEmpty()) return;
        for (int i = ChunkWalk.pace(range()); i > 0; i--) {
            LevelChunk chunk = walk.next(client, level, range());
            if (chunk != null) look(chunk);
        }
        int x = SectionPos.blockToSectionCoord(client.player.getBlockX()), z = SectionPos.blockToSectionCoord(client.player.getBlockZ());
        int radius = (range() + 15) / 16 + 1;
        found.keySet().removeIf(key -> Math.abs(keyX(key) - x) > radius || Math.abs(keyZ(key) - z) > radius);
    }

    private static long key(int x, int z) {
        return (long) x << 32 | z & 0xFFFFFFFFL;
    }

    private static int keyX(long key) {
        return (int) (key >> 32);
    }

    private static int keyZ(long key) {
        return (int) key;
    }

    private void look(LevelChunk chunk) {
        var places = new ArrayList<BlockPos>();
        int startX = chunk.getPos().getMinBlockX(), startZ = chunk.getPos().getMinBlockZ();
        var sections = chunk.getSections();
        for (int index = 0; index < sections.length && places.size() < MOST_PER_CHUNK; index++) {
            var section = sections[index];
            if (section.hasOnlyAir() || !section.maybeHas(state -> wanted.contains(state.getBlock()))) continue;
            int startY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index));
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                if (wanted.contains(section.getBlockState(x, y, z).getBlock())) places.add(new BlockPos(startX + x, startY + y, startZ + z));
            }
        }
        long key = key(startX >> 4, startZ >> 4);
        if (places.isEmpty()) found.remove(key);
        else found.put(key, places);
    }

    @Override
    protected List<Mark> marks(Minecraft client, ClientLevel level) {
        var marks = new ArrayList<Mark>();
        double limit = range() + 2;
        for (List<BlockPos> places : found.values()) for (BlockPos pos : places) {
            if (pos.distToCenterSqr(client.player.position()) > limit * limit) continue;
            // Mined since the last look at this chunk.
            Block block = level.getBlockState(pos).getBlock();
            if (wanted.contains(block)) marks.add(new Mark(new AABB(pos).inflate(.003), color(block), null));
        }
        return marks;
    }
}
