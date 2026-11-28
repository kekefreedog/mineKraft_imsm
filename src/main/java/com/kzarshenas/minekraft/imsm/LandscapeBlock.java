package com.kzarshenas.minekraft.imsm;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

final class LandscapeBlock extends GeneratorBlock implements EntityBlock {
    LandscapeBlock(Imsm.Generator generator, Properties properties) { super(generator, properties); }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new Settings(pos, state); }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.setPlacedBy(level, pos, state, placer, stack);
        if (placer instanceof ServerPlayer player && !Imsm.INSTANT_BUILD.get() && level.getBlockEntity(pos) instanceof Settings settings) {
            var owner = Generation.owner(player);
            settings.plan = LandscapePlan.configured(generator.id(), owner,
                generator.id().equals("blockcloud") ? level.random.nextLong() : 0L);
            settings.setChanged();
            level.sendBlockUpdated(pos, state, state, UPDATE_CLIENTS);
        }
    }

    static LandscapePlan plan(Level level, BlockPos pos, String kind) {
        if (level.getBlockEntity(pos) instanceof Settings settings && settings.plan != null) return settings.plan;
        // A mapped 1.8 block may have no block entity or settings tag.
        return LandscapePlan.defaults(kind, pos);
    }

    static final class Settings extends BlockEntity {
        private LandscapePlan plan;

        Settings(BlockPos pos, BlockState state) { super(Imsm.LANDSCAPE_SETTINGS.get(), pos, state); }

        @Override
        protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            if (plan != null) {
                tag.putInt("Rows", plan.rows());
                tag.putInt("Stride", plan.stride());
                tag.putLong("Seed", plan.seed());
            }
        }

        @Override
        protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            String kind = ((LandscapeBlock)getBlockState().getBlock()).generator.id();
            int rows = tag.getInt("Rows"), stride = tag.getInt("Stride");
            int max = kind.equals("blockbigworld") ? 20000 : 2000;
            plan = rows >= 1 && rows <= max && stride >= 2 && stride <= 64
                ? new LandscapePlan(rows, LandscapePlan.stride(kind, stride), tag.getLong("Seed")) : null;
        }

        @Override
        public CompoundTag getUpdateTag(HolderLookup.Provider registries) { return saveWithoutMetadata(registries); }

        @Override
        public ClientboundBlockEntityDataPacket getUpdatePacket() { return ClientboundBlockEntityDataPacket.create(this); }
    }
}
