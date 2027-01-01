package dev.saturnclient.systems.modules.render.esp;

import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.LivingEntity;
import java.util.List;
import java.util.ArrayList;
import dev.saturnclient.SaturnClient;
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
    private static final int FRIEND_COLOR = 0xFF66D98A;
    private static final int ENEMY_COLOR = 0xFFFF5C5C;
    private static final int HOSTILE_COLOR = 0xFFFF9A4D;
    private static final int ANIMAL_COLOR = 0xFFB8E986;

    private final ModeSetting preset = addSetting(new ModeSetting("Preset", "Custom", "Custom", "Minimal", "Tactical", "Chaotic"));
    private final ModeSetting mode = addSetting(new ModeSetting("Mode", "2D", "2D", "Glow", "Box"));
    private final BooleanSetting self = addSetting(new BooleanSetting("Show self", false));
    private final BooleanSetting invisible = addSetting(new BooleanSetting("Invisible players", true));
    private final BooleanSetting friendColors = addSetting(new BooleanSetting("Friend colors", true));
    private final BooleanSetting enemyColors = addSetting(new BooleanSetting("Enemy colors", false));
    private final BooleanSetting hostile = addSetting(new BooleanSetting("Hostile mobs", false));
    private final BooleanSetting animals = addSetting(new BooleanSetting("Animals", false));
    private final TwoDEsp twoDimensional = new TwoDEsp(this);
    private final GlowEsp glow = new GlowEsp(this);
    private final BoxEsp box = new BoxEsp(this);
    private EspMode active;

    public EspModule() {
        super("ESP", "Highlights players, and mobs if you like, through walls as 2D boxes, a glow outline or 3D boxes.", Category.RENDER);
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
        preset.onChanged(ignored -> applyPreset());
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

    public String preset() {
        return preset.get();
    }

    public int color() {
        return ThemeColors.primary();
    }

    public int color(Entity entity) {
        if (entity instanceof Player player) {
            if (friendColors.get() && SaturnClient.FRIENDS.isFriend(player)) {
                return FRIEND_COLOR;
            }
            if (enemyColors.get() && player != Minecraft.getInstance().player) {
                return ENEMY_COLOR;
            }
        }
        if (entity instanceof Mob) return entity instanceof Enemy ? HOSTILE_COLOR : ANIMAL_COLOR;
        return color();
    }

    /** Everybody who gets highlighted right now. */
    public List<LivingEntity> shown(Minecraft client) {
        var shown = new ArrayList<LivingEntity>();
        for (var player : client.level.players()) if (shouldRender(player)) shown.add(player);
        if (hostile.get() || animals.get()) {
            for (var entity : client.level.entitiesForRendering()) {
                if (entity instanceof Mob mob && shouldRender(mob)) shown.add(mob);
            }
        }
        return shown;
    }

    public TwoDEsp boxes() {
        return twoDimensional;
    }

    public GlowEsp glow() {
        return glow;
    }

    public boolean shouldRender(Entity entity) {
        var client = Minecraft.getInstance();
        if (entity instanceof Mob) return (invisible.get() || !entity.isInvisible()) && Targets.mob(client, entity, hostile.get(), animals.get());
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

    private void applyPreset() {
        switch (preset.get()) {
            case "Minimal" -> {
                mode.selectChoice("2D");
                friendColors.setValue(true);
                enemyColors.setValue(false);
                twoDimensional.applyPreset(1, 0, true);
                glow.applyPreset(6, 60, 1, 0, false);
                box.applyPreset(8, false);
            }
            case "Tactical" -> {
                mode.selectChoice("2D");
                friendColors.setValue(true);
                enemyColors.setValue(true);
                twoDimensional.applyPreset(1, 12, true);
                glow.applyPreset(8, 100, 1, 10, true);
                box.applyPreset(18, true);
            }
            case "Chaotic" -> {
                mode.selectChoice("Glow");
                friendColors.setValue(true);
                enemyColors.setValue(true);
                twoDimensional.applyPreset(2, 30, true);
                glow.applyPreset(10, 180, 2, 35, true);
                box.applyPreset(35, true);
            }
            default -> {
            }
        }
        changeMode();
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
