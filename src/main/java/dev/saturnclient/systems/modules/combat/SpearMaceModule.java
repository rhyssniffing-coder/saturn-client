package dev.saturnclient.systems.modules.combat;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.AttackEvent;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.events.PiercingAttackEvent;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.combat.AttackUtils;
import dev.saturnclient.utils.combat.TargetFinder;
import dev.saturnclient.utils.player.AttributeSwap;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.rotation.RotationSettings;
import dev.saturnclient.utils.rotation.RotationUtils;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.ShieldItem;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * Documented state machine (no bypass claims):
 * <ol>
 *   <li>DETECT: a spear hit lands on a player (own attack packet, own Lunge pierce,
 *       or a Full-auto trigger). One hit starts one combo.</li>
 *   <li>PENDING: the target is queued until {@link SlotSelection} is free
 *       (SpearSwap/AutoMace co-existence) or {@code OWNERSHIP_WAIT_TICKS} expires.</li>
 *   <li>COMBO: slot ownership is held for the whole chain. Full-auto first swaps to a
 *       Lunge spear and pierces; then both modes wait {@code mace delay} (optionally
 *       for a real smash fall), optionally break a raised shield with an axe, verify
 *       the mace reach after swapping, and strike.</li>
 *   <li>RESTORE: the original slot is swapped back, ownership released, and the combo
 *       cooldown applied. Full-auto + Auto repeat re-chains while the target stays
 *       valid. Failures back off instead of re-swapping next tick.</li>
 * </ol>
 */
public final class SpearMaceModule extends Module {
    private static final int RETRY_COOLDOWN_TICKS = 10;
    private static final int FALL_TIMEOUT_TICKS = 20;
    private static final int OWNERSHIP_WAIT_TICKS = 10;
    private final ModeSetting mode = addSetting(new ModeSetting("Mode", "Follow-up", "Follow-up", "Full auto"));
    private final IntSetting maceDelay = addSetting(new IntSetting("Mace delay", 3, 0, 20));
    private final BooleanSetting requireFalling = addSetting(new BooleanSetting("Require falling", false));
    private final IntSetting fallDistance = addSetting(new IntSetting("Fall distance", 2, 1, 10));
    private final BooleanSetting shieldBreaker = addSetting(new BooleanSetting("Shield breaker", true));
    private final IntSetting shieldSwitchDelay = addSetting(new IntSetting("Shield switch delay", 1, 0, 10));
    private final BooleanSetting autoGrab = addSetting(new BooleanSetting("Auto grab", true));
    private final BooleanSetting autoRepeat = addSetting(new BooleanSetting("Auto repeat", true));
    private final IntSetting range = addSetting(new IntSetting("Range", 6, 1, 6));
    private final IntSetting fov = addSetting(new IntSetting("FOV", 360, 10, 360));
    private final BooleanSetting throughWalls = addSetting(new BooleanSetting("Through walls", false));
    private final BooleanSetting showIndicator = addSetting(new BooleanSetting("Show indicator", true));
    private final ModeSetting aimMode = addSetting(new ModeSetting("Aim mode", "Multipoint", "Multipoint", "Head"));
    private final IntSetting swapBackDelay = addSetting(new IntSetting("Swap back delay", 2, 1, 20));
    private final IntSetting cooldown = addSetting(new IntSetting("Cooldown", 5, 0, 40));
    private final RotationSettings rotations = new RotationSettings(this::addSetting);
    private Player pendingTarget;
    private LocalPlayer pendingPlayer;
    private long pendingTick;
    private Player comboTarget;
    private boolean spearPhase;
    private boolean shieldHit;
    private boolean struck;
    private long comboTick;
    private long maceDue;
    private LocalPlayer swappedPlayer;
    private int originalSlot = -1;
    private int selectedSlot = -1;
    private long ticks;
    private long restoreTick;
    private long retryTick;
    private long nextComboTick;
    private Player lastComboTarget;

    public SpearMaceModule() {
        super("Spear Mace Double Tap", "Detects a spear hit, then follows up with a delayed mace strike (double tap).", Category.COMBAT);
        shieldSwitchDelay.visibleWhen(shieldBreaker::get);
        fallDistance.visibleWhen(requireFalling::get);
        autoRepeat.visibleWhen(() -> "Full auto".equals(mode.get()));
    }

