package dev.saturnclient.systems.modules.player;

import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.core.registries.Registries;
import dev.saturnclient.events.EventHandler;
import dev.saturnclient.events.PreTickEvent;
import dev.saturnclient.events.TickBoundaryEvent;
import dev.saturnclient.settings.BooleanSetting;
import dev.saturnclient.settings.IntSetting;
import net.fabricmc.fabric.api.tag.convention.v2.ConventionalBlockTags;
import net.minecraft.resources.ResourceKey;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StainedGlassPaneBlock;
import dev.saturnclient.systems.modules.Category;
import dev.saturnclient.systems.modules.Module;
import dev.saturnclient.utils.player.SlotSelection;

import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Beta auto-tool: swaps to the best hotbar tool for the locally targeted block and restores the
 * original slot only after observing a real tick boundary.
 */
public final class AutoToolModule extends Module {
    private final BooleanSetting preferCorrectTool = addSetting(new BooleanSetting("Prefer correct tool", true));
    private final BooleanSetting requireAttack = addSetting(new BooleanSetting("Require attack", true));
    private final BooleanSetting fortune = addSetting(new BooleanSetting("Fortune on ores", true));
    private final BooleanSetting silkTouch = addSetting(new BooleanSetting("Silk Touch on fragile blocks", true));
    private final IntSetting spare = addSetting(new IntSetting("Spare tools below", 5, 0, 100) {
        @Override
        protected String formatValue(int value) {
            return value == 0 ? "Off" : value + " uses";
        }
    });

    private Inventory inventory;
    private BlockPos targetPos;
    private int originalSlot = -1;
    private int selectedSlot = -1;
    private boolean restoreRequested;
    private boolean boundaryObserved;

    public AutoToolModule() {
        super("Auto Tool", "Switches to the fastest hotbar tool for the block you are mining and switches back"
                + " afterwards.", Category.PLAYER);
    }

    @Override
    protected boolean alwaysListening() {
        return true;
    }

    private void prepare(Minecraft client) {
        if (client.player == null || client.level == null || client.player.isSpectator()) {
            requestRestore();
            return;
        }
        Inventory current = client.player.getInventory();
        if (inventory != null && inventory != current) {
            restore();
        }
        if (originalSlot >= 0) {
            if (!SlotSelection.owns(this, inventory)) {
                originalSlot = selectedSlot = -1;
                targetPos = null;
                restoreRequested = boundaryObserved = false;
                return;
            }
            boolean stillMining = (!requireAttack.get() || client.options.keyAttack.isDown())
                    && keepsTool(client, current);
            if (!stillMining) {
                requestRestore();
            }
            return;
        }
        if (requireAttack.get() && !client.options.keyAttack.isDown()) return;
        if (SlotSelection.isOwned() && !SlotSelection.owns(this, current)) return;

        BlockPos pos = targetedBlock(client, current);
        if (pos == null) return;
        BlockState state = client.level.getBlockState(pos);
        int best = bestSlot(current, state);
        if (best < 0 || best == current.getSelectedSlot()) return;
        if (!SlotSelection.begin(this, current)) return;

        inventory = current;
        originalSlot = current.getSelectedSlot();
        selectedSlot = best;
        targetPos = pos;
        SlotSelection.select(this, inventory, selectedSlot);
        SlotSelection.syncCarriedItem(client);
        restoreRequested = boundaryObserved = false;
    }

    /** Moving on to another block that wants the same tool must not swap back and forth. */
    private boolean keepsTool(Minecraft client, Inventory current) {
        BlockPos pos = targetedBlock(client, current);
        if (pos == null) return false;
        if (!pos.equals(targetPos)) {
            if (bestSlot(current, client.level.getBlockState(pos)) != selectedSlot) return false;
            targetPos = pos;
        }
        return true;
    }

    private BlockPos targetedBlock(Minecraft client, Inventory current) {
        if (!(client.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            return null;
        }
        BlockPos pos = hit.getBlockPos();
        return client.level != null && !client.level.getBlockState(pos).isAir() ? pos : null;
    }

    /** Blocks that break into nothing, or into less, without Silk Touch. */
    private static boolean fragile(BlockState state) {
        return state.is(Blocks.ENDER_CHEST) || state.is(BlockTags.IMPERMEABLE) || state.is(Blocks.ICE)
                || state.is(Blocks.PACKED_ICE) || state.is(Blocks.BLUE_ICE) || state.is(Blocks.GLASS_PANE)
                || state.is(Blocks.SEA_LANTERN) || state.is(Blocks.BEE_NEST) || state.is(Blocks.BUDDING_AMETHYST)
                || state.getBlock() instanceof StainedGlassPaneBlock;
    }

    private static boolean ore(BlockState state) {
        return state.is(ConventionalBlockTags.ORES) && !state.is(Blocks.ANCIENT_DEBRIS);
    }

    private int bestSlot(Inventory inventory, BlockState state) {
        boolean ore = fortune.get() && ore(state);
        boolean fragile = silkTouch.get() && fragile(state);
        var player = inventory.player;
        int best = -1;
        float bestScore = 0;
        for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack.isEmpty()) continue;
            if (spare.get() > 0 && stack.isDamageableItem() && !player.hasInfiniteMaterials()
                    && stack.getMaxDamage() - stack.getDamageValue() <= spare.get()) continue;
            boolean silk = fragile && level(stack, Enchantments.SILK_TOUCH) > 0;
            float speed = stack.getDestroySpeed(state);
            boolean correct = stack.isCorrectToolForDrops(state);
            if (!silk && (preferCorrectTool.get() || speed <= 1.0F) && !correct) continue;
            if (speed > 1.0F) {
                int efficiency = level(stack, Enchantments.EFFICIENCY);
                if (efficiency > 0) speed += efficiency * efficiency + 1;
            }
            float score = speed + (correct ? 1000.0F : 0.0F) + (silk ? 5000.0F : 0.0F);
            if (ore && correct) score += 200.0F * level(stack, Enchantments.FORTUNE);
            if (score > bestScore || score == bestScore && slot == inventory.getSelectedSlot()) {
                bestScore = score;
                best = slot;
            }
        }
        return best;
    }

    private static int level(ItemStack stack, ResourceKey<Enchantment> key) {
        var level = Minecraft.getInstance().level;
        if (level == null) return 0;
        return level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(key)
                .map(enchantment -> EnchantmentHelper.getItemEnchantmentLevel(enchantment, stack)).orElse(0);
    }

    private void requestRestore() {
        if (originalSlot >= 0) restoreRequested = true;
    }

    private void onBoundary() {
        if (originalSlot < 0) return;
        if (restoreRequested && !boundaryObserved) {
            boundaryObserved = true;
            return;
        }
        if (restoreRequested) restore();
    }

    private void restore() {
        if (originalSlot < 0) return;
        if (inventory != null && SlotSelection.owns(this, inventory)) {
            SlotSelection.select(this, inventory, originalSlot);
        }
        SlotSelection.complete(this, originalSlot);
        SlotSelection.syncCarriedItem(Minecraft.getInstance());
        inventory = null;
        targetPos = null;
        originalSlot = selectedSlot = -1;
        restoreRequested = boundaryObserved = false;
    }

    @Override
    protected void onDisable() {
        restore();
    }

    @EventHandler(priority = 150)
    private void onPreTick(PreTickEvent event) {
        if (isEnabled()) prepare(event.client());
    }

    @EventHandler(priority = 10)
    private void onTickBoundary(TickBoundaryEvent event) {
        if (isEnabled()) onBoundary();
    }
}
