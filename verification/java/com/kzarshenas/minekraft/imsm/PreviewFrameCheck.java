package com.kzarshenas.minekraft.imsm;

import java.io.IOException;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Screenshot;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.*;
import org.lwjgl.glfw.GLFW;

@EventBusSubscriber(modid = Imsm.ID, value = Dist.CLIENT)
public final class PreviewFrameCheck {
    private static final BlockPos SUPPORT = new BlockPos(1000, 160, 1000);
    private static final BlockPos PENDING = SUPPORT.west(2);
    private static final boolean ENABLED = Boolean.getBoolean("imsm.verifyPreview");
    private static boolean prepared, captured;
    private static int step, ticks, requested = -1, receivedAt = -1;
    private static NativeImage before, beforeHud;
    enum Case {
        HOUSE, OFFHAND, SIDE, GRASS, BLOCKED, CLIPPED, DISABLED, MISS, EMPTY,
        PENDING_LOADED, PENDING_LOOK_AWAY, PENDING_RETARGETED, PENDING_TOGGLED,
        PENDING_REMOVED, PENDING_ADDED, PENDING_CHECKERBOARD, AFTER_BUILD;

        boolean pending() { return ordinal() >= PENDING_LOADED.ordinal(); }
        boolean aimAtPendingSite() { return pending() && this != PENDING_LOOK_AWAY && this != AFTER_BUILD; }
        BlockPos expectedTarget() {
            if (this == PENDING_REMOVED) return PENDING.below();
            if (this == AFTER_BUILD) return SUPPORT.above().south();
            return aimAtPendingSite() ? PENDING : SUPPORT;
        }
        boolean changesPendingBlock() {
            return this == PENDING_LOADED || this == PENDING_REMOVED || this == PENDING_ADDED || this == PENDING_CHECKERBOARD;
        }
        boolean red() { return this == BLOCKED || this == CLIPPED; }
        boolean hidden() {
            return this == DISABLED || this == MISS || this == EMPTY || this == PENDING_LOOK_AWAY
                || this == PENDING_TOGGLED || this == PENDING_REMOVED || this == AFTER_BUILD;
        }
    }
    private static final Case[] CASES = Case.values();

