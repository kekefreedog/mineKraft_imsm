package com.kzarshenas.minekraft.imsm;

import java.util.UUID;
import net.minecraft.core.*;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

final class BuildJob {
    String name;
    long origin;
    boolean air, removing, placed;
    int cursor, limit, phase;
    UUID id = UUID.randomUUID();
    transient Template template;
    transient BlockPos corner;

    BuildJob(String name, BlockPos anchor, boolean air) {
        this.name = name;
        this.air = air;
        this.origin = anchor.asLong();
        init();
        limit = template.size;
    }
    private void init() {
        template = Template.get(name);
        corner = template.corner(BlockPos.of(origin));
    }
    int written() { return phase == 0 ? cursor : limit; }

    boolean step(ServerLevel level) {
        if (template == null) init();
        if (phase == 0) {
            if (cursor < limit) {
                int i = cursor++;
                if (template.writes(i, air)) {
                    var pos = template.position(corner, i);
                    if (Generation.canPlace(level,pos)) placed = true;
                    Generation.write(level, pos, removing ? Blocks.AIR.defaultBlockState() : template.state(i));
                }
                return false;
            }
            cursor = 0;
            phase = removing ? 3 : 1;
        }
        if (phase == 1) {
            if (cursor < template.tiles.size()) { template.tile(level, corner, cursor++); return false; }
            cursor = 0;
            phase++;
        }
        if (phase == 2) {
            if (cursor < template.entities.size()) { template.entity(level, corner, cursor++); return false; }
            cursor = 0;
            phase++;
        }
        if (cursor >= limit) return true;
        int i = cursor++;
        if (template.writes(i, air)) {
            var pos = template.position(corner, i);
            if (Generation.canPlace(level,pos)) {
                BlockState state = level.getBlockState(pos);
                // These properties were calculated by the 1.8 renderer using adjacent blocks.
                var block = state.getBlock();
                if (block instanceof CrossCollisionBlock || block instanceof WallBlock || block instanceof StairBlock
                    || block instanceof RedStoneWireBlock || block instanceof TripWireBlock || block instanceof VineBlock) {
                    var shaped = Block.updateFromNeighbourShapes(state, level, pos);
                    if (!shaped.isAir()) Generation.write(level, pos, shaped);
                } else if (block instanceof ChestBlock && state.getValue(ChestBlock.TYPE) == ChestType.SINGLE) {
                    joinChest(level, pos, state);
                }
                level.updateNeighborsAt(pos, block);
            }
        }
        return false;
    }

    private static void joinChest(ServerLevel level, BlockPos pos, BlockState state) {
        Direction facing = state.getValue(ChestBlock.FACING);
        var side = facing.getClockWise();
        for (int i = 0; i < 2; i++, side = side.getOpposite()) {
            var other = level.getBlockState(pos.relative(side));
            if (other.is(state.getBlock()) && other.getValue(ChestBlock.FACING) == facing && other.getValue(ChestBlock.TYPE) == ChestType.SINGLE) {
                var type = side == facing.getClockWise() ? ChestType.LEFT : ChestType.RIGHT;
                Generation.write(level, pos, state.setValue(ChestBlock.TYPE, type));
                Generation.write(level, pos.relative(side), other.setValue(ChestBlock.TYPE, type.getOpposite()));
                return;
            }
        }
    }
}
