package dev.saturnclient.systems.utility;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.utility.WorkWalker.Going;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.AttachedStemBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Harvests what is ripe, plants it again and waits for the rest to grow. */
public final class FarmerModule extends GatherBotModule {
    private static final int SKIP_TICKS = 300;
    private static final int TARGET_TICKS = 200;
    private static final int PLANT_TRIES = 4;
    private static final int NEIGHBOURS = 3;
    private static final double DROPS_ON_THE_WAY = 3;
    private static final double DROP_RANGE = 6;
    private static final int KEEP_SEEDS = 64;
    private static final int LOOK_AGAIN = 10;
    /** Crops that grow on farmland, in the order they are planted when nothing else decides. */
    private static final List<Block> CROPS = List.of(Blocks.WHEAT, Blocks.CARROTS, Blocks.POTATOES, Blocks.BEETROOTS);
    private static final Set<Item> SEEDS = Set.of(Items.WHEAT_SEEDS, Items.CARROT, Items.POTATO, Items.BEETROOT_SEEDS, Items.NETHER_WART);
    private static final Set<Item> GOODS = Set.of(Items.WHEAT, Items.WHEAT_SEEDS, Items.CARROT, Items.POTATO, Items.POISONOUS_POTATO,
            Items.BEETROOT, Items.BEETROOT_SEEDS, Items.NETHER_WART, Items.SUGAR_CANE, Items.MELON_SLICE, Items.MELON, Items.PUMPKIN);

    private final IntSetting range = addSetting(new IntSetting("Search range", 32, 8, 64));
    private final BooleanSetting replant = addSetting(new BooleanSetting("Replant", true));
    private final WorkScan scan = new WorkScan(FarmerModule::interesting);
    private final Map<BlockPos, Block> grew = new HashMap<>();
    private final Map<BlockPos, Integer> skipped = new HashMap<>();
    private final Map<BlockPos, Integer> planted = new HashMap<>();
    private BlockPos target;
    private BlockPos cutting;
    private int targetSince;
    private int lookAt;
    private int waits;
    private int harvested;

    public FarmerModule() {
        super("Farmer", "Harvests ripe crops, plants them again and brings the harvest to a chest. Also cuts sugar cane and picks melons and pumpkins, and waits while things grow.", "farm-chest");
        addShared();
    }

    @Override
    public Item tool() {
        return Items.DIAMOND_HOE;
    }

    @Override
    public Item offhand() {
        return Items.WHEAT;
    }

    @Override
    protected boolean goods(ItemStack stack) {
        return GOODS.contains(stack.getItem());
    }

    @Override
    protected int keep(ItemStack stack) {
        return replant.get() && SEEDS.contains(stack.getItem()) ? KEEP_SEEDS : 0;
    }

    @Override
    protected void started(Minecraft client) {
        super.started(client);
        scan.reset();
        grew.clear();
        skipped.clear();
        planted.clear();
        target = cutting = null;
        harvested = lookAt = 0;
    }

    @Override
    protected void work(Minecraft client) {
        if (asks()) return;
        scan.tick(level, home, range.get());
        if (cutting != null && !ripe(cutting)) {
            harvested++;
            cutting = null;
        }
        if (target != null && !ripe(target) && seed(target) == null) {
            target = null;
            lookAt = 0;
        }
        if (worksIn(client) || store(client, false)) {
            store(client, false);
            return;
        }
        if (target == null && age >= lookAt) {
            target = nearest();
            targetSince = age;
            waits = 0;
            lookAt = age + LOOK_AGAIN;
        }
        // Works through what is in reach first; most of the drops come along on the way.
        double reach = player.blockInteractionRange();
        if (target == null ? collect(client, DROP_RANGE, WorkWalker.WALK_ONLY)
                : target.distToCenterSqr(player.getEyePosition()) > reach * reach && collect(client, DROPS_ON_THE_WAY, WorkWalker.WALK_ONLY)) return;
        if (target != null) {
            tend(client);
        } else if (!scan.complete()) {
            say("Looking around", "searching for crops");
        } else if (!collect(client, range.get(), WorkWalker.WALK_ONLY) && !store(client, true)) {
            say(scan.found().isEmpty() ? "No crops here" : "Waiting for crops to grow", amount(harvested, "harvested so far"));
        }
    }

    // ------------------------------------------------------------------ what to do

    private static boolean interesting(BlockState state) {
        return state.is(Blocks.FARMLAND) || CROPS.contains(state.getBlock()) || state.is(Blocks.NETHER_WART) || state.is(Blocks.SUGAR_CANE)
                || state.is(Blocks.MELON) || state.is(Blocks.PUMPKIN);
    }

