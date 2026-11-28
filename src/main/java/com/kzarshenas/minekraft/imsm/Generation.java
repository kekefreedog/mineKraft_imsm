package com.kzarshenas.minekraft.imsm;

import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.core.*;
import net.minecraft.nbt.*;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

final class Generation extends SavedData {
    static final UUID CONSOLE = new UUID(0, 0);
    private final Map<UUID, Owner> owners = new LinkedHashMap<>();
    private static int turn;
    record Placement(String id, long pos) {}

    static class Owner {
        UUID uuid;
        ArrayDeque<BuildJob> builds = new ArrayDeque<>();
        ArrayDeque<Landscape> terrain = new ArrayDeque<>();
        ArrayDeque<Placement> placements = new ArrayDeque<>();
        ArrayList<Animation> live = new ArrayList<>();
        Map<String,Boolean> replace = new HashMap<>();
        Map<String,Integer> rows = new HashMap<>();
        int scale = 2;
        ArrayList<Long> glass = new ArrayList<>();
        long previewAnchor;
        Maze.Setup mazeSetup;
        Maze maze;
        UUID distanceInput;
        // The old port only remembered a completed undo target during the current session.
        transient BuildJob last;
        UUID pendingUndo;
        transient ServerLevel level;
        transient boolean awake;
        transient int queueTurn, frameTurn;
        transient boolean framesReady;
        transient boolean paused;

        ServerPlayer player() { return level.getPlayerByUUID(uuid) instanceof ServerPlayer p ? p : null; }
        void tell(String line) {
            var player = player();
            if (player != null) player.sendSystemMessage(Component.literal(line));
            else if (uuid.equals(CONSOLE)) Imsm.LOG.info("{}", line);
        }
        BuildJob build(String name, BlockPos anchor, boolean air, boolean remember) {
            var job = new BuildJob(name, anchor, air);
            write(level, anchor, Blocks.AIR.defaultBlockState());
            builds.add(job);
            if (remember) { last = job; pendingUndo = job.id; }
            return job;
        }
        void undo() {
            if (last == null) { tell("You didn't place a structure to undo."); return; }
            int count = last.written();
            builds.remove(last);
            if (last.placed) {
                var clear = new BuildJob(last.name, BlockPos.of(last.origin), last.air);
                clear.limit = count;
                clear.removing = true;
                builds.addFirst(clear);
            } else {
                eraseFallback(last.name, BlockPos.of(last.origin));
            }
            last = null;
            pendingUndo = null;
            tell("Removing the last structure (" + count + " template cells).");
        }
        void eraseFallback(String name, BlockPos anchor) {
            // ServerRuntime passed (Length, Width, Height) to its fallback X/Y/Z loops.
            var t = Template.get(name);
            var end = t.corner(anchor).offset(t.length - 1, 0, t.height - 1);
            terrain.addFirst(new Landscape(end, t.length, t.width, t.height));
        }
        void clearPreview() {
            for (long value : glass) {
                var pos = BlockPos.of(value);
                if (level.getBlockState(pos).is(Blocks.GLASS)) write(level, pos, Blocks.AIR.defaultBlockState());
            }
            glass.clear();
        }
        boolean active() {
            return framesReady || !placements.isEmpty() || !builds.isEmpty() || !terrain.isEmpty() || maze != null;
        }
        boolean step() {
            if (!placements.isEmpty()) {
                var next = placements.removeFirst();
                var pos = BlockPos.of(next.pos);
                if (level.getBlockState(pos).getBlock() instanceof GeneratorBlock block && block.generator.id().equals(next.id)
                        && (!block.generator.stagesBuild() || Imsm.INSTANT_BUILD.get()))
                    Controls.activate(this, block.generator, pos, net.minecraft.world.item.ItemStack.EMPTY);
                return true;
            }
            if (framesReady && (builds.isEmpty() && terrain.isEmpty() && maze == null || (frameTurn++ & 1) == 0)) {
                for (var animation : live) if (animation.ready) { animation.step(this); break; }
                framesReady = live.stream().anyMatch(a -> a.ready);
                return true;
            }
            // Alternate procedural work and schematics so their sub-builds can progress.
            if (!builds.isEmpty() && ((queueTurn++ & 1) == 0 || terrain.isEmpty() && maze == null)) {
                var job = builds.getFirst();
                if (job.step(level)) {
                    builds.removeFirst();
                    if (job.id.equals(pendingUndo)) pendingUndo = null;
                    if (uuid.equals(CONSOLE)) tell("Completed " + (job.removing ? "removal of " : "") + job.name);
                }
            } else if (!terrain.isEmpty()) {
                if (terrain.getFirst().step(this)) terrain.removeFirst();
            } else if (maze != null && maze.step(this)) {
                maze = null;
                tell("A random maze has been generated!");
            }
            return true;
        }
    }

