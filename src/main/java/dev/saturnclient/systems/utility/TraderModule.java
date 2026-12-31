package dev.saturnclient.systems.utility;

import dev.saturnclient.gui.screens.TradeScreen;
import dev.saturnclient.settings.ActionSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.utility.TradeCatalog.Ware;
import dev.saturnclient.systems.utility.WorkWalker.Going;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.MerchantScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.protocol.game.ServerboundSelectTradePacket;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

/** Buys and sells with the villagers around until every target is met, and keeps the goods in a chest. */
public final class TraderModule extends WorkBotModule {
    private static final String LIST = "trades";
    private static final String CHEST = "trade-chest";
    private static final int RESTOCK_TICKS = 1200;
    private static final int UNREACHABLE_TICKS = 600;
    private static final int ANSWER_TICKS = 30;
    private static final int CLICK_PAUSE = 4;
    private static final int RESULT_SLOT = 2;
    private static final int MOST_EMERALDS = 5 * 64;
    private static final int MOST_AMOUNT = 9999;

    private enum Stage { CHEST, WORK }

    /** One line of the list: how much of what. */
    public static final class Target {
        public final Ware ware;
        public final boolean buy;
        private int amount;
        private int done;
        private String blocked = "";

        Target(Ware ware, boolean buy, int amount) {
            this.ware = ware;
            this.buy = buy;
            this.amount = amount;
        }

        public int amount() {
            return amount;
        }

        private int left() {
            return Math.max(0, amount - done);
        }
    }

    private record Seen(MerchantOffers offers, int when) {
    }

    private final IntSetting highest;
    private List<Target> targets;

    private Stage stage = Stage.WORK;
    private BlockPos chest;
    private final Map<UUID, Seen> seen = new HashMap<>();
    private final Map<UUID, Integer> avoided = new HashMap<>();
    private final Set<Integer> own = new HashSet<>();
    private Villager villager;
    private BlockPos villagerAt;
    private boolean trading;
    private boolean atChest;
    private int asked;
    private int opened;
    private int pause;
    private Target current;
    private int selected = -1;
    private int tries;
    private int before = -1;
    private Target measured;
    private int chestVisit = -RESTOCK_TICKS;
    private boolean chestFull;
    private int carriedThen = -1;

    public TraderModule() {
        super("Villager Trader", "Trades with villagers until it has what you want. Finds the right villager, buys or sells for emeralds and stores the goods in a chest you pick.");
        addSetting(new ActionSetting("What to trade", TradeScreen::open));
        addSetting(new ActionSetting("Pick the chest", this::pickChest));
        highest = addSetting(new IntSetting("Highest price", 64, 1, 64));
        addShared();
    }

    @Override
    public Item tool() {
        return Items.EMERALD;
    }

    @Override
    public Item offhand() {
        return Items.ENCHANTED_BOOK;
    }

    @Override
    public List<String> status() {
        if (active() == this) return super.status();
        int count = targets().size();
        return List.of(count == 0 ? "Choose what to trade first" : count == 1 ? "1 trade on the list" : count + " trades on the list");
    }

    // ------------------------------------------------------------------ the list

    public List<Target> targets() {
        if (targets != null) return targets;
        targets = new ArrayList<>();
        for (String line : WorkStore.get(LIST).split("\\|")) {
            String[] parts = line.split(";", -1);
            if (parts.length != 5) continue;
            try {
                targets.add(new Target(new Ware(parts[1], parts[2], Integer.parseInt(parts[3])), parts[0].equals("buy"),
                        Math.clamp(Integer.parseInt(parts[4]), 1, MOST_AMOUNT)));
            } catch (NumberFormatException broken) {
                // Leaves out a line that somebody edited by hand.
            }
        }
        return targets;
    }

    public void add(Ware ware, boolean buy, int amount) {
        for (Target target : targets()) {
            if (target.ware.equals(ware) && target.buy == buy) {
                change(target, amount);
                return;
            }
        }
        targets.add(new Target(ware, buy, amount));
        save();
    }

