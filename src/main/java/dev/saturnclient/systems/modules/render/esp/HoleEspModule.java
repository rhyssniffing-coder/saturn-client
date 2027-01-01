package dev.saturnclient.systems.modules.render.esp;

import dev.saturnclient.settings.BooleanSetting;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Holes that are safe from crystals, and the straight shafts and tunnels that players dig. */
public final class HoleEspModule extends WorldEspModule {
    private static final int UNBREAKABLE = 0x4DF08A, BLASTPROOF = 0xFFC94D, DUG = 0xFF6AA8;
    /** Obsidian has 1200; nothing a crystal can blow up comes near this. */
    private static final float BLAST_RESISTANCE = 600;
    private static final int SAFE_RADIUS = 16, SAFE_HEIGHT = 8, SAFE_EVERY = 5;
    private static final int SHAFT_DEPTH = 6, TUNNEL_LENGTH = 10, LONGEST = 64;
    private static final float FLOOR = .08f;

    private final BooleanSetting safe = addSetting(new BooleanSetting("Crystal safe holes", true));
    private final BooleanSetting pairs = addSetting(new BooleanSetting("Two wide holes", true));
    private final BooleanSetting dug = addSetting(new BooleanSetting("Dug shafts and tunnels", false));

    private final ChunkWalk walk = new ChunkWalk();
    private final Map<Long, List<Mark>> passages = new HashMap<>();
    private List<Mark> holes = List.of();
    private int wait;

    public HoleEspModule() {
        super("Hole ESP", "Shows holes where crystals can't hurt you much: green is bedrock, gold is obsidian. Can also show shafts and tunnels dug by players, in pink.");
        pairs.visibleWhen(safe::get);
        addShared(64, 128);
    }

    @Override
    protected void forget() {
        passages.clear();
        holes = List.of();
        walk.restart();
        wait = 0;
    }

    @Override
    protected void scan(Minecraft client, ClientLevel level) {
        if (wait-- <= 0) {
            wait = SAFE_EVERY;
            holes = safe.get() ? safeHoles(level, client.player.blockPosition()) : List.of();
        }
        if (!dug.get()) {
            passages.clear();
            return;
        }
        LevelChunk chunk = walk.next(client, level, range());
        if (chunk != null) {
            var found = passages(level, chunk);
            if (found.isEmpty()) passages.remove(chunk.getPos().pack());
            else passages.put(chunk.getPos().pack(), found);
        }
    }

    @Override
    protected List<Mark> marks(Minecraft client, ClientLevel level) {
        var marks = new ArrayList<>(holes);
        double far = range() + 32;
        passages.values().removeIf(found -> found.getFirst().box().distanceToSqr(client.player.position()) > far * far);
        passages.values().forEach(marks::addAll);
        return marks;
    }

    // ------------------------------------------------------------------ safe holes

