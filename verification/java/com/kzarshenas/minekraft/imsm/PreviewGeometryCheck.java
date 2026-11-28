package com.kzarshenas.minekraft.imsm;

import java.util.ArrayList;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.structure.BoundingBox;

final class PreviewGeometryCheck {
    private static BoundingBox job(String name, BlockPos anchor) {
        var job = new BuildJob(name, anchor, true);
        return BoundingBox.fromCorners(job.template.position(job.corner, 0), job.template.position(job.corner, job.limit - 1));
    }

    static void run() {
        int fixed = 0, markers = 0;
        var pos = new BlockPos(-128007, 96, 410003);
        for (var def : Imsm.CATALOG.values()) {
            var expected = new ArrayList<BoundingBox>();
            if (def.template() != null) {
                var anchor = def.anchor(pos);
                if (def.slides() == 0 || !def.moving()) expected.add(job(def.template(), anchor));
                if (def.slides() > 0) {
                    var animation = new Animation(def, anchor);
                    for (int i = 0; i < def.slides(); i++)
                        expected.add(job(def.template() + i, new BlockPos(animation.x, animation.y, animation.z)));
                }
                fixed++;
            } else if (def.remove() != null) {
                var d = def.remove();
                expected.add(BoundingBox.fromCorners(pos, pos.offset(1 - d[0], d[1] - 1, 1 - d[2])));
                fixed++;
            } else {
                expected.add(new BoundingBox(pos));
                markers++;
            }
            if (!PlacementPreview.footprint(def, pos).equals(BoundingBox.encapsulatingBoxes(expected).orElseThrow()))
                throw new AssertionError(def.id());
        }
        var house = Imsm.CATALOG.get("blockhouse");
        var clipped = PlacementPreview.describe(house, pos.atY(253), true, -64, 320);
        var outside = PlacementPreview.describe(house, pos.atY(-20), true, -64, 320);
        if (fixed != 847 || markers != 5 || clipped.allowed() || clipped.box().getYSpan() != 3
                || outside.allowed() || !outside.box().equals(new BoundingBox(pos.atY(-20)))) throw new AssertionError("build limits");
        System.out.printf("IMSM_PREVIEW_GEOMETRY_OK %d generation footprints, %d activation markers%n", fixed, markers);
    }
}
