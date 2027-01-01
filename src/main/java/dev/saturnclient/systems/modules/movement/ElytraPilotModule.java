package dev.saturnclient.systems.modules.movement;

import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.InputEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import dev.saturnclient.settings.StringSetting;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.systems.modules.render.WaypointsModule;
import dev.saturnclient.utils.player.InventoryUtils;
import dev.saturnclient.utils.player.SlotSelection;
import dev.saturnclient.utils.rotation.Rotation;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Locale;
import java.util.regex.Pattern;

/** Flies you to a place with your elytra and rockets, and lands there. */
public final class ElytraPilotModule extends Module {
    private static final Pattern PLACE = Pattern.compile("(-?\\d{1,8})[ ,]+(-?\\d{1,8})");
    /** From this far out it starts to come down. */
    private static final double ARRIVED = 28;
    /** How far around the place it looks for dry, flat ground. */
    private static final int SEARCH = 96;
    private static final int[] DETOURS = {0, 25, -25, 50, -50, 80, -80, 120, -120, 180};
    private static final int LOOK_AHEAD = 48, ROCKET_ROOM = 24, SETTLE = 20, ROCKET_EVERY = 24, TAKE_OFF_TICKS = 100;
    private static final float TURN = 9, TILT = 5;
    private static final float CLIMB = -35, STEEP = -60, GLIDE = 2, CIRCLE = 24, FLARE = -12;
    /** Blocks it may sink below its height before it climbs again. */
    private static final int SINK = 20;
    private static final double SLOW = .9;
    private static final int OFFHAND = 40;

    private final StringSetting place = addSetting(new StringSetting("Fly to", ""));
    private final IntSetting height = addSetting(new IntSetting("Flying height", 180, 80, 400));
    private final IntSetting spare = addSetting(new IntSetting("Land when elytra is below", 15, 1, 100) {
        @Override
        protected String formatValue(int value) {
            return value + " uses";
        }
    });
    private final BooleanSetting keys = addSetting(new BooleanSetting("Stop when I move", true));

    private ClientLevel level;
    private double x, z;
    private boolean climbing, landing, jump, flew, swimming, chosen;
    private int ticks, rocketAt, emptyFor;
    private String reason = "";

    public ElytraPilotModule() {
        super("Elytra Pilot", "Flies to coordinates such as 1200 -800, or to one of your waypoints by name, and lands there. Wear an elytra, keep rockets in your hotbar and start under open sky.", Category.MOVEMENT);
    }

    @Override
    protected void onEnable() {
        Minecraft client = Minecraft.getInstance();
        LocalPlayer player = client.player;
        level = client.level;
        ticks = emptyFor = 0;
        rocketAt = -ROCKET_EVERY;
        climbing = true;
        landing = flew = jump = swimming = chosen = false;
        reason = "";
        if (player == null) {
            setEnabled(false);
        } else if (!find(place.get().strip())) {
            stop(client, place.get().isBlank() ? "write where to fly in its settings" : "there is no place called " + place.get().strip());
        } else if (usesLeft(player) <= spare.get()) {
            stop(client, "wear an elytra that isn't nearly broken");
        } else if (rockets(player) < 0) {
            stop(client, "put rockets in your hotbar or offhand");
        } else if (!player.isFallFlying() && !level.canSeeSky(player.blockPosition())) {
            stop(client, "start under open sky");
        }
    }

    private boolean find(String text) {
        var numbers = PLACE.matcher(text);
        if (numbers.matches()) {
            x = Integer.parseInt(numbers.group(1)) + .5;
            z = Integer.parseInt(numbers.group(2)) + .5;
            return true;
        }
        if (text.isEmpty()) return false;
        for (var mark : WaypointsModule.marks()) {
            if (!mark.name().equalsIgnoreCase(text)) continue;
            x = mark.x();
            z = mark.z();
            return true;
        }
        return false;
    }

