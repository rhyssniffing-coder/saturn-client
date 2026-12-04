package dev.saturnclient.systems.modules.render;

import dev.saturnclient.renderer.CapeTexture;
import dev.saturnclient.renderer.ThemeColors;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.ModeSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerSkin;

import java.util.Locale;

public final class CapeModule extends Module {
    private static final Identifier VANILLA_ELYTRA = Identifier.withDefaultNamespace("textures/entity/equipment/wings/elytra.png");
    private static final ClientAsset.Texture DEFAULT_ELYTRA = new ClientAsset.ResourceTexture(VANILLA_ELYTRA, VANILLA_ELYTRA);

    private static final int CLIP_COLUMNS = 11;
    private static final int CLIP_FRAMES = 44;
    private static final long CLIP_FRAME_NANOS = 50_000_000L;
    private final ModeSetting mode = addSetting(new ModeSetting("Mode", "Saturn Client", "Saturn Client", "Hypergamy", "Job Application", "Bojack"));
    private final BooleanSetting physics = addSetting(new BooleanSetting("Physics", false));
    private final IntSetting quality = addSetting(new IntSetting("Quality", 8, 4, 32) {
        @Override
        protected String formatValue(int value) {
            return value + "x";
        }
    });

    public CapeModule() {
        super("Cape", "Renders a Saturn Client cape or a custom image cape.", Category.RENDER);
        quality.visibleWhen(physics::get);
    }

    public boolean physics() {
        return physics.get();
    }

    public int quality() {
        return quality.get();
    }

    public void apply(AvatarRenderState state) {
        PlayerSkin skin = state.skin;
        ClientAsset.Texture elytra = skin.elytra();
        if (elytra == null) {
            elytra = state.showCape && skin.cape() != null ? skin.cape() : DEFAULT_ELYTRA;
        }
        ClientAsset.Texture cape = mode.get().equals("Saturn Client") ? CapeTexture.texture(ThemeColors.theme())
                : mode.get().equals("Bojack") ? CapeTexture.clip("bojack", CLIP_COLUMNS, CLIP_FRAMES, CLIP_FRAME_NANOS)
                : CapeTexture.image(mode.get().toLowerCase(Locale.ROOT).replace(' ', '_'));
        state.skin = new PlayerSkin(skin.body(), cape, elytra, skin.model(), skin.secure());
        state.showCape = true;
    }

    private ClientAsset.Texture currentCape() {
        return mode.get().equals("Saturn Client") ? CapeTexture.texture(ThemeColors.theme())
                : mode.get().equals("Bojack") ? CapeTexture.clip("bojack", CLIP_COLUMNS, CLIP_FRAMES, CLIP_FRAME_NANOS)
                : CapeTexture.image(mode.get().toLowerCase(Locale.ROOT).replace(' ', '_'));
    }

    public Identifier previewTexture() {
        return currentCape().texturePath();
    }

    public String capeName() {
        return mode.get();
    }

    public void cycleCosmetic() {
        if (!isEnabled()) {
            setEnabled(true);
            return;
        }
        var choices = mode.choices();
        int index = choices.indexOf(mode.get());
        if (index < 0 || index >= choices.size() - 1) {
            mode.selectChoice(choices.getFirst());
            setEnabled(false);
        } else {
            mode.selectChoice(choices.get(index + 1));
        }
    }
}
