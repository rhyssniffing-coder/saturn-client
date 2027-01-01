package dev.saturnclient.systems.modules.render.esp;

import net.minecraft.util.CommonColors;
import dev.saturnclient.settings.BooleanSetting;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.boat.AbstractChestBoat;
import net.minecraft.world.entity.vehicle.minecart.AbstractMinecartContainer;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.EnderChestBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import net.minecraft.world.level.block.entity.SpawnerBlockEntity;
import net.minecraft.world.level.block.entity.TrappedChestBlockEntity;
import net.minecraft.world.level.block.entity.TrialSpawnerBlockEntity;
import net.minecraft.world.phys.AABB;

import java.util.ArrayList;
import java.util.List;

/** Chests, shulker boxes, spawners and everything else that holds something. */
public final class StorageEspModule extends WorldEspModule {
    private static final int CHEST = 0xFFB640, TRAPPED = 0xFF6A3D, ENDER = 0xB05CFF, BARREL = 0xC98A4B, SHULKER = 0xE07BE0,
            SPAWNER = 0x4DF08A, MACHINE = 0xB8C0CC;
    private static final int EVERY_TICKS = 10;

    private final BooleanSetting chests = addSetting(new BooleanSetting("Chests", true));
    private final BooleanSetting enderChests = addSetting(new BooleanSetting("Ender chests", true));
    private final BooleanSetting shulkers = addSetting(new BooleanSetting("Shulker boxes", true));
    private final BooleanSetting barrels = addSetting(new BooleanSetting("Barrels", true));
    private final BooleanSetting spawners = addSetting(new BooleanSetting("Spawners", true));
    private final BooleanSetting names = addSetting(new BooleanSetting("Spawner mob names", true));
    private final BooleanSetting vehicles = addSetting(new BooleanSetting("Chest carts and boats", true));
    private final BooleanSetting machines = addSetting(new BooleanSetting("Hoppers and furnaces", false));

    private List<Mark> found = List.of();
    private int wait;

    public StorageEspModule() {
        super("Storage ESP", "Shows chests, shulker boxes, barrels and spawners through walls.");
        names.visibleWhen(spawners::get);
        addShared(128, 256);
    }

    @Override
    protected void forget() {
        found = List.of();
        wait = 0;
    }

    @Override
    protected void scan(Minecraft client, ClientLevel level) {
        if (wait-- > 0) return;
        wait = EVERY_TICKS;
        var marks = new ArrayList<Mark>();
        int radius = (range() + 15) / 16;
        int centerX = SectionPos.blockToSectionCoord(client.player.getBlockX()), centerZ = SectionPos.blockToSectionCoord(client.player.getBlockZ());
        for (int x = centerX - radius; x <= centerX + radius; x++) for (int z = centerZ - radius; z <= centerZ + radius; z++) {
            if (!level.hasChunk(x, z)) continue;
            for (BlockEntity entity : level.getChunk(x, z).getBlockEntities().values()) {
                int color = color(entity);
                if (color != 0) marks.add(new Mark(box(level, entity), color, label(level, entity)));
            }
        }
        found = marks;
    }

    @Override
    protected List<Mark> marks(Minecraft client, ClientLevel level) {
        return found;
    }

    @Override
    protected void moving(Minecraft client, float partialTick, List<Mark> marks) {
        if (!vehicles.get()) return;
        for (Entity entity : client.level.entitiesForRendering()) {
            if (!(entity instanceof AbstractMinecartContainer) && !(entity instanceof AbstractChestBoat)) continue;
            marks.add(new Mark(entity.getBoundingBox().move(entity.getPosition(partialTick).subtract(entity.position())), CHEST, null));
        }
    }

    /** 0 for what should not be shown. */
    private int color(BlockEntity entity) {
        return switch (entity) {
            case TrappedChestBlockEntity ignored -> chests.get() ? TRAPPED : 0;
            case ChestBlockEntity ignored -> chests.get() ? CHEST : 0;
            case EnderChestBlockEntity ignored -> enderChests.get() ? ENDER : 0;
            case BarrelBlockEntity ignored -> barrels.get() ? BARREL : 0;
            case ShulkerBoxBlockEntity box -> !shulkers.get() ? 0 : box.getColor() == null ? SHULKER : CommonColors.TEXTURE_TINT_COLORS.pick(box.getColor()) | 0xFF000000;
            case SpawnerBlockEntity ignored -> spawners.get() ? SPAWNER : 0;
            case TrialSpawnerBlockEntity ignored -> spawners.get() ? SPAWNER : 0;
            case HopperBlockEntity ignored -> machines.get() ? MACHINE : 0;
            case AbstractFurnaceBlockEntity ignored -> machines.get() ? MACHINE : 0;
            case DispenserBlockEntity ignored -> machines.get() ? MACHINE : 0;
            case CrafterBlockEntity ignored -> machines.get() ? MACHINE : 0;
            default -> 0;
        };
    }

    private static AABB box(ClientLevel level, BlockEntity entity) {
        var shape = entity.getBlockState().getShape(level, entity.getBlockPos());
        return (shape.isEmpty() ? new AABB(entity.getBlockPos()) : shape.bounds().move(entity.getBlockPos())).inflate(.003);
    }

    private String label(ClientLevel level, BlockEntity entity) {
        if (!names.get() || !(entity instanceof SpawnerBlockEntity spawner)) return null;
        var mob = spawner.getSpawner().getOrCreateDisplayEntity(level, entity.getBlockPos());
        return mob == null ? "Spawner" : mob.getType().getDescription().getString();
    }
}