    public void change(Target target, int by) {
        // From 1 up in steps of 16 gives 16, not 17.
        target.amount = Math.clamp(target.amount == 1 && by > 1 ? by : target.amount + by, 1, MOST_AMOUNT);
        save();
    }

    public void remove(Target target) {
        targets().remove(target);
        save();
    }

    private void save() {
        var text = new StringBuilder();
        for (Target target : targets) {
            text.append(text.isEmpty() ? "" : "|").append(target.buy ? "buy" : "sell").append(';').append(target.ware.item()).append(';')
                    .append(target.ware.enchantment()).append(';').append(target.ware.level()).append(';').append(target.amount);
        }
        WorkStore.put(LIST, text.toString());
    }

    /** Starts from the trade screen. */
    public void begin() {
        setEnabled(false);
        setEnabled(true);
        closeMenu();
    }

    public void pickChest() {
        setEnabled(false);
        WorkStore.place(CHEST);
        setEnabled(true);
        closeMenu();
    }

    // ------------------------------------------------------------------ start and stop

    @Override
    protected void started(Minecraft client) {
        if (targets().isEmpty()) {
            setEnabled(false);
            TradeScreen.open();
            return;
        }
        for (Target target : targets) {
            target.done = 0;
            target.blocked = "";
        }
        int[] saved = WorkStore.place(CHEST, 3);
        chest = saved == null ? null : new BlockPos(saved[0], saved[1], saved[2]);
        stage = chest == null ? Stage.CHEST : Stage.WORK;
        seen.clear();
        avoided.clear();
        villager = null;
        trading = atChest = chestFull = false;
        pause = tries = 0;
        selected = before = carriedThen = -1;
        chestVisit = -RESTOCK_TICKS;
        // What is carried already belongs to the player and is not put away.
        own.clear();
        var items = player.getInventory().getNonEquipmentItems();
        for (int slot = 0; slot < items.size(); slot++) if (goods(items.get(slot)) || spare(items.get(slot))) own.add(slot);
    }

    @Override
    protected void stopped(Minecraft client) {
        if (client.gui.screen() instanceof AbstractContainerScreen<?> && (trading || atChest)) player.closeContainer();
        trading = atChest = false;
    }

    @Override
    protected boolean choosing() {
        return stage == Stage.CHEST;
    }

    @Override
    protected void leftClick(Minecraft client) {
        chest = null;
        stage = Stage.WORK;
    }

    @Override
    protected void chose(Minecraft client, BlockHitResult block) {
        if (block == null || !WorkBlocks.storage(level, block.getBlockPos())) return;
        chest = block.getBlockPos();
        WorkStore.place(CHEST, chest.getX(), chest.getY(), chest.getZ());
        stage = Stage.WORK;
    }

    @Override
    protected boolean worksIn(Minecraft client) {
        return trading && client.gui.screen() instanceof MerchantScreen || atChest && client.gui.screen() instanceof AbstractContainerScreen<?>;
    }

    // ------------------------------------------------------------------ what to do next

