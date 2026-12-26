package dev.saturnclient.systems.modules.combat;

import net.minecraft.world.item.Items;

public final class KeyWindModule extends KeyThrowModule {
    public KeyWindModule() {
        super("Key Wind", "Switches to a wind charge, throws it where you look, then switches back.", Items.WIND_CHARGE);
    }
}
