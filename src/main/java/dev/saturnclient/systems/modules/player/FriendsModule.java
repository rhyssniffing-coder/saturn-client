package dev.saturnclient.systems.modules.player;

import com.mojang.blaze3d.platform.InputConstants;
import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.BindSetting;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.client.ClickGuiModule;
import dev.saturnclient.systems.modules.render.DynamicIslandModule;
import dev.saturnclient.utils.combat.TargetFinder;
import dev.saturnclient.utils.player.Gameplay;

import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import org.lwjgl.sdl.SDLMouse;

public final class FriendsModule extends Module {
    private final BindSetting friendKey = addSetting(new FriendKeySetting());
    private final BooleanSetting notify = addSetting(new BooleanSetting("Notify", true));
    private final ModeSetting mode = addSetting(new ModeSetting("Mode", "Crosshair", "Crosshair", "Nearest"));
    private final BooleanSetting middleClick = addSetting(new BooleanSetting("Middle click", true));
    private boolean keyDown;
    private boolean middleDown;

    public FriendsModule() {
        super("Friends", "Adds or removes the player you are looking at as a friend, with a key or the middle mouse button.", Category.PLAYER);
        setEnabled(true);
    }

    @Override
    public void tick(Minecraft client) {
        boolean down = friendKey.isDown();
        boolean pressed = down && !keyDown;
        keyDown = down;
        boolean middle = middleClick.get()
                && (SDLMouse.SDL_GetMouseState(null, null) & (1 << (SDLMouse.SDL_BUTTON_MIDDLE - 1))) != 0;
        boolean clicked = middle && !middleDown;
        middleDown = middle;
        if (!pressed && !clicked || !Gameplay.focused(client) || client.player == null || client.level == null) return;
        ClickGuiModule gui = SaturnClient.MODULES.get(ClickGuiModule.class);
        if (gui.isBinding() || gui.isTyping()) return;

        Player target = client.crosshairPickEntity instanceof Player crosshair && valid(client, crosshair)
                ? crosshair
                : pressed && mode.get().equals("Nearest") ? nearest(client) : null;
        if (target == null) return;

        boolean added = SaturnClient.FRIENDS.toggle(target);
        if (notify.get()) {
            SaturnClient.MODULES.get(DynamicIslandModule.class).friend(target.getGameProfile().name(), added);
        }
    }

    @Override
    protected void onEnable() {
        keyDown = true;
        middleDown = true;
    }

    private static Player nearest(Minecraft client) {
        var eyes = client.player.getEyePosition();
        Player nearest = null;
        double nearestDistance = Double.POSITIVE_INFINITY;
        for (Player target : client.level.players()) {
            if (!valid(client, target)) continue;
            double distance = TargetFinder.hitboxDistanceSqr(eyes, target);
            if (distance < nearestDistance) {
                nearest = target;
                nearestDistance = distance;
            }
        }
        return nearest;
    }

    private static boolean valid(Minecraft client, Player target) {
        return target != client.player && target.level() == client.level && target.isAlive()
                && !target.isRemoved() && !target.isSpectator() && target.isPickable();
    }

    private static final class FriendKeySetting extends BindSetting {
        private FriendKeySetting() {
            defaultTo(InputConstants.KEY_G);
            bind(InputConstants.KEY_G);
        }

        @Override
        public String name() {
            return "Friend key";
        }
    }
}
