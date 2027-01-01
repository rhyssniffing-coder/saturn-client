package dev.saturnclient.mixin;

import dev.saturnclient.utils.network.GameConnection;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.TickBoundaryEvent;
import dev.saturnclient.systems.modules.combat.FakeLagModule;
import dev.saturnclient.systems.modules.movement.ElytraBoostModule;
import dev.saturnclient.systems.modules.movement.speed.SpeedModule;

import net.minecraft.network.Connection;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import io.netty.channel.ChannelFutureListener;

@Mixin(Connection.class)
public abstract class ConnectionRotationMixin {
    @Inject(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;Z)V", at = @At("RETURN"))
    private void saturn$recordRotation(Packet<?> packet, ChannelFutureListener listener, boolean flush, CallbackInfo ci) {
        if (!GameConnection.activeOnClientThread((Connection) (Object) this)) {
            return;
        }
        SaturnClient.MODULES.get(ElytraBoostModule.class).sent(packet);
        if (packet instanceof ServerboundMovePlayerPacket || packet instanceof ServerboundClientTickEndPacket) {
            SaturnClient.EVENTS.post(new TickBoundaryEvent());
        }
        if (packet instanceof ServerboundMovePlayerPacket movement && movement.hasPosition()
                && !SaturnClient.MODULES.get(FakeLagModule.class).isQueued(packet)) {
            SaturnClient.MODULES.get(SpeedModule.class).sentPosition();
        }
        if (packet instanceof ServerboundMovePlayerPacket) SaturnClient.ROTATIONS.movementSent();
        if (packet instanceof ServerboundClientTickEndPacket) SaturnClient.ROTATIONS.tickEndSent();
        if (packet instanceof ServerboundMovePlayerPacket movement && movement.hasRotation()) {
            SaturnClient.ROTATIONS.recordMovementPacket(movement.getYRot(0), movement.getXRot(0));
        }
    }
}
