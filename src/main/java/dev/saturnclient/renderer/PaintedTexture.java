package dev.saturnclient.renderer;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuSampler;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.ExternalTextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;

import java.util.HashMap;
import java.util.Map;

/** A texture Saturn paints itself: change {@link #pixels()}, then {@link #upload()}. It outlives resource reloads. */
public final class PaintedTexture {
    private static final Map<Identifier, PaintedTexture> ALL = new HashMap<>();

    private final NativeImage pixels;
    private final TextureResources texture;

    private PaintedTexture(Identifier id, NativeImage pixels, GpuSampler sampler) {
        this.pixels = pixels;
        texture = TextureResources.from2dImage(id::toString, pixels, sampler);
    }

    /** Takes over {@code pixels}, which are freed again by {@link #release}. */
    public static PaintedTexture register(Identifier id, NativeImage pixels, FilterMode filter) {
        release(id);
        var made = new PaintedTexture(id, pixels, RenderSystem.getSamplerCache().getClampToEdge(filter));
        ALL.put(id, made);
        Minecraft.getInstance().getTextureManager().registerProvider(id, new ExternalTextureProvider(made.texture));
        return made;
    }

    public static void release(Identifier id) {
        PaintedTexture old = ALL.remove(id);
        if (old == null) return;
        Minecraft.getInstance().getTextureManager().release(id);
        old.texture.close();
        old.pixels.close();
    }

    public NativeImage pixels() {
        return pixels;
    }

    public void upload() {
        pixels.writeToGpuTexture(RenderSystem.getDevice().createCommandEncoder(), texture.texture());
    }
}
