package dev.saturnclient.systems.modules.player;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.InteractionEvent;
import dev.saturnclient.events.TargetRefreshEvent;
import dev.saturnclient.settings.StepSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.player.Gameplay;
import dev.saturnclient.utils.rotation.MoveFixSettings;
import dev.saturnclient.utils.rotation.Rotation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.EntityHitResult;

public final class SpinbotModule extends Module {
    private final StepSetting speed = addSetting(new StepSetting("Speed", 90, 45, 90, 180));
    private final MoveFixSettings correction = new MoveFixSettings(this::addSetting, () -> true);
    private LocalPlayer spinningPlayer;
    private float yawOffset;

    public SpinbotModule() {
        super("Spin Bot", "Spins your character looking down, as others see it, while your own view and movement stay normal.", Category.PLAYER);
    }

    @Override
    public void tick(Minecraft client) {
        var player = client.player;
        if (!Gameplay.canAct(client)) {
            return;
        }

        if (spinningPlayer != player) {
            spinningPlayer = player;
            yawOffset = 0;
        }
        yawOffset = Mth.wrapDegrees(yawOffset + speed.get());
        var rotation = new Rotation(Mth.wrapDegrees(player.getYRot() + yawOffset), 90);
        SaturnClient.ROTATIONS.requestSilent(rotation, 180, -1, correction.get());
    }

    public void beforeInteraction(Minecraft client) {
        if (isEnabled() && client.player != null && client.level != null && !SaturnClient.ROTATIONS.hasHigherPriority(-1)) {
            SaturnClient.ROTATIONS.holdLocalRotation(client, correction.get());
        }
    }

    public void refreshLocalTarget(Minecraft client) {
        if (!isEnabled() || client.player == null || client.level == null || SaturnClient.ROTATIONS.hasHigherPriority(-1)) {
            return;
        }
        client.hitResult = client.player.raycastHitResult(1, client.player);
        client.crosshairPickEntity = client.hitResult instanceof EntityHitResult hit ? hit.getEntity() : null;
    }

    @Override
    protected void onDisable() {
        spinningPlayer = null;
        SaturnClient.ROTATIONS.clear();
    }

    @EventHandler(priority = 10)
    private void onInteraction(InteractionEvent event) {
        beforeInteraction(event.client());
    }

    @EventHandler(priority = 10)
    private void onTargetRefresh(TargetRefreshEvent event) {
        refreshLocalTarget(event.client());
    }
}
