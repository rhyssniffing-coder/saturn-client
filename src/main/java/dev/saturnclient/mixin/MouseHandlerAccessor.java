package dev.saturnclient.mixin;

import net.minecraft.client.MouseHandler;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin(MouseHandler.class)
public interface MouseHandlerAccessor {
    @Accessor("xpos")
    void saturn$setXpos(double xpos);

    @Accessor("xpos")
    double saturn$xpos();

    @Accessor("ypos")
    double saturn$ypos();

    @Accessor("ypos")
    void saturn$setYpos(double ypos);
}