    private boolean fullAuto() {
        return "Full auto".equals(mode.get());
    }

    @Override
    protected void onDisable() {
        restore(Minecraft.getInstance());
        dropPending();
        comboTarget = null;
    }

    // ------------------------------------------------------------- per-tick upkeep

    public void tickSwap(Minecraft client) {
        ticks++;
        if (originalSlot < 0) {
            return;
        }
        boolean expired = !struck && ticks >= maceDue + FALL_TIMEOUT_TICKS;
        if (!isCurrentSwap(client) || !swappedPlayer.isAlive() || expired
                || (struck && ticks >= restoreTick)) {
            restore(client);
        }
    }

    @Override
    public void tick(Minecraft client) {
        Player target = comboTarget != null ? comboTarget : pendingTarget;
        if (target == null || client.player == null || client.level == null) {
            return;
        }
        SaturnClient.TARGETS.report(target);
        var eyes = client.player.getEyePosition();
        rotations.request(client, RotationUtils.lookAt(eyes,
                AttackUtils.aimPoint(target, eyes, "Head".equals(aimMode.get()), 0)), 2);
    }

    @Override
    public void tickInput(Minecraft client) {
        if (client.player == null || client.level == null || client.gameMode == null) {
            return;
        }
        if (originalSlot < 0) {
            idle(client);
            return;
        }
        combo(client);
    }

    // ------------------------------------------------------------------ idle phase

    private void idle(Minecraft client) {
        if (pendingTarget != null) {
            tryBeginFollowUp(client);
            return;
        }
        if (fullAuto()) {
            tryBeginFullAuto(client);
        }
    }

    private void tryBeginFollowUp(Minecraft client) {
        if (!pendingAlive(client) || !validTarget(client, pendingTarget)
                || ticks >= pendingTick + OWNERSHIP_WAIT_TICKS) {
            dropPending();
            return;
        }
        if (!canAct(client) || SlotSelection.isOwned() || ticks < nextComboTick || ticks < retryTick) {
            return;
        }
        if (!maceAvailable(client)) {
            dropPending();
            return;
        }
        beginCombo(client, pendingTarget, false);
    }

    private void tryBeginFullAuto(Minecraft client) {
        if (!canAct(client) || SlotSelection.isOwned() || ticks < nextComboTick || ticks < retryTick) {
            return;
        }
        var target = findTarget(client);
        if (target == null || !autoRepeat.get() && target == lastComboTarget
                || !maceAvailable(client) || findSpear(client) < 0) {
            return;
        }
        beginCombo(client, target, true);
    }

    private void beginCombo(Minecraft client, Player target, boolean startWithSpear) {
        var inventory = client.player.getInventory();
        if (!SlotSelection.begin(this, inventory)) {
            return;
        }
        swappedPlayer = client.player;
        originalSlot = selectedSlot = inventory.getSelectedSlot();
        comboTarget = target;
        comboTick = ticks;
        struck = false;
        shieldHit = false;
        dropPending();
        if (startWithSpear) {
            int spear = findSpear(client);
            if (spear < 0 || !AttributeSwap.swap(client, spear)) {
                restore(client);
                return;
            }
            selectedSlot = spear;
            spearPhase = true;
            AttackUtils.piercingAttack(client);
        } else {
            spearPhase = false;
        }
        maceDue = Math.max(ticks, comboTick + maceDelay.get());
        if (ticks >= maceDue && !spearPhase) {
            combo(client);
        }
    }

    // ----------------------------------------------------------------- combo phase

