package dev.saturnclient.renderer;

import dev.saturnclient.SaturnClient;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.blaze3d.pipeline.RenderPipeline;
import com.mojang.blaze3d.vertex.VertexFormat;

import net.minecraft.client.gui.GuiPipeline;
import net.minecraft.resources.Identifier;

import java.util.Optional;

final class Pipelines {
    private static final Identifier GUI_SHADER = Identifier.withDefaultNamespace("core/gui");
    static final GuiPipeline GUI_FADE_MARKER = gui("gui_fade_marker",
            GUI_SHADER, GUI_SHADER,
            DefaultVertexFormat.POSITION_COLOR, GuiPipeline.DEFAULT);
    static final GuiPipeline GUI_BLUR_MARKER = gui("gui_blur_marker",
            GUI_SHADER, GUI_SHADER,
            DefaultVertexFormat.POSITION_COLOR, GuiPipeline.DEFAULT);
    static final GuiPipeline GUI_BACKDROP_MARKER = gui("gui_backdrop_marker",
            GUI_SHADER, GUI_SHADER,
            DefaultVertexFormat.POSITION_COLOR, GuiPipeline.DEFAULT);
    static final GuiPipeline GUI_FADE_OVERLAY = gui("gui_fade_overlay",
            Identifier.withDefaultNamespace("core/position_tex_color"), SaturnClient.id("core/gui_fade"),
            DefaultVertexFormat.POSITION_TEX_COLOR, GuiPipeline.TEXTURED);
    static final GuiPipeline SATURATED_BACKDROP = gui("saturated_backdrop",
            Identifier.withDefaultNamespace("core/position_tex_color"), SaturnClient.id("core/saturated_backdrop"),
            DefaultVertexFormat.POSITION_TEX_COLOR, GuiPipeline.TEXTURED);
    static final VertexFormat SDF_FORMAT = VertexFormat.builder(0)
            .addAttribute("Position", GpuFormat.RGB32_FLOAT)
            .addAttribute("Color", GpuFormat.RGBA8_UNORM)
            .addAttribute("UV0", GpuFormat.RG32_FLOAT)
            .addAttribute("UV3", GpuFormat.RG32_FLOAT)
            .addAttribute("UV1", GpuFormat.RG16_SINT)
            .addAttribute("UV2", GpuFormat.RG16_SINT).build();
    static final GuiPipeline SDF = gui("sdf", SaturnClient.id("core/sdf"), SaturnClient.id("core/sdf"), SDF_FORMAT, GuiPipeline.DEFAULT);
    static final GuiPipeline TEXT = gui("text", Identifier.withDefaultNamespace("core/position_tex_color"), SaturnClient.id("core/text"),
            DefaultVertexFormat.POSITION_TEX_COLOR, GuiPipeline.TEXTURED);
    static final GuiPipeline TEXT_SEMIBOLD = gui("text_semibold", Identifier.withDefaultNamespace("core/position_tex_color"),
            SaturnClient.id("core/text_semibold"), DefaultVertexFormat.POSITION_TEX_COLOR, GuiPipeline.TEXTURED);
    static final GuiPipeline ICON = gui("icon", Identifier.withDefaultNamespace("core/position_tex_color"),
            SaturnClient.id("core/icon"), DefaultVertexFormat.POSITION_TEX_COLOR, GuiPipeline.TEXTURED);
    static final GuiPipeline ROUNDED_BLUR = gui("rounded_blur", SaturnClient.id("core/rounded_blur"),
            SaturnClient.id("core/rounded_blur"), SDF_FORMAT, GuiPipeline.TEXTURED);
    static final GuiPipeline FROSTED_GLASS = gui("frosted_glass", SaturnClient.id("core/rounded_blur"),
            SaturnClient.id("core/frosted_glass"), SDF_FORMAT, GuiPipeline.TEXTURED);
    static final GuiPipeline LIQUID_GLASS = gui("liquid_glass", SaturnClient.id("core/rounded_blur"),
            SaturnClient.id("core/liquid_glass"), SDF_FORMAT, GuiPipeline.TEXTURED);
    static final GuiPipeline ROUNDED_TEXTURE = gui("rounded_texture", SaturnClient.id("core/rounded_texture"),
            SaturnClient.id("core/rounded_blur"), SDF_FORMAT, GuiPipeline.TEXTURED);
    static final GuiPipeline COLOR_FIELD = gui("color_field", SaturnClient.id("core/rounded_texture"),
            SaturnClient.id("core/color_field"), SDF_FORMAT, GuiPipeline.DEFAULT);
    static final GuiPipeline HUE_BAR = gui("hue_bar", SaturnClient.id("core/rounded_texture"),
            SaturnClient.id("core/hue_bar"), SDF_FORMAT, GuiPipeline.DEFAULT);

    static final GuiPipeline NEBULA = gui("nebula", SaturnClient.id("core/packed_scene"),
            SaturnClient.id("core/nebula"), SDF_FORMAT, GuiPipeline.DEFAULT);
    static final GuiPipeline PLANET = gui("planet", SaturnClient.id("core/packed_scene"),
            SaturnClient.id("core/planet"), SDF_FORMAT, GuiPipeline.DEFAULT);
    static final GuiPipeline SATURN = gui("saturn", SaturnClient.id("core/packed_scene"),
            SaturnClient.id("core/saturn"), SDF_FORMAT, GuiPipeline.DEFAULT);
    static final GuiPipeline THEME_SCENE = gui("theme_scene", SaturnClient.id("core/packed_scene"),
            SaturnClient.id("core/theme_scene"), SDF_FORMAT, GuiPipeline.DEFAULT);

    private static GuiPipeline gui(String name, Identifier vertex, Identifier fragment, VertexFormat format, GuiPipeline like) {
        return GuiPipeline.of(() -> {
            RenderPipeline base = like.pipeline();
            var builder = RenderPipeline.builder().withLocation(SaturnClient.id("pipeline/" + name))
                    .withVertexShader(vertex)
                    .withFragmentShader(fragment).withVertexBinding(0, format)
                    .withPrimitiveTopology(PrimitiveTopology.QUADS).withCull(false)
                    .withDepthStencilState(Optional.ofNullable(base.getDepthStencilState()))
                    .withColorTargetState(base.getColorTargetStates().getFirst());
            for (var layout : base.getBindGroupLayouts()) {
                builder.withBindGroupLayout(layout);
            }
            return builder.build();
        });
    }

    private Pipelines() {
    }
}
