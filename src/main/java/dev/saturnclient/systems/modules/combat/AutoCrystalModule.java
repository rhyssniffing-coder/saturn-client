package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.HeartsSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.AnchorDamage;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Random;

public final class AutoCrystalModule extends Module {
    private static final int FINISH_TICKS = 20;
    /** Ticks without a crystal or base under the crosshair before your own item comes back. */
    private static final int SWAP_BACK_TICKS = 10;
    private static final int NO_LIMIT = 40;
    private static final Random RANDOM = new Random();

    private final IntSetting switchDelay = addSetting(new IntSetting("Switch delay", 1, 0, 20));
    private final IntSetting placeDelay = addSetting(new IntSetting("Place delay", 1, 1, 20));
    private final IntSetting breakDelay = addSetting(new IntSetting("Break delay", 1, 1, 20));
    private final BooleanSetting randomizeDelay = addSetting(new BooleanSetting("Randomize delay", true));
    private final BooleanSetting damageCheck = addSetting(new BooleanSetting("Damage check", false));
    private final HeartsSetting minDamage = addSetting(new HeartsSetting("Min damage", 2, 0, 20));
    private final HeartsSetting maxSelfDamage = addSetting(new HeartsSetting("Max self damage", 16, 0, NO_LIMIT) {
        @Override
        protected String formatValue(int value) {
            return value >= NO_LIMIT ? "No limit" : super.formatValue(value);
        }
    });
    private final BooleanSetting antiSuicide = addSetting(new BooleanSetting("Anti suicide", true));
    private final BooleanSetting swapBack = addSetting(new BooleanSetting("Swap back", true));
    private final BooleanSetting breakLast = addSetting(new BooleanSetting("Break last", true));
    private final BooleanSetting obby = addSetting(new BooleanSetting("Obby", false));
    private long ticks;
    private long switchTick;
    private long nextPlace;
    private long nextBreak;
    private int selectedSlot = -1;
    /** Your own slot from before the module switched, and the slot it switched to. */
    private int originalSlot = -1;
    private int ownSlot = -1;
    private long lastWork;
    private boolean pendingObby;
    private EndCrystal finishTarget;
    private long finishDeadline = -1;

    public AutoCrystalModule() {
        super("Auto Crystal", "Places and breaks end crystals on the obsidian or bedrock you are aiming at.", Category.COMBAT);
    }

    @Override
    protected void onEnable() {
        ticks = 0;
        switchTick = 0;
        nextPlace = 0;
        nextBreak = 0;
        selectedSlot = -1;
        originalSlot = ownSlot = -1;
        lastWork = 0;
        pendingObby = obby.get();
        finishTarget = null;
        finishDeadline = -1;
    }

