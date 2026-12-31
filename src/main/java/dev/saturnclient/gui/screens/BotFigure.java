package dev.saturnclient.gui.screens;

import dev.saturnclient.SaturnClient;
import dev.saturnclient.renderer.Renderer2D;
import dev.saturnclient.renderer.SaturnStyle;

import com.mojang.authlib.GameProfile;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.RemotePlayer;
import net.minecraft.client.renderer.entity.state.AvatarRenderState;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.UUID;

/** The 3D figure on the Bots page. Its skins are painted here, so they can take any colour. */
final class BotFigure {
    private final Identifier SKIN;
    private static final int SIZE = 64;

    private RemotePlayer body;
    private ClientLevel level;
    private DynamicTexture texture;
    private String painted = "";
    private final int number;
    /** 0..1 through a blow with the weapon, 0..1 how fast it walks, 0..1 how far the head hangs. */
    float swing, walk, nod;

    /** Two figures can be seen at once, so each has a skin and a number of its own. */
    BotFigure(int which) {
        number = -0x5A7E12 - which;
        SKIN = SaturnClient.id("bot_figure" + which);
    }

    /** Draws the figure standing in a box given in screen coordinates. False when there is no world to take it from. */
    boolean draw(Renderer2D r, BotLook look, Item mainItem, Item offItem, int color, float x, float y, float w, float h,
                 float turn, float lookX, float lookY, float time) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null || w < 4 || h < 4) return false;
        if (body == null || level != client.level) {
            level = client.level;
            body = new RemotePlayer(level, new GameProfile(new UUID(0x5A7E12L, 0x807L), "Bot"));
            // It never enters the world, but drawing it asks for a number.
            body.setId(number);
        }
        ItemStack main = new ItemStack(mainItem), off = new ItemStack(offItem);
        dress(look, main, off);
        if (!(client.getEntityRenderDispatcher().extractEntity(body, 1) instanceof AvatarRenderState state)) return false;
        boolean own = look.skin.equals("Yours");
        state.skin = own ? client.player.getSkin() : skin(client, look.skin, color);
        state.showHat = state.showJacket = state.showLeftPants = state.showRightPants = state.showLeftSleeve = state.showRightSleeve = own;
        state.showCape = false;
        state.nameTag = null;
        state.shadowPieces.clear();
        state.outlineColor = 0;
        state.isInvisible = false;
        state.ageInTicks = time * 20;
        state.bodyRot = 180 + turn;
        state.yRot = Math.clamp(lookX, -35, 35);
        state.xRot = Math.clamp(lookY, -25, 25) * (1 - nod) + 32 * nod;
        state.isCrouching = look.pose.equals("Sneaking");
        boolean walking = look.pose.equals("Walking");
        state.walkAnimationSpeed = Math.max(walking ? .55f : 0, walk);
        state.walkAnimationPos = walking || walk > .01f ? time * (walk > .01f ? 13 : 7) : 0;
        state.swingAnimation = swing > 0 ? swing : look.pose.equals("Swinging") ? Math.min(1, time * 1.1f % 1.6f) : 0;
        if (state.swingAnimation > 0 && state.currentSwing == null) {
            // Without a description of the blow the arm stays down.
            state.currentSwing = new net.minecraft.world.entity.LivingEntity.SwingDescription(net.minecraft.world.InteractionHand.MAIN_HAND, main.getAttackAnimation(), 6);
        }
        // Weapon across the chest, as if waiting for the fight to start.
        String item = main.getItem().toString();
        // A mace or pickaxe held that way would hide the face.
        if (swing > 0) state.rightArmPose = HumanoidModel.ArmPose.ITEM;
        else if (look.pose.equals("Ready") && !main.isEmpty() && !item.endsWith("mace") && !item.endsWith("pickaxe")) state.rightArmPose = HumanoidModel.ArmPose.BLOCK;
        state.boundingBoxWidth /= state.scale;
        state.boundingBoxHeight /= state.scale;
        state.scale = 1;
        Quaternionf upright = new Quaternionf().rotateZ((float) Math.PI);
        Quaternionf tilt = new Quaternionf().rotateX((float) Math.toRadians(4));
        upright.mul(tilt);
        float size = h / 2.25f;
        r.graphics().entity(state, size, new Vector3f(0, .98f, 0), upright, tilt, Math.round(x), Math.round(y), Math.round(x + w), Math.round(y + h));
        return true;
    }

    private void dress(BotLook look, ItemStack main, ItemStack off) {
        boolean relaxed = look.pose.equals("Relaxed");
        put(EquipmentSlot.MAINHAND, relaxed ? ItemStack.EMPTY : main);
        put(EquipmentSlot.OFFHAND, relaxed ? ItemStack.EMPTY : off);
        Item[] set = switch (look.armor) {
            case "Iron" -> new Item[]{Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS};
            case "Diamond" -> new Item[]{Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS};
            case "Netherite" -> new Item[]{Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS};
            default -> null;
        };
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        for (int i = 0; i < slots.length; i++) {
            Item item = set == null ? Items.AIR : set[i];
            if (!body.getItemBySlot(slots[i]).is(item)) body.setItemSlot(slots[i], item == Items.AIR ? ItemStack.EMPTY : new ItemStack(item));
        }
    }

    private void put(EquipmentSlot slot, ItemStack stack) {
        if (!ItemStack.matches(body.getItemBySlot(slot), stack)) body.setItemSlot(slot, stack.copy());
    }

    // ------------------------------------------------------------------ skins

    private PlayerSkin skin(Minecraft client, String style, int color) {
        if (texture == null) {
            texture = new DynamicTexture(() -> "Saturn bot figure", SIZE, SIZE, true);
            client.getTextureManager().register(SKIN, texture);
        }
        String key = style + color;
        if (!key.equals(painted)) {
            painted = key;
            paint(texture.getPixels(), style, color | 0xFF000000);
            texture.upload();
        }
        return PlayerSkin.insecure(new ClientAsset.ResourceTexture(SKIN, SKIN), null, null, PlayerModelType.WIDE);
    }

    private static final int HEAD = 0, CHEST = 1, ARM = 2, LEG = 3;
    /** Faces of a box in the order they lie in a skin: right, front, left, back, then top and bottom. */
    private static final int FRONT = 1, BACK = 3, TOP = 4, BOTTOM = 5;

    private static void paint(NativeImage image, String style, int color) {
        image.fillRect(0, 0, SIZE, SIZE, 0);
        box(image, style, color, HEAD, 0, 0, 8, 8, 8);
        box(image, style, color, CHEST, 16, 16, 8, 12, 4);
        box(image, style, color, ARM, 40, 16, 4, 12, 4);
        box(image, style, color, ARM, 32, 48, 4, 12, 4);
        box(image, style, color, LEG, 0, 16, 4, 12, 4);
        box(image, style, color, LEG, 16, 48, 4, 12, 4);
    }

    private static void box(NativeImage image, String style, int color, int part, int u, int v, int w, int h, int d) {
        int[] left = {u, u + d, u + d + w, u + d * 2 + w};
        for (int face = 0; face < 4; face++) face(image, style, color, part, face, left[face], v + d, face % 2 == 0 ? d : w, h);
        face(image, style, color, part, TOP, u + d, v, w, d);
        face(image, style, color, part, BOTTOM, u + d + w, v, w, d);
    }

    private static void face(NativeImage image, String style, int color, int part, int face, int u, int v, int w, int h) {
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) image.setPixel(u + x, v + y, pixel(style, color, part, face, x, y, w, h));
        }
    }

    private static int pixel(String style, int color, int part, int face, int x, int y, int w, int h) {
        float grain = noise(part * 31 + face, x, y);
        boolean flat = face >= TOP;
        // Plates end in darker joints: neck, elbows, belt, knees and the seams between them.
        boolean joint = !flat && (part == ARM && (y == 5 || y == 11) || part == LEG && (y == 5 || y == 10) || part == CHEST && y == 10);
        boolean edge = !flat && (x == 0 || x == w - 1);
        int glow = SaturnStyle.mix(color, 0xFFFFFFFF, .25f);
        if (part == HEAD && face == FRONT) {
            boolean eye = y == 4 && (x == 1 || x == 2 || x == 5 || x == 6);
            boolean visor = y >= 3 && y <= 5 && x > 0 && x < w - 1;
            if (style.equals("Ringed") && y == 4 && x > 0 && x < w - 1) return glow;
            if (eye) return style.equals("Chrome") ? glow : SaturnStyle.mix(color, 0xFFFFFFFF, x == 2 || x == 5 ? .45f : .1f);
            if (visor) return 0xFF0B0C11;
            if (y == 7 && x > 1 && x < 6) return shade(base(style), x % 2 == 0 ? .5f : .7f);
        }
        switch (style) {
            case "Magma" -> {
                // Glowing cracks run between the dark plates.
                int crack = (x * 3 + y * 5 + part * 7 + face * 11) % 13;
                if (!flat && (crack == 0 || crack == 5 && y % 2 == 0 || joint && x % 3 != 1)) return SaturnStyle.mix(shade(color, .75f), glow, grain);
                return shade(0xFF15120F, .8f + .55f * grain);
            }
            case "Circuit" -> {
                boolean line = !flat && (x == w / 2 - (face == BACK ? 0 : 1) && y > 1 && y < h - 2 || y == h / 2 && x >= w / 2);
                boolean node = !flat && y == 2 && x == w - 2;
                if (line || node) return node ? glow : color;
                return shade(joint ? 0xFF0B111D : 0xFF17233A, (edge ? .8f : 1) + .18f * (grain - .5f));
            }
            case "Ringed" -> {
                // The planet and its ring on the chest, bands in the same colour on arms and legs.
                if (part == CHEST && face == FRONT) {
                    if (y == 7 - x / 2 && (x < 2 || x > 5)) return glow;
                    float dx = x - 3.5f, dy = y - 4.5f;
                    if (dx * dx + dy * dy < 5) return y == 5 - x / 4 ? shade(color, .55f) : SaturnStyle.mix(color, 0xFFFFFFFF, y < 4 ? .35f : 0);
                }
                if (!flat && (part == ARM && (y == 3 || y == 9) || part == LEG && y == 8)) return color;
                return shade(joint ? 0xFF1B1D27 : 0xFF343848, (edge ? .82f : 1) + .16f * (grain - .5f));
            }
            case "Shadow" -> {
                boolean trim = !flat && (part == CHEST && (x == 1 || x == w - 2) && face == FRONT && y < 9 || part == LEG && y == 9);
                if (trim) return shade(color, .7f);
                return shade(joint ? 0xFF101116 : 0xFF24262E, .85f + .3f * grain);
            }
            default -> {
                int plate = joint ? 0xFF2A2D38 : edge ? 0xFF8C93A6 : y < 2 && !flat ? 0xFFE9EDF6 : 0xFFC3C9D8;
                if (part == CHEST && face == FRONT && y >= 3 && y <= 4 && x >= 3 && x <= 4) return glow;
                if (part == ARM && !flat && y == 1 && x > 0 && x < w - 1) return color;
                if (part == CHEST && !flat && (y == 7 || y == 9) && !edge) return 0xFF6B7285;
                return shade(plate, 1 - .10f * grain);
            }
        }
    }

    private static int base(String style) {
        return switch (style) {
            case "Magma" -> 0xFF2A231E;
            case "Circuit" -> 0xFF22314D;
            case "Ringed" -> 0xFF454A5E;
            case "Shadow" -> 0xFF30323C;
            default -> 0xFF8C93A6;
        };
    }

    private static int shade(int color, float amount) {
        int red = Math.clamp(Math.round((color >> 16 & 255) * amount), 0, 255);
        int green = Math.clamp(Math.round((color >> 8 & 255) * amount), 0, 255);
        int blue = Math.clamp(Math.round((color & 255) * amount), 0, 255);
        return 0xFF000000 | red << 16 | green << 8 | blue;
    }

    private static float noise(int seed, int x, int y) {
        int n = seed * 374761393 + x * 668265263 + y * 1274126177;
        n = (n ^ n >>> 13) * 1103515245;
        return ((n ^ n >>> 16) & 255) / 255f;
    }
}
