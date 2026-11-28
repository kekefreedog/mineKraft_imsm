package com.kzarshenas.minekraft.imsm;

import java.util.List;
import java.util.function.Function;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** Settings fixed when a procedural generator is staged. No terrain is read to find its footprint. */
record LandscapePlan(int rows, int stride, long seed) {
    static final int CLOUD_LIFT = 30;
    static final int CHECKER_SIZE = 16;
    static final int MAGNIFIER_TOP = 255;
    static final int LEGS_PER_ROW = 3;
    static final int MAGNIFIER_TILES_PER_LEG = 2;
    static final List<String> CLOUDS = List.of("cloud1", "cloud2", "cloud3", "cloud4", "cloud5", "cloud6");
    private static final Direction[] DIRECTIONS = {Direction.SOUTH, Direction.EAST, Direction.NORTH, Direction.WEST};

    static LandscapePlan defaults(String kind, BlockPos pos) {
        return new LandscapePlan(Landscape.defaultRows(kind), stride(kind, 2), Mth.getSeed(pos));
    }

    static LandscapePlan configured(String kind, Generation.Owner owner, long seed) {
        return new LandscapePlan(owner.rows.getOrDefault(kind, Landscape.defaultRows(kind)), stride(kind, owner.scale), seed);
    }

    static int stride(String kind, int scale) {
        return switch (kind) { case "blockcloud" -> 64; case "blockbigworld" -> scale; default -> CHECKER_SIZE; };
    }

    static Direction direction(int index) { return DIRECTIONS[index % DIRECTIONS.length]; }

    record Cloud(String name, BlockPos anchor) {}

    static Cloud cloudAt(BlockPos elevatedTile, RandomSource random) {
        String name = CLOUDS.get(random.nextInt(CLOUDS.size()));
        return new Cloud(name, elevatedTile.offset(random.nextInt(128) - 64,
            (int)(random.nextDouble() * 30 - 15), random.nextInt(128) - 64));
    }

    static void seedTile(RandomSource random, long seed, int index) {
        random.setSeed(seed + 0x9E3779B97F4A7C15L * index);
    }

    // Check just the ends of every straight leg for rectangular tiles. Clouds
    // use the same numbered random draws as the server, including after a restart.
    BuildBounds bounds(String kind, BlockPos pos, Function<String, SchematicSize> sizes, int minY, int maxY) {
        boolean clouds = kind.equals("blockcloud");
        boolean magnifier = kind.equals("blockbigworld");
        var start = clouds ? pos.above(CLOUD_LIFT) : magnifier ? pos.atY(0) : pos;
        var random = clouds ? RandomSource.create(seed) : null;
        var result = new BuildBounds(minY, maxY);
        int leg = 0, index = 0;
        for (int length = 1; length <= rows; length++) {
            for (int turn = 0; turn < LEGS_PER_ROW; turn++, leg++) {
                var dir = direction(leg);
                if (clouds) {
                    for (int i = 1; i <= length; i++) {
                        seedTile(random, seed, index++);
                        var cloud = cloudAt(start.relative(dir, stride * i), random);
                        var box = sizes.apply(cloud.name()).bounds(cloud.anchor());
                        result.include(box);
                    }
                } else {
                    int count = magnifier ? Math.min(length, MAGNIFIER_TILES_PER_LEG) : length;
                    var tileOrigins = BoundingBox.fromCorners(start.relative(dir, stride), start.relative(dir, stride * count));
                    var box = new BoundingBox(tileOrigins.minX(), start.getY(), tileOrigins.minZ(),
                        tileOrigins.maxX() + stride - 1, magnifier ? MAGNIFIER_TOP : start.getY(), tileOrigins.maxZ() + stride - 1);
                    result.include(box);
                }
                start = start.relative(dir, stride * length);
            }
        }
        return result;
    }
}