    @Override
    public void tick(Minecraft client) {
        LocalPlayer player = client.player;
        jump = false;
        if (player == null || client.level != level || !player.isAlive()) {
            stop(client, "you left the place it was flying in");
            return;
        }
        ticks++;
        if (flew && player.isInWater()) {
            // Without this you would sink while you are away from the keyboard.
            if (!swimming) tell(client, (landing ? reason : "it came down early") + ". You are in water, so it keeps you afloat until you move");
            swimming = true;
            steer(player, player.getYRot(), -30);
            jump = true;
            return;
        }
        if (swimming && player.onGround()) {
            setEnabled(false);
            return;
        }
        double left = Math.hypot(x - player.getX(), z - player.getZ());
        if (!player.isFallFlying()) {
            onFoot(client, player, left);
            return;
        }
        flew = true;
        if (!landing) {
            if (left < ARRIVED) {
                if (!chosen) chooseSpot(player, x, z);
                if (Math.hypot(x - player.getX(), z - player.getZ()) < ARRIVED) land("You have arrived");
            }
            else if (usesLeft(player) <= spare.get()) land("landed early, the elytra is nearly broken");
            else if (rockets(player) >= 0) emptyFor = 0;
            else if (++emptyFor > 20 && player.getY() < height.get() - SINK) land("landed early, no rockets left");
        }
        if (landing) descend(player);
        else cruise(client, player);
        if (ticks % 10 == 0) {
            client.gui.hud.setOverlayMessage(Component.literal(landing ? "Elytra Pilot: landing"
                    : String.format(Locale.ROOT, "Elytra Pilot: %,d blocks to go", Math.round(left))), false);
        }
    }

    private void land(String why) {
        if (!chosen) chooseSpot(Minecraft.getInstance().player, Minecraft.getInstance().player.getX(), Minecraft.getInstance().player.getZ());
        landing = true;
        reason = why;
    }

    /** Moves the landing to the nearest flat, dry and open ground; without any in sight it stays where it is. */
    private void chooseSpot(LocalPlayer player, double wantedX, double wantedZ) {
        chosen = true;
        int middleX = Mth.floor(wantedX), middleZ = Mth.floor(wantedZ), best = Integer.MAX_VALUE;
        for (int dx = -SEARCH; dx <= SEARCH; dx += 4) for (int dz = -SEARCH; dz <= SEARCH; dz += 4) {
            int far = dx * dx + dz * dz;
            if (far >= best || !flat(player.level(), middleX + dx, middleZ + dz)) continue;
            best = far;
            x = middleX + dx + .5;
            z = middleZ + dz + .5;
        }
        if (best == Integer.MAX_VALUE) {
            x = wantedX;
            z = wantedZ;
        }
    }