    @Override
    protected void work(Minecraft client) {
        if (stage == Stage.CHEST) {
            hint("Right-click the chest for your goods, left-click to keep them on you");
            say("Pick the chest", "right-click a chest or barrel");
            return;
        }
        if (trading && client.gui.screen() instanceof MerchantScreen screen) {
            trade(client, screen.getMenu());
            return;
        }
        if (atChest && client.gui.screen() instanceof AbstractContainerScreen<?> screen) {
            useChest(client, screen.getMenu());
            return;
        }
        if ((trading || atChest) && age - asked < ANSWER_TICKS) return;
        if (trading && villager != null) avoid(villager);
        trading = atChest = false;

        int carried = count(player, stack -> true);
        if (carried != carriedThen) {
            // Somebody handed over emeralds or goods, or a sale brought some.
            carriedThen = carried;
            for (Target target : targets) target.blocked = "";
        }
        boolean open = targets.stream().anyMatch(target -> target.left() > 0);
        boolean goods = chest != null && !chestFull && loose(open) >= 0;
        if (!open && !goods) {
            finish("done. " + summary(), true);
            return;
        }
        if (goods && (!open || emptySlots() <= 2)) {
            visitChest(client, "Storing the goods");
            return;
        }
        if (emptySlots() == 0) {
            finish("stopped because the inventory is full" + (chest == null ? ", pick a chest for the goods." : " and the chest too."), false);
            return;
        }
        current = null;
        for (Target target : targets) {
            if (target.left() == 0 || !target.blocked.isEmpty()) continue;
            if (pursue(client, target)) return;
        }
        String reason = targets.stream().filter(target -> target.left() > 0).map(target -> target.blocked).filter(why -> !why.isEmpty()).findFirst().orElse("");
        if (goods) {
            visitChest(client, "Storing the goods");
            return;
        }
        say("Waiting", reason);
        // Villagers wander, restock and wake up; emeralds may be put into the chest.
        if (age % 100 == 0) {
            for (Target target : targets) target.blocked = "";
            if (age - chestVisit > RESTOCK_TICKS / 2) chestVisit = -RESTOCK_TICKS;
        }
    }

    private String summary() {
        var text = new StringBuilder();
        for (Target target : targets) {
            text.append(text.isEmpty() ? "" : ", ").append(target.buy ? "bought " : "sold ").append(amount(target.done, target.ware.name()));
        }
        return Character.toUpperCase(text.charAt(0)) + text.substring(1) + ".";
    }

    /** One step towards a target; false when nothing can be done for it now, with the reason noted on it. */
    private boolean pursue(Minecraft client, Target target) {
        String task = (target.buy ? "Buying " : "Selling ") + target.left() + " " + target.ware.name();
        Villager best = null;
        MerchantOffer offer = null;
        double lowest = Double.MAX_VALUE;
        boolean lost = false, dear = false, empty = false, asleep = false;
        avoided.values().removeIf(until -> until < age);
        Set<String> professions = TradeCatalog.professions(target.buy, target.ware.item());
        for (var entity : level.entitiesForRendering()) {
            if (!(entity instanceof Villager other) || !other.isAlive() || other.isBaby()) continue;
            Seen known = seen.get(other.getUUID());
            boolean likely = other.getVillagerData().profession().unwrapKey().map(key -> professions.contains(key.identifier().getPath())).orElse(false);
            if (known == null && !likely) continue;
            if (avoided.containsKey(other.getUUID())) {
                lost = true;
                continue;
            }
            double score = other.distanceTo(player);
            MerchantOffer found = null;
            if (known != null) {
                found = offer(known.offers(), target);
                if (found == null) {
                    dear |= known.offers().stream().anyMatch(any -> fits(any, target));
                    // Villagers learn new trades, so it is worth asking again some time.
                    if (age - known.when() < RESTOCK_TICKS * 4) continue;
                } else if (found.isOutOfStock() && age - known.when() < RESTOCK_TICKS) {
                    empty = true;
                    continue;
                }
                score += price(found) * 6;
            } else {
                // Rather ask someone new than pay a high price.
                score += 60;
            }
            if (other.isSleeping()) {
                asleep = true;
                continue;
            }
            if (score < lowest) {
                lowest = score;
                best = other;
                offer = found;
            }
        }
        if (best == null) {
            target.blocked = empty ? "villagers are out of " + target.ware.name() + " until they restock"
                    : asleep ? "the villagers are asleep"
                    : dear ? target.ware.name() + " costs more than " + highest.get() + " emeralds"
                    : lost ? "cannot get to the " + String.join(" or ", professions)
                    : "no villager here that " + (target.buy ? "sells " : "buys ") + target.ware.name();
            return false;
        }
        Predicate<ItemStack> payment = target.buy ? stack -> stack.is(Items.EMERALD) : target.ware::matches;
        int needed = offer == null ? 1 : offer.getCostA().getCount();
        ItemStack extra = offer == null ? ItemStack.EMPTY : offer.getCostB();
        boolean lacks = count(player, payment) < needed || !extra.isEmpty() && count(player, stack -> stack.is(extra.getItem())) < extra.getCount();
        if (lacks) {
            if (chest != null && age - chestVisit >= RESTOCK_TICKS / 2) {
                current = target;
                visitChest(client, "Fetching " + (target.buy ? "emeralds" : target.ware.name()));
                return true;
            }
            target.blocked = "missing " + (count(player, payment) < needed ? target.buy ? needed + " emeralds" : target.ware.name() : extra.getHoverName().getString());
            return false;
        }
        current = target;
        visit(client, best, task);
        return true;
    }

