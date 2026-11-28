package com.kzarshenas.minekraft.imsm;

import com.google.gson.JsonParser;
import com.mojang.serialization.Dynamic;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.SharedConstants;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixers;
import net.minecraft.util.datafix.fixes.References;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.*;

final class Template {
    private static final LinkedHashMap<String,Template> CACHE = new LinkedHashMap<>(16, 0.75f, true);
    private static int cachedCells;
    private static final BlockState[] PALETTE = new BlockState[4096];
    private static final String[] NAMES = new String[4096];
    static {
        try (var in = new InputStreamReader(Imsm.resource("legacy-blocks.json"), StandardCharsets.UTF_8)) {
            var table = JsonParser.parseReader(in).getAsJsonObject().getAsJsonObject("blocks");
            // All 952 original schematics use unsigned byte IDs (no AddBlocks arrays).
            for (int i = 0; i < NAMES.length; i++) {
                var value = table.get((i >> 4) + ":" + (i & 15));
                if (value != null) NAMES[i] = value.getAsString();
            }
        } catch (IOException ex) { throw new UncheckedIOException(ex); }
    }

    final int width, height, length, size;
    final ListTag tiles, entities;
    private final byte[] blocks, data;
    private final Map<Integer,BlockState> overrides = new HashMap<>();
    private final Map<Integer,CompoundTag> fixedTiles = new HashMap<>();
    private final Map<Integer,CompoundTag> fixedEntities = new HashMap<>();

    static Template get(String name) {
        var found = CACHE.get(name);
        if (found != null) return found;
        try (var input = Imsm.resource("structs/" + name + ".structure")) {
            found = new Template(NbtIo.readCompressed(input, NbtAccounter.create(128L << 20)));
        } catch (IOException ex) { throw new UncheckedIOException(name, ex); }
        CACHE.put(name, found);
        cachedCells += found.size;
        while (cachedCells > 16_000_000 && CACHE.size() > 1)
            cachedCells -= CACHE.pollFirstEntry().getValue().size;
        return found;
    }

    private Template(CompoundTag tag) {
        width = tag.getShort("Width");
        length = tag.getShort("Length");
        height = tag.getShort("Height");
        size = Math.multiplyExact(width * length, height);
        blocks = tag.getByteArray("Blocks");
        data = tag.getByteArray("Data");
        if (blocks.length != size || data.length != size) throw new IllegalArgumentException("Invalid schematic dimensions");
        tiles = tag.getList("TileEntities", Tag.TAG_COMPOUND);
        entities = tag.getList("Entities", Tag.TAG_COMPOUND);
        for (var value : tiles) {
            var tile = (CompoundTag)value;
            int index = (tile.getInt("y") * length + tile.getInt("z")) * width + tile.getInt("x");
            if (index < 0 || index >= size) continue;
            var special = flattenedTile(tile, data[index] & 15);
            if (special != null) overrides.put(index, special);
        }
    }

    // Both the old harvest position and the schematic center subtract floor(size / 2).
    BlockPos corner(BlockPos anchor) {
        return anchor.offset(1 - 2 * (width / 2), 0, 1 - 2 * (length / 2));
    }
    BlockPos position(BlockPos corner, int cell) {
        return corner.offset(cell % width, cell / width / length, cell / width % length);
    }
    boolean writes(int index, boolean replaceAir) { return replaceAir || blocks[index] != 0; }

    BlockState state(int index) {
        if (!overrides.isEmpty()) {
            var special = overrides.get(index);
            if (special != null) return special;
        }
        int id = blocks[index] & 255;
        var state = basic(index);
        // The two halves share properties that 1.8 stored in only one half.
        if (state.getBlock() instanceof DoorBlock) {
            boolean upper = (data[index] & 8) != 0;
            int other = index + (upper ? -1 : 1) * width * length;
            if (other >= 0 && other < size && (blocks[other] & 255) == id) {
                var lower = upper ? basic(other) : state;
                int top = data[upper ? index : other];
                return state.setValue(DoorBlock.FACING, lower.getValue(DoorBlock.FACING))
                    .setValue(DoorBlock.OPEN, lower.getValue(DoorBlock.OPEN))
                    .setValue(DoorBlock.HINGE, (top & 1) != 0 ? DoorHingeSide.RIGHT : DoorHingeSide.LEFT)
                    .setValue(DoorBlock.POWERED, (top & 2) != 0);
            }
        }
        if (id == 175 && (data[index] & 8) != 0 && index >= width * length && blocks[index-width*length] == blocks[index]) {
            var lower = basic(index-width*length);
            if (lower.hasProperty(DoublePlantBlock.HALF)) return lower.setValue(DoublePlantBlock.HALF, DoubleBlockHalf.UPPER);
        }
        return state;
    }

