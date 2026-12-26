package dev.saturnclient.systems.modules.render;

import com.mojang.math.Axis;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import com.mojang.blaze3d.vertex.PoseStack;

import java.util.Locale;

public final class HandViewModule extends Module {
    private static final float PIVOT_X = 0.56f;
    private static final float PIVOT_Y = -0.52f;
    private static final float PIVOT_Z = -0.72f;
    private static final float DEPTH = 0.45f;
    private static final float LIFT = 0.5f;
    private final IntSetting size = addSetting(new IntSetting("Size", 100, 50, 150) {
        @Override
        protected String formatValue(int value) {
            return value + "%";
        }
    });
    private final IntSetting x = addSetting(offset("X"));
    private final IntSetting y = addSetting(offset("Y"));
    private final IntSetting z = addSetting(offset("Z"));
    private final IntSetting rotationX = addSetting(angle("Rotation X"));
    private final IntSetting rotationY = addSetting(angle("Rotation Y"));
    private final IntSetting rotationZ = addSetting(angle("Rotation Z"));

    public HandViewModule() {
        super("Hand View", "Moves, scales and rotates the items in your hands.", Category.RENDER);
    }

    private static IntSetting offset(String name) {
        return new IntSetting(name, 0, -100, 100) {
            @Override
            protected String formatValue(int value) {
                return String.format(Locale.ROOT, "%.2f", value / 100f);
            }
        };
    }

    private static IntSetting angle(String name) {
        return new IntSetting(name, 0, -180, 180) {
            @Override
            protected String formatValue(int value) {
                return value + "\u00b0";
            }
        };
    }

    public void transform(PoseStack pose, boolean left) {
        if (!isEnabled()) return;
        float scale = size.get() / 100f;
        pose.translate((left ? -x.get() : x.get()) / 100f, y.get() / 100f + Math.max(0, 1 - scale) * LIFT, z.get() / 100f + (scale - 1) * DEPTH);
        boolean rotated = rotationX.get() != 0 || rotationY.get() != 0 || rotationZ.get() != 0;
        if (scale == 1 && !rotated) return;
        pose.translate(0, PIVOT_Y, PIVOT_Z);
        if (rotated) {
            int side = left ? -1 : 1;
            pose.translate(side * PIVOT_X, 0, 0);
            pose.rotateDegrees(Axis.XP, rotationX.get());
            pose.rotateDegrees(Axis.YP, side * rotationY.get());
            pose.rotateDegrees(Axis.ZP, side * rotationZ.get());
            pose.translate(-side * PIVOT_X, 0, 0);
        }
        pose.scale(scale, scale, scale);
        pose.translate(0, -PIVOT_Y, -PIVOT_Z);
    }
}
