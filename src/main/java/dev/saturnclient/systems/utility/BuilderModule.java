package dev.saturnclient.systems.utility;

import java.util.Optional;
import net.minecraft.world.level.block.sounds.BlockSoundSets;
import dev.saturnclient.gui.screens.SchematicScreen;
import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.utility.WorkWalker.Going;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractSignEditScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Builds a Litematica schematic by hand, from the lowest layer up, after showing it in the world. */
public final class BuilderModule extends WorkBotModule {
    private static final String FILE = "schematic";
    private static final String STORE = "build";
    private static final int LOOKS_PER_TICK = 12;
    private static final int TRIES = 5;
    private static final int CLICK_PAUSE = 6;
    private static final int ARRIVED_TICKS = 20;
    private static final int GOAL_TICKS = 900;
    private static final int MOST_SPARE = 6;
    private static final int FETCH_TICKS = 200;
    private static final int AIM_TICKS = 25;
    private static final int GHOST_TICKS = 30;

    private enum Stage { FOLLOW, PLACED, CLEAR, BUILD, TIDY }

    private final BooleanSetting clear;
    private String file = "";
    private Schematic schematic;
    private Stage stage = Stage.FOLLOW;
    private int turns;
    private Schematic.Placed site;

    private final GhostBlocks ghosts = new GhostBlocks();
    private int ghostTurns = -1;
    private int ghostSince;
    private boolean partial;

    private Excavator digging;
    private int y;
    private int layerSince;
    private final List<BlockPos> layer = new ArrayList<>();
    private final Set<BlockPos> skipped = new HashSet<>();
    private final Set<BlockPos> looked = new HashSet<>();
    private final Set<BlockPos> own = new HashSet<>();
    private final Set<BlockPos> steps = new HashSet<>();
    private final Map<BlockPos, Integer> tries = new HashMap<>();
    private final Set<Item> lacking = new HashSet<>();
    private WorkPath.Cell stood;
    private BlockPos clicking;
    private BlockPos goal;
    private BlockPos aimed;
    private int aimedSince;
    private int pause;
    private int waits;
    private int goalSince;
    private int done;
    private boolean progress;
    private int noStep;
    private boolean lastResort;
    /** 0 builds, 1 adds what gives off power, 2 shuts doors and sets levers. */
    private int phase;
    /** Spare blocks for one difficult block, in the order they are placed. */
    private List<BlockPos> chain = List.of();
    private BlockPos helped;
    private BlockState helperState;
    private final Set<BlockPos> helpers = new HashSet<>();
    private final Map<BlockPos, Set<Direction>> hadHelp = new HashMap<>();
    private int checks;
    private boolean waiting;
    private final Set<Integer> unreachable = new HashSet<>();
    private int fetching = -1;
    private int fetchSince;

    private int tallyY;
    private Map<Item, Integer> tally = new HashMap<>();
    private int tallied;
    private Map<Item, Integer> remaining = Map.of();
    private int left;

    public BuilderModule() {
        super("Auto Builder", "Builds a Litematica schematic for you, block by block. Shows it in the world first, lists the materials and can dig out the space for it.");
        addSetting(new ActionSetting("Choose a schematic", SchematicScreen::open));
        addSetting(new ActionSetting("Move the build", this::move));
        clear = addSetting(new BooleanSetting("Clear the space", true));
        addShared();
    }

    @Override
    public Item tool() {
        return Items.BRICKS;
    }

    @Override
    public Item offhand() {
        return Items.OAK_PLANKS;
    }

    @Override
    public List<String> status() {
        if (active() == this) return super.status();
        return List.of(schematic == null ? "Choose a schematic first" : schematic.name());
    }

    /** The file name of the chosen schematic, or an empty text. */
    public String file() {
        return file;
    }

    /** Takes a schematic from the list and goes on to showing it in the world. */
    public void use(String file, Schematic schematic) {
        setEnabled(false);
        this.file = file;
        this.schematic = schematic;
        WorkStore.put(FILE, file);
        WorkStore.place(STORE);
        ghostTurns = -1;
        setEnabled(true);
        closeMenu();
    }

    /** How much of a material the player carries. */
    public static int carried(net.minecraft.world.entity.player.Player player, Item material) {
        int count = 0;
        for (ItemStack stack : player.getInventory().getNonEquipmentItems()) if (BuildStates.is(stack, material)) count += stack.getCount();
        return count;
    }

