package dev.saturnclient.systems.modules.movement;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;

import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * Removes the cobweb movement penalty. Vanilla applies the slow through
 * makeStuckInBlock, which also resets fall distance every tick — the web's
 * fall-damage save. The wrapper replaces the slow multiplier but still lets
 * that reset run, so webs keep saving you from fall damage.
 */
public final class NoWebModule extends Module {
    private static final Vec3 FULL_SPEED = new Vec3(1.0, 1.0, 1.0);

    /** When enabled, every slow block (berry bushes, honey, powder snow) is neutralized. */
    private final BooleanSetting allSlowBlocks = addSetting(new BooleanSetting("All Slow Blocks", false));
    /** Keeps the vertical web multiplier: webs stop fall damage but never trap you. */
    private final BooleanSetting keepFall = addSetting(new BooleanSetting("Keep Fall", false));

    public NoWebModule() {
        super("No Web", "Stops cobwebs from slowing you down, while they still save you from falls.", Category.MOVEMENT);
    }

    /**
     * Called from EntityNoWebMixin. Returns null to leave vanilla alone, or the
     * replacement multiplier (1 = full speed for that axis).
     */
    public static Vec3 effectiveMultiplier(BlockState state, Vec3 vanilla) {
        NoWebModule module = SaturnClient.MODULES.get(NoWebModule.class);
        if (module == null || !module.isEnabled()) return null;
        if (state.is(Blocks.COBWEB)) {
            return module.keepFall.get() ? new Vec3(1.0, vanilla.y, 1.0) : FULL_SPEED;
        }
        return module.allSlowBlocks.get() ? FULL_SPEED : null;
    }
}
