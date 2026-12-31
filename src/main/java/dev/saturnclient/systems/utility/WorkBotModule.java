package dev.saturnclient.systems.utility;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.InputEvent;
import dev.saturnclient.events.ManualUseEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.bots.PvpBotModule;
import dev.saturnclient.systems.bots.UtilityBot;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.utils.player.Gameplay;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Shared part of the bots that work instead of fight. One runs at a time. It eats, hits back at monsters and pauses while a
 * menu is open or the player walks by hand; the subclass decides what to do next.
 */
public abstract class WorkBotModule extends Module implements UtilityBot {
    private static final int HUNGRY = 14;
    private static final int FULL = 19;
    private static final int EMERGENCY = 8;
    private static final int GIVE_UP_HEALTH = 4;
    private static final double GUARD_RANGE = 3.4;
    private static final int MANUAL_TICKS = 20;
    private static final double POINT_RANGE = 80;
    private static final Set<net.minecraft.world.item.Item> BAD_FOOD = Set.of(Items.ROTTEN_FLESH, Items.SPIDER_EYE,
            Items.POISONOUS_POTATO, Items.PUFFERFISH, Items.CHORUS_FRUIT, Items.SUSPICIOUS_STEW, Items.CHICKEN);
    private static WorkBotModule active;

    protected final WorkHands hands = new WorkHands();
    protected final WorkWalker walker = new WorkWalker(hands);
    private BooleanSetting camera;
    protected LocalPlayer player;
    protected ClientLevel level;
    protected int age;
    private boolean eating;
    private boolean useHeld;
    private int manual;
    private String doing = "";
    private String why = "";

    protected WorkBotModule(String name, String description) {
        super(name, description, Category.BOTS);
    }

    /** Settings every one of these bots has, at the end of the list. */
    protected final void addShared() {
        camera = addSetting(new BooleanSetting("Turn camera", true));
    }

    public static WorkBotModule active() {
        return active;
    }

    public final String doing() {
        return doing;
    }

    public final String why() {
        return why;
    }

    protected final void say(String doing, String why) {
        this.doing = doing;
        this.why = why;
    }

    /** Does the next bit of work. Whatever it asks of {@link #hands} and {@link #walker} counts for this tick only. */
    protected abstract void work(Minecraft client);

    protected void started(Minecraft client) {
    }

    protected void stopped(Minecraft client) {
    }

    /** True while the player is choosing something in the world, so the bot neither walks nor takes the clicks away. */
    protected boolean choosing() {
        return false;
    }

    /** A right click while {@link #choosing()}; {@code block} is null when nothing is in reach. */
    protected void chose(Minecraft client, BlockHitResult block) {
    }

    protected void leftClick(Minecraft client) {
    }

    /** True for a screen the bot opened itself and works in. */
    protected boolean worksIn(Minecraft client) {
        return false;
    }

    /** Things to draw into the world, also while nothing is running. */
    protected void overlay(WorkRenderer renderer) {
    }

    @Override
    public List<String> status() {
        if (active != this) return List.of();
        return why.isEmpty() ? List.of(doing) : List.of(doing, why);
    }

    // ------------------------------------------------------------------ running

    @Override
    protected void onEnable() {
        var client = Minecraft.getInstance();
        if (active != null && active != this) active.setEnabled(false);
        if (client.player == null || client.level == null) {
            setEnabled(false);
            return;
        }
        PvpBotModule.stopActive();
        active = this;
        player = client.player;
        level = client.level;
        eating = false;
        manual = 0;
        hands.reset(client);
        walker.reset();
        say("Starting", "");
        started(client);
    }

    @Override
    protected void onDisable() {
        if (active != this) return;
        active = null;
        var client = Minecraft.getInstance();
        if (client.player != null && client.level != null) stopped(client);
        hands.reset(client);
        walker.reset();
        player = null;
        level = null;
        say("", "");
    }

    /** Ends the work with a line in the chat. */
    protected final void finish(String message, boolean good) {
        tell(message, good);
        setEnabled(false);
    }

    protected final void tell(String message, boolean good) {
        var client = Minecraft.getInstance();
        if (client.player != null) {
            client.player.sendSystemMessage(Component.literal(name() + ": " + message).withStyle(good ? ChatFormatting.GREEN : ChatFormatting.YELLOW));
        }
    }

    /** Large text above the hotbar, for steps the player has to take. */
    protected final void hint(String text) {
        player.sendOverlayMessage(Component.literal(text));
    }

