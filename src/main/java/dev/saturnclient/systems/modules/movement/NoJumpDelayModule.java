package dev.saturnclient.systems.modules.movement;

import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

public final class NoJumpDelayModule extends Module {
    public NoJumpDelayModule() {
        super("No Jump Delay", "Removes the delay before jumping again after landing.", Category.MOVEMENT);
    }
}
