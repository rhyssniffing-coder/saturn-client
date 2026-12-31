package dev.saturnclient.systems.bots;

import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.projectile.WeaponShot;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/** Answers to an enemy who comes down with a mace: the shield, or stepping out from under it. */
final class BotGuard {
    private static final int MACE_MEMORY = 200;
    private static final double DIVE_HEIGHT = 2;
    private static final double DIVE_RADIUS = 5;
    private static final double CHASED_RADIUS = 12;

    private boolean raised;
    private int originalSlot = -1;
    private int maceId = -1;
    private int maceSeen;
    private Vec3 way = Vec3.ZERO;

    void reset() {
        raised = false;
        maceId = -1;
        way = Vec3.ZERO;
    }

    boolean raised() {
        return raised;
    }

    /** Remembers who carries a mace, because it only comes out for the hit itself. */
    void watch(LocalPlayer player, Player target) {
        if (target == null || !target.getMainHandItem().is(Items.MACE)) return;
        maceId = target.getId();
        maceSeen = player.tickCount;
    }

    /** Somebody who is known to dive counts as a mace holder before the mace is seen. */
    void expect(LocalPlayer player, Player target) {
        maceId = target.getId();
        maceSeen = player.tickCount;
    }

    /** Whether the enemy is above and close enough to land a smash on the player. */
    boolean dived(LocalPlayer player, Player target) {
        Vec3 offset = target.position().subtract(player.position());
        boolean answering = raised || way != Vec3.ZERO;
        return target.getId() == maceId && player.tickCount - maceSeen < MACE_MEMORY && !target.onGround()
                && offset.y > (answering ? 0 : DIVE_HEIGHT) && offset.horizontalDistance() < (answering ? CHASED_RADIUS : DIVE_RADIUS);
    }

    /** The smash is on its way: whatever is being eaten has to wait for the shield. */
    boolean falling(LocalPlayer player, Player target) {
        return dived(player, target) && WeaponShot.motion(target).y < 0;
    }

    /** Which way to run from an enemy coming down with a mace, or zero: sprinting covers more ground than they can in the air. */
    Vec3 dodge(LocalPlayer player, Player target) {
        if (!dived(player, target)) return way = Vec3.ZERO;
        if (way != Vec3.ZERO) return way;
        Vec3 offset = player.position().subtract(target.position()).multiply(1, 0, 1);
        return way = BotNavigator.flat(offset.length() > 0.2 ? offset : player.getLookAngle().multiply(1, 0, 1));
    }

    /** Running, so the camera belongs on the way and not on the enemy. */
    boolean running() {
        return way != Vec3.ZERO && !raised;
    }

    /** Holds a shield up while {@code wanted}, from the offhand or else from the hotbar. Returns true while it is up. */
    boolean hold(Minecraft client, boolean wanted) {
        var player = client.player;
        var inventory = player.getInventory();
        boolean offhand = player.getOffhandItem().is(Items.SHIELD);
        int slot = offhand ? -1 : InventoryUtils.findHotbar(inventory, Items.SHIELD);
        var shield = offhand ? player.getOffhandItem() : slot < 0 ? ItemStack.EMPTY : inventory.getItem(slot);
        if (!wanted || shield.isEmpty() || player.getCooldowns().isOnCooldown(shield)
                || originalSlot >= 0 && !SlotSelection.owns(this, inventory)) {
            lower(client);
            return false;
        }
        if (!raised) {
            if (player.isUsingItem() || player.isHandsBusy()) return false;
            if (!offhand) {
                if (SlotSelection.isOwned() || !SlotSelection.begin(this, inventory)) return false;
                originalSlot = inventory.getSelectedSlot();
                SlotSelection.select(this, inventory, slot);
                SlotSelection.syncCarriedItem(client);
            }
            client.gameMode.useItem(player, offhand ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
            raised = player.isUsingItem();
            if (!raised) {
                putBack(client);
                return false;
            }
        }
        client.options.keyUse.setDown(true);
        return true;
    }

    void lower(Minecraft client) {
        if (raised) {
            raised = false;
            client.options.keyUse.setDown(false);
            if (client.player != null && client.gameMode != null && client.player.isUsingItem()
                    && client.player.getUseItem().is(Items.SHIELD)) client.gameMode.releaseUsingItem(client.player);
        }
        putBack(client);
    }

    private void putBack(Minecraft client) {
        if (originalSlot < 0) return;
        boolean mine = client.player != null && SlotSelection.owns(this, client.player.getInventory());
        SlotSelection.complete(this, mine ? originalSlot : -1);
        if (mine) SlotSelection.syncCarriedItem(client);
        originalSlot = -1;
    }
}