    protected static void closeMenu() {
        var client = Minecraft.getInstance();
        SaturnClient.MODULES.get(ClickGuiModule.class).setEnabled(false);
        client.gui.setScreen(null);
    }

    @Override
    public void tick(Minecraft client) {
        if (client.player != player || client.level != level || !player.isAlive()) {
            finish(player != null && !player.isAlive() ? "stopped because you died." : "stopped because you changed worlds.", false);
            return;
        }
        if (PvpBotModule.running()) {
            setEnabled(false);
            return;
        }
        age++;
        hands.camera(camera.get());
        hands.begin(client);
        walker.rest();
        boolean own = client.gui.screen() != null && worksIn(client);
        if (own || Gameplay.canAct(client)) {
            if (choosing()) {
                eating = false;
                work(client);
            } else if (own || manual <= 0 && !careForSelf(client)) {
                work(client);
            } else if (manual > 0) {
                say("Waiting for you", "carries on when you let go of the keys");
                manual--;
            }
        }
        // The work may have ended in the meantime.
        if (isEnabled()) hands.end(client);
    }

    @Override
    public void tickInput(Minecraft client) {
        if (client.player != player || player == null || client.gameMode == null) return;
        if (choosing()) {
            useHeld &= client.options.keyUse.isDown();
            while (client.options.keyAttack.consumeClick()) leftClick(client);
            client.options.keyAttack.setDown(false);
            return;
        }
        if (Gameplay.canAct(client)) hands.tickInput(client);
    }

    @EventHandler
    private void onUse(ManualUseEvent event) {
        if (!choosing() || player == null) return;
        event.cancel();
        if (useHeld) return;
        useHeld = true;
        chose(event.client(), pointed(event.client()));
    }

    /** The block the player points at, much further away than they could reach. */
    protected final BlockHitResult pointed(Minecraft client) {
        Vec3 eyes = player.getEyePosition();
        var hit = level.clip(new ClipContext(eyes, eyes.add(player.getLookAngle().scale(POINT_RANGE)), ClipContext.Block.OUTLINE,
                ClipContext.Fluid.NONE, player));
        return hit.getType() == HitResult.Type.BLOCK ? hit : null;
    }

    @EventHandler(priority = -100)
    private void onInput(InputEvent event) {
        var client = event.client();
        if (client.player != player || player == null || choosing() || !Gameplay.canAct(client)) return;
        Input input = event.input();
        if (input.forward() || input.backward() || input.left() || input.right()) {
            manual = MANUAL_TICKS;
            return;
        }
        Vec3 way = walker.direction();
        boolean[] keys = keys(way.x, way.z, player.getYRot());
        boolean sneak = input.shift() || walker.sneaks() || hands.sneaks();
        event.input(new Input(keys[0], keys[1], keys[2], keys[3], input.jump() || walker.jumps(), sneak, walker.sprints() && keys[0] && !sneak));
    }

    /** Movement keys that walk along a world direction while the player faces {@code yaw}. */
    private static boolean[] keys(double x, double z, float yaw) {
        double angle = Math.toRadians(yaw);
        double sideways = x * Math.cos(angle) + z * Math.sin(angle);
        double forward = z * Math.cos(angle) - x * Math.sin(angle);
        double threshold = Math.sin(Math.PI / 8);
        return new boolean[]{forward > threshold, forward < -threshold, sideways > threshold, sideways < -threshold};
    }

    // ------------------------------------------------------------------ staying alive

    /** Eats and fights back. Returns true while that keeps the bot from its work. */
    private boolean careForSelf(Minecraft client) {
        if (player.getAbilities().instabuild) return false;
        if (player.isInLava()) {
            say("Getting out", "standing in lava");
            walker.jump();
            Vec3 out = dryGround();
            if (out != null) walker.drift(player, out);
            return true;
        }
        if (player.isUnderWater() && player.getAirSupply() < 80) {
            walker.jump();
            say("Getting out", "running out of air");
        }
        if (WorkBlocks.floods(level, player.blockPosition(), false) && walker.go(client, "lava", awayFromLava(), WorkWalker.WALK_ONLY) == WorkWalker.Going.MOVING) {
            say("Stepping back", "lava is coming too close");
            return true;
        }
        LivingEntity threat = threat();
        if (threat != null && hands.hit(client, threat, weapon())) {
            say("Fighting back", "a " + threat.getName().getString().toLowerCase(java.util.Locale.ROOT) + " is too close");
            return true;
        }
        return eat(client);
    }

