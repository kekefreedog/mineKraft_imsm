package com.kzarshenas.minekraft.imsm;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.*;

final class Landscape {
    String kind;
    int x, y, z, rows, stride, direction, leg = 1, along, turns, cell;
    int width, height, length;
    boolean dark;
    String sample;
    Long cloudSeed;
    int cloudIndex;
    transient RandomSource cloudRandom;
    transient net.minecraft.world.level.block.state.BlockState sampledState;
    Landscape(BlockPos end, int width, int height, int length) {
        x = end.getX(); y = end.getY(); z = end.getZ();
        this.width = width; this.height = height; this.length = length;
    }
    Landscape(Imsm.Generator def, BlockPos pos, Generation.Owner owner, LandscapePlan plan) {
        kind = def.id();
        x = pos.getX(); y = pos.getY(); z = pos.getZ();
        if (def.remove() != null) {
            width = def.remove()[0]; height = def.remove()[1]; length = def.remove()[2];
        } else {
            var settings = plan == null ? LandscapePlan.configured(kind, owner, 0) : plan;
            rows = settings.rows();
            stride = settings.stride();
            if (kind.equals("blockcloud")) {
                y += LandscapePlan.CLOUD_LIFT;
                if (plan != null) cloudSeed = plan.seed();
            }
        }
    }
    static int defaultRows(String id) {
        return switch (id) { case "blockcloud" -> 8; case "blockcheckerboard" -> 32; default -> 64; };
    }

    static BlockPos removalCell(int x, int y, int z, int cell, int height, int length) {
        return new BlockPos(x - cell / length / height, y + cell / length % height, z - cell % length);
    }

    boolean step(Generation.Owner owner) {
        var level = owner.level;
        if (width > 0) {
            Generation.write(level, removalCell(x, y, z, cell, height, length), Blocks.AIR.defaultBlockState());
            return ++cell == width * height * length;
        }
        if (cell == 0) {
            var heading = LandscapePlan.direction(direction);
            x += heading.getStepX() * stride;
            z += heading.getStepZ() * stride;
        }
        switch (kind) {
            case "blockcloud" -> {
                var r = level.random;
                if (cloudSeed != null) {
                    if (cloudRandom == null) cloudRandom = RandomSource.create(cloudSeed);
                    LandscapePlan.seedTile(cloudRandom, cloudSeed, cloudIndex++);
                    r = cloudRandom;
                }
                var cloud = LandscapePlan.cloudAt(new BlockPos(x,y,z), r);
                owner.build(cloud.name(), cloud.anchor(), false, false);
            }
            case "blockcheckerboard" -> {
                Generation.write(level, new BlockPos(x + cell / stride, y, z + cell % stride), (dark ? Blocks.COAL_BLOCK : Blocks.WHITE_WOOL).defaultBlockState());
                if (++cell < stride * stride) return false;
                dark = !dark;
            }
            case "blockbigworld" -> {
                // The old chunk writer indexed its two world slots with the leg
                // cursor. Later positions in each leg performed no writes.
                if (along >= LandscapePlan.MAGNIFIER_TILES_PER_LEG) break;
                int cube = stride * stride * stride;
                int bottom = cell / cube * stride;
                int local = cell % cube;
                if (local == 0) {
                    var block = level.getBlockState(new BlockPos(x,bottom,z)).getBlock();
                    sampledState = block.defaultBlockState();
                    sample = BuiltInRegistries.BLOCK.getKey(block).toString();
                } else if (sampledState == null) {
                    sampledState = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(sample)).defaultBlockState();
                }
                var pos = new BlockPos(x + local / stride / stride, bottom + local % stride, z + local / stride % stride);
                if (pos.getY() <= LandscapePlan.MAGNIFIER_TOP) Generation.write(level, pos, sampledState);
                if (++cell / cube * stride <= LandscapePlan.MAGNIFIER_TOP) return false;
            }
            default -> throw new IllegalStateException(kind);
        }
        cell = 0;
        if (++along == leg) {
            direction = (direction + 1) % 4;
            along = 0;
            if (++turns == LandscapePlan.LEGS_PER_ROW) { leg++; turns = 0; }
        }
        return leg > rows;
    }
}
