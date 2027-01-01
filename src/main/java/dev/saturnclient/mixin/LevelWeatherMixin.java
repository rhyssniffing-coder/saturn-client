package dev.saturnclient.mixin;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.systems.modules.render.WeatherModule;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Level.class)
public abstract class LevelWeatherMixin {
    @Shadow
    protected float rainLevel;

    @Shadow
    public abstract boolean canHaveWeather();

    @Inject(method = "getRainLevel", at = @At("RETURN"), cancellable = true)
    private void saturn$rain(float partialTick, CallbackInfoReturnable<Float> cir) {
        var module = saturn$module();
        if (module != null) cir.setReturnValue(module.rain(cir.getReturnValueF()));
    }

    /** Vanilla multiplies thunder by the rain it is given, so this replaces the finished value. */
    @Inject(method = "getThunderLevel", at = @At("RETURN"), cancellable = true)
    private void saturn$thunder(float partialTick, CallbackInfoReturnable<Float> cir) {
        var module = saturn$module();
        if (module != null) cir.setReturnValue(module.thunder(cir.getReturnValueF()));
    }

    /** Riptide, fire and fishing ask this; they must keep seeing what the server sees. */
    @Inject(method = "isRaining", at = @At("HEAD"), cancellable = true)
    private void saturn$realRain(CallbackInfoReturnable<Boolean> cir) {
        if (saturn$module() != null) cir.setReturnValue(canHaveWeather() && rainLevel > 0.2f);
    }

    private WeatherModule saturn$module() {
        if (!((Object) this instanceof ClientLevel)) return null; // the single player server runs in the same game
        var module = SaturnClient.MODULES.get(WeatherModule.class);
        return module != null && module.isEnabled() && canHaveWeather() ? module : null;
    }
}