    private void move() {
        if (schematic == null && WorkStore.get(FILE).isEmpty()) {
            SchematicScreen.open();
            return;
        }
        setEnabled(false);
        WorkStore.place(STORE);
        setEnabled(true);
        closeMenu();
    }

    @Override
    protected void started(Minecraft client) {
        if (schematic == null) {
            file = WorkStore.get(FILE);
            try {
                if (!file.isEmpty()) schematic = Schematic.read(file);
            } catch (IOException problem) {
                tell(file + ": " + problem.getMessage(), false);
                file = "";
            }
        }
        if (schematic == null) {
            setEnabled(false);
            SchematicScreen.open();
            return;
        }
        site = null;
        stage = Stage.FOLLOW;
        ghostTurns = -1;
        int[] saved = WorkStore.place(STORE, 4);
        if (saved != null) {
            turns = saved[3];
            site = new Schematic.Placed(schematic, new BlockPos(saved[0], saved[1], saved[2]), turns);
            stage = Stage.PLACED;
        }
        own.clear();
        steps.clear();
        digging = null;
    }

    // ------------------------------------------------------------------ choosing the place

    @Override
    protected boolean choosing() {
        return stage == Stage.FOLLOW || stage == Stage.PLACED;
    }

    @Override
    protected void leftClick(Minecraft client) {
        if (stage == Stage.PLACED) {
            stage = Stage.FOLLOW;
            WorkStore.place(STORE);
        } else {
            turns = turns + 1 & 3;
        }
    }

    @Override
    protected void chose(Minecraft client, BlockHitResult block) {
        if (stage == Stage.PLACED) {
            begin();
            return;
        }
        follow(client);
        if (site == null) {
            hint("Point at the ground");
            return;
        }
        WorkStore.place(STORE, site.origin.getX(), site.origin.getY(), site.origin.getZ(), site.turns);
        stage = Stage.PLACED;
    }

    private void follow(Minecraft client) {
        BlockHitResult hit = pointed(client);
        if (hit == null) return;
        BlockPos base = level.getBlockState(hit.getBlockPos()).canBeReplaced() ? hit.getBlockPos() : hit.getBlockPos().relative(hit.getDirection());
        if (player.isShiftKeyDown()) base = base.below();
        var turned = new Schematic.Placed(schematic, BlockPos.ZERO, turns);
        site = new Schematic.Placed(schematic, base.offset(-(turned.width() / 2), 0, -(turned.length() / 2)), turns);
    }

    private void begin() {
        remaining = Map.of();
        tally = new HashMap<>();
        tallyY = tallied = 0;
        left = schematic.count();
        tries.clear();
        lastResort = false;
        phase = 0;
        chain = List.of();
        helped = null;
        checks = 0;
        unreachable.clear();
        helpers.clear();
        hadHelp.clear();
        noStep = 0;
        if (clear.get()) {
            digging = new Excavator(this, site.origin, site.max(), this::inTheWay, rules);
            stage = Stage.CLEAR;
        } else {
            startBuilding();
        }
    }

    private void startBuilding() {
        stage = Stage.BUILD;
        ghostTurns = -1;
        ghostSince = 0;
        pass();
    }

    // ------------------------------------------------------------------ what may be touched

    private BlockState want(BlockPos pos) {
        return chain.contains(pos) ? helperState : site.at(pos);
    }

    /** Broken by hand it can be placed again. Glass and ice are gone. */
    private boolean comesBack(BlockState state) {
        return player.getAbilities().instabuild || WorkBlocks.harvestable(player, state) && !state.getSounds().equals(Optional.of(BlockSoundSets.GLASS));
    }

    private boolean inTheWay(BlockPos pos, BlockState state) {
        return !state.canBeReplaced() && !BuildStates.begun(state, want(pos));
    }

