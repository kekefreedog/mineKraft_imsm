package com.kzarshenas.minekraft.imsm;

import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

/** The writable portion of a build's constituent volumes. Max build height is exclusive. */
final class BuildBounds {
    private final int minY, maxY;
    private BoundingBox writable;
    private boolean clipped;

    BuildBounds(int minBuildY, int maxBuildY) {
        minY = Math.max(minBuildY, Generation.MIN_GENERATION_Y);
        maxY = Math.min(maxBuildY - 1, Generation.MAX_GENERATION_Y);
    }

    void include(BoundingBox box) {
        int limit = Level.MAX_LEVEL_SIZE;
        int x0 = Math.max(-limit, box.minX()), x1 = Math.min(limit - 1, box.maxX());
        int z0 = Math.max(-limit, box.minZ()), z1 = Math.min(limit - 1, box.maxZ());
        int y0 = Math.max(minY, box.minY()), y1 = Math.min(maxY, box.maxY());
        clipped |= x0 != box.minX() || x1 != box.maxX() || y0 != box.minY() || y1 != box.maxY() || z0 != box.minZ() || z1 != box.maxZ();
        if (x0 > x1 || y0 > y1 || z0 > z1) return;
        var part = new BoundingBox(x0, y0, z0, x1, y1, z1);
        if (writable == null) writable = part;
        else writable.encapsulate(part);
    }

    BoundingBox writable() { return writable; }
    boolean clipped() { return clipped; }
}
