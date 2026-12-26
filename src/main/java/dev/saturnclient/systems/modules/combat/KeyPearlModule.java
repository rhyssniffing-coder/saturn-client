package dev.saturnclient.systems.modules.combat;

import net.minecraft.world.item.Items;

public final class KeyPearlModule extends KeyThrowModule {
    public KeyPearlModule() {
        super("Key Pearl", "Switches to an ender pearl, throws it where you look, then switches back.", Items.ENDER_PEARL);
    }
}
