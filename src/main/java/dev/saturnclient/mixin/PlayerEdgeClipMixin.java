package dev.saturnclient.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;

import net.minecraft.world.entity.player.Player;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Lets SafeWalk activate vanilla's ledge clip (the guard that normally requires
 * sneaking) without holding shift. Vanilla keeps full control of the clamp math,
 * so movement stays server-consistent.
 */
@Mixin(Player.class)
public abstract class PlayerEdgeClipMixin {
    @ModifyExpressionValue(method = "maybeBackOffFromEdge",
            at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;isStayingOnGroundSurface()Z"))
    private boolean saturn$safeWalkEdgeClip(boolean original) {
        return original || dev.saturnclient.systems.modules.movement.SafeWalkModule.edgeClipRequested()
                || dev.saturnclient.systems.modules.movement.ScaffoldModule.edgeClipRequested();
    }
}
