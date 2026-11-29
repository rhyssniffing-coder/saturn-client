package dev.saturnclient.systems.modules.render.esp;

import dev.saturnclient.systems.modules.client.StreamProofModule;
import dev.saturnclient.systems.modules.render.PostProcessingModule;
import dev.saturnclient.utils.combat.Targets;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.OverlayRenderEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.renderer.ThemeColors;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.render.esp.mode.BoxEsp;
import dev.saturnclient.systems.modules.render.esp.mode.EspMode;
import dev.saturnclient.systems.modules.render.esp.mode.GlowEsp;
import dev.saturnclient.systems.modules.render.esp.mode.TwoDEsp;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.SubmitNodeCollector;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;

public final class EspModule extends Module {
    private final ModeSetting mode = addSetting(new ModeSetting("Mode", "2D", "2D", "Glow", "Box"));
    private final BooleanSetting self = addSetting(new BooleanSetting("Show self", false));
    private final BooleanSetting invisible = addSetting(new BooleanSetting("Invisible players", true));
    private final TwoDEsp twoDimensional = new TwoDEsp(this);
    private final GlowEsp glow = new GlowEsp(this);
    private final BoxEsp box = new BoxEsp(this);
    private EspMode active;

    public EspModule() {
        super("ESP", "Highlights players and entities through walls with configurable styles.", Category.RENDER);
        for (var setting : twoDimensional.settings()) {
            addSetting(setting);
        }
        for (var setting : glow.settings()) {
            addSetting(setting);
        }
        for (var setting : box.settings()) {
            addSetting(setting);
        }
        mode.onChanged(ignored -> changeMode());
    }

    public boolean selected(EspMode candidate) {
        return mode.get().equals(candidate.name());
    }

    public boolean glowSelected() {
        return selected(glow);
    }

    public boolean glowActive() {
        return isEnabled() && active == glow && PostProcessingModule.active() && !StreamProofModule.hideEsp();
    }

    public int color() {
        return ThemeColors.primary();
    }

    public TwoDEsp boxes() {
        return twoDimensional;
    }

    public GlowEsp glow() {
        return glow;
    }

    public boolean shouldRender(Entity entity) {
        var client = Minecraft.getInstance();
        if (!(entity instanceof Player player) || client.player == null || client.level == null
                || !player.isAlive() || player.isSpectator() || player.level() != client.level
                || player.isInvisible() && !invisible.get() || Targets.bot(player)) {
            return false;
        }
        if (player == client.player && !self.get()
                || player == client.getCameraEntity() && client.options.getCameraType().isFirstPerson()) {
            return false;
        }
        return true;
    }

    private void changeMode() {
        if (!isEnabled()) {
            return;
        }
        EspMode next = glowSelected() ? glow : selected(box) ? box : twoDimensional;
        if (active == next) {
            return;
        }
        if (active != null) {
            active.disable();
        }
        active = next;
        active.enable();
    }

    @Override
    protected void onEnable() {
        changeMode();
    }

    @Override
    protected void onDisable() {
        if (active != null) {
            active.disable();
        }
        active = null;
    }

    public void submitWorld(PoseStack pose, LevelRenderState state, SubmitNodeCollector collector) {
        var client = Minecraft.getInstance();
        if (!StreamProofModule.hideEsp() && active == box && client.player != null && client.level != null
                && !client.gui.hud.isHidden() && !state.cameraRenderState.isPanoramicMode) {
            box.submit(client, pose, state, collector);
        }
    }

    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if (!StreamProofModule.hideEsp() && active != null && client.player != null && client.level != null
                && !client.gui.hud.isHidden()) {
            active.render(client, graphics);
        }
    }

    @EventHandler(priority = 20)
    private void onOverlayRender(OverlayRenderEvent event) {
        render(event.client(), event.graphics());
    }
}