    private static boolean flat(Level level, int x, int z) {
        int middle = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
        if (middle <= level.getMinY()) return false;
        for (int dx = -6; dx <= 6; dx += 3) for (int dz = -6; dz <= 6; dz += 3) {
            if (!level.hasChunk(SectionPos.blockToSectionCoord(x + dx), SectionPos.blockToSectionCoord(z + dz))) return false;
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x + dx, z + dz);
            BlockState ground = level.getBlockState(new BlockPos(x + dx, top - 1, z + dz));
            if (Math.abs(top - middle) > 2 || !ground.getFluidState().isEmpty() || ground.is(BlockTags.LEAVES)) return false;
        }
        return true;
    }

    private void onFoot(Minecraft client, LocalPlayer player, double left) {
        if (flew && player.onGround()) {
            stop(client, landing ? reason : left < ARRIVED * 2 ? "You have arrived" : "it came down early");
            return;
        }
        if (ticks > TAKE_OFF_TICKS && !flew) {
            stop(client, "it couldn't take off here");
            return;
        }
        // One jump off the ground, then a second press in the air opens the elytra. Every press needs a tick without one before it.
        boolean free = climb(player, yawTo(player, x, z));
        jump = free && (ticks > SETTLE || flew) && (ticks & 1) == 0 && (player.onGround() || player.getDeltaMovement().y < .3 || flew);
    }

    private void cruise(Minecraft client, LocalPlayer player) {
        double y = player.getY();
        float straight = yawTo(player, x, z);
        boolean ahead = !clear(player, straight, 6, LOOK_AHEAD);
        if (y < height.get() - SINK || ahead) climbing = true;
        else if (y >= height.get()) climbing = false;
        if (!climbing) {
            steer(player, straight, GLIDE);
            return;
        }
        boolean free = climb(player, straight);
        if (free && player.getXRot() < CLIMB / 2 && player.getDeltaMovement().length() < SLOW
                && clear(player, player.getYRot(), player.getXRot(), ROCKET_ROOM)) lightRocket(client, player);
    }

    /** Turns to the smallest detour that has room to climb. False when there is none. */
    private static boolean climb(LocalPlayer player, float straight) {
        for (float pitch : new float[]{CLIMB, STEEP}) for (int detour : DETOURS) {
            if (!clear(player, straight + detour, pitch, LOOK_AHEAD)) continue;
            steer(player, straight + detour, pitch);
            return true;
        }
        // Boxed in: glide away from the wall instead of into it.
        steer(player, player.getYRot() + 90, 0);
        return false;
    }

    /** Whether nothing stands within that many blocks in a direction, with some room on every side. */
    private static boolean clear(LocalPlayer player, float yaw, float pitch, double blocks) {
        Vec3 way = new Rotation(yaw, pitch).direction(), from = player.getEyePosition();
        Vec3 side = new Rotation(yaw + 90, 0).direction().scale(2.5);
        for (Vec3 offset : new Vec3[]{Vec3.ZERO, side, side.scale(-1), new Vec3(0, 2, 0), new Vec3(0, -1.5, 0)}) {
            Vec3 start = offset == Vec3.ZERO ? from : from.add(way).add(offset);
            if (player.level().clip(new ClipContext(start, start.add(way.scale(blocks)), ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.ANY, player)).getType() != HitResult.Type.MISS) return false;
        }
        return true;
    }

    /** Circles down over the place and pulls up just above the ground, so the landing is soft. */
    private void descend(LocalPlayer player) {
        int ground = player.level().getHeight(Heightmap.Types.MOTION_BLOCKING, player.getBlockX(), player.getBlockZ());
        double above = player.getY() - ground;
        // Steering a quarter turn away from the middle keeps it on a circle around it.
        double left = Math.hypot(x - player.getX(), z - player.getZ());
        float turn = (float) Math.clamp(90 - (left - 12) * 5, 20, 90);
        steer(player, yawTo(player, x, z) + turn, above < 7 || above < 12 && player.getDeltaMovement().y < -.45 ? FLARE : above < 30 ? 14 : CIRCLE);
    }

    private static void steer(LocalPlayer player, float yaw, float pitch) {
        player.setYRot(player.getYRot() + Math.clamp(Mth.wrapDegrees(yaw - player.getYRot()), -TURN, TURN));
        player.setXRot(player.getXRot() + Math.clamp(pitch - player.getXRot(), -TILT, TILT));
    }

    private static float yawTo(LocalPlayer player, double x, double z) {
        return (float) Math.toDegrees(Math.atan2(player.getX() - x, z - player.getZ()));
    }

    private void lightRocket(Minecraft client, LocalPlayer player) {
        if (ticks - rocketAt < ROCKET_EVERY || client.gameMode == null || player.isUsingItem() || ElytraBoostModule.hasRocket(player)) return;
        int slot = rockets(player);
        if (slot < 0) return;
        if (slot == OFFHAND) {
            client.gameMode.useItem(player, InteractionHand.OFF_HAND);
            rocketAt = ticks;
            return;
        }
        var inventory = player.getInventory();
        if (!SlotSelection.begin(this, inventory)) return;
        int before = inventory.getSelectedSlot();
        try {
            SlotSelection.select(this, inventory, slot);
            SlotSelection.syncCarriedItem(client);
            client.gameMode.useItem(player, InteractionHand.MAIN_HAND);
            rocketAt = ticks;
        } finally {
            SlotSelection.complete(this, before);
            SlotSelection.syncCarriedItem(client);
        }
    }


    /** The hotbar slot with rockets, 40 for the offhand, or -1. */
    private static int rockets(LocalPlayer player) {
        return player.getOffhandItem().is(Items.FIREWORK_ROCKET) ? OFFHAND
                : InventoryUtils.findHotbar(player.getInventory(), Items.FIREWORK_ROCKET);
    }

    private static int usesLeft(LocalPlayer player) {
        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        if (!chest.has(DataComponents.GLIDER)) return 0;
        return chest.isDamageableItem() ? chest.getMaxDamage() - chest.getDamageValue() - 1 : Integer.MAX_VALUE;
    }

    private void stop(Minecraft client, String why) {
        tell(client, why);
        setEnabled(false);
    }

    private static void tell(Minecraft client, String text) {
        if (client.player != null) client.gui.hud.getChat().addClientSystemMessage(Component.literal("Elytra Pilot: " + text));
    }

    @EventHandler(priority = 50)
    private void onInput(InputEvent event) {
        Input input = event.input();
        if ((keys.get() || swimming) && event.client().gui.screen() == null && (input.forward() || input.backward() || input.left() || input.right())) {
            stop(event.client(), "you have the controls");
            return;
        }
        event.input(new Input(false, false, false, false, jump, false, false));
    }
}