    static Generation data(ServerLevel level) {
        return level.getDataStorage().computeIfAbsent(new Factory<>(Generation::new, Generation::load), Imsm.ID);
    }
    static Owner owner(ServerPlayer p) { return owner(p.serverLevel(), p.getUUID()); }
    static Owner owner(ServerLevel level, UUID uuid) {
        var data = data(level);
        var o = data.owners.computeIfAbsent(uuid, key -> { var owner = new Owner(); owner.uuid = key; return owner; });
        o.level = level;
        o.awake = true;
        data.setDirty();
        return o;
    }
    static Owner dialogue(ServerPlayer player) {
        var data = data(player.serverLevel());
        var o = data.owners.get(player.getUUID());
        if (o == null || o.mazeSetup == null && o.distanceInput == null) return null;
        return owner(player);
    }
    static void clearPreviewAt(ServerLevel level, BlockPos pos) {
        var data = data(level);
        for (var o : data.owners.values()) if (!o.glass.isEmpty() && o.previewAnchor == pos.asLong()) {
            o.level = level;
            o.clearPreview();
            data.setDirty();
        }
    }
    static final int MIN_GENERATION_Y = 0, MAX_GENERATION_Y = 255;
    static boolean canPlace(ServerLevel level, BlockPos pos) {
        return pos.getY() >= MIN_GENERATION_Y && pos.getY() <= MAX_GENERATION_Y && level.isInWorldBounds(pos);
    }
    static void write(ServerLevel level, BlockPos pos, BlockState state) {
        if (canPlace(level,pos) && state != level.getBlockState(pos))
            level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
    }

    static void tick(ServerTickEvent.Post event) {
        var ready = new ArrayList<Owner>();
        for (var level : event.getServer().getAllLevels()) {
            var data = data(level);
            for (var o : data.owners.values()) {
                o.level = level;
                if (o.paused) continue;
                var p = o.player();
                if (p != null || o.uuid.equals(CONSOLE)) o.awake = true;
                o.framesReady = false;
                if (p != null && !o.live.isEmpty()) {
                    try {
                        for (var it = o.live.iterator(); it.hasNext();) {
                            var live = it.next();
                            if (live.done || live.tick(o, p)) { data.setDirty(); if (live.done) it.remove(); }
                            if (live.ready) o.framesReady = true;
                        }
                    } catch (RuntimeException ex) { pause(o, ex); }
                }
                if (o.awake && !o.paused && o.active()) ready.add(o);
            }
        }
        int remaining = Imsm.CELLS.get();
        long deadline = System.nanoTime() + 1_000_000L * Imsm.MILLIS.get();
        if (!ready.isEmpty()) Collections.rotate(ready, -Math.floorMod(turn++, ready.size()));
        while (!ready.isEmpty() && remaining > 0 && System.nanoTime() < deadline) {
            for (var it = ready.iterator(); it.hasNext();) {
                var o = it.next();
                try {
                    data(o.level).setDirty();
                    for (int i = 0; i < 128 && remaining > 0 && System.nanoTime() < deadline && o.active(); i++) {
                        remaining--;
                        o.step();
                    }
                } catch (RuntimeException ex) { pause(o, ex); }
                if (!o.active() || o.paused) it.remove();
            }
        }
    }
    private static void pause(Owner o, RuntimeException ex) {
        o.paused = true;
        Imsm.LOG.error("Paused IMSM jobs for {} in {}", o.uuid, o.level.dimension().location(), ex);
        o.tell("IMSM paused your jobs after a generation error. See the server log.");
    }
    static void stopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        for (var level : event.getServer().getAllLevels()) clearPreviews(level);
    }
    static void unload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level) clearPreviews(level);
    }
    private static void clearPreviews(ServerLevel level) {
        var data = data(level);
        for (var o : data.owners.values()) {
            o.level = level;
            if (!o.glass.isEmpty()) { o.clearPreview(); data.setDirty(); }
        }
    }

    @Override public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        var list = new ListTag();
        for (var o : owners.values()) list.add(new ByteArrayTag(Imsm.JSON.toJson(o).getBytes(StandardCharsets.UTF_8)));
        tag.put("owners", list);
        return tag;
    }
    private static Generation load(CompoundTag tag, HolderLookup.Provider registries) {
        var data = new Generation();
        for (var raw : tag.getList("owners", Tag.TAG_BYTE_ARRAY)) {
            var o = Imsm.JSON.fromJson(new String(((ByteArrayTag)raw).getAsByteArray(), StandardCharsets.UTF_8), Owner.class);
            for (var j : o.builds) if (j.id.equals(o.pendingUndo)) o.last = j;
            data.owners.put(o.uuid, o);
        }
        return data;
    }
}
