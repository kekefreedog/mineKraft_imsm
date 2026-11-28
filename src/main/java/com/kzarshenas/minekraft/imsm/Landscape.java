package com.kzarshenas.minekraft.imsm;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.*;

final class Landscape {
    String kind;
    int x, y, z, rows, stride, direction, leg = 1, along, turns, cell;
    int width, height, length;
    boolean dark;
    String sample;
    transient net.minecraft.world.level.block.state.BlockState sampledState;
    Landscape(BlockPos end, int width, int height, int length) {
        x = end.getX(); y = end.getY(); z = end.getZ();
        this.width = width; this.height = height; this.length = length;
    }
    Landscape(Imsm.Generator def, BlockPos pos, Generation.Owner owner) {
        kind = def.id();
        x = pos.getX(); y = pos.getY(); z = pos.getZ();
        if (def.remove() != null) {
            width = def.remove()[0]; height = def.remove()[1]; length = def.remove()[2];
        } else {
            rows = owner.rows.getOrDefault(kind, defaultRows(kind));
            stride = switch (kind) { case "blockcloud" -> 64; case "blockbigworld" -> owner.scale; default -> 16; };
            if (kind.equals("blockcloud")) y += 30;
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
            switch (direction) { case 0 -> z += stride; case 1 -> x += stride; case 2 -> z -= stride; case 3 -> x -= stride; }
        }
        switch (kind) {
            case "blockcloud" -> {
                var r = level.random;
                String name = "cloud" + (1 + r.nextInt(6));
                owner.build(name, new BlockPos(x + r.nextInt(128) - 64, y + (int)(r.nextDouble() * 30 - 15), z + r.nextInt(128) - 64), false, false);
            }
            case "blockcheckerboard" -> {
                Generation.write(level, new BlockPos(x + cell / 16, y, z + cell % 16), (dark ? Blocks.COAL_BLOCK : Blocks.WHITE_WOOL).defaultBlockState());
                if (++cell < 256) return false;
                dark = !dark;
            }
            case "blockbigworld" -> {
                // The old chunk writer indexed its two world slots with the leg
                // cursor. Later positions in each leg performed no writes.
                if (along >= 2) break;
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
                if (pos.getY() < 256) Generation.write(level, pos, sampledState);
                if (++cell / cube * stride < 256) return false;
            }
            default -> throw new IllegalStateException(kind);
        }
        cell = 0;
        if (++along == leg) {
            direction = (direction + 1) % 4;
            along = 0;
            if (++turns == 3) { leg++; turns = 0; }
        }
        return leg > rows;
    }
}