    /** Sugar cane counts from the second block up, so that the first grows on. Fruit counts only next to its stem. */
    private boolean ripe(BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof CropBlock crop) return CROPS.contains(crop) && crop.isMaxAge(state);
        if (state.is(Blocks.NETHER_WART)) return state.getValue(NetherWartBlock.AGE) >= NetherWartBlock.MAX_AGE;
        if (state.is(Blocks.SUGAR_CANE)) return level.getBlockState(pos.below()).is(Blocks.SUGAR_CANE) && !level.getBlockState(pos.below(2)).is(Blocks.SUGAR_CANE);
        if (state.is(Blocks.MELON) || state.is(Blocks.PUMPKIN)) {
            for (Direction side : Direction.Plane.HORIZONTAL) {
                BlockState stem = level.getBlockState(pos.relative(side));
                if (stem.getBlock() instanceof AttachedStemBlock && stem.getValue(AttachedStemBlock.FACING) == side.getOpposite()
                        && stem.is(state.is(Blocks.MELON) ? Blocks.ATTACHED_MELON_STEM : Blocks.ATTACHED_PUMPKIN_STEM)) return true;
            }
        }
        return false;
    }

    /** What to plant in an empty place, or null when nothing fits or none of it is left. */
    private Block seed(BlockPos pos) {
        if (!replant.get() || !level.getBlockState(pos).isAir()) return null;
        BlockState ground = level.getBlockState(pos.below());
        Block before = grew.get(pos);
        if (ground.is(Blocks.SOUL_SAND)) return before == Blocks.NETHER_WART && carries(before) ? before : null;
        if (!ground.is(Blocks.FARMLAND)) return null;
        if (before == null) {
            double closest = Double.MAX_VALUE;
            for (BlockPos near : BlockPos.betweenClosed(pos.offset(-NEIGHBOURS, 0, -NEIGHBOURS), pos.offset(NEIGHBOURS, 0, NEIGHBOURS))) {
                Block block = level.getBlockState(near).getBlock();
                int away = near.distManhattan(pos);
                // Melons and pumpkins need the free place beside them.
                if ((block instanceof StemBlock || block instanceof AttachedStemBlock) && away == 1) return null;
                if (!CROPS.contains(block)) block = grew.get(near);
                if (block != null && CROPS.contains(block) && away < closest) {
                    closest = away;
                    before = block;
                }
            }
        }
        if (before != null) return carries(before) ? before : null;
        for (Block crop : CROPS) if (carries(crop)) return crop;
        return null;
    }

    private boolean carries(Block crop) {
        return find(stack -> stack.is(crop.asItem())) >= 0;
    }

    private BlockPos nearest() {
        skipped.values().removeIf(until -> until < age);
        BlockPos best = null;
        double closest = Double.MAX_VALUE;
        for (BlockPos found : scan.found()) {
            boolean ground = level.getBlockState(found).is(Blocks.FARMLAND);
            BlockPos pos = ground ? found.above() : found;
            double distance = pos.distToCenterSqr(player.getX(), player.getY() + 1, player.getZ());
            if (distance >= closest || skipped.containsKey(pos) || !(ripe(pos) || seed(pos) != null) || hands.denied(pos)) continue;
            closest = distance;
            best = pos;
        }
        // Soul sand is everywhere in the Nether, so only places where wart was picked count.
        for (BlockPos pos : grew.keySet()) {
            double distance = pos.distToCenterSqr(player.getX(), player.getY() + 1, player.getZ());
            if (distance < closest && grew.get(pos) == Blocks.NETHER_WART && !skipped.containsKey(pos) && seed(pos) != null) {
                closest = distance;
                best = pos;
            }
        }
        return best;
    }

    private void tend(Minecraft client) {
        BlockPos pos = target;
        Block seed = seed(pos);
        boolean plant = seed != null;
        String name = (plant ? seed : level.getBlockState(pos).getBlock()).getName().getString();
        say((plant ? "Planting " : "Harvesting ") + name, amount(harvested, "harvested so far"));
        // Bobbing in water is too shaky for planting.
        if (player.onGround() || !plant && player.isInWater()) {
            if (!plant) {
                Block crop = level.getBlockState(pos).getBlock();
                if (hands.dig(client, pos)) {
                    grew.put(pos, crop);
                    cutting = pos;
                    return;
                }
            } else {
                var click = BuildClicks.ground(client, pos, player.getEyePosition(), player.blockInteractionRange() - .2);
                if (click != null && hands.click(client, find(stack -> stack.is(seed.asItem())), click)) {
                    if (hands.clicked() && planted.merge(pos, 1, Integer::sum) > PLANT_TRIES) skip(pos);
                    return;
                }
            }
        }
        Going going = walker.go(client, pos, plant ? planting(client, pos) : reaching(client, pos), WorkWalker.WALK_ONLY);
        if (going == Going.STUCK || going == Going.ARRIVED && ++waits > 20 || age - targetSince > TARGET_TICKS + range.get() * 10) skip(pos);
    }

    private void skip(BlockPos pos) {
        skipped.put(pos, age + SKIP_TICKS);
        planted.remove(pos);
        target = null;
    }

    @Override
    protected void overlay(WorkRenderer renderer) {
        super.overlay(renderer);
        if (active() == this && target != null) renderer.block(target, 0xFFFFFFFF);
    }
}