    private void combo(Minecraft client) {
        var player = client.player;
        if (!struck && ticks < maceDue) {
            return;
        }
        if (!struck && requireFalling.get() && !falling(player)) {
            if (ticks >= maceDue + FALL_TIMEOUT_TICKS) {
                retryTick = ticks + RETRY_COOLDOWN_TICKS;
                restore(client);
            }
            return;
        }
        if (!canAct(client) || player.isUsingItem() || player.isHandsBusy()
                || player.containerMenu != player.inventoryMenu
                || ticks < retryTick || !validTarget(client, comboTarget)) {
            retryTick = ticks + RETRY_COOLDOWN_TICKS;
            restore(client);
            return;
        }
        if (spearPhase) {
            // Full-auto: give the pierce a tick to register before the mace phase.
            spearPhase = false;
            maceDue = Math.max(maceDue, ticks + 1);
            return;
        }
        if (!struck && shieldBreaker.get() && !shieldHit && blockingWithShield(comboTarget)) {
            int axe = InventoryUtils.findHotbar(player.getInventory(), stack -> stack.is(ItemTags.AXES));
            if (axe < 0) {
                // No axe to break with: fall through to the mace anyway.
            } else {
                selectedSlot = axe;
                if (AttributeSwap.attackWithSlot(client, comboTarget, axe)) {
                    shieldHit = true;
                    maceDue = ticks + shieldSwitchDelay.get();
                } else {
                    retryTick = ticks + RETRY_COOLDOWN_TICKS;
                    restore(client);
                }
                return;
            }
        }
        int mace = InventoryUtils.findHotbar(player.getInventory(), stack -> stack.is(Items.MACE));
        if (mace < 0 || !AttackUtils.canAttack(client, comboTarget)) {
            retryTick = ticks + RETRY_COOLDOWN_TICKS;
            restore(client);
            return;
        }
        selectedSlot = mace;
        AttributeSwap.swap(client, mace);
        if (!maceInRange(client, comboTarget)) {
            // Swapped but cannot connect: undo instead of whiffing into the air.
            retryTick = ticks + RETRY_COOLDOWN_TICKS;
            restore(client);
            return;
        }
        if (!AttackUtils.attack(client, comboTarget)) {
            retryTick = ticks + RETRY_COOLDOWN_TICKS;
            restore(client);
            return;
        }
        struck = true;
        restoreTick = ticks + swapBackDelay.get();
    }

    // ------------------------------------------------------------------ restore

    private void restore(Minecraft client) {
        if (originalSlot < 0) {
            return;
        }
        if (isCurrentSwap(client)) {
            AttributeSwap.swap(client, originalSlot);
            selectedSlot = originalSlot;
        }
        SlotSelection.complete(this, -1);
        swappedPlayer = null;
        originalSlot = selectedSlot = -1;
        restoreTick = 0;
        struck = false;
        spearPhase = false;
        shieldHit = false;
        lastComboTarget = comboTarget;
        comboTarget = null;
        nextComboTick = Math.max(nextComboTick, ticks + cooldown.get());
    }

    // ------------------------------------------------------------------- helpers

    private void detect(Minecraft client, Entity hit) {
        if (!isEnabled() || !(hit instanceof Player target) || client.player == null
                || client.level == null || target == client.player
                || client.player.getMainHandItem() == null
                || !client.player.getMainHandItem().is(ItemTags.SPEARS)) {
            return;
        }
        if (pendingTarget != null || comboTarget != null || originalSlot >= 0
                || ticks < nextComboTick || ticks < retryTick) {
            return;
        }
        if (!validTarget(client, target)) {
            return;
        }
        SaturnClient.TARGETS.report(target);
        pendingTarget = target;
        pendingPlayer = client.player;
        pendingTick = ticks;
    }

    private boolean maceAvailable(Minecraft client) {
        var inventory = client.player.getInventory();
        if (InventoryUtils.findHotbar(inventory, stack -> stack.is(Items.MACE)) >= 0) {
            return true;
        }
        if (!autoGrab.get()) {
            return false;
        }
        int stored = InventoryUtils.findInventory(inventory, stack -> stack.is(Items.MACE));
        int empty = InventoryUtils.findHotbar(inventory, ItemStack::isEmpty);
        return stored >= 0 && empty >= 0
                && InventoryUtils.swapPlayerInventoryItem(client, stored, empty);
    }