    /** The closest place to stand without lava, for climbing out of it. */
    private Vec3 dryGround() {
        BlockPos feet = player.blockPosition(), best = null;
        double closest = Double.MAX_VALUE;
        for (BlockPos pos : BlockPos.betweenClosed(feet.offset(-5, -1, -5), feet.offset(5, 2, 5))) {
            if (WorkBlocks.lava(level.getBlockState(pos)) || !WorkBlocks.open(level, pos) || !WorkBlocks.open(level, pos.above())
                    || WorkBlocks.floor(level, pos.below()) < 0) continue;
            double distance = pos.distToCenterSqr(player.getX(), player.getY(), player.getZ()) + (WorkBlocks.floods(level, pos, false) ? 4 : 0);
            if (distance < closest) {
                closest = distance;
                best = pos.immutable();
            }
        }
        return best == null ? null : Vec3.atBottomCenterOf(best);
    }

    private WorkPath.Goal awayFromLava() {
        return new WorkPath.Goal() {
            @Override
            public boolean reached(WorkPath.Cell cell) {
                for (BlockPos pos : BlockPos.betweenClosed(cell.x() - 2, cell.y(), cell.z() - 2, cell.x() + 2, cell.y() + 1, cell.z() + 2)) {
                    if (WorkBlocks.lava(level.getBlockState(pos))) return false;
                }
                return true;
            }

            @Override
            public double estimate(WorkPath.Cell cell) {
                return 0;
            }
        };
    }

    private LivingEntity threat() {
        LivingEntity closest = null;
        double best = GUARD_RANGE * GUARD_RANGE;
        var source = player.getLastDamageSource();
        for (var other : level.getEntities(player, player.getBoundingBox().inflate(GUARD_RANGE), entity -> entity instanceof Enemy)) {
            if (!(other instanceof LivingEntity mob) || !mob.isAlive() || mob.isInvisible() || !player.hasLineOfSight(mob)) continue;
            // Endermen and zombified piglins only once they started it.
            if (mob instanceof NeutralMob && (source == null || source.getEntity() != mob)) continue;
            double distance = player.distanceToSqr(mob);
            if (distance < best) {
                best = distance;
                closest = mob;
            }
        }
        return closest;
    }

    private int weapon() {
        int sword = find(stack -> stack.is(ItemTags.SWORDS) && !WorkBlocks.worn(stack));
        return sword >= 0 ? sword : find(stack -> stack.is(ItemTags.AXES) && !WorkBlocks.worn(stack));
    }

