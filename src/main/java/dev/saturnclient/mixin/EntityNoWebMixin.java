package dev.saturnclient.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;

import dev.saturnclient.systems.modules.movement.NoWebModule;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import org.spongepowered.asm.mixin.Mixin;

/**
 * Swaps the slow-block multiplier the local player receives from cobwebs (and,
 * opt-in, other slow blocks) for a neutral one. The vanilla call still runs, so
 * its fall-distance reset - the fall-damage save - is preserved.
 */
@Mixin(Entity.class)
public abstract class EntityNoWebMixin {
    @WrapMethod(method = "makeStuckInBlock")
    private void saturn$noWeb(BlockState state, Vec3 multiplier, Operation<Void> original) {
        if ((Object) this != Minecraft.getInstance().player) {
            original.call(state, multiplier);
            return;
        }
        Vec3 effective = NoWebModule.effectiveMultiplier(state, multiplier);
        if (effective == null) {
            original.call(state, multiplier);
            return;
        }
        original.call(state, effective);
    }
}