    private BlockState basic(int index) {
        int key = (blocks[index] & 255) << 4 | data[index] & 15;
        if (PALETTE[key] == null) {
            try {
                PALETTE[key] = BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK.asLookup(), NAMES[key], false).blockState();
            } catch (Exception ex) { throw new IllegalArgumentException("Invalid legacy palette entry " + key + " = " + NAMES[key], ex); }
        }
        return PALETTE[key];
    }

    private static BlockState flattenedTile(CompoundTag tag, int meta) {
        return switch (tag.getString("id")) {
            case "Music" -> Blocks.NOTE_BLOCK.defaultBlockState().setValue(NoteBlock.NOTE, Math.clamp((int)tag.getByte("note"), 0, 24));
            case "FlowerPot" -> {
                String plant = switch (tag.getString("Item")) {
                    case "minecraft:red_flower" -> new String[]{"poppy","blue_orchid","allium","azure_bluet","red_tulip","orange_tulip","white_tulip","pink_tulip","oxeye_daisy"}[tag.getInt("Data")];
                    case "minecraft:yellow_flower" -> "dandelion";
                    case "minecraft:red_mushroom" -> "red_mushroom";
                    case "minecraft:sapling" -> new String[]{"oak","spruce","birch","jungle","acacia","dark_oak"}[tag.getInt("Data")] + "_sapling";
                    default -> "";
                };
                yield plant.isEmpty() ? Blocks.FLOWER_POT.defaultBlockState() : vanilla("potted_" + plant);
            }
            case "Skull" -> {
                String[] kinds = {"skeleton_skull","wither_skeleton_skull","zombie_head","player_head","creeper_head","dragon_head"};
                String kind = kinds[tag.getByte("SkullType")];
                yield meta >= 2 && meta <= 5
                    ? vanilla(kind.replace("_head","_wall_head").replace("_skull","_wall_skull")).setValue(WallSkullBlock.FACING, Direction.from3DDataValue(meta))
                    : vanilla(kind).setValue(SkullBlock.ROTATION, tag.getByte("Rot") & 15);
            }
            default -> null;
        };
    }

    private static BlockState vanilla(String path) {
        return BuiltInRegistries.BLOCK.getOptional(ResourceLocation.withDefaultNamespace(path)).orElseThrow().defaultBlockState();
    }

    private static CompoundTag upgrade(CompoundTag tag, com.mojang.datafixers.DSL.TypeReference type) {
        int version = SharedConstants.getCurrentVersion().getDataVersion().getVersion();
        return (CompoundTag)DataFixers.getDataFixer().update(type, new Dynamic<>(NbtOps.INSTANCE, tag), 99, version).getValue();
    }

    void tile(ServerLevel level, BlockPos corner, int i) {
        var old = tiles.getCompound(i);
        var pos = corner.offset(old.getInt("x"), old.getInt("y"), old.getInt("z"));
        if (!Generation.canPlace(level,pos)) return;
        var tile = level.getBlockEntity(pos);
        if (tile == null) return; // Pots, note blocks and daylight detectors are now ordinary states.
        var fixed = fixedTiles.computeIfAbsent(i, n -> upgrade(old, References.BLOCK_ENTITY)).copy();
        fixed.putInt("x", pos.getX());
        fixed.putInt("y", pos.getY());
        fixed.putInt("z", pos.getZ());
        tile.loadWithComponents(fixed, level.registryAccess());
        tile.setChanged();
        level.sendBlockUpdated(pos, tile.getBlockState(), tile.getBlockState(), Block.UPDATE_CLIENTS);
    }

    void entity(ServerLevel level, BlockPos corner, int i) {
        var tag = fixedEntities.computeIfAbsent(i, n -> upgrade(entities.getCompound(n), References.ENTITY)).copy();
        tag.remove("UUID");
        var old = tag.getList("Pos", Tag.TAG_DOUBLE);
        var pos = new ListTag();
        pos.add(DoubleTag.valueOf(corner.getX() + old.getDouble(0)));
        pos.add(DoubleTag.valueOf(corner.getY() + old.getDouble(1)));
        pos.add(DoubleTag.valueOf(corner.getZ() + old.getDouble(2)));
        tag.put("Pos", pos);
        if (tag.contains("TileX")) {
            tag.putInt("TileX", corner.getX() + tag.getInt("TileX"));
            tag.putInt("TileY", corner.getY() + tag.getInt("TileY"));
            tag.putInt("TileZ", corner.getZ() + tag.getInt("TileZ"));
        }
        EntityType.create(tag, level).ifPresent(level::addFreshEntity);
    }
}