    private List<Mark> safeHoles(ClientLevel level, BlockPos center) {
        var marks = new ArrayList<Mark>();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-SAFE_RADIUS, -SAFE_HEIGHT, -SAFE_RADIUS), center.offset(SAFE_RADIUS, SAFE_HEIGHT, SAFE_RADIUS))) {
            if (!standable(level, pos)) continue;
            Direction open = null;
            boolean enclosed = true, bedrock = level.getBlockState(pos.below()).is(Blocks.BEDROCK);
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockState wall = level.getBlockState(pos.relative(side));
                if (proof(wall)) bedrock &= wall.is(Blocks.BEDROCK);
                else if (open == null) open = side;
                else enclosed = false;
            }
            if (!enclosed) continue;
            if (open == null) {
                marks.add(floor(new AABB(pos), bedrock));
                continue;
            }
            // The other half finds the same hole, so only one of the two directions counts.
            if (!pairs.get() || open != Direction.EAST && open != Direction.SOUTH) continue;
            BlockPos other = pos.relative(open);
            if (!standable(level, other)) continue;
            bedrock &= level.getBlockState(other.below()).is(Blocks.BEDROCK);
            for (Direction side : Direction.Plane.HORIZONTAL) {
                if (side == open.getOpposite()) continue;
                BlockState wall = level.getBlockState(other.relative(side));
                enclosed &= proof(wall);
                bedrock &= wall.is(Blocks.BEDROCK);
            }
            if (enclosed) marks.add(floor(new AABB(pos).minmax(new AABB(other)), bedrock));
        }
        return marks;
    }

    /** A flat plate reads better than a full box when you look down into a hole. */
    private static Mark floor(AABB hole, boolean bedrock) {
        return new Mark(new AABB(hole.minX, hole.minY, hole.minZ, hole.maxX, hole.minY + FLOOR, hole.maxZ), bedrock ? UNBREAKABLE : BLASTPROOF, null);
    }

    /** Room for a player who can also get in from above, on a floor that stays. */
    private static boolean standable(ClientLevel level, BlockPos pos) {
        return open(level, pos) && proof(level.getBlockState(pos.below())) && open(level, pos.above()) && open(level, pos.above(2));
    }

    private static boolean proof(BlockState state) {
        Block block = state.getBlock();
        return block.getExplosionResistance() >= BLAST_RESISTANCE && !state.getCollisionShape(net.minecraft.world.level.EmptyBlockGetter.INSTANCE, BlockPos.ZERO).isEmpty();
    }

    private static boolean open(ClientLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.isAir() || state.getFluidState().isEmpty() && state.getCollisionShape(level, pos).isEmpty();
    }

    // ------------------------------------------------------------------ shafts and tunnels

    private static List<Mark> passages(ClientLevel level, LevelChunk chunk) {
        var marks = new ArrayList<Mark>();
        int startX = chunk.getPos().getMinBlockX(), startZ = chunk.getPos().getMinBlockZ();
        var pos = new BlockPos.MutableBlockPos();
        var sections = chunk.getSections();
        for (int index = 0; index < sections.length; index++) {
            if (sections[index].hasOnlyAir()) continue;
            int startY = chunk.getSectionYFromSectionIndex(index) << 4;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                if (!sections[index].getBlockState(x, y, z).isAir()) continue;
                pos.set(startX + x, startY + y, startZ + z);
                addRun(level, pos, Direction.DOWN, SHAFT_DEPTH, marks);
                addRun(level, pos, Direction.EAST, TUNNEL_LENGTH, marks);
                addRun(level, pos, Direction.SOUTH, TUNNEL_LENGTH, marks);
            }
        }
        return marks;
    }

    /** Adds the passage that begins exactly here, if it is long enough to be somebody's work. */
    private static void addRun(ClientLevel level, BlockPos start, Direction way, int least, List<Mark> marks) {
        if (!passage(level, start, way) || passage(level, start.relative(way.getOpposite()), way)) return;
        int length = 1;
        while (length < LONGEST && passage(level, start.relative(way, length), way)) length++;
        if (length < least) return;
        AABB box = new AABB(start).minmax(new AABB(start.relative(way, length - 1)));
        marks.add(new Mark(way == Direction.DOWN ? box : box.expandTowards(0, 1, 0), DUG, null));
    }

    /** One step of a shaft (one block wide) or of a tunnel (one wide, two high). */
    private static boolean passage(ClientLevel level, BlockPos pos, Direction way) {
        if (!open(level, pos)) return false;
        if (way == Direction.DOWN) {
            for (Direction side : Direction.Plane.HORIZONTAL) if (!solid(level, pos.relative(side))) return false;
            return true;
        }
        BlockPos head = pos.above();
        Direction side = way.getClockWise();
        return solid(level, pos.relative(side)) && solid(level, pos.relative(side.getOpposite())) && open(level, head)
                && solid(level, pos.below()) && solid(level, head.above())
                && solid(level, head.relative(side)) && solid(level, head.relative(side.getOpposite()));
    }

    private static boolean solid(ClientLevel level, BlockPos pos) {
        return level.getBlockState(pos).isCollisionShapeFullBlock(level, pos);
    }
}
