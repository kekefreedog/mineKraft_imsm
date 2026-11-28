package com.kzarshenas.minekraft.imsm;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.chunk.LevelChunk;

// Only the client thread populates this index. A received chunk already contains
// every pending generator's ID and orientation, including in migrated saves.
final class PendingGenerators {
    static final class Entry {
        LandscapePlan plan;
        CompletableFuture<BuildBounds> bounds;
    }

    private static final WeakHashMap<LevelChunk, Map<BlockPos, Entry>> chunks = new WeakHashMap<>();

    static void add(LevelChunk chunk, BlockPos pos) {
        chunks.computeIfAbsent(chunk, unused -> new HashMap<>()).put(pos.immutable(), new Entry());
    }

    static void received(LevelChunk chunk) {
        chunks.remove(chunk);
        chunk.findBlocks(state -> state.getBlock() instanceof GeneratorBlock b && b.generator.stagesBuild(),
            (pos, state) -> add(chunk, pos));
    }

    static void forget(LevelChunk chunk) { chunks.remove(chunk); }
    static boolean isEmpty() { return chunks.isEmpty(); }
    static Map<BlockPos, Entry> positions(LevelChunk chunk) { return chunks.get(chunk); }
}