    private final WorkWalker.Rules rules = new WorkWalker.Rules() {
        @Override
        public boolean mayDig(BlockPos pos, BlockState state) {
            if (steps.contains(pos) && WorkBlocks.junk(new ItemStack(state.getBlock()))) return true;
            if ((lastResort || helped != null) && own.contains(pos)) return !WorkBlocks.storage(level, pos) && comesBack(state);
            return clear.get() && site.inside(pos) && inTheWay(pos, state) && !WorkBlocks.storage(level, pos);
        }

        @Override
        public boolean mayPlace(BlockPos pos) {
            return want(pos).isAir();
        }

        @Override
        public boolean filler(ItemStack stack) {
            if (!WorkBlocks.junk(stack)) return false;
            if (player.getAbilities().instabuild) return true;
            int needed = remaining.getOrDefault(stack.getItem(), 0);
            return needed == 0 || carried(player, stack.getItem()) > needed;
        }

        @Override
        public void placed(BlockPos pos) {
            steps.add(pos.immutable());
        }
    };

    // ------------------------------------------------------------------ building

    /** The game asks for the text of every sign; the bot leaves them empty. */
    @Override
    protected boolean worksIn(Minecraft client) {
        if (client.gui.screen() instanceof AbstractSignEditScreen sign) sign.onClose();
        return false;
    }

    @Override
    protected void work(Minecraft client) {
        switch (stage) {
            case FOLLOW -> {
                follow(client);
                hint("Right-click to put it here, left-click to turn it, sneak to sink it by one");
                say("Choosing the place", schematic.name() + ", " + size());
            }
            case PLACED -> {
                count();
                String missing = missing(2);
                hint("Right-click to start building, left-click to move it" + (missing.isEmpty() ? "" : " (missing " + missing + ")"));
                say("Ready to build " + schematic.name(), missing.isEmpty() ? "you have everything it needs" : "missing " + missing);
            }
            case CLEAR -> {
                count();
                stockUp(client);
                var progress = digging.tick(client);
                say("Clearing the space", "layer " + (site.max().getY() - digging.layer() + 1) + " of " + schematic.height());
                if (progress == Excavator.Progress.DONE) startBuilding();
                else if (progress == Excavator.Progress.NO_TOOL) finish("stopped because it has no tool for "
                        + level.getBlockState(digging.target()).getBlock().getName().getString() + ". It puts tools away before they break.", false);
            }
            case BUILD -> {
                count();
                stockUp(client);
                build(client);
            }
            case TIDY -> {
                var progress = digging.tick(client);
                say("Taking its steps away", amount(schematic.count() - left, "blocks built"));
                if (progress == Excavator.Progress.DONE || progress == Excavator.Progress.NO_TOOL) report();
            }
        }
    }

    private String size() {
        return schematic.width() + " x " + schematic.length() + " and " + schematic.height() + " high";
    }