    @SubscribeEvent
    public static void prepare(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (!ENABLED) return;
        if (ticks == 0 && Boolean.getBoolean("imsm.hidePreviewWindow")) {
            long window = mc.getWindow().getWindow();
            GLFW.glfwHideWindow(window);
            if (GLFW.glfwGetWindowAttrib(window, GLFW.GLFW_VISIBLE) != GLFW.GLFW_FALSE)
                throw new AssertionError("Preview check window is still visible");
            System.out.println("IMSM_PREVIEW_WINDOW_HIDDEN");
        }
        if (++ticks % 200 == 0) {
            var player = mc.player;
            System.out.println("IMSM_PREVIEW_WAIT step=" + step + " screen=" + mc.screen
                + " pos=" + (player == null ? null : player.blockPosition())
                + " aim=" + (mc.hitResult instanceof BlockHitResult b ? b.getType() + " " + b.getBlockPos() : mc.hitResult));
            if (ticks >= 1400) throw new AssertionError("No preview frame in 1400 client ticks");
        }
        if (step >= CASES.length) return;
        var test = CASES[step];
        if (prepared && mc.player != null) {
            if (test.aimAtPendingSite()) {
                // The same ray hits the backing block after the generator is removed.
                mc.player.lookAt(EntityAnchorArgument.Anchor.EYES, Vec3.atBottomCenterOf(PENDING).add(0, 0.15, 0.3));
            } else {
                mc.player.setYRot(180);
                mc.player.setXRot(29);
            }
            if (test == Case.AFTER_BUILD && pressStage < 5) checkPresses(mc);
        }
        if (prepared || mc.player == null || mc.level == null || mc.getSingleplayerServer() == null) return;
        prepared = true;
        CreativeTabOrderCheck.check();
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        server.execute(() -> {
            var player = server.getPlayerList().getPlayer(id);
            player.setGameMode(GameType.CREATIVE);
            var level = player.serverLevel();
            // A previous run intentionally built this house at the end of the input check.
            var house = Template.get("blockhouse").dimensions.bounds(SUPPORT.above());
            for (var p : BlockPos.betweenClosed(house.minX(),house.minY(),house.minZ(),house.maxX(),house.maxY(),house.maxZ()))
                level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
            for (var p : BlockPos.betweenClosed(SUPPORT.offset(-2, 0, -2), SUPPORT.offset(2, 6, 4)))
                level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
            level.setBlockAndUpdate(PENDING.below(), Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(SUPPORT, Blocks.STONE.defaultBlockState());
            level.setBlockAndUpdate(SUPPORT.east(), Blocks.DIRT.defaultBlockState());
            level.setBlockAndUpdate(SUPPORT.east().above(), Blocks.SHORT_GRASS.defaultBlockState());
            level.setBlockAndUpdate(SUPPORT.south(3), Blocks.STONE.defaultBlockState());
            player.connection.teleport(SUPPORT.getX() + 0.5, SUPPORT.getY() + 1, SUPPORT.getZ() + 3.5, 180, 29);
        });
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void before(RenderLevelStageEvent event) {
        if (!ENABLED || step >= CASES.length || event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var mc = Minecraft.getInstance();
        if (!prepared || mc.screen != null || mc.player == null || !mc.player.blockPosition().equals(SUPPORT.south(3).above())) return;
        var test = CASES[step];
        if (test == Case.AFTER_BUILD && pressStage < 5) return;
        if (!test.pending() && !mc.level.isEmptyBlock(PENDING)) return;
        var hand = test == Case.OFFHAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND;
        var id = test == Case.CLIPPED ? "remover16" : "blockhouse";
        var item = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath(Imsm.ID, id));
        mc.player.setItemInHand(InteractionHand.MAIN_HAND, ItemStack.EMPTY);
        mc.player.setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
        if (!test.pending() && test != Case.EMPTY) mc.player.setItemInHand(hand, new ItemStack(item));
        if (test.changesPendingBlock()) {
            String name = test == Case.PENDING_CHECKERBOARD ? "blockcheckerboard" : "blockhouse";
            var pendingState = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath(Imsm.ID, name)).defaultBlockState();
            if (requested != step) {
                requested = step;
                receivedAt = -1;
                var server = mc.getSingleplayerServer();
                var uuid = mc.player.getUUID();
                server.execute(() -> {
                    var viewer = server.getPlayerList().getPlayer(uuid);
                    var level = viewer.serverLevel();
                    if (test == Case.PENDING_LOADED) {
                        // A migrated block arrives as ordinary chunk data, without a placement event.
                        var chunk = level.getChunkAt(PENDING);
                        chunk.setBlockState(PENDING, pendingState, false);
                        viewer.connection.send(new ClientboundLevelChunkWithLightPacket(chunk, level.getLightEngine(), null, null));
                    } else {
                        level.setBlockAndUpdate(PENDING, test == Case.PENDING_REMOVED ? Blocks.AIR.defaultBlockState() : pendingState);
                        if (test == Case.PENDING_CHECKERBOARD) {
                            Generation.owner(viewer).rows.put(name,1);
                            pendingState.getBlock().setPlacedBy(level,PENDING,pendingState,viewer,new ItemStack(pendingState.getBlock()));
                        }
                    }
                });
            }
            var expectedBlock = test == Case.PENDING_REMOVED ? Blocks.AIR : pendingState.getBlock();
            if (!mc.level.getBlockState(PENDING).is(expectedBlock)) return;
            if (test == Case.PENDING_CHECKERBOARD) {
                if (LandscapeBlock.plan(mc.level, PENDING, name).rows() != 1) return;
                var preview = PlacementPreview.staged(mc.level,Imsm.CATALOG.get(name),PENDING,new PendingGenerators.Entry());
                if (preview.box().getXSpan()!=32 || preview.box().getYSpan()!=1 || preview.box().getZSpan()!=32)
                    throw new AssertionError("Synced checkerboard " + preview);
            }
            if (receivedAt < 0) receivedAt = ticks;
            if (ticks - receivedAt < 15) return;
        }
        var expectedHit = test.expectedTarget();
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK
            || !expectedHit.equals(hit.getBlockPos())) return;
        if (test == Case.PENDING_LOOK_AWAY || test == Case.PENDING_RETARGETED || test == Case.PENDING_TOGGLED) {
            var house = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath(Imsm.ID, "blockhouse"));
            if (!mc.level.getBlockState(PENDING).is(house))
                throw new AssertionError(test + " requires the same pending house to remain in view");
        }
        if (test == Case.AFTER_BUILD && !mc.level.getBlockState(expectedHit).is(Blocks.COBBLESTONE)) return;
        var pos = switch (test) {
            case GRASS -> SUPPORT.east().above();
            case BLOCKED -> SUPPORT.south(3);
            default -> SUPPORT;
        };
        var face = test == Case.SIDE ? Direction.WEST : Direction.UP;
        if (test == Case.GRASS || test == Case.SIDE || test == Case.BLOCKED)
            mc.hitResult = new BlockHitResult(Vec3.atCenterOf(pos), face, pos, false);
        if (test == Case.MISS) mc.hitResult = BlockHitResult.miss(hit.getLocation(), hit.getDirection(), hit.getBlockPos());
        Imsm.PLACEMENT_PREVIEW.set(test != Case.DISABLED && test != Case.PENDING_TOGGLED);
        var actual = PlacementPreview.aimed(mc);
        if (test.hidden() || test.pending()) {
            if (actual != null) throw new AssertionError(test);
        } else {
            var anchor = test == Case.GRASS ? pos : pos.relative(face);
            var expected = PlacementPreview.describe(Imsm.CATALOG.get(id), anchor, test != Case.BLOCKED, -64, 320);
            if (!expected.equals(actual)) throw new AssertionError(test + " expected " + expected + " got " + actual);
        }
        before = Screenshot.takeScreenshot(mc.getMainRenderTarget());
    }

    private static int pressStage, firstPress;
    private static void checkPresses(Minecraft mc) {
        var player = mc.player;
        var server = mc.getSingleplayerServer();
        var key = mc.options.keyUse.getKey();
        var house = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath(Imsm.ID,"blockhouse"));
        var placed = SUPPORT.above();
        var corner = placed.offset(-5,0,-7);
        switch (pressStage) {
            case 0 -> {
                var id = player.getUUID();
                server.execute(() -> {
                    var viewer = server.getPlayerList().getPlayer(id);
                    viewer.serverLevel().setBlockAndUpdate(placed,Blocks.AIR.defaultBlockState());
                    viewer.serverLevel().setBlockAndUpdate(corner,Blocks.AIR.defaultBlockState());
                    viewer.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(house));
                    viewer.inventoryMenu.sendAllDataToRemote();
                });
                pressStage++;
            }
            case 1 -> {
                if (!player.getMainHandItem().is(house.asItem()) || !(mc.hitResult instanceof BlockHitResult hit)
                    || !hit.getBlockPos().equals(SUPPORT) || !mc.level.isEmptyBlock(corner)) return;
                KeyMapping.set(key,true);
                KeyMapping.click(key);
                firstPress=ticks;
                pressStage++;
            }
            case 2 -> {
                if (ticks-firstPress < 24) return;
                if (!mc.level.getBlockState(placed).is(house) || !mc.level.isEmptyBlock(corner)
                    || !(mc.hitResult instanceof BlockHitResult hit) || !hit.getBlockPos().equals(placed))
                    throw new AssertionError("Holding use must leave the targeted house generator pending");
                KeyMapping.set(key,false);
                pressStage++;
            }
            case 3 -> {
                KeyMapping.set(key,true);
                KeyMapping.click(key);
                pressStage++;
            }
            case 4 -> {
                KeyMapping.set(key,false);
                if (!mc.level.getBlockState(corner).is(Blocks.COBBLESTONE) || mc.level.getBlockState(placed).is(house)) return;
                pressStage++;
                System.out.println("IMSM_DISTINCT_CLICKS_OK held 24 ticks, released, clicked again, house built");
            }
        }
    }

    private static boolean samePixels(NativeImage source, NativeImage after) {
        for (int y = 0; y < after.getHeight(); y++) {
            for (int x = 0; x < after.getWidth(); x++) {
                if (after.getPixelRGBA(x, y) != source.getPixelRGBA(x, y)) return false;
            }
        }
        return true;
    }

    private static int changed(NativeImage source, NativeImage after, boolean red) {
        int changed = 0;
        for (int y = 0; y < after.getHeight(); y++) for (int x = 0; x < after.getWidth(); x++) {
            int pixel = after.getPixelRGBA(x, y);
            if (pixel == source.getPixelRGBA(x, y)) continue;
            int r = pixel & 255, g = pixel >> 8 & 255, b = pixel >> 16 & 255;
            if (red ? r > g + 50 && r > b + 50 : g > r + 50 && g > b + 50) changed++;
        }
        return changed;
    }

    private static int labelPixels(NativeImage image) {
        int count = 0;
        for (int y = 0; y < image.getHeight(); y++) for (int x = 0; x < image.getWidth(); x++) {
            int pixel = image.getPixelRGBA(x, y);
            if (before.getPixelRGBA(x, y) == pixel) continue;
            int r = pixel & 255, g = pixel >> 8 & 255, b = pixel >> 16 & 255;
            if (r > 90 && b > 90 && g > r + 40 && g > b + 40) count++;
        }
        return count;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void after(RenderLevelStageEvent event) throws IOException {
        if (before == null || event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var mc = Minecraft.getInstance();
        try (var after = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            int green = changed(before, after, false), red = changed(before, after, true);
            var test = CASES[step];
            boolean matches = test.hidden() ? samePixels(before, after) : test.red() ? red >= 15 && green == 0 : green >= 15 && red == 0;
            if (!matches)
                throw new AssertionError(CASES[step] + " outline pixels green=" + green + " red=" + red);
            if (test.pending() && !test.hidden()) {
                int textPixels = labelPixels(after);
                if (textPixels < 10 || green - textPixels < 15) {
                    before.writeToFile(mc.gameDirectory.toPath().resolve("label-before.png"));
                    after.writeToFile(mc.gameDirectory.toPath().resolve("label-after.png"));
                    throw new AssertionError(test + " green pixels=" + green + ", world label pixels=" + textPixels);
                }
                System.out.println("IMSM_PENDING_WORLD_LABEL " + test + " pixels=" + textPixels);
            }
            System.out.printf("IMSM_PREVIEW_FRAME %s green=%d red=%d%n", CASES[step], green, red);
        } finally {
            before.close();
            before = null;
        }
        captured = true;
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void beforeHud(RenderGuiEvent.Post event) {
        if (!captured) return;
        event.getGuiGraphics().flush();
        beforeHud = Screenshot.takeScreenshot(Minecraft.getInstance().getMainRenderTarget());
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void hud(RenderGuiEvent.Post event) throws IOException {
        if (!captured) return;
        captured = false;
        var mc = Minecraft.getInstance();
        event.getGuiGraphics().flush();
        try (var frame = Screenshot.takeScreenshot(mc.getMainRenderTarget())) {
            int pixels = changed(beforeHud, frame, CASES[step].red());
            boolean expectHud = !CASES[step].hidden() && !CASES[step].pending();
            if (expectHud ? pixels < 10 : !samePixels(beforeHud, frame)) throw new AssertionError(CASES[step] + " HUD pixels=" + pixels);
            System.out.printf("IMSM_PREVIEW_HUD %s pixels=%d%n", CASES[step], pixels);
            frame.writeToFile(mc.gameDirectory.toPath().resolve("preview-" + CASES[step].name().toLowerCase(java.util.Locale.ROOT) + ".png"));
        }
        beforeHud.close();
        beforeHud = null;
        if (++step == CASES.length) {
            System.out.println("IMSM_PREVIEW_FRAMEBUFFER_OK " + CASES.length + " cases");
            mc.stop();
        }
    }
}