    private void avoid(Villager other) {
        avoided.put(other.getUUID(), age + UNREACHABLE_TICKS);
        villager = null;
    }

    private void visit(Minecraft client, Villager other, String task) {
        String who = other.getVillagerData().profession().value().name().getString();
        if (other != villager || villagerAt == null || other.blockPosition().distManhattan(villagerAt) > 2) {
            villager = other;
            villagerAt = other.blockPosition();
        }
        say(task, "going to a " + who);
        boolean near = player.getEyePosition().distanceTo(other.getBoundingBox().getCenter()) < player.entityInteractionRange() - .2;
        if (near && player.hasLineOfSight(other)) {
            say(task, "talking to a " + who);
            if (hands.clicked()) {
                trading = true;
                asked = opened = age;
                selected = before = -1;
                tries = 0;
                pause = 2;
            } else {
                hands.talk(client, other);
            }
            return;
        }
        if (walker.go(client, other.getUUID() + villagerAt.toShortString(), at(net.minecraft.world.phys.Vec3.atBottomCenterOf(villagerAt), 1.6), WorkWalker.WALK_ONLY) == Going.STUCK) avoid(other);
    }

    // ------------------------------------------------------------------ trading

    private static int price(MerchantOffer offer) {
        return offer.getCostA().is(Items.EMERALD) ? offer.getCostA().getCount() : 0;
    }

    private static boolean fits(MerchantOffer offer, Target target) {
        if (target.buy) return target.ware.matches(offer.getResult()) && !offer.getCostA().isEmpty();
        return offer.getResult().is(Items.EMERALD) && target.ware.matches(offer.getCostA()) && offer.getCostB().isEmpty();
    }

    /** The offer for this target, one in stock first, then the cheapest. */
    private MerchantOffer offer(MerchantOffers offers, Target target) {
        MerchantOffer best = null;
        for (MerchantOffer offer : offers) {
            if (!fits(offer, target) || target.buy && price(offer) > highest.get()) continue;
            if (best == null || best.isOutOfStock() && !offer.isOutOfStock()
                    || best.isOutOfStock() == offer.isOutOfStock() && price(offer) < price(best)) best = offer;
        }
        return best;
    }

    private boolean payable(MerchantOffer offer) {
        ItemStack first = offer.getCostA(), second = offer.getCostB();
        return holding(stack -> ItemStack.isSameItem(stack, first)) >= first.getCount()
                && (second.isEmpty() || holding(stack -> ItemStack.isSameItem(stack, second)) >= second.getCount());
    }

    /** Counts the two payment slots and the mouse too. */
    private int holding(Predicate<ItemStack> wanted) {
        int count = count(player, wanted);
        var menu = player.containerMenu;
        if (menu instanceof MerchantMenu) {
            for (int slot = 0; slot < RESULT_SLOT; slot++) if (wanted.test(menu.getSlot(slot).getItem())) count += menu.getSlot(slot).getItem().getCount();
        }
        return wanted.test(menu.getCarried()) ? count + menu.getCarried().getCount() : count;
    }

