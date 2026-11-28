package com.kzarshenas.minekraft.imsm;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.storage.loot.LootParams;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

class GeneratorBlock extends Block {
    final Imsm.Generator generator;

    GeneratorBlock(Imsm.Generator generator, Properties properties) {
        super(properties);
        this.generator = generator;
    }

    static final class Item extends BlockItem {
        Item(GeneratorBlock block, Properties properties) { super(block, properties); }
        boolean permitsPlacement(BlockPlaceContext context) {
            return context.canPlace() && getPlacementState(context) != null;
        }
    }

    @Override
    public void setPlacedBy(Level world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (placer instanceof ServerPlayer player && (!generator.stagesBuild() || Imsm.INSTANT_BUILD.get()) && !player.isShiftKeyDown()) {
            Generation.owner(player).placements.add(new Generation.Placement(generator.id(), pos.asLong()));
        }
    }

    @Override
    public void onBlockStateChange(LevelReader reader, BlockPos pos, BlockState previous, BlockState state) {
        if (reader instanceof Level level && level.isClientSide && generator.stagesBuild())
            PendingGenerators.add(level.getChunkAt(pos), pos);
    }

    // A held item's use-first hook and vanilla sneak bypass would otherwise prevent
    // the pending block from receiving the owner's confirm/cancel gesture.
    static void usePending(PlayerInteractEvent.RightClickBlock event) {
        if (event.getUseBlock() == TriState.FALSE) return;
        if (event.getLevel().getBlockState(event.getPos()).getBlock() instanceof GeneratorBlock block
                && block.generator.stagesBuild() && !Imsm.INSTANT_BUILD.get()) {
            event.setUseBlock(TriState.TRUE);
            event.setUseItem(TriState.FALSE);
        }
    }

    private void activate(ServerPlayer player, BlockPos pos, ItemStack stack) {
        if (generator.stagesBuild() && !Imsm.INSTANT_BUILD.get()) {
            if (player.isShiftKeyDown()) {
                if (player.mayBuild()) player.serverLevel().destroyBlock(pos, !player.isCreative(), player);
                return;
            }
            var plan = generator.landscape() ? LandscapeBlock.plan(player.level(), pos, generator.id()) : null;
            Controls.activate(Generation.owner(player), generator, pos, ItemStack.EMPTY, plan);
            return;
        }
        Controls.activate(Generation.owner(player), generator, pos, stack);
    }

    @Override
    protected List<ItemStack> getDrops(BlockState state, LootParams.Builder params) {
        return generator.stagesBuild() ? List.of(new ItemStack(this)) : super.getDrops(state, params);
    }

    @Override
    protected ItemInteractionResult useItemOn(ItemStack stack, BlockState state, Level world, BlockPos pos,
                                              Player player, InteractionHand hand, BlockHitResult hit) {
        if (player instanceof ServerPlayer serverPlayer) {
            activate(serverPlayer, pos, stack);
        }
        return ItemInteractionResult.sidedSuccess(world.isClientSide);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level world, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer serverPlayer) activate(serverPlayer, pos, ItemStack.EMPTY);
        return InteractionResult.sidedSuccess(world.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moved) {
        if (level instanceof ServerLevel server && !next.is(this)) Generation.clearPreviewAt(server, pos);
        super.onRemove(state, level, pos, next, moved);
    }
}
