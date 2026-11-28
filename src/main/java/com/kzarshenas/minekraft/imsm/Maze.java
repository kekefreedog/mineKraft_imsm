package com.kzarshenas.minekraft.imsm;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.ChestBlockEntity;

final class Maze {
    static final class Setup {
        int stage, columns = 48, chests = 11, width = 8, height = 32, wall;
        boolean populate = true;
        long anchor;
        String prompt() {
            return switch (stage) {
                case 0 -> "Use default maze settings (1) or manual setup (2)?";
                case 1 -> "Map size (8–256)?";
                case 2 -> "Number of chests (0–" + columns * columns / 5 + ")?";
                case 3 -> "Wall width (1–256)?";
                case 4 -> "Wall height (1–256)?";
                case 5 -> "Wall material? 1 Mossy cobblestone, 2 Bedrock, 3 Obsidian, 4 Glass";
                default -> "Populate the glade with buildings and farms? 1 Yes, 2 No";
            };
        }
        boolean answer(Generation.Owner o, int n) {
            boolean valid = switch (stage) {
                case 0, 6 -> n == 1 || n == 2;
                case 1 -> n >= 8 && n <= 256;
                case 2 -> n >= 0 && n <= columns * columns / 5;
                case 3, 4 -> n >= 1 && n <= 256;
                default -> n >= 1 && n <= 4;
            };
            if (valid) {
                switch (stage) {
                    case 0 -> {
                        var p = o.player();
                        if (p != null) anchor = new BlockPos((int)p.getX(),(int)p.getY(),(int)p.getZ()).asLong();
                        if (n == 1) stage = 6;
                    }
                    case 1 -> columns = n * 3;
                    case 2 -> chests = n;
                    case 3 -> width = n;
                    case 4 -> height = n;
                    case 5 -> wall = n - 1;
                    case 6 -> populate = n == 1;
                }
                stage++;
            }
            if (stage == 7) {
                o.maze = new Maze(this);
                o.mazeSetup = null;
                o.tell("Generating the maze at your location.");
            } else o.tell(prompt());
            return true;
        }
    }

    private static final String[] LOOT = ("flint_and_steel arrow bow apple coal iron_sword wooden_sword stone_sword diamond_sword "
        + "golden_sword mushroom_stew iron_hoe wheat bread leather_boots leather_chestplate leather_helmet leather_leggings "
        + "chainmail_boots chainmail_chestplate chainmail_helmet chainmail_leggings iron_helmet iron_chestplate iron_leggings iron_boots "
        + "diamond_helmet diamond_chestplate diamond_leggings diamond_boots golden_helmet golden_chestplate golden_leggings golden_boots "
        + "porkchop cooked_porkchop golden_apple sugar_cane saddle snowball paper compass fishing_rod clock cod cooked_cod cake red_bed "
        + "cookie map beef cooked_beef chicken cooked_chicken rotten_flesh ender_pearl arrow carrot potato baked_potato poisonous_potato "
        + "golden_carrot skeleton_skull pumpkin_pie rabbit_stew rabbit lead mutton cooked_mutton arrow arrow arrow arrow arrow arrow map map map map map map").split(" ");
    private static final Block[] WALLS = {Blocks.MOSSY_COBBLESTONE, Blocks.BEDROCK, Blocks.OBSIDIAN, Blocks.GLASS};
    Setup setup;
    MazeLayout layout = new MazeLayout();
    int x, y, z, node, cell;
    boolean floor = true, scanning;
    int spiralX, spiralZ, direction, travelled, legs, legLength, finished;
    transient int lastPercent = -1;


    Maze(Setup setup) {
        this.setup = setup;
        layout.numOfColumns = setup.columns;
        layout.amountOfChests = setup.chests;
        layout.populateGlade = setup.populate;
        layout.initCollisions(true);
        int span = setup.width * layout.nodeRegister.length;
        var anchor = BlockPos.of(setup.anchor);
        x = anchor.getX() - span / 2; y = anchor.getY(); z = anchor.getZ() - span / 2;
    }
    boolean step(Generation.Owner owner) {
        int side = layout.nodeRegister.length, width = setup.width;
        int col = node % side, row = node / side;
        int type = layout.nodeRegister[col][row];
        var base = new BlockPos(x + col * width, y, z + row * width);
        if (floor) {
            boolean glade = Math.abs(col - setup.columns / 2) < layout.gladeSize && Math.abs(row - setup.columns / 2) < layout.gladeSize;
            Generation.write(owner.level, base.offset(cell / width, -1, cell % width), (glade ? Blocks.GRASS_BLOCK : Blocks.STONE_BRICKS).defaultBlockState());
            if (++cell < width * width) return false;
        } else if (type == 20) {
            // Already visited by the central spiral.
        } else if (type == 3) {
            var r = owner.level.random;
            var pos = base.offset(r.nextInt(Math.max(1,width-1)), 0, r.nextInt(Math.max(1,width-1)));
            Generation.write(owner.level, pos, Blocks.CHEST.defaultBlockState());
            if (owner.level.getBlockEntity(pos) instanceof ChestBlockEntity chest) {
                for (int slot = 0; slot < 27; slot++) if (r.nextFloat() < 0.2F)
                    chest.setItem(slot, new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.withDefaultNamespace(LOOT[r.nextInt(LOOT.length)]))));
            }
        } else if (type >= 9 && type <= 12 && width >= 8) {
            String name = switch (type) { case 9 -> "foodfarmeast"; case 10 -> "foodwheatnortheastsouthwest";
                case 11 -> "residentalmedium_densityroofwest"; default -> "residentalhigh_densitystonewest"; };
            owner.build(name, base.offset(16, type <= 10 ? -2 : -1, 16), true, true);
        } else if (type != 21) {
            var pos = base.offset(cell / width % width, cell / width / width, cell % width);
            Generation.write(owner.level, pos, (type == 0 ? WALLS[setup.wall] : Blocks.AIR).defaultBlockState());
            if (++cell < width * width * setup.height) return false;
        }
        cell = 0;
        if (floor) {
            if (++node < side * side) return false;
            floor = false;
        } else {
            if (type != 20) finished++;
            layout.nodeRegister[col][row] = 20;
            int percent = finished * 100 / (side * side);
            if (percent != lastPercent) {
                var player = owner.player();
                if (player != null) player.displayClientMessage(net.minecraft.network.chat.Component.literal("Maze Building Progress: " + percent + "%"),true);
                lastPercent = percent;
            }
            if (scanning) return ++node >= side * side;
        }
        // The original starts one cell south of the centre, grows a
        // square spiral, then scans remaining cells in X-fastest order.
        switch (direction) {
            case 0 -> spiralZ++;
            case 1 -> spiralX++;
            case 2 -> spiralZ--;
            case 3 -> spiralX--;
        }
        if (++travelled >= legLength) {
            travelled = 0;
            direction = (direction+1)%4;
            if (++legs == 2) { legs = 0; legLength++; }
        }
        int nextX = side/2+spiralX, nextZ = side/2+spiralZ;
        scanning = nextX < 0 || nextX >= side || nextZ < 0 || nextZ >= side;
        node = scanning ? 0 : nextZ*side+nextX;
        return false;
    }
}