    private void trade(Minecraft client, MerchantMenu menu) {
        if (menu.getOffers().isEmpty()) {
            if (age - opened > ANSWER_TICKS * 2) leave(true);
            return;
        }
        if (villager != null) seen.put(villager.getUUID(), new Seen(menu.getOffers(), age));
        if (pause-- > 0) return;
        if (before >= 0) {
            int now = holding(measured.ware::matches), moved = measured.buy ? now - before : before - now;
            if (moved > 0) tries = 0;
            measured.done += Math.max(0, moved);
            before = -1;
        }
        int slots = menu.slots.size();
        if (!menu.getCarried().isEmpty()) {
            // Puts single results down in a free place.
            for (int slot = 3; slot < slots; slot++) {
                ItemStack there = menu.getSlot(slot).getItem();
                if (there.isEmpty() || ItemStack.isSameItemSameComponents(there, menu.getCarried()) && there.getCount() + menu.getCarried().getCount() <= there.getMaxStackSize()) {
                    click(client, menu, slot, ContainerInput.PICKUP);
                    return;
                }
            }
            leave(false);
            return;
        }
        Target target = null;
        MerchantOffer offer = null;
        for (Target other : targets) {
            MerchantOffer found = other.left() > 0 ? offer(menu.getOffers(), other) : null;
            if (found == null || found.isOutOfStock() || !payable(found) || !fits(found.getResult())) continue;
            target = other;
            offer = found;
            break;
        }
        if (target == null || tries > 4) {
            leave(tries > 4);
            return;
        }
        current = target;
        say((target.buy ? "Buying " : "Selling ") + target.left() + " " + target.ware.name(), price(offer) > 0 ? "for " + price(offer) + " emeralds each time" : "for emeralds");
        int index = menu.getOffers().indexOf(offer);
        ItemStack first = menu.getSlot(0).getItem(), second = menu.getSlot(1).getItem(), result = menu.getSlot(RESULT_SLOT).getItem();
        if (selected != index || result.isEmpty()) {
            selected = index;
            tries++;
            menu.setSelectionHint(index);
            menu.tryMoveItems(index);
            client.getConnection().send(new ServerboundSelectTradePacket(index));
            pause = CLICK_PAUSE;
            return;
        }
        if (offer.getResult().getItem() != result.getItem()) {
            selected = -1;
            tries++;
            return;
        }
        int each = target.buy ? offer.getResult().getCount() : offer.getCostA().getCount();
        int possible = Math.min(offer.getMaxUses() - offer.getUses(), first.getCount() / Math.max(1, offer.getCostA().getCount()));
        if (!offer.getCostB().isEmpty()) possible = Math.min(possible, second.getCount() / offer.getCostB().getCount());
        measured = target;
        before = holding(target.ware::matches);
        tries++;
        // A shift-click trades until the payment is used up, so only when that is not too much.
        click(client, menu, RESULT_SLOT, possible * each <= target.left() ? ContainerInput.QUICK_MOVE : ContainerInput.PICKUP);
    }

    private void click(Minecraft client, AbstractContainerMenu menu, int slot, ContainerInput how) {
        client.gameMode.handleContainerInput(menu.containerId, slot, 0, how, player);
        pause = CLICK_PAUSE;
    }

    private void leave(boolean avoid) {
        if (avoid && villager != null) avoid(villager);
        villager = null;
        trading = atChest = false;
        player.closeContainer();
        pause = 0;
    }

    // ------------------------------------------------------------------ the chest

    /** Something this bot was sent to get. */
    private boolean goods(ItemStack stack) {
        if (stack.isEmpty()) return false;
        for (Target target : targets) if (target.buy && target.ware.matches(stack)) return true;
        return false;
    }

    /** An inventory slot with something for the chest; emeralds go there once nothing has to be bought with them. */
    private int loose(boolean open) {
        boolean earned = !open && targets.stream().anyMatch(target -> !target.buy);
        var items = player.getInventory().getNonEquipmentItems();
        for (int slot = 0; slot < items.size(); slot++) {
            ItemStack stack = items.get(slot);
            if (!own.contains(slot) && goods(stack) || !own.contains(slot) && !open && spare(stack) || earned && stack.is(Items.EMERALD)) return slot;
        }
        return -1;
    }

