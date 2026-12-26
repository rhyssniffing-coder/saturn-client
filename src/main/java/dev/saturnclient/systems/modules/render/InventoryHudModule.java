package dev.saturnclient.systems.modules.render;

import dev.saturnclient.renderer.FrameClock;
import dev.saturnclient.renderer.HudPopAnimation;
import dev.saturnclient.renderer.HudStyle;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;
import dev.saturnclient.renderer.SpringAnimation;
import dev.saturnclient.renderer.PixelSnap;
import dev.saturnclient.renderer.TextRenderer;
import dev.saturnclient.systems.hud.PlacedHudElement;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.hud.HudPlacement;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;


public final class InventoryHudModule extends Module implements PlacedHudElement {
    private static final int COLUMNS = 9;
    private static final int ROWS = 3;
    private static final float SLOT = 21;
    private static final float ITEM_SIZE = 16;
    private static final float SLOT_GAP = 2;
    private static final float HEIGHT = ROWS * SLOT + (ROWS - 1) * SLOT_GAP;
    private static final float LEAN = HudStyle.lean(HEIGHT);
    /** The block in front of the slots, with the number of free ones. */
    private static final float COUNT_WIDTH = 40;
    private static final float WIDTH = COUNT_WIDTH + SLOT_GAP + COLUMNS * (SLOT + SLOT_GAP) - SLOT_GAP + LEAN;
    private static final float COUNT_SIZE = 22;
    private static final float LABEL_SIZE = 8;
    private static final float RADIUS = HudStyle.RADIUS;
    private final HudPlacement placement = new HudPlacement(1, 0.2f, false).withCenterSnap();
    private final SpringAnimation visibility = new SpringAnimation();
    private final FrameClock clock = new FrameClock();

    public InventoryHudModule() {
        super("Inventory HUD", "Shows your inventory contents on the HUD.", Category.RENDER);
    }

    @Override
    public void render(Minecraft client, GuiGraphicsExtractor graphics) {
        if ((!isEnabled() && visibility.value() == 0) || client.player == null || client.level == null || client.gui.hud.isHidden()) {
            hide();
            return;
        }
        if (!HudPlacement.canDrag(client) || !isEnabled()) stopDragging();
        float delta = clock.nextDelta();
        float reveal = Math.clamp(visibility.update(isEnabled() ? 1 : 0, 20, 0.85f, delta), 0, 1);
        if (!isEnabled() && reveal <= 0.001f) {
            hide();
            return;
        }
        var inventory = client.player.getInventory();
        var pose = graphics.pose();
        pose.pushMatrix();
        float scale = placement.renderScale(client);
        pose.scale(scale);
        try {
            placement.updateAnchored(client, WIDTH, HEIGHT, HEIGHT);
            float x = placement.x();
            float y = placement.y();
            HudPopAnimation.pop(pose, reveal, x, y, WIDTH, HEIGHT, placement.touchedEdges());
            try (var renderer = new Renderer2D(graphics, TextRenderer.Font.HITMARKER)) {
                renderer.opacity(reveal);
                int free = 0;
                for (int i = 0; i < COLUMNS * ROWS; i++) if (inventory.getItem(COLUMNS + i).isEmpty()) free++;
                HudStyle.slab(renderer, x + 1.5f, y + 1.5f, WIDTH, HEIGHT, 0x58000000);
                int accent = free == 0 ? SaturnStyle.danger() : SaturnStyle.accent();
                HudStyle.slab(renderer, x, y, COUNT_WIDTH + LEAN, HEIGHT, accent);
                String count = Integer.toString(free);
                renderer.text.centeredInBox(count, x, y + 10, COUNT_WIDTH + LEAN, 28, COUNT_SIZE, HudStyle.on(accent));
                renderer.text.withFont(TextRenderer.Font.INTER_SEMIBOLD).centeredInBox("FREE", x - 3, y + 38, COUNT_WIDTH + LEAN, 12,
                        LABEL_SIZE, HudStyle.on(accent));
                // One leaning board of slots: every row starts a little further left than the one above it.
                for (int i = 0; i < COLUMNS * ROWS; i++) {
                    boolean empty = inventory.getItem(COLUMNS + i).isEmpty();
                    float slotX = slotX(x, i) - HudStyle.lean(SLOT) / 2;
                    HudStyle.slab(renderer, slotX, slotY(y, i), SLOT + HudStyle.lean(SLOT), SLOT,
                            SaturnStyle.alpha(HudStyle.base(), empty ? 0x90 : 0xE0));
                    if (!empty) {
                        HudStyle.slab(renderer, slotX, slotY(y, i) + SLOT - 1.5f, SLOT + HudStyle.lean(1.5f), 1.5f, HudStyle.accent());
                    }
                }
            }
            float grow = Math.clamp((reveal - 0.25f) / 0.75f, 0, 1);
            float itemScale = grow * grow * (3 - 2 * grow);
            float pixelRatio = PixelSnap.ratio(scale, ITEM_SIZE);
            if (itemScale > 0.01f) {
                graphics.nextStratum();
                for (int i = 0; i < COLUMNS * ROWS; i++) {
                    var stack = inventory.getItem(COLUMNS + i);
                    if (stack.isEmpty()) continue;
                    float itemX = slotX(x, i) + (SLOT - ITEM_SIZE) / 2;
                    float itemY = slotY(y, i) + (SLOT - ITEM_SIZE) / 2;
                    if (itemScale >= 0.999f) {
                        PixelSnap.push(graphics, itemX, itemY, ITEM_SIZE);
                    } else {
                        pose.pushMatrix();
                        pose.translate(itemX + ITEM_SIZE / 2, itemY + ITEM_SIZE / 2);
                        pose.scale(itemScale * pixelRatio);
                        pose.translate(-ITEM_SIZE / 2, -ITEM_SIZE / 2);
                    }
                    graphics.item(client.player, stack, 0, 0, i);
                    graphics.itemDecorations(client.font, stack, 0, 0);
                    pose.popMatrix();
                }
            }
        } finally {
            pose.popMatrix();
        }
    }

    /** Left edge of a slot, measured halfway down it. */
    private static float slotX(float x, int index) {
        float down = index / COLUMNS * (SLOT + SLOT_GAP) + SLOT / 2;
        return x + COUNT_WIDTH + SLOT_GAP + LEAN - HudStyle.lean(down) + index % COLUMNS * (SLOT + SLOT_GAP);
    }

    private static float slotY(float y, int index) {
        return y + index / COLUMNS * (SLOT + SLOT_GAP);
    }

    private void hide() {
        visibility.reset(0);
        placement.clearSize();
        stopDragging();
        clock.reset();
    }

    @Override
    public float cornerRadius() {
        return RADIUS;
    }

    @Override
    public HudPlacement placement() {
        return placement;
    }

    @Override
    public boolean visibleForDragging() {
        return isEnabled() && visibility.value() > 0.001f;
    }

    @Override
    protected void onEnable() {
        visibility.reset(0);
        clock.reset();
    }

    @Override
    protected void onDisable() {
        stopDragging();
    }
}
