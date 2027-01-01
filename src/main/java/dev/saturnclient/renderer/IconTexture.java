package dev.saturnclient.renderer;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.FilterMode;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.MipmapGenerator;
import net.minecraft.client.renderer.texture.MipmapStrategy;
import net.minecraft.client.renderer.texture.TextureContents;
import net.minecraft.client.renderer.texture.TextureHandle;
import net.minecraft.client.renderer.texture.TextureProvider;
import net.minecraft.client.renderer.texture.TextureResources;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.resources.ResourceManager;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/** Loads icons with smaller copies of themselves, so they stay smooth when drawn small. */
final class IconTexture implements TextureProvider<TextureContents, TextureResources> {
    private static final IconTexture PROVIDER = new IconTexture();
    private static final Set<Identifier> REGISTERED = new HashSet<>();

    private IconTexture() {
    }

    static TextureHandle get(Identifier id) {
        var manager = Minecraft.getInstance().getTextureManager();
        if (REGISTERED.add(id)) manager.registerProvider(id, PROVIDER);
        return manager.getTexture(id);
    }

    static int mipLevels(int width, int height) {
        int divisibleSize = Math.min(Integer.lowestOneBit(width), Integer.lowestOneBit(height));
        return 1 + Integer.numberOfTrailingZeros(divisibleSize);
    }

    @Override
    public TextureContents prepareState(ResourceManager resources, Identifier id) throws IOException {
        return TextureContents.load(resources, id);
    }

    @Override
    public TextureContents missingState() {
        return TextureContents.createMissing();
    }

    @Override
    public TextureResources createTexture(TextureContents contents, Identifier id) {
        NativeImage image = contents.image();
        int levelCount = mipLevels(image.getWidth(), image.getHeight());
        NativeImage[] levels = MipmapGenerator.generateMipLevels(id, new NativeImage[]{image},
                levelCount - 1, MipmapStrategy.MEAN, 0, image.computeTransparency());
        try {
            var device = RenderSystem.getDevice();
            var texture = device.createTexture(id::toString, 5, GpuFormat.RGBA8_UNORM,
                    image.getWidth(), image.getHeight(), 1, levelCount);
            var encoder = device.createCommandEncoder();
            for (int level = 0; level < levels.length; level++) {
                levels[level].writeToGpuTexture(encoder, texture, level, 0, 0, 0);
            }
            return new TextureResources(texture, device.createTextureView(texture),
                    RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR, levelCount > 1));
        } finally {
            for (int level = 1; level < levels.length; level++) {
                levels[level].close();
            }
        }
    }

    @Override
    public void dumpContents(Identifier id, Path folder, TextureResources texture) {
        texture.dumpContents(id, folder);
    }

    @Override
    public void releaseTexture(TextureResources texture) {
        texture.close();
    }
}