    @Override
    public void tickInput(Minecraft client) {
        var player = client.player;
        if (!Gameplay.canAct(client) || client.gameMode == null || player.isUsingItem()
                || SlotSelection.isOwned()) {
            return;
        }
        ticks++;

        int currentSlot = player.getInventory().getSelectedSlot();
        if (selectedSlot != currentSlot) {
            switchTick = selectedSlot < 0 ? ticks - switchDelay.get() : ticks;
            selectedSlot = currentSlot;
        }
        if (ownSlot >= 0 && ownSlot != currentSlot) originalSlot = ownSlot = -1;
        if (working(client)) lastWork = ticks;
        else if (ticks - lastWork > SWAP_BACK_TICKS) restoreSlot(client);

        HitResult inputHit = client.hitResult;
        if (inputHit instanceof EntityHitResult hit && hit.getEntity() instanceof EndCrystal crystal) {
            if (ticks >= nextBreak && crystal.isAlive() && AttackUtils.isInRange(player, hit)) {
                if (damageCheck.get() && !damagesEnemy(client, crystal) || !safeForSelf(client, crystal.position())) {
                    return;
                }
                var stack = player.getMainHandItem();
                if (player.isHandsBusy() || !stack.isItemEnabled(client.level.enabledFeatures())
                        || player.cannotAttackWithItem(stack, 0)) {
                    return;
                }
                if (AttackUtils.attack(client, crystal)) {
                    nextBreak = ticks + breakDelay.get() + jitter(breakDelay.get());
                }
            }
            return;
        }
        if (!(inputHit instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
                || !player.isWithinBlockInteractionRange(hit.getBlockPos(), 0)) {
            return;
        }

        if (CrystalAuraModule.base(client.level.getBlockState(hit.getBlockPos()))) {
            pendingObby = false;
            if (ticks < nextPlace || !canPlaceCrystal(client, hit.getBlockPos())
                    || !safeForSelf(client, Vec3.atBottomCenterOf(hit.getBlockPos().above()))) {
                return;
            }
            InteractionHand hand = prepareItem(client, Items.END_CRYSTAL);
            if (hand != null) {
                place(client, hit, hand);
            }
        } else if (pendingObby && obby.get() && ticks >= nextPlace) {
            placeObsidian(client, hit);
        }
    }

    /** True when detonating this crystal would hurt the closest enemy for at least the minimum. */
    private boolean damagesEnemy(Minecraft client, EndCrystal crystal) {
        Player enemy = AnchorAuraModule.closestEnemy(client, false);
        return enemy != null
                && AnchorDamage.crystalHealthDamage(client, enemy, crystal.position()) >= minDamage.get();
    }

    /** False when the blast would cost you more than you allow, or kill you. */
    private boolean safeForSelf(Minecraft client, Vec3 crystal) {
        var player = client.player;
        if (AnchorDamage.harmless(player)) return true;
        float damage = AnchorDamage.crystalHealthDamage(client, player, crystal);
        if (maxSelfDamage.get() < NO_LIMIT && damage > maxSelfDamage.get()) return false;
        // A totem in hand turns a deadly blast into a pop, which is your choice to make.
        return !antiSuicide.get() || player.getMainHandItem().is(Items.TOTEM_OF_UNDYING)
                || player.getOffhandItem().is(Items.TOTEM_OF_UNDYING)
                || damage < player.getHealth() + player.getAbsorptionAmount() - 1;
    }

    private static boolean working(Minecraft client) {
        if (client.hitResult instanceof EntityHitResult hit) return hit.getEntity() instanceof EndCrystal;
        return client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
                && CrystalAuraModule.base(client.level.getBlockState(hit.getBlockPos()));
    }

    /** Puts your own item back, unless you have changed slots yourself since. */
    private void restoreSlot(Minecraft client) {
        var player = client.player;
        if (player != null && swapBack.get() && originalSlot >= 0 && ownSlot == player.getInventory().getSelectedSlot()
                && !SlotSelection.isOwned()) {
            player.getInventory().setSelectedSlot(originalSlot);
            SlotSelection.syncCarriedItem(client);
            selectedSlot = originalSlot;
            switchTick = ticks;
        }
        originalSlot = ownSlot = -1;
    }

    /** Extra 0..delay ticks so repeated actions don't land on a metronome. */
    private int jitter(int base) {
        return randomizeDelay.get() && base > 0 ? RANDOM.nextInt(base + 1) : 0;
    }

    static boolean canPlaceCrystal(Minecraft client, BlockPos base) {
        var above = base.above();
        if (!client.level.isEmptyBlock(above)) {
            return false;
        }
        var space = new AABB(above).expandTowards(0, 1, 0);
        return client.level.getEntities(null, space).isEmpty();
    }

    private void placeObsidian(Minecraft client, BlockHitResult hit) {
        var clicked = client.level.getBlockState(hit.getBlockPos());
        var position = clicked.canBeReplaced() ? hit.getBlockPos() : hit.getBlockPos().relative(hit.getDirection());
        if (!client.level.getBlockState(position).canBeReplaced()) {
            return;
        }
        if (!hasItem(client, Items.OBSIDIAN)) {
            pendingObby = false;
            return;
        }
        InteractionHand hand = prepareItem(client, Items.OBSIDIAN);
        if (hand == null) {
            return;
        }

        pendingObby = false;
        place(client, hit, hand);
    }

    private void place(Minecraft client, BlockHitResult hit, InteractionHand hand) {
        var stack = client.player.getItemInHand(hand);
        int count = stack.getCount();
        var animation = stack.getInteractAnimation();
        var result = client.gameMode.useItemOn(client.player, hand, hit);
        if (result instanceof InteractionResult.Success success
                && success.swingSource() == InteractionResult.SwingSource.PREDICTED) {
            client.player.swing(hand, animation, false);
            if (!stack.isEmpty() && (stack.getCount() != count || client.player.hasInfiniteMaterials())) {
                client.player.itemUsed(hand);
            }
        }
        nextPlace = ticks + placeDelay.get();
    }

    private InteractionHand prepareItem(Minecraft client, Item item) {
        var player = client.player;
        if (!player.getMainHandItem().is(item)) {
            if (player.getOffhandItem().is(item)) {
                return InteractionHand.OFF_HAND;
            }
            int slot = InventoryUtils.findHotbar(client.player.getInventory(), item);
            if (slot < 0) {
                return null;
            }
            if (originalSlot < 0) originalSlot = player.getInventory().getSelectedSlot();
            ownSlot = slot;
            player.getInventory().setSelectedSlot(slot);
            SlotSelection.syncCarriedItem(client);
            selectedSlot = slot;
            switchTick = ticks;
        }
        return ticks - switchTick >= switchDelay.get() ? InteractionHand.MAIN_HAND : null;
    }

    private static boolean hasItem(Minecraft client, Item item) {
        return client.player.getOffhandItem().is(item) || InventoryUtils.findHotbar(client.player.getInventory(), item) >= 0;
    }

    @Override
    protected void onDisable() {
        // Toggling off with a crystal under the crosshair still lands that one break.
        var client = Minecraft.getInstance();
        finishTarget = null;
        restoreSlot(client);
        if (breakLast.get() && client.player != null && client.level != null
                && client.hitResult instanceof EntityHitResult hit
                && hit.getEntity() instanceof EndCrystal crystal && crystal.isAlive()
                && AttackUtils.isInRange(client.player, hit) && safeForSelf(client, crystal.position())) {
            finishTarget = crystal;
            finishDeadline = client.player.tickCount + FINISH_TICKS;
        }
    }

    /** Runs while disabled: breaks the remembered crystal once, then stops. */
    private void finishBreak(Minecraft client) {
        if (finishTarget == null) {
            return;
        }
        if (client.player == null || client.level == null || client.gameMode == null
                || client.player.tickCount > finishDeadline || !finishTarget.isAlive()
                || finishTarget.level() != client.level) {
            finishTarget = null;
            return;
        }
        if (!(client.hitResult instanceof EntityHitResult hit) || hit.getEntity() != finishTarget
                || !AttackUtils.isInRange(client.player, hit)) {
            finishTarget = null;
            return;
        }
        var stack = client.player.getMainHandItem();
        if (client.player.isHandsBusy() || !stack.isItemEnabled(client.level.enabledFeatures())
                || client.player.cannotAttackWithItem(stack, 0)) {
            return;
        }
        if (AttackUtils.attack(client, finishTarget)) {
            finishTarget = null;
        }
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 150)
    private void onFinishBreak(PreTickEvent event) {
        if (!isEnabled()) {
            finishBreak(event.client());
        }
    }
}