    /** Fetched for a sale and not needed after all. */
    private boolean spare(ItemStack stack) {
        return !stack.isEmpty() && targets.stream().anyMatch(target -> !target.buy && target.ware.matches(stack));
    }

    private void visitChest(Minecraft client, String task) {
        say(task, "going to the chest");
        if (!WorkBlocks.storage(level, chest) && level.hasChunkAt(chest)) {
            finish("stopped because the chest is gone. Pick another one.", false);
            WorkStore.place(CHEST);
            return;
        }
        if (hands.clicked()) {
            atChest = true;
            asked = opened = age;
            pause = CLICK_PAUSE * 2;
            return;
        }
        AABB near = new AABB(chest).inflate(player.blockInteractionRange() - .5);
        if (near.contains(player.getEyePosition()) && hands.use(client, chest)) return;
        Going going = walker.go(client, "chest", reaching(client, chest), WorkWalker.WALK_ONLY);
        if (going == Going.STUCK || going == Going.ARRIVED && !hands.use(client, chest) && ++tries > 60) {
            finish("stopped because it cannot get to the chest.", false);
        }
    }

    private void useChest(Minecraft client, AbstractContainerMenu menu) {
        if (pause-- > 0) return;
        int size = menu.slots.size() - 36;
        boolean open = targets.stream().anyMatch(target -> target.left() > 0);
        say(open ? "At the chest" : "Storing the goods", "");
        int loose = chestFull ? -1 : loose(open);
        if (loose >= 0) {
            for (int slot = size; slot < menu.slots.size(); slot++) {
                if (menu.getSlot(slot).getContainerSlot() != loose || menu.getSlot(slot).container != player.getInventory()) continue;
                int count = menu.getSlot(slot).getItem().getCount();
                click(client, menu, slot, ContainerInput.QUICK_MOVE);
                if (menu.getSlot(slot).getItem().getCount() == count) {
                    chestFull = true;
                    tell("the chest is full.", false);
                }
                return;
            }
        }
        for (Target target : targets) {
            if (target.left() == 0) continue;
            if (target.buy) {
                if (take(client, menu, size, stack -> stack.is(Items.EMERALD), Math.min(MOST_EMERALDS, target.left() * 64))) return;
                for (ItemStack extra : extras(target)) {
                    if (take(client, menu, size, stack -> stack.is(extra.getItem()), Math.min(64, target.left() * extra.getCount()))) return;
                }
            } else if (take(client, menu, size, target.ware::matches, target.left())) {
                return;
            }
        }
        chestVisit = age;
        leave(false);
    }

    /** What villagers want on top of the emeralds, such as a book. */
    private List<ItemStack> extras(Target target) {
        var found = new ArrayList<ItemStack>();
        for (Seen known : seen.values()) {
            MerchantOffer offer = offer(known.offers(), target);
            if (offer != null && !offer.getCostB().isEmpty()) found.add(offer.getCostB());
        }
        if (found.isEmpty() && !target.ware.enchantment().isEmpty()) found.add(new ItemStack(Items.BOOK));
        return found;
    }

    private boolean take(Minecraft client, AbstractContainerMenu menu, int size, Predicate<ItemStack> wanted, int amount) {
        if (count(player, wanted) >= amount || emptySlots() <= 3) return false;
        for (int slot = 0; slot < size; slot++) {
            if (!wanted.test(menu.getSlot(slot).getItem())) continue;
            click(client, menu, slot, ContainerInput.QUICK_MOVE);
            return true;
        }
        return false;
    }

    @Override
    protected void overlay(WorkRenderer renderer) {
        if (active() != this) return;
        if (stage == Stage.CHEST) {
            BlockHitResult hit = pointed(Minecraft.getInstance());
            if (hit != null && WorkBlocks.storage(level, hit.getBlockPos())) renderer.block(hit.getBlockPos(), WorkRenderer.accent());
            return;
        }
        if (chest != null) renderer.box(new AABB(chest).inflate(.003), WorkRenderer.accent(), 0);
        if (villager != null) renderer.box(villager.getBoundingBox(), 0xFFFFFFFF, 0);
    }
}