    private boolean eat(Minecraft client) {
        int food = player.getFoodData().getFoodLevel();
        float health = player.getHealth();
        boolean hurt = health <= player.getMaxHealth() * .6f;
        if (health <= EMERGENCY && !player.hasEffect(net.minecraft.world.effect.MobEffects.REGENERATION)) {
            int apple = find(stack -> stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE));
            if (apple >= 0 && hands.eat(client, apple)) {
                say("Eating a golden apple", "down to " + hearts(health));
                eating = true;
                return true;
            }
        }
        if (eating && (food > FULL || !player.isUsingItem() && food >= FULL)) eating = false;
        if (!eating && food > HUNGRY && !(hurt && food < 20)) return false;
        int slot = food();
        if (slot < 0) {
            eating = false;
            if (health <= GIVE_UP_HEALTH) finish("stopped because you are badly hurt and have nothing to eat.", false);
            return false;
        }
        if (!hands.eat(client, slot)) return false;
        eating = true;
        say("Eating", hurt ? "to heal from " + hearts(health) : "getting hungry");
        return true;
    }

    private static String hearts(float health) {
        int halves = Math.max(1, Math.round(health));
        return halves / 2 + (halves % 2 == 0 ? "" : ".5") + " hearts";
    }

    private int food() {
        var items = player.getInventory().getNonEquipmentItems();
        int best = -1;
        float most = 0;
        for (int slot = 0; slot < items.size(); slot++) {
            ItemStack stack = items.get(slot);
            var food = stack.get(DataComponents.FOOD);
            if (food == null || BAD_FOOD.contains(stack.getItem()) || stack.is(Items.GOLDEN_APPLE) || stack.is(Items.ENCHANTED_GOLDEN_APPLE)) continue;
            float worth = food.nutrition() + food.saturation() + (slot < 9 ? 1 : 0);
            if (worth > most) {
                most = worth;
                best = slot;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ helpers

    protected final int find(java.util.function.Predicate<ItemStack> wanted) {
        var items = player.getInventory().getNonEquipmentItems();
        for (int slot = 0; slot < items.size(); slot++) if (!items.get(slot).isEmpty() && wanted.test(items.get(slot))) return slot;
        return -1;
    }

    protected static int count(Player player, java.util.function.Predicate<ItemStack> wanted) {
        int count = 0;
        for (ItemStack stack : player.getInventory().getNonEquipmentItems()) if (!stack.isEmpty() && wanted.test(stack)) count += stack.getCount();
        return count;
    }

    /** Room for at least a part of this stack. */
    protected final boolean fits(ItemStack wanted) {
        for (ItemStack stack : player.getInventory().getNonEquipmentItems()) {
            if (stack.isEmpty() || stack.getCount() < stack.getMaxStackSize() && ItemStack.isSameItemSameComponents(stack, wanted)) return true;
        }
        return false;
    }

    protected final int emptySlots() {
        int count = 0;
        for (ItemStack stack : player.getInventory().getNonEquipmentItems()) if (stack.isEmpty()) count++;
        return count;
    }

    protected final Vec3 eyes(WorkPath.Cell cell) {
        double floor = WorkBlocks.floor(level, new BlockPos(cell.x(), cell.y() - 1, cell.z()));
        return new Vec3(cell.x() + .5, cell.y() + (floor < 0 ? 0 : floor - 1) + player.getEyeHeight(net.minecraft.world.entity.Pose.STANDING), cell.z() + .5);
    }

    /** Anywhere from which the block can be seen and reached. */
    protected final WorkPath.Goal reaching(Minecraft client, BlockPos pos) {
        Vec3 middle = Vec3.atCenterOf(pos);
        double reach = player.blockInteractionRange() - .3;
        return new WorkPath.Goal() {
            @Override
            public boolean reached(WorkPath.Cell cell) {
                Vec3 eyes = eyes(cell);
                // Right beside it or above the head it can be dug even while everything around is still solid.
                int side = Math.abs(cell.x() - pos.getX()) + Math.abs(cell.z() - pos.getZ());
                int up = pos.getY() - cell.y();
                if (side == 1 && (up == 0 || up == 1) || side == 0 && up == 2) return true;
                return eyes.distanceTo(middle) <= reach + .5 && !(cell.x() == pos.getX() && cell.z() == pos.getZ() && cell.y() - 1 == pos.getY())
                        && WorkHands.sight(client, eyes, pos, reach) != null;
            }

            @Override
            public double estimate(WorkPath.Cell cell) {
                return Math.max(0, WorkPath.estimate(cell.x() - pos.getX(), cell.y() + 1 - pos.getY(), cell.z() - pos.getZ()) - 12);
            }
        };
    }

    /** Anywhere from which something can be planted at {@code pos}, except on that very spot. */
    protected final WorkPath.Goal planting(Minecraft client, BlockPos pos) {
        double reach = player.blockInteractionRange() - .3;
        return new WorkPath.Goal() {
            @Override
            public boolean reached(WorkPath.Cell cell) {
                return !(cell.x() == pos.getX() && cell.z() == pos.getZ()) && WorkBlocks.floor(level, new BlockPos(cell.x(), cell.y() - 1, cell.z())) >= 0
                        && !WorkBlocks.water(level.getBlockState(new BlockPos(cell.x(), cell.y(), cell.z()))) && BuildClicks.ground(client, pos, eyes(cell), reach) != null;
            }

            @Override
            public double estimate(WorkPath.Cell cell) {
                return Math.max(0, WorkPath.estimate(cell.x() - pos.getX(), cell.y() - pos.getY(), cell.z() - pos.getZ()) - 12);
            }
        };
    }

    /** The cell itself or, with {@code near} above 0, any cell this close to it. */
    protected static WorkPath.Goal at(Vec3 point, double near) {
        return new WorkPath.Goal() {
            @Override
            public boolean reached(WorkPath.Cell cell) {
                double x = cell.x() + .5 - point.x, y = cell.y() - Math.floor(point.y + .2), z = cell.z() + .5 - point.z;
                return x * x + z * z <= Math.max(.51, near * near) && Math.abs(y) <= Math.max(.5, Math.min(near, 2));
            }

            @Override
            public double estimate(WorkPath.Cell cell) {
                return WorkPath.estimate(cell.x() + .5 - point.x, cell.y() - point.y, cell.z() + .5 - point.z);
            }
        };
    }

    protected static String amount(int count, String thing) {
        return String.format(java.util.Locale.ROOT, "%,d %s", count, thing);
    }

    protected static List<String> lines(String... lines) {
        var kept = new ArrayList<String>();
        for (String line : lines) if (!line.isEmpty()) kept.add(line);
        return kept;
    }
}
