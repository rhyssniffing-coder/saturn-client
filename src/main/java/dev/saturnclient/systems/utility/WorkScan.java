package dev.saturnclient.systems.utility;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

/** Looks for blocks around a place, a few chunks each tick and over and over, because the world changes meanwhile. */
final class WorkScan {
    private static final int CHUNKS_PER_TICK = 2;
    private static final int MOST = 12000;

    private final Predicate<BlockState> wanted;
    private final Set<BlockPos> found = new HashSet<>();
    private int next;
    private int rounds;

    WorkScan(Predicate<BlockState> wanted) {
        this.wanted = wanted;
    }

    void reset() {
        found.clear();
        next = rounds = 0;
    }

    Set<BlockPos> found() {
        return found;
    }

    /** False until everything in range was looked at once. */
    boolean complete() {
        return rounds > 0;
    }

    void tick(ClientLevel level, BlockPos middle, int range) {
        int radius = (range + 15) / 16, side = radius * 2 + 1;
        for (int i = 0; i < CHUNKS_PER_TICK; i++) {
            int chunkX = SectionPos.blockToSectionCoord(middle.getX()) + next % side - radius;
            int chunkZ = SectionPos.blockToSectionCoord(middle.getZ()) + next / side - radius;
            if (++next >= side * side) {
                next = 0;
                rounds++;
                found.removeIf(pos -> level.hasChunkAt(pos) && !wanted.test(level.getBlockState(pos)));
            }
            if (!level.hasChunk(chunkX, chunkZ) || found.size() > MOST) continue;
            var chunk = level.getChunk(chunkX, chunkZ);
            var sections = chunk.getSections();
            for (int index = 0; index < sections.length; index++) {
                var section = sections[index];
                if (section.hasOnlyAir() || !section.maybeHas(wanted)) continue;
                int baseY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index));
                for (int x = 0; x < 16; x++) for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) {
                    if (!wanted.test(section.getBlockState(x, y, z))) continue;
                    BlockPos pos = new BlockPos(chunkX * 16 + x, baseY + y, chunkZ * 16 + z);
                    if (inRange(pos, middle, range)) found.add(pos);
                }
            }
        }
    }

    private static boolean inRange(BlockPos pos, BlockPos middle, int range) {
        return Math.abs(pos.getX() - middle.getX()) <= range && Math.abs(pos.getZ() - middle.getZ()) <= range && Math.abs(pos.getY() - middle.getY()) <= range;
    }
}