    /** Goes through one layer a tick and keeps count of what is still to build. */
    private void count() {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int x = 0; x < site.width(); x++) {
            for (int z = 0; z < site.length(); z++) {
                BlockState want = site.local(x, tallyY, z);
                if (want.isAir() || !buildable(want)) continue;
                pos.setWithOffset(site.origin, x, tallyY, z);
                BlockState have = level.getBlockState(pos);
                if (BuildStates.matches(have, want)) continue;
                tallied++;
                boolean begun = BuildStates.begun(have, want);
                int already = begun ? BuildStates.amount(have) : 0;
                for (var item : BuildStates.items(want).entrySet()) {
                    int needed = want.getBlock() instanceof FlowerPotBlock ? begun && item.getKey() == Items.FLOWER_POT ? 0 : 1 : item.getValue() - already;
                    if (needed > 0) tally.merge(item.getKey(), needed, Integer::sum);
                }
            }
        }
        if (++tallyY < schematic.height()) return;
        remaining = tally;
        left = tallied;
        tally = new HashMap<>();
        tallyY = tallied = 0;
    }

    private static boolean buildable(BlockState want) {
        return !BuildStates.partOfOther(want) && BuildStates.possible(want);
    }

    /** The first few materials that run short, such as "34 Oak Planks, 2 Lantern and more". */
    private String missing(int most) {
        if (player.getAbilities().instabuild) return "";
        var lacks = new LinkedHashMap<Item, Integer>();
        for (Item item : schematic.materials().keySet()) {
            int lack = remaining.getOrDefault(item, 0) - carried(player, item);
            if (lack > 0) lacks.put(item, lack);
        }
        var text = new StringBuilder();
        int shown = 0;
        for (var entry : lacks.entrySet()) {
            if (shown++ == most) return text + " and more";
            text.append(text.isEmpty() ? "" : ", ").append(amount(entry.getValue(), new ItemStack(entry.getKey()).getHoverName().getString()));
        }
        return text.toString();
    }

    private void pass() {
        y = site.origin.getY();
        skipped.clear();
        looked.clear();
        lacking.clear();
        layer.clear();
        layerSince = -1000;
        done = 0;
        progress = false;
        goal = null;
        clicking = null;
        waiting = false;
    }

    private void build(Minecraft client) {
        if (clicking != null && hands.clicked()) {
            tries.merge(clicking, 1, Integer::sum);
            own.add(clicking);
            pause = BuildStates.needsClick(level.getBlockState(clicking), want(clicking)) ? CLICK_PAUSE : 0;
            looked.clear();
            aimed = null;
            done++;
            progress = true;
        }
        clicking = null;
        if (waiting && fetch(client)) return;
        if (waiting) {
            say("Waiting for materials", "missing " + missing(3));
            if (age % 20 == 0 && lacking.stream().anyMatch(item -> find(stack -> BuildStates.is(stack, item)) >= 0)) pass();
            return;
        }
        say("Building layer " + (y - site.origin.getY() + 1) + " of " + schematic.height(),
                amount(Math.max(0, schematic.count() - left), "of " + amount(schematic.count(), "blocks")));
        if (pause-- > 0) return;
        if (age - layerSince > 20) scan();
        layer.removeIf(pos -> skipped.contains(pos) || fine(level.getBlockState(pos), want(pos)));
        if (helped != null) {
            if (skipped.contains(helped) || chain.stream().anyMatch(skipped::contains) || fine(level.getBlockState(helped), want(helped))) {
                chain = List.of();
                helped = null;
                scan();
            } else if (layer.isEmpty()) {
                scan();
            }
        }
        if (layer.isEmpty()) {
            nextLayer();
            return;
        }
        WorkPath.Cell here = WorkWalker.cell(player);
        if (!here.equals(stood)) {
            stood = here;
            looked.clear();
        }
        if (player.onGround() || player.isInWater() || player.getAbilities().flying) {
            if (fromHere(client)) {
                goal = null;
                return;
            }
        }
        travel(client);
    }

    /** Nothing to do at the moment. Doors stay as they are until the end, because the bot walks through them. */
    private boolean fine(BlockState have, BlockState want) {
        if (phase < 2 && have.getBlock() == want.getBlock() && (WorkBlocks.openDoor(have) || have.is(Blocks.LEVER)) && BuildStates.begun(have, want)) return true;
        return phase < 1 && schematic.reacts() && BuildStates.powers(want) && have.canBeReplaced() || BuildStates.matches(have, want);
    }

    /** Picks up what it took out itself, or what lies around from clearing. */
    private boolean fetch(Minecraft client) {
        AABB around = new AABB(site.origin.getX(), site.origin.getY(), site.origin.getZ(), site.max().getX() + 1, site.max().getY() + 1, site.max().getZ() + 1).inflate(4);
        ItemEntity best = null;
        for (ItemEntity drop : level.getEntitiesOfClass(ItemEntity.class, around)) {
            if (unreachable.contains(drop.getId()) || lacking.stream().noneMatch(item -> BuildStates.is(drop.getItem(), item)) || !fits(drop.getItem())) continue;
            if (best == null || drop.distanceToSqr(player) < best.distanceToSqr(player)) best = drop;
        }
        if (best == null) return false;
        say("Picking up", best.getItem().getHoverName().getString());
        if (fetching != best.getId()) {
            fetching = best.getId();
            fetchSince = age;
        }
        Going going = walker.go(client, "drop" + best.getId(), at(best.position(), 1), rules);
        if (going == Going.ARRIVED) walker.drift(player, best.position());
        if (going == Going.STUCK || age - fetchSince > FETCH_TICKS) unreachable.add(best.getId());
        if (lacking.stream().anyMatch(item -> find(stack -> BuildStates.is(stack, item)) >= 0)) pass();
        return true;
    }

    private void scan() {
        layerSince = age;
        layer.clear();
        for (int x = 0; x < site.width(); x++) {
            for (int z = 0; z < site.length(); z++) {
                BlockState want = site.local(x, y - site.origin.getY(), z);
                if (want.isAir() || !buildable(want)) continue;
                BlockPos pos = new BlockPos(site.origin.getX() + x, y, site.origin.getZ() + z);
                // The one that gets help waits until its spare blocks stand.
                if (!pos.equals(helped) && !skipped.contains(pos) && !fine(level.getBlockState(pos), want)) layer.add(pos);
            }
        }
        if (helped != null) {
            // One after the other, because each holds on to the one before.
            var next = new ArrayList<>(chain);
            next.add(helped);
            for (BlockPos pos : next) {
                if (fine(level.getBlockState(pos), want(pos))) continue;
                if (!skipped.contains(pos) && !layer.contains(pos)) layer.add(pos);
                break;
            }
        }
        // Helping blocks go as soon as they did their job.
        helpers.removeIf(pos -> !chain.contains(pos) && level.getBlockState(pos).canBeReplaced());
        for (BlockPos pos : helpers) if (!chain.contains(pos) && !skipped.contains(pos) && !layer.contains(pos)) layer.add(pos);
    }

    private void nextLayer() {
        // A place that was blocked or out of sight a moment ago may work now, and is harder to get to from above.
        if (progress && skipped.removeIf(pos -> pos.getY() == y)) {
            progress = false;
            looked.clear();
            scan();
            return;
        }
        progress = false;
        if (help()) return;
        if (y < site.max().getY()) {
            y++;
            looked.clear();
            scan();
            return;
        }
        if (skipped.isEmpty()) {
            nextPhase();
        } else if (done > 0) {
            // Something new stands there now, so what had nothing to hold on to may work this time.
            pass();
        } else if (!lacking.isEmpty()) {
            waiting = true;
        } else if (!lastResort) {
            lastResort = true;
            pass();
        } else {
            nextPhase();
        }
    }

    private void nextPhase() {
        // Some blocks may have been taken out on the way, to get through or to stand lower.
        boolean gaps = checks < 4 && missed();
        if (gaps) checks++;
        else if (phase == 2) {
            tidy();
            return;
        } else {
            phase++;
        }
        pass();
    }

    /**
     * Two hoppers that point into each other, or a piston in the air: puts a spare block where the click has to go, and
     * takes it away again once the real one stands.
     */
    private boolean help() {
        int filler = WorkWalker.filler(player, rules);
        if (filler < 0 || !(player.getInventory().getItem(filler).getItem() instanceof BlockItem item)) return false;
        for (BlockPos pos : skipped) {
            if (pos.getY() != y || helpers.contains(pos)) continue;
            BlockState have = level.getBlockState(pos), want = want(pos);
            if (want.isAir() || !have.canBeReplaced()) continue;
            int slot = item(have, want);
            if (slot < 0) continue;
            ItemStack stack = player.getInventory().getItem(slot);
            var tried = hadHelp.computeIfAbsent(pos, ignored -> java.util.EnumSet.noneOf(Direction.class));
            for (Direction side : Direction.values()) {
                if (!tried.add(side) || !free(pos.relative(side)) || !BuildClicks.helps(client(), pos, want, stack, side)) continue;
                List<BlockPos> way = support(pos.relative(side), pos);
                if (way.isEmpty()) continue;
                helped = pos;
                chain = way;
                helperState = item.getBlock().defaultBlockState();
                for (BlockPos spare : way) {
                    helpers.add(spare);
                    steps.add(spare);
                    tries.remove(spare);
                    skipped.remove(spare);
                }
                skipped.remove(pos);
                looked.clear();
                scan();
                return true;
            }
        }
        return false;
    }

    private boolean free(BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.canBeReplaced() && !WorkBlocks.lava(state);
    }

    /** The shortest row of spare blocks from something solid to {@code end}, or nothing when that takes too many. */
    private List<BlockPos> support(BlockPos end, BlockPos around) {
        var from = new HashMap<BlockPos, BlockPos>();
        var open = new java.util.ArrayDeque<BlockPos>(List.of(end));
        from.put(end, end);
        while (!open.isEmpty() && from.size() < 400) {
            BlockPos pos = open.poll();
            if (held(pos, level.getBlockState(pos))) {
                var way = new ArrayList<>(List.of(pos));
                while (!from.get(pos).equals(pos)) way.add(pos = from.get(pos));
                return way.size() > MOST_SPARE ? List.of() : way;
            }
            for (Direction side : Direction.values()) {
                BlockPos next = pos.relative(side);
                if (next.equals(around) || from.containsKey(next) || !free(next) || !site.at(next).isAir()) continue;
                from.put(next, pos);
                open.add(next);
            }
        }
        return List.of();
    }

    /** Something is unfinished that was not given up on. */
    private boolean missed() {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int height = 0; height < schematic.height(); height++) for (int x = 0; x < site.width(); x++) for (int z = 0; z < site.length(); z++) {
            BlockState want = site.local(x, height, z);
            if (want.isAir() || !buildable(want) || skipped.contains(pos.setWithOffset(site.origin, x, height, z))) continue;
            if (!fine(level.getBlockState(pos), want)) return true;
        }
        return false;
    }

    private static Minecraft client() {
        return Minecraft.getInstance();
    }

    /** Does something about a block that can be reached without walking. */
    private boolean fromHere(Minecraft client) {
        Vec3 eyes = player.getEyePosition(), view = player.getLookAngle();
        double reach = player.blockInteractionRange() + .7;
        var close = new ArrayList<BlockPos>();
        for (BlockPos pos : layer) if (!looked.contains(pos) && pos.distToCenterSqr(eyes.x, eyes.y, eyes.z) < reach * reach) close.add(pos);
        close.sort(Comparator.comparingDouble(pos -> {
            Vec3 way = Vec3.atCenterOf(pos).subtract(eyes);
            return -way.normalize().dot(view) - way.length() * .1;
        }));
        int looks = 0;
        for (BlockPos pos : close) {
            if (act(client, pos)) return true;
            looked.add(pos);
            // The rest follows in the next tick; standing still until then.
            if (++looks >= LOOKS_PER_TICK) return true;
        }
        return false;
    }

    private boolean act(Minecraft client, BlockPos pos) {
        BlockState have = level.getBlockState(pos), want = want(pos);
        boolean begun = BuildStates.begun(have, want);
        if (begun && BuildStates.needsClick(have, want) && BuildStates.amount(have) >= BuildStates.amount(want)) {
            if (tries.getOrDefault(pos, 0) > BuildStates.clicks(want)) return skip(pos);
            if (!hands.use(client, pos)) return false;
            clicking = pos;
            return true;
        }
        if (!begun && !have.canBeReplaced()) {
            if (!clear.get() && !own.contains(pos) && !steps.contains(pos) || WorkBlocks.storage(level, pos) || hands.denied(pos)) return skip(pos);
            return hands.dig(client, pos);
        }
        if (tries.getOrDefault(pos, 0) >= TRIES * BuildStates.amount(want)) return skip(pos);
        int slot = item(have, want);
        if (slot < 0) return skip(pos);
        if (overlaps(pos, want)) return false;
        ItemStack stack = player.getInventory().getItem(slot);
        var click = BuildClicks.find(client, pos, want, stack, player.position().add(0, eyeHeight(have, want), 0));
        if (click == null) return false;
        if (!pos.equals(aimed)) {
            aimed = pos;
            aimedSince = age;
        } else if (age - aimedSince > AIM_TICKS) {
            // Something keeps the click from going out.
            aimed = null;
            return skip(pos);
        }
        if (!hands.click(client, slot, click)) return false;
        clicking = pos;
        return true;
    }

    /** Sneaking lowers the eyes, so a click has to work from down there. */
    private double eyeHeight(BlockState have, BlockState want) {
        return player.getEyeHeight(BuildClicks.sneaks(have, want) ? Pose.CROUCHING : Pose.STANDING);
    }

    private boolean skip(BlockPos pos) {
        skipped.add(pos);
        return false;
    }

    private boolean overlaps(BlockPos pos, BlockState want) {
        return !want.getCollisionShape(level, pos).isEmpty() && player.getBoundingBox().deflate(.001).intersects(new AABB(pos));
    }

    private static Item needed(BlockState have, BlockState want) {
        if (want.getBlock() instanceof FlowerPotBlock pot && have.getBlock() instanceof FlowerPotBlock) return pot.getPotted().asItem();
        return want.getBlock() instanceof FlowerPotBlock ? Items.FLOWER_POT : BuildStates.items(want).keySet().iterator().next();
    }

    /** Inventory slot of the item for this block; notes it down when there is none. */
    private int item(BlockState have, BlockState want) {
        Item needed = needed(have, want);
        for (Item item : BuildStates.usable(needed)) {
            int slot = find(stack -> stack.is(item));
            if (slot >= 0) return slot;
        }
        if (player.getAbilities().instabuild && take(needed)) return find(stack -> stack.is(needed));
        lacking.add(needed);
        return -1;
    }

    /** Creative mode: puts a stack straight into the hotbar. */
    private boolean take(Item item) {
        Inventory inventory = player.getInventory();
        int slot = 8;
        for (int i = 0; i < Inventory.getSelectionSize(); i++) {
            if (inventory.getItem(i).isEmpty()) {
                slot = i;
                break;
            }
            if (i != inventory.getSelectedSlot() && inventory.getItem(i).getItem() instanceof BlockItem block
                    && remaining.getOrDefault(block, 0) == 0) slot = i;
        }
        var stack = new ItemStack(item);
        stack.setCount(stack.getMaxStackSize());
        inventory.setItem(slot, stack);
        Minecraft.getInstance().gameMode.handleCreativeModeItemAdd(stack, 36 + slot);
        return true;
    }

    private void stockUp(Minecraft client) {
        if (player.getAbilities().instabuild && age % 20 == 0 && WorkWalker.filler(player, rules) < 0) take(Items.COBBLESTONE);
    }

    private void travel(Minecraft client) {
        if (goal == null || !layer.contains(goal)) {
            goal = null;
            waits = 0;
            goalSince = age;
            double best = Double.MAX_VALUE;
            for (BlockPos pos : layer) {
                double distance = pos.distToCenterSqr(player.getX(), player.getY(), player.getZ());
                if (distance < best) {
                    best = distance;
                    goal = pos;
                }
            }
        }
        BlockPos pos = goal;
        BlockState have = level.getBlockState(pos), want = want(pos);
        boolean place = BuildStates.begun(have, want) ? !BuildStates.needsClick(have, want) : have.canBeReplaced();
        ItemStack stack = ItemStack.EMPTY;
        if (place) {
            int slot = item(have, want);
            if (slot < 0 || level.hasChunkAt(pos) && !held(pos, have)) {
                skipped.add(pos);
                return;
            }
            stack = player.getInventory().getItem(slot);
        }
        Going going = walker.go(client, pos, place ? placing(client, pos, want, stack) : reaching(client, pos), rules);
        if (going == Going.STUCK || age - goalSince > GOAL_TICKS) {
            if (WorkWalker.filler(player, rules) < 0) noStep++;
            skipped.add(pos);
        } else if (going == Going.ARRIVED) {
            // The way was planned for the middle of the block, so that is where it works.
            WorkPath.Cell here = WorkWalker.cell(player);
            walker.drift(player, new Vec3(here.x() + .5, player.getY(), here.z() + .5));
            if (!act(client, pos) && ++waits > ARRIVED_TICKS) skipped.add(pos);
        }
    }

    /** Something to click on: a neighbour, or grass that gives way. */
    private boolean held(BlockPos pos, BlockState have) {
        if (!have.getShape(level, pos).isEmpty()) return true;
        for (var side : Direction.values()) if (!level.getBlockState(pos.relative(side)).canBeReplaced()) return true;
        return false;
    }

    private static boolean occupies(WorkPath.Cell cell, BlockPos pos) {
        return cell.x() == pos.getX() && cell.z() == pos.getZ() && (cell.y() == pos.getY() || cell.y() + 1 == pos.getY());
    }

    private WorkPath.Goal placing(Minecraft client, BlockPos pos, BlockState want, ItemStack stack) {
        double reach = player.blockInteractionRange() + .8;
        double lower = player.getEyeHeight(Pose.STANDING) - eyeHeight(level.getBlockState(pos), want);
        boolean solid = !want.getCollisionShape(level, pos).isEmpty();
        return new WorkPath.Goal() {
            @Override
            public boolean reached(WorkPath.Cell cell) {
                if (solid && occupies(cell, pos)) return false;
                Vec3 eyes = BuilderModule.this.eyes(cell).subtract(0, lower, 0);
                return pos.distToCenterSqr(eyes.x, eyes.y, eyes.z) < reach * reach && BuildClicks.plan(client, pos, want, stack, eyes);
            }

            @Override
            public double estimate(WorkPath.Cell cell) {
                return Math.max(0, WorkPath.estimate(cell.x() - pos.getX(), cell.y() + 1 - pos.getY(), cell.z() - pos.getZ()) - 12);
            }
        };
    }

    // ------------------------------------------------------------------ the end

    /** Takes away the blocks it stood on to get up. */
    private void tidy() {
        steps.removeIf(pos -> !want(pos).isAir() || !WorkBlocks.junk(new ItemStack(level.getBlockState(pos).getBlock())));
        if (steps.isEmpty()) {
            report();
            return;
        }
        BlockPos first = steps.iterator().next();
        AABB box = new AABB(first);
        for (BlockPos pos : steps) box = box.minmax(new AABB(pos));
        BlockPos min = BlockPos.containing(box.minX + .5, box.minY + .5, box.minZ + .5), max = BlockPos.containing(box.maxX - .5, box.maxY - .5, box.maxZ - .5);
        digging = new Excavator(this, min, max, (pos, state) -> steps.contains(pos), rules);
        lastResort = false;
        stage = Stage.TIDY;
    }

    private void report() {
        var open = new LinkedHashMap<Block, Integer>(schematic.impossible());
        int undone = 0, turned = 0;
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int height = 0; height < schematic.height(); height++) for (int x = 0; x < site.width(); x++) for (int z = 0; z < site.length(); z++) {
            BlockState want = site.local(x, height, z);
            if (want.isAir() || !buildable(want)) continue;
            BlockState have = level.getBlockState(pos.setWithOffset(site.origin, x, height, z));
            if (BuildStates.matches(have, want)) {
                if (BuildStates.rail(have) != BuildStates.rail(want)) turned++;
                continue;
            }
            undone++;
            open.merge(want.getBlock(), 1, Integer::sum);
        }
        var names = new StringBuilder();
        int shown = 0;
        for (var entry : open.entrySet()) {
            if (shown++ == 4) {
                names.append(" and more");
                break;
            }
            names.append(names.isEmpty() ? "" : ", ").append(amount(entry.getValue(), entry.getKey().getName().getString()));
        }
        String text = "finished " + schematic.name() + ", " + amount(schematic.count() - undone, "of " + amount(schematic.count(), "blocks")) + " stand.";
        if (!names.isEmpty()) text += " Left for you: " + names + ".";
        if (turned > 0) text += " " + amount(turned, "rails") + " run another way.";
        if (undone > 0 && noStep > 0) text += " Give it some cobblestone or dirt to climb on and start it again.";
        if (undone == 0) WorkStore.place(STORE);
        finish(text, undone == 0);
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void overlay(WorkRenderer renderer) {
        if (active() != this || site == null) return;
        renderer.box(new AABB(site.origin.getX(), site.origin.getY(), site.origin.getZ(),
                site.max().getX() + 1, site.max().getY() + 1, site.max().getZ() + 1), WorkRenderer.accent(), 0);
        if (stage == Stage.BUILD) {
            if (age - ghostSince > GHOST_TICKS || !partial) {
                ghostSince = age;
                partial = true;
                ghostTurns = -1;
                int from = y - site.origin.getY(), to = Math.min(schematic.height() - 1, from + 1);
                ghosts.build(BlockPos.betweenClosed(0, from, 0, site.width() - 1, to, site.length() - 1), at -> {
                    BlockState want = site.local(at.getX(), at.getY(), at.getZ());
                    return want.isAir() || BuildStates.begun(level.getBlockState(site.origin.offset(at)), want) ? null : want;
                });
            }
            if (goal != null) renderer.block(goal, 0xFFFFFFFF);
        } else if (stage == Stage.TIDY) {
            return;
        } else if (ghostTurns != site.turns || partial) {
            ghostTurns = site.turns;
            partial = false;
            var turned = site;
            ghosts.build(BlockPos.betweenClosed(0, 0, 0, site.width() - 1, schematic.height() - 1, site.length() - 1),
                    at -> turned.local(at.getX(), at.getY(), at.getZ()));
        }
        renderer.ghosts(ghosts, site.origin);
    }
}