    private int findSpear(Minecraft client) {
        var player = client.player;
        var lunge = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.LUNGE);
        int lungeSpear = InventoryUtils.findHotbar(player.getInventory(), stack -> stack.is(ItemTags.SPEARS)
                && EnchantmentHelper.getItemEnchantmentLevel(lunge, stack) > 0);
        return lungeSpear >= 0 ? lungeSpear
                : InventoryUtils.findHotbar(player.getInventory(), stack -> stack.is(ItemTags.SPEARS));
    }

    private static boolean blockingWithShield(Player target) {
        ItemStack use = target.getUseItem();
        return target.isBlocking() && use.getItem() instanceof ShieldItem;
    }

    /** Verifies the freshly swapped mace can actually connect before swinging. */
    private static boolean maceInRange(Minecraft client, Player target) {
        var player = client.player;
        var attackRange = player.getMainHandItem().get(DataComponents.ATTACK_RANGE);
        return attackRange != null ? attackRange.isInRange(player, target.getBoundingBox(), 0)
                : player.isWithinEntityInteractionRange(target, 0);
    }

    private boolean canAct(Minecraft client) {
        return Gameplay.canAct(client) && client.gameMode != null;
    }

    private boolean validTarget(Minecraft client, Player target) {
        return target != null && target.isAlive() && target.level() == client.level
                && TargetFinder.eligible(client, target, throughWalls.get())
                && TargetFinder.hitboxDistanceSqr(client.player.getEyePosition(), target) <= range.get() * range.get();
    }

    private Player findTarget(Minecraft client) {
        var eyes = client.player.getEyePosition();
        return TargetFinder.nearest(client, throughWalls.get(), target -> inRange(client, target)
                && Math.abs(RotationUtils.yawDifference(client.player.getYRot(),
                        RotationUtils.lookAt(eyes, AttackUtils.aimPoint(target, eyes,
                                "Head".equals(aimMode.get()), 0)).yaw())) <= fov.get() / 2f,
                target -> TargetFinder.hitboxDistanceSqr(eyes, target));
    }

    private boolean inRange(Minecraft client, Player target) {
        return TargetFinder.hitboxDistanceSqr(client.player.getEyePosition(), target) <= range.get() * range.get();
    }

    private boolean falling(LocalPlayer player) {
        return !player.onGround() && player.fallDistance >= fallDistance.get()
                && player.getDeltaMovement().y < 0;
    }

    private boolean pendingAlive(Minecraft client) {
        return pendingPlayer != null && client.player == pendingPlayer
                && client.level == pendingPlayer.level();
    }

    private void dropPending() {
        pendingTarget = null;
        pendingPlayer = null;
    }

    private boolean isCurrentSwap(Minecraft client) {
        return client.player == swappedPlayer && client.level == swappedPlayer.level()
                && SlotSelection.owns(this, swappedPlayer.getInventory())
                && swappedPlayer.getInventory().getSelectedSlot() == selectedSlot;
    }

    // -------------------------------------------------------------------- events

    @EventHandler(priority = 60)
    private void onAttack(AttackEvent event) {
        var client = event.client();
        var hit = client.level == null ? null : client.level.getEntity(event.entityId());
        detect(client, hit);
    }

    @EventHandler(priority = 60)
    private void onPiercingAttack(PiercingAttackEvent event) {
        var client = event.client();
        var player = client.player;
        if (player == null || client.level == null
                || player.getMainHandItem() == null || !player.getMainHandItem().is(ItemTags.SPEARS)) {
            return;
        }
        Player nearest = TargetFinder.nearest(client, throughWalls.get(),
                target -> inRange(client, target),
                target -> TargetFinder.hitboxDistanceSqr(player.getEyePosition(), target));
        detect(client, nearest);
    }

    @EventHandler(priority = 100)
    private void onOverlay(OverlayRenderEvent event) {
        if (!showIndicator.get()) {
            return;
        }
        String text = indicatorText();
        if (text == null) {
            return;
        }
        var window = event.client().getWindow();
        try (Renderer2D r = new Renderer2D(event.graphics(), TextRenderer.Font.INTER)) {
            float size = 8;
            float width = r.text.measure(text, size).width();
            r.text.draw(text, window.getGuiScaledWidth() / 2f - width / 2,
                    window.getGuiScaledHeight() - 58, size, 0xFFFFFFFF, true);
        }
    }

    private String indicatorText() {
        if (struck) {
            return "MACE OFF";
        }
        if (comboTarget != null) {
            if (spearPhase) {
                return "SPEAR OFF - MACE SOON";
            }
            if (shieldHit) {
                return "SHIELD BROKEN - MACE SOON";
            }
            if (ticks < maceDue) {
                return String.format("MACE IN %.1fs", Math.max(0, maceDue - ticks) / 20f);
            }
            return requireFalling.get() ? "WAITING FOR FALL" : "MACE READY";
        }
        if (pendingTarget != null) {
            return "SPEAR HIT - QUEUED";
        }
        return null;
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    @EventHandler(priority = 178)
    private void onPreTick(PreTickEvent event) {
        tickSwap(event.client());
    }
}
