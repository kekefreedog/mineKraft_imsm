package com.kzarshenas.minekraft.imsm;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.*;
import net.minecraft.nbt.visitors.CollectFields;
import net.minecraft.nbt.visitors.FieldSelector;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.Util;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.core.SectionPos;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.minecraft.world.level.block.state.pattern.BlockInWorld;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.phys.*;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;

@EventBusSubscriber(modid = Imsm.ID, value = Dist.CLIENT)
public final class PlacementPreview {
    private static final Map<String, SchematicSize> SIZES = new HashMap<>();
    private static Preview visible;
    private static final int PENDING_DISTANCE = 64;
    private static final MultiBufferSource.BufferSource BUFFERS =
        MultiBufferSource.immediate(new ByteBufferBuilder(16384));

    // The client needs only three shorts from each template. Keep its cache independent
    // of the integrated server's decoded block arrays and mutable generation state.
    static SchematicSize size(String name) {
        return SIZES.computeIfAbsent(name, key -> {
            var fields = new CollectFields(new FieldSelector(ShortTag.TYPE, "Width"),
                new FieldSelector(ShortTag.TYPE, "Height"), new FieldSelector(ShortTag.TYPE, "Length"));
            try (var stream = Imsm.resource("structs/" + key + ".structure")) {
                NbtIo.parseCompressed(stream, fields, NbtAccounter.create(128L << 20));
            } catch (IOException ex) {
                throw new UncheckedIOException(key, ex);
            }
            if (fields.getMissingFieldCount() != 0) throw new IllegalStateException("Missing schematic dimensions in " + key);
            return SchematicSize.fromTag((CompoundTag) fields.getResult());
        });
    }

    static BoundingBox footprint(Imsm.Generator def, BlockPos placed) {
        if (def.remove() != null) {
            var r = def.remove();
            var last = Landscape.removalCell(placed.getX(), placed.getY(), placed.getZ(), r[0] * r[1] * r[2] - 1, r[1], r[2]);
            return BoundingBox.fromCorners(placed, last);
        }
        if (def.template() == null) return new BoundingBox(placed);
        var anchor = def.anchor(placed);
        if (def.slides() == 0) return size(def.template()).bounds(anchor);
        var frame = size(def.frameName(0)).bounds(def.firstFrameAnchor(anchor));
        if (def.moving()) return frame;
        return BoundingBox.encapsulatingBoxes(List.of(size(def.template()).bounds(anchor), frame)).orElseThrow();
    }

    record Preview(BoundingBox box, boolean allowed, Component label) {
        void draw(PoseStack pose, VertexConsumer lines, Vec3 camera) {
            var relative = AABB.of(box).move(-camera.x, -camera.y, -camera.z).inflate(0.002);
            LevelRenderer.renderLineBox(pose, lines, relative, allowed ? 0.2F : 1F, allowed ? 1F : 0.24F, 0.25F, 1F);
        }
    }

    static Preview describe(Imsm.Generator def, BlockPos pos, boolean canPlace, int minBuildY, int maxBuildY) {
        if (def.template() == null && def.remove() == null) {
            var label = Component.translatable("preview.minekraft_imsm." + def.id());
            if (!canPlace) label.append(Component.translatable("preview.minekraft_imsm.blocked"));
            return new Preview(new BoundingBox(pos), canPlace, label);
        }
        var bounds = new BuildBounds(minBuildY, maxBuildY);
        bounds.include(footprint(def, pos));
        return describe(bounds, pos, canPlace);
    }

    private static Preview describe(BuildBounds bounds, BlockPos pos, boolean canPlace) {
        var box = bounds.writable();
        if (box == null) return new Preview(new BoundingBox(pos), false, Component.translatable("preview.minekraft_imsm.outside"));
        var label = Component.translatable("preview.minekraft_imsm.size", box.getXSpan(), box.getYSpan(), box.getZSpan());
        if (!canPlace) label.append(Component.translatable("preview.minekraft_imsm.blocked"));
        else if (bounds.clipped()) label.append(Component.translatable("preview.minekraft_imsm.clipped"));
        return new Preview(box, canPlace && !bounds.clipped(), label);
    }

    static Preview staged(ClientLevel level, Imsm.Generator def, BlockPos pos, PendingGenerators.Entry cached) {
        int minY = level.getMinBuildHeight(), maxY = level.getMaxBuildHeight();
        if (!def.landscape()) return describe(def, pos, true, minY, maxY);
        var plan = LandscapeBlock.plan(level, pos, def.id());
        if (!plan.equals(cached.plan)) {
            cached.plan = plan;
            // Read the six headers on the client thread. Workers use immutable geometry only.
            var sizes = new HashMap<String, SchematicSize>();
            if (def.id().equals("blockcloud")) LandscapePlan.CLOUDS.forEach(name -> sizes.put(name, size(name)));
            Supplier<BuildBounds> compute = () -> plan.bounds(def.id(), pos, sizes::get, minY, maxY);
            cached.bounds = plan.rows() > 64 ? CompletableFuture.supplyAsync(compute, Util.backgroundExecutor())
                : CompletableFuture.completedFuture(compute.get());
        }
        var bounds = cached.bounds.getNow(null);
        return bounds == null ? null : describe(bounds, pos, true);
    }

