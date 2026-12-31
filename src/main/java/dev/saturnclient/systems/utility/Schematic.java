package dev.saturnclient.systems.utility;

import com.mojang.serialization.Dynamic;
import net.minecraft.SharedConstants;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** A Litematica schematic with all its regions put together into one box. */
public final class Schematic {
    private static final long LARGEST = 60_000_000;
    private static final long MEMORY = 1L << 30;
    private static final String ENDING = ".litematic";

    private final String name;
    private final String author;
    private final int width;
    private final int height;
    private final int length;
    private final List<BlockState> palette = new ArrayList<>(List.of(Blocks.AIR.defaultBlockState()));
    private final Map<BlockState, Integer> known = new HashMap<>(Map.of(Blocks.AIR.defaultBlockState(), 0));
    private final short[] blocks;
    private final Map<Item, Integer> materials = new LinkedHashMap<>();
    private final Map<Block, Integer> impossible = new LinkedHashMap<>();
    private int count;
    private boolean reacts;

    private Schematic(String name, String author, int width, int height, int length) {
        this.name = name;
        this.author = author;
        this.width = width;
        this.height = height;
        this.length = length;
        blocks = new short[width * height * length];
    }

    // ------------------------------------------------------------------ files

    /** The folder Litematica itself uses. */
    public static Path folder() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("schematics");
    }

    /** All schematics in the folder and its subfolders, as names relative to it. */
    public static List<String> files() {
        Path folder = folder();
        if (!Files.isDirectory(folder)) return List.of();
        try (Stream<Path> files = Files.walk(folder, 5)) {
            return files.filter(file -> isSchematic(file) && Files.isRegularFile(file))
                    .map(file -> folder.relativize(file).toString().replace('\\', '/')).sorted(String.CASE_INSENSITIVE_ORDER).toList();
        } catch (IOException | java.io.UncheckedIOException problem) {
            return List.of();
        }
    }

    public static boolean isSchematic(Path file) {
        return file.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(ENDING);
    }

    /** Throws an IOException whose message can be shown to the player. */
    public static Schematic read(String file) throws IOException {
        Path path = folder().resolve(file).normalize();
        if (!path.startsWith(folder().normalize())) throw new IOException("That file is not in the schematics folder.");
        try {
            return read(NbtIo.readCompressed(path, NbtAccounter.create(MEMORY)), path.getFileName().toString());
        } catch (java.nio.file.NoSuchFileException gone) {
            throw new IOException("The file is gone.");
        } catch (RuntimeException | java.util.zip.ZipException | java.io.EOFException broken) {
            throw new IOException("This file is damaged or not a Litematica schematic.", broken);
        }
    }

    private static Schematic read(CompoundTag root, String file) throws IOException {
        CompoundTag regions = root.getCompoundOrEmpty("Regions"), about = root.getCompoundOrEmpty("Metadata");
        if (regions.isEmpty()) throw new IOException("There are no blocks in this file.");
        int[] min = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE}, max = {Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (String key : regions.keySet()) {
            int[] from = corner(regions.getCompoundOrEmpty(key)), size = size(regions.getCompoundOrEmpty(key));
            for (int i = 0; i < 3; i++) {
                min[i] = Math.min(min[i], from[i]);
                max[i] = Math.max(max[i], from[i] + size[i]);
            }
        }
        long volume = (long) (max[0] - min[0]) * (max[1] - min[1]) * (max[2] - min[2]);
        if (volume <= 0) throw new IOException("There are no blocks in this file.");
        if ((long) max[0] - min[0] > 4096 || (long) max[2] - min[2] > 4096 || volume > LARGEST) throw new IOException("This schematic is too large for the bot.");
        String name = about.getStringOr("Name", "").strip();
        if (name.isEmpty() || name.equalsIgnoreCase("Unnamed")) name = file.substring(0, file.length() - ENDING.length());
        var made = new Schematic(name, about.getStringOr("Author", ""), max[0] - min[0], max[1] - min[1], max[2] - min[2]);
        int version = root.getIntOr("MinecraftDataVersion", SharedConstants.WORLD_VERSION);
        for (String key : regions.keySet()) made.add(regions.getCompoundOrEmpty(key), min, version);
        made.countUp();
        return made;
    }

    private static int[] vector(CompoundTag tag) {
        return new int[]{tag.getIntOr("x", 0), tag.getIntOr("y", 0), tag.getIntOr("z", 0)};
    }

    private static int[] size(CompoundTag region) {
        int[] size = vector(region.getCompoundOrEmpty("Size"));
        for (int i = 0; i < 3; i++) size[i] = Math.abs(size[i]);
        return size;
    }

    /** Sizes can be negative; the blocks are still stored from the lowest corner on. */
    private static int[] corner(CompoundTag region) {
        int[] position = vector(region.getCompoundOrEmpty("Position")), size = vector(region.getCompoundOrEmpty("Size"));
        for (int i = 0; i < 3; i++) if (size[i] < 0) position[i] += size[i] + 1;
        return position;
    }

    private void add(CompoundTag region, int[] min, int version) throws IOException {
        int[] from = corner(region), size = size(region);
        ListTag states = region.getListOrEmpty("BlockStatePalette");
        long[] packed = region.getLongArray("BlockStates").orElse(new long[0]);
        if (states.isEmpty()) return;
        var own = new short[states.size()];
        for (int i = 0; i < own.length; i++) own[i] = (short) register(state(states.getCompoundOrEmpty(i), version));
        int bits = Math.max(2, 32 - Integer.numberOfLeadingZeros(own.length - 1));
        long total = (long) size[0] * size[1] * size[2], mask = (1L << bits) - 1;
        if ((long) packed.length * 64 < total * bits) throw new IOException("This file is damaged or not a Litematica schematic.");
        for (long index = 0; index < total; index++) {
            // Entries run on from one long into the next.
            long bit = index * bits;
            int at = (int) (bit >> 6), shift = (int) (bit & 63);
            long value = packed[at] >>> shift;
            if (shift + bits > 64) value |= packed[at + 1] << 64 - shift;
            int entry = (int) (value & mask);
            if (entry >= own.length || own[entry] == 0) continue;
            int x = (int) (index % size[0]), z = (int) (index / size[0] % size[2]), y = (int) (index / ((long) size[0] * size[2]));
            blocks[index(x + from[0] - min[0], y + from[1] - min[1], z + from[2] - min[2])] = own[entry];
        }
    }

    /** Also understands files from older versions, by running them through the game's own upgrades. */
    private static BlockState state(CompoundTag tag, int version) {
        if (version > 0 && version < SharedConstants.WORLD_VERSION
                && DataFixers.getDataFixer().update(References.BLOCK_STATE, new Dynamic<>(NbtOps.INSTANCE, tag), version, SharedConstants.WORLD_VERSION)
                .getValue() instanceof CompoundTag fixed) tag = fixed;
        if (!tag.contains("id") && tag.contains("Name")) {
            var renamed = new CompoundTag();
            renamed.putString("id", tag.getStringOr("Name", "minecraft:air"));
            tag.getCompound("Properties").ifPresent(properties -> renamed.put("properties", properties));
            tag = renamed;
        }
        BlockState state = NbtUtils.readBlockState(BuiltInRegistries.BLOCK, tag);
        return state.isAir() || state.is(Blocks.STRUCTURE_VOID) ? Blocks.AIR.defaultBlockState() : state;
    }

    private int register(BlockState state) throws IOException {
        Integer index = known.get(state);
        if (index == null) {
            index = palette.size();
            if (index >= Short.MAX_VALUE) throw new IOException("This schematic has too many kinds of blocks for the bot.");
            palette.add(state);
            known.put(state, index);
        }
        return index;
    }

    // ------------------------------------------------------------------ content

    private int index(int x, int y, int z) {
        return (y * length + z) * width + x;
    }

    private void countUp() {
        var uses = new int[palette.size()];
        for (short block : blocks) uses[block]++;
        var found = new HashMap<Item, Integer>();
        for (int i = 1; i < uses.length; i++) {
            BlockState state = palette.get(i);
            if (uses[i] > 0) reacts |= BuildStates.reacts(state);
            if (uses[i] == 0 || BuildStates.partOfOther(state)) continue;
            if (!BuildStates.possible(state)) {
                impossible.merge(state.getBlock(), uses[i], Integer::sum);
                continue;
            }
            count += uses[i];
            for (var item : BuildStates.items(state).entrySet()) found.merge(item.getKey(), item.getValue() * uses[i], Integer::sum);
        }
        found.entrySet().stream().sorted(Map.Entry.<Item, Integer>comparingByValue().reversed()).forEach(entry -> materials.put(entry.getKey(), entry.getValue()));
    }

    /** The block at a place inside the box, air everywhere else. */
    BlockState at(int x, int y, int z) {
        if (x < 0 || y < 0 || z < 0 || x >= width || y >= height || z >= length) return palette.getFirst();
        return palette.get(blocks[index(x, y, z)]);
    }

    boolean empty(int x, int y, int z) {
        return at(x, y, z).isAir();
    }

    public String name() {
        return name;
    }

    public String author() {
        return author;
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public int length() {
        return length;
    }

    /** Has pistons, dispensers or TNT that must not get power before everything stands. */
    boolean reacts() {
        return reacts;
    }

    /** Blocks the bot has to place. */
    public int count() {
        return count;
    }

    /** What it takes to build all of it, the most needed first. */
    public Map<Item, Integer> materials() {
        return materials;
    }

    /** Blocks nobody can place by hand, such as water and fire. */
    public Map<Block, Integer> impossible() {
        return impossible;
    }

    /** The schematic turned and put into the world. */
    static final class Placed {
        final Schematic schematic;
        final BlockPos origin;
        final int turns;
        private final Map<BlockState, BlockState> turned = new HashMap<>();

        /** {@code origin} is the lowest corner of the turned box, {@code turns} counts quarter turns to the right. */
        Placed(Schematic schematic, BlockPos origin, int turns) {
            this.schematic = schematic;
            this.origin = origin;
            this.turns = turns & 3;
        }

        int width() {
            return (turns & 1) == 0 ? schematic.width : schematic.length;
        }

        int length() {
            return (turns & 1) == 0 ? schematic.length : schematic.width;
        }

        BlockPos max() {
            return origin.offset(width() - 1, schematic.height - 1, length() - 1);
        }

        boolean inside(BlockPos pos) {
            BlockPos max = max();
            return pos.getX() >= origin.getX() && pos.getX() <= max.getX() && pos.getY() >= origin.getY() && pos.getY() <= max.getY()
                    && pos.getZ() >= origin.getZ() && pos.getZ() <= max.getZ();
        }

        BlockState at(BlockPos pos) {
            return local(pos.getX() - origin.getX(), pos.getY() - origin.getY(), pos.getZ() - origin.getZ());
        }

        BlockState local(int x, int y, int z) {
            if (x < 0 || z < 0 || x >= width() || z >= length()) return Blocks.AIR.defaultBlockState();
            BlockState state = switch (turns) {
                case 1 -> schematic.at(z, y, schematic.length - 1 - x);
                case 2 -> schematic.at(schematic.width - 1 - x, y, schematic.length - 1 - z);
                case 3 -> schematic.at(schematic.width - 1 - z, y, x);
                default -> schematic.at(x, y, z);
            };
            if (turns == 0 || state.isAir()) return state;
            return turned.computeIfAbsent(state, original -> original.rotate(net.minecraft.world.level.block.Rotation.values()[turns]));
        }
    }
}
