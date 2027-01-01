package dev.saturnclient.systems.modules.movement;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.InputEvent;
import dev.saturnclient.mixin.LocalPlayerInputAccess;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.utils.player.InventoryUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Input;

public final class AutoElyModule extends Module {
    /** The chest slot of the player's own menu. */
    private static final int CHEST_MENU_SLOT = 6;
    private static final int LANDED_TICKS = 3;
    private final BooleanSetting equip = addSetting(new BooleanSetting("Put on elytra", false));
    private final BooleanSetting chestplate = addSetting(new BooleanSetting("Chestplate after landing", true));
    private boolean jumpWasDown;
    private boolean swapped;
    private int landed;

    public AutoElyModule() {
        super("Auto Elytra", "Hold jump to take off with your elytra, and to open it again whenever you drop out of the glide. It can also put the elytra on when you press jump in the air.", Category.MOVEMENT);
        chestplate.visibleWhen(equip::get);
    }

    @Override
    protected void onEnable() {
        jumpWasDown = true;
        swapped = false;
        landed = 0;
    }

    @Override
    public void tick(Minecraft client) {
        var player = client.player;
        if (player == null || client.gameMode == null) {
            swapped = false;
            return;
        }
        boolean jump = client.options.keyJump.isDown();
        boolean pressed = jump && !jumpWasDown;
        jumpWasDown = jump;
        landed = player.onGround() ? landed + 1 : 0;
        if (!equip.get() || !player.isAlive() || player.isSpectator() || client.gui.screen() != null) return;
        var chest = player.getItemBySlot(EquipmentSlot.CHEST);
        if (!chest.has(DataComponents.GLIDER)) {
            swapped = false;
            // A second press in the air, as vanilla asks for; the jump itself was made on the ground.
            if (!pressed || player.onGround() || player.isInLiquid() || player.onClimbable() || player.isPassenger()
                    || player.getAbilities().mayfly) return;
            int elytra = InventoryUtils.findInventory(player.getInventory(), stack -> stack.has(DataComponents.GLIDER)
                    && (!stack.isDamageableItem() || stack.getMaxDamage() - stack.getDamageValue() > 1));
            if (elytra >= 0) swapped = InventoryUtils.swapArmor(client, elytra, CHEST_MENU_SLOT);
        } else if (swapped && chestplate.get() && landed >= LANDED_TICKS) {
            int plate = bestPlate(player.getInventory());
            if (plate < 0 || InventoryUtils.swapArmor(client, plate, CHEST_MENU_SLOT)) swapped = false;
        }
    }

    private static int bestPlate(Inventory inventory) {
        int best = -1;
        double most = 0;
        for (int slot = 0; slot < inventory.getNonEquipmentItems().size(); slot++) {
            var stack = inventory.getItem(slot);
            var equippable = stack.get(DataComponents.EQUIPPABLE);
            if (equippable == null || equippable.slot() != EquipmentSlot.CHEST || stack.has(DataComponents.GLIDER)) continue;
            double[] armor = {0};
            stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).forEach(EquipmentSlot.CHEST,
                    (attribute, modifier) -> armor[0] += modifier.amount());
            double value = armor[0] + (stack.isEnchanted() ? 0.5 : 0);
            if (value > most) {
                most = value;
                best = slot;
            }
        }
        return best;
    }

    public Input prepareInput(Minecraft client, Input input) {
        var player = client.player;
        if (!isEnabled() || !input.jump() || !((LocalPlayerInputAccess) player).saturn$lastSentInput().jump()) {
            return input;
        }
        boolean canTakeOff = !player.onGround() && !player.isFallFlying() && !player.isPassenger()
                && !player.getAbilities().flying && !player.getAbilities().mayfly
                && !player.onClimbable() && !player.isInLiquid() && !player.hasEffect(MobEffects.LEVITATION)
                && EquipmentSlot.VALUES.stream().anyMatch(slot -> LivingEntity.canGlideUsing(player.getItemBySlot(slot), slot));
        if (!canTakeOff) {
            return input;
        }
        return new Input(input.forward(), input.backward(), input.left(), input.right(),
                false, input.shift(), input.sprint());
    }

    @EventHandler(priority = 60)
    private void onInput(InputEvent event) {
        event.input(prepareInput(event.client(), event.input()));
    }
}
