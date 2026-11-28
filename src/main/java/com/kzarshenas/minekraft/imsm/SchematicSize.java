package com.kzarshenas.minekraft.imsm;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

record SchematicSize(int width, int height, int length) {
    static SchematicSize fromTag(CompoundTag tag) {
        return new SchematicSize(tag.getShort("Width"), tag.getShort("Height"), tag.getShort("Length"));
    }

    // The legacy harvest position and schematic center each subtract floor(size / 2).
    BlockPos corner(BlockPos anchor) {
        return anchor.offset(1 - 2 * (width / 2), 0, 1 - 2 * (length / 2));
    }

    BoundingBox bounds(BlockPos anchor) {
        var min = corner(anchor);
        return BoundingBox.fromCorners(min, min.offset(width - 1, height - 1, length - 1));
    }
}
