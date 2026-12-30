package dev.saturnclient.systems.bots;

import dev.saturnclient.systems.bots.BotSupplies.Need;
import dev.saturnclient.utils.combat.TargetFinder;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.item.CrossbowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;

import java.util.List;

/**
 * TNT cart fighting: insta carts with a flame bow and crossbow carts through a fire. The sword only pushes the enemy
 * away when they are too close for a cart, or when the kit runs out.
 */
public final class CartBotModule extends PvpBotModule {
    private static final int COMBO_COOLDOWN = 2;
    /** How long a lit cart takes to go off, at most. */
    private static final int BLAST_TICKS = 10;
    private static final int CART_ANSWER = 3;
    private static final double BLAST_DISTANCE = 6;
    private static final int RETRY_TICKS = 3;
    private static final double PUSH_DISTANCE = 4.5;
    private static final double CLEAR_GAP = 3.6;
    private static final int JUST_HIT = 6;
    private static final int LOAD_TIMEOUT = 40;
    private static final int LOAD_PAUSE = 60;
    private static final int LOAD_ANSWER = 15;
    private static final double LOAD_DISTANCE = 4;
    private static final double LOAD_ALL_DISTANCE = 12;
    private static final List<Need> KIT = List.of(
            new Need("TNT carts", stack -> stack.is(Items.TNT_MINECART), 3, 1, 6, false),
            new Need("rails", CartBotModule::rail, 1, 2, 1, false),
            new Need("flame bow", stack -> flameBow(Minecraft.getInstance(), stack), 1, 0, 0, false),
            new Need("crossbow", stack -> stack.is(Items.CROSSBOW), 1, 0, 0, false),
            new Need("flint and steel", stack -> stack.is(Items.FLINT_AND_STEEL), 1, 0, 0, false),
            new Need("arrows", CartBotModule::arrow, 0, 8, 1, false));
    private static final Playstyle OPPORTUNIST = Playstyle.of("Opportunist", "sword first, a cart whenever a hit, an apple or distance makes room for it.", Playstyle.Approach.EVASIVE);
    private static final Playstyle AGGRESSIVE = Playstyle.of("Aggressive", "cart after cart from up close, and pushes on after every pop.", Playstyle.Approach.AGGRESSIVE);
    private static final Playstyle HIT_AND_RUN = Playstyle.of("Hit and run", "one cart, then away to reload and heal before the next.", Playstyle.Approach.HIT_AND_RUN);
    private final CartCombo combo = new CartCombo();

    private int comboReady;
    private int blastUntil;
    private boolean carting;
    private int loadSlot = -1;
    private int loadOriginalSlot;
    private int loadAge;
    private int loadReady;

    public CartBotModule() {
        super("Cart Bot", "TNT minecart PvP.", true, AGGRESSIVE, OPPORTUNIST, HIT_AND_RUN);
    }

    @Override
    protected void started(Minecraft client) {
        combo.finish(client);
        comboReady = loadReady = blastUntil = 0;
        if (loadSlot >= 0) client.options.keyUse.setDown(false);
        loadSlot = -1;
    }

    @Override
    protected void stopped(Minecraft client) {
        paused(client);
    }

    @Override
    protected void paused(Minecraft client) {
        combo.finish(client);
        if (loadSlot >= 0) stopLoading(client);
    }

    @Override
    protected List<Need> kit() {
        return KIT;
    }

    @Override
    protected int suitability(Minecraft client) {
        boolean carts = BotInventory.owns(client, stack -> stack.is(Items.TNT_MINECART)) && BotInventory.owns(client, CartBotModule::rail);
        boolean bow = BotInventory.owns(client, stack -> flameBow(client, stack)) && BotInventory.owns(client, CartBotModule::arrow);
        boolean bolts = BotInventory.owns(client, stack -> stack.is(Items.CROSSBOW))
                && BotInventory.owns(client, stack -> stack.is(Items.FLINT_AND_STEEL));
        return carts && (bow || bolts) ? 65 : 0;
    }

    @Override
    protected boolean busy(Minecraft client) {
        return super.busy(client) || concentrates() || loadSlot >= 0;
    }

    @Override
    protected boolean mayRefill() {
        return super.mayRefill() && !concentrates();
    }

    @Override
    protected boolean concentrates() {
        return combo.busy();
    }

