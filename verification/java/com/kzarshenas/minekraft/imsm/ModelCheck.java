package com.kzarshenas.minekraft.imsm;

import com.google.gson.JsonParser;
import java.util.*;
import javax.imageio.ImageIO;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.renderer.block.model.BlockModel;
import net.minecraft.client.resources.model.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.util.profiling.InactiveProfiler;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.data.event.GatherDataEvent;

@EventBusSubscriber(modid = Imsm.ID, value = Dist.CLIENT)
public class ModelCheck {
    @SubscribeEvent
    public static void check(GatherDataEvent event) throws Exception {
        CreativeTabOrderCheck.check();
        PreviewGeometryCheck.run();
        var manager = event.getResourceManager(PackType.CLIENT_RESOURCES);
        var definitions = new HashMap<ResourceLocation, List<BlockStateModelLoader.LoadedJson>>();
        for (var e : manager.listResources("blockstates", id -> id.getPath().endsWith(".json")).entrySet())
            try (var reader = e.getValue().openAsReader()) {
                definitions.put(e.getKey(), List.of(new BlockStateModelLoader.LoadedJson("audit", JsonParser.parseReader(reader))));
            }
        var missing = BlockModel.fromString("{}");
        var required = new ArrayDeque<ResourceLocation>();
        var states = new HashSet<ModelResourceLocation>();
        new BlockStateModelLoader(definitions, InactiveProfiler.INSTANCE, missing, new BlockColors(), (id, model) -> {
            if (!id.id().getNamespace().equals(Imsm.ID)) return;
            if (model == missing || !states.add(id)) throw new AssertionError(id);
            required.addAll(model.getDependencies());
        }).loadAllBlockStates();
        var textures = new HashSet<ResourceLocation>();
        int items = 0;
        for (var key : BuiltInRegistries.ITEM.keySet()) if (key.getNamespace().equals(Imsm.ID)) {
            required.add(key.withPrefix("item/"));
            items++;
        }
        var models = new HashSet<ResourceLocation>();
        while (!required.isEmpty()) {
            var id = required.removeFirst();
            if (id.getPath().startsWith("builtin/") || !models.add(id)) continue;
            try (var reader = manager.openAsReader(id.withPath(p -> "models/" + p + ".json"))) {
                var json = JsonParser.parseReader(reader).getAsJsonObject();
                required.addAll(BlockModel.fromString(json.toString()).getDependencies());
                if (json.has("textures")) for (var texture : json.getAsJsonObject("textures").entrySet()) {
                    String name = texture.getValue().getAsString();
                    if (!name.startsWith("#")) textures.add(ResourceLocation.parse(name).withPath(p -> "textures/" + p + ".png"));
                }
            }
        }
        for (var id : textures) try (var stream = manager.open(id)) {
            if (ImageIO.read(stream) == null) throw new AssertionError(id);
        }
        if (states.size() != 852 || items != 852 || textures.isEmpty()) throw new AssertionError("Incomplete model graph");
        System.out.printf("IMSM_MODELS_OK %d states, %d items, %d models, %d textures, 0 missing%n", states.size(), items, models.size(), textures.size());
    }
}