    public static boolean targetsPending(Minecraft mc, BlockHitResult hit) {
        return mc.level != null && mc.level.getBlockState(hit.getBlockPos()).getBlock() instanceof GeneratorBlock target
            && target.generator.stagesBuild() && !Imsm.INSTANT_BUILD.get();
    }

    static Preview aimed(Minecraft mc) {
        var player = mc.player;
        var level = mc.level;
        if (player == null || level == null || mc.screen != null || mc.options.hideGui || !Imsm.PLACEMENT_PREVIEW.get()
                || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return null;
        if (targetsPending(mc, hit)) return null;
        for (var hand : InteractionHand.values()) {
            var stack = player.getItemInHand(hand);
            if (!(stack.getItem() instanceof GeneratorBlock.Item item)) continue;
            var ctx = new BlockPlaceContext(player, hand, stack, hit);
            var pos = ctx.getClickedPos();
            boolean canPlace = !player.isSpectator() && !player.getCooldowns().isOnCooldown(item)
                && level.getWorldBorder().isWithinBounds(hit.getBlockPos()) && level.isInWorldBounds(pos)
                && (player.getAbilities().mayBuild || stack.canPlaceOnBlockInAdventureMode(new BlockInWorld(level, hit.getBlockPos(), false)))
                && item.permitsPlacement(ctx);
            return describe(((GeneratorBlock) item.getBlock()).generator, pos, canPlace,
                level.getMinBuildHeight(), level.getMaxBuildHeight());
        }
        return null;
    }

    @SubscribeEvent
    public static void chunkLoaded(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ClientLevel && event.getChunk() instanceof LevelChunk chunk)
            PendingGenerators.received(chunk);
    }

    private static void pending(Minecraft mc, RenderLevelStageEvent event) {
        if (PendingGenerators.isEmpty()) return;
        var camera = event.getCamera().getPosition();
        int centerX = SectionPos.posToSectionCoord(camera.x), centerZ = SectionPos.posToSectionCoord(camera.z);
        int radius = PENDING_DISTANCE / 16;
        for (int x = centerX - radius; x <= centerX + radius; x++) for (int z = centerZ - radius; z <= centerZ + radius; z++) {
            var chunk = mc.level.getChunkSource().getChunkNow(x, z);
            var positions = chunk == null ? null : PendingGenerators.positions(chunk);
            if (positions == null) continue;
            for (var it = positions.entrySet().iterator(); it.hasNext();) {
                var entry = it.next();
                var pos = entry.getKey();
                if (!(chunk.getBlockState(pos).getBlock() instanceof GeneratorBlock block) || !block.generator.stagesBuild()) {
                    it.remove();
                    continue;
                }
                if (pos.distToCenterSqr(camera) > PENDING_DISTANCE * PENDING_DISTANCE) continue;
                var preview = staged(mc.level, block.generator, pos, entry.getValue());
                if (preview == null) continue;
                if (!event.getFrustum().isVisible(AABB.of(preview.box()).minmax(new AABB(pos).inflate(1)))) continue;
                var pose = event.getPoseStack();
                preview.draw(pose, BUFFERS.getBuffer(RenderType.lines()), camera);
                pose.pushPose();
                pose.translate(pos.getX() + 0.5 - camera.x, pos.getY() + 1.35 - camera.y, pos.getZ() + 0.5 - camera.z);
                pose.mulPose(event.getCamera().rotation());
                pose.scale(0.025F, -0.025F, 0.025F);
                mc.font.drawInBatch(preview.label(), -mc.font.width(preview.label()) / 2F, 0,
                    preview.allowed() ? 0xff82ff83 : 0xffff8983, true, pose.last().pose(), BUFFERS,
                    Font.DisplayMode.NORMAL, 0, LightTexture.FULL_BRIGHT);
                pose.popPose();
            }
            if (positions.isEmpty()) PendingGenerators.forget(chunk);
        }
    }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_BLOCK_ENTITIES) return;
        var mc = Minecraft.getInstance();
        visible = aimed(mc);
        if (mc.level == null || mc.options.hideGui || !Imsm.PLACEMENT_PREVIEW.get()) return;
        pending(mc, event);
        if (visible != null)
            visible.draw(event.getPoseStack(), BUFFERS.getBuffer(RenderType.lines()), event.getCamera().getPosition());
        BUFFERS.endBatch();
    }

    @SubscribeEvent
    public static void dimensions(RenderGuiEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (visible == null || mc.level == null || mc.screen != null || mc.options.hideGui) return;
        var gui = event.getGuiGraphics();
        gui.drawCenteredString(mc.font, visible.label(), gui.guiWidth() / 2, gui.guiHeight() / 2 + 12,
            visible.allowed() ? 0xff82ff83 : 0xffff8983);
    }
}