    /** An empty crossbow and everything else a crossbow cart takes. */
    private boolean needsLoading(Minecraft client) {
        return cartKit(client) && BotInventory.hotbar(client, Items.FLINT_AND_STEEL)
                && BotInventory.hotbar(client, CartBotModule::unloaded) && BotInventory.owns(client, CartBotModule::arrow);
    }

    /**
     * One loaded crossbow is worth stepping back for, or using the moment after a hit sent the enemy flying. With a
     * flame bow in the kit, and for every further crossbow, there has to be nobody around.
     */
    private boolean mayLoad(Minecraft client) {
        if (!needsLoading(client) || retreating()) return false;
        var player = client.player;
        Player near = TargetFinder.nearest(client, true, other -> player.distanceTo(other) < LOAD_ALL_DISTANCE, player::distanceToSqr);
        if (near == null) return true;
        if (bowKit(client) || BotInventory.hotbar(client, CartBotModule::loaded)) return false;
        return player.distanceTo(near) >= LOAD_DISTANCE || near.hurtTime >= JUST_HIT;
    }

    /** Runs the cart combo, and draws the crossbow over several ticks when there is room for it. */
    @Override
    protected void act(Minecraft client) {
        var player = client.player;
        if (combo.busy()) {
            combo.tickInput(client);
            if (!combo.busy()) {
                comboReady = player.tickCount + COMBO_COOLDOWN;
                reset();
                blastUntil = player.tickCount + BLAST_TICKS;
            }
            return;
        }
        if (loadSlot < 0) {
            if (player.tickCount >= loadReady && mayLoad(client)) startLoading(client);
            return;
        }
        ItemStack held = player.getMainHandItem();
        boolean drawn = held.is(Items.CROSSBOW) && player.getTicksUsingItem() > CrossbowItem.getChargeDuration(held, player);
        if (drawn || !player.isUsingItem() || !SlotSelection.owns(this, player.getInventory())
                || player.getInventory().getSelectedSlot() != loadSlot || ++loadAge > LOAD_TIMEOUT) {
            stopLoading(client);
            // The server has to answer before the crossbow shows as loaded.
            if (drawn) loadReady = player.tickCount + LOAD_ANSWER;
            return;
        }
        client.options.keyUse.setDown(true);
        note("loading the crossbow");
    }

    private void startLoading(Minecraft client) {
        var player = client.player;
        var inventory = player.getInventory();
        if (SlotSelection.isOwned() || itemUse.busy() || player.isUsingItem() || player.isHandsBusy()) return;
        int slot = InventoryUtils.findHotbar(inventory, CartBotModule::unloaded);
        if (slot < 0 || !SlotSelection.begin(this, inventory)) return;
        loadOriginalSlot = inventory.getSelectedSlot();
        loadSlot = slot;
        loadAge = 0;
        SlotSelection.select(this, inventory, slot);
        SlotSelection.syncCarriedItem(client);
        client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
        if (player.isUsingItem()) client.options.keyUse.setDown(true);
        else stopLoading(client);
    }

    /** Letting go of a fully drawn crossbow loads it. */
    private void stopLoading(Minecraft client) {
        client.options.keyUse.setDown(false);
        var player = client.player;
        if (player.isUsingItem() && player.getUseItem().is(Items.CROSSBOW)) client.gameMode.releaseUsingItem(player);
        boolean restore = SlotSelection.owns(this, player.getInventory()) && player.getInventory().getSelectedSlot() == loadSlot;
        SlotSelection.complete(this, restore ? loadOriginalSlot : -1);
        if (restore) SlotSelection.syncCarriedItem(client);
        loadSlot = -1;
        loadReady = player.tickCount + LOAD_PAUSE;
    }

    @Override
    protected void equip(Minecraft client, BotLoadout loadout, Player target) {
        if (target == null || retreating()) combo.finish(client);
        carting = target != null && (boltKit(client) || bowKit(client));
    }

    /** The sword works whenever no cart does, and to push away an enemy who is too close for one. */
    @Override
    protected boolean swings(Minecraft client) {
        return !combo.busy() && loadSlot < 0 && !blastComing(client) && (!carting || target() != null && client.player.distanceTo(target()) < PUSH_DISTANCE);
    }

    @Override
    protected boolean hitsAlone(Minecraft client) {
        return true;
    }

    @Override
    protected void think(Minecraft client, Player target) {
        var player = client.player;
        if (!combo.busy() && carting && !retreating() && loadSlot < 0 && !itemUse.busy() && player.onGround()
                && player.tickCount >= comboReady && (style() == AGGRESSIVE || room(player, target))) {
            boolean started = boltKit(client) && combo.begin(client, target, true, false, !turnsCamera())
                    || bowKit(client) && combo.begin(client, target, false, true, !turnsCamera());
            // Looking for a spot simulates a lot of arrows, so not in every tick.
            if (!started) {
                comboReady = player.tickCount + RETRY_TICKS;
                note("no good spot for a cart yet");
            }
        }
        if (!combo.busy()) return;
        combo.tick(client);
        if (combo.busy()) {
            doing("Carting " + target.getName().getString());
            note(combo.status());
            int step = combo.footwork(player);
            if (step != 0) stepFrom(combo.center(), step < 0);
        }
    }

    private boolean blastComing(Minecraft client) {
        // The cart shows up on the client a moment after it was placed.
        int left = blastUntil - client.player.tickCount;
        return left > 0 && (left > BLAST_TICKS - CART_ANSWER || !client.level.getEntitiesOfClass(MinecartTNT.class,
                client.player.getBoundingBox().inflate(BLAST_DISTANCE), MinecartTNT::isAlive).isEmpty());
    }

    /** A combo takes a second of empty hands, so it waits until the enemy flies back from a hit, eats or is out of reach. */
    private static boolean room(LocalPlayer player, Player target) {
        return target.hurtTime >= JUST_HIT || BotMelee.gap(player, target) > CLEAR_GAP || target.isUsingItem();
    }

    @Override
    protected void holdWeapon(Minecraft client) {
        if (!combo.busy() && loadSlot < 0) super.holdWeapon(client);
    }

    private boolean bowKit(Minecraft client) {
        return cartKit(client) && BotInventory.hotbar(client, stack -> flameBow(client, stack))
                && BotInventory.owns(client, CartBotModule::arrow);
    }

    private boolean boltKit(Minecraft client) {
        return cartKit(client) && BotInventory.hotbar(client, Items.FLINT_AND_STEEL)
                && BotInventory.hotbar(client, CartBotModule::loaded);
    }

    static boolean loaded(ItemStack stack) {
        // A firework never lights the cart.
        var charged = stack.is(Items.CROSSBOW) ? stack.get(DataComponents.CHARGED_PROJECTILES) : null;
        return charged != null && !charged.isEmpty() && !charged.contains(Items.FIREWORK_ROCKET);
    }

    private static boolean unloaded(ItemStack stack) {
        return stack.is(Items.CROSSBOW) && !CrossbowItem.isCharged(stack);
    }

    private static boolean arrow(ItemStack stack) {
        return stack.is(Items.ARROW) || stack.is(Items.SPECTRAL_ARROW) || stack.is(Items.TIPPED_ARROW);
    }

    static boolean rail(ItemStack stack) {
        return stack.is(Items.RAIL) || stack.is(Items.POWERED_RAIL) || stack.is(Items.DETECTOR_RAIL) || stack.is(Items.ACTIVATOR_RAIL);
    }

    private static boolean cartKit(Minecraft client) {
        return BotInventory.hotbar(client, Items.TNT_MINECART) && BotInventory.hotbar(client, CartBotModule::rail);
    }

    static boolean flameBow(Minecraft client, ItemStack stack) {
        if (!(stack.getItem() instanceof BowItem)) return false;
        var flame = client.level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.FLAME);
        return flame.map(holder -> EnchantmentHelper.getItemEnchantmentLevel(holder, stack) > 0).orElse(false);
    }

    /** Close enough to place next to the target, far enough to live through the blast; further to load. */
    @Override
    protected double spacing(Minecraft client, Player target) {
        if (blastComing(client)) {
            note("stepping back from the own cart");
            return BLAST_DISTANCE;
        }
        if (carting) return 3.8;
        if (loadSlot >= 0 || client.player.tickCount >= loadReady && needsLoading(client)) {
            note("making room to load the crossbow");
            return LOAD_DISTANCE + 1;
        }
        return 2.7;
    }
}
