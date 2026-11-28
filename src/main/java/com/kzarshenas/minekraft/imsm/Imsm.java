package com.kzarshenas.minekraft.imsm;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.mojang.logging.LogUtils;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.registries.*;
import org.slf4j.Logger;

@Mod(Imsm.ID)
public final class Imsm {
    static final String ID = "minekraft_imsm";
    static final Gson JSON = new Gson();
    static final Logger LOG = LogUtils.getLogger();
    static final Map<String, Generator> CATALOG = new LinkedHashMap<>();
    static final ModConfigSpec.IntValue CELLS, MILLIS;
    private static final ModConfigSpec CONFIG;
    static {
        var config = new ModConfigSpec.Builder();
        config.push("generation");
        CELLS = config.defineInRange("blocksPerTick", 4096, 200, 65536);
        MILLIS = config.defineInRange("maxGenerationMillisPerTick", 10, 1, 40);
        config.pop();
        CONFIG = config.build();
    }

    record Generator(String id, String tab, String template, boolean air, int[] offset,
                     int slides, int delay, int[] shift, boolean loop, int[] remove) {}

    static InputStream resource(String name) {
        return Objects.requireNonNull(Imsm.class.getResourceAsStream("/imsm/" + name), name);
    }

    public Imsm(IEventBus bus, ModContainer container) throws Exception {
        var blocks = DeferredRegister.createBlocks(ID);
        var items = DeferredRegister.createItems(ID);
        var tabs = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, ID);
        var groups = new LinkedHashMap<String, List<DeferredItem<?>>>();
        try (var reader = new InputStreamReader(resource("generators.json"), StandardCharsets.UTF_8)) {
            for (var def : JSON.fromJson(reader, Generator[].class)) {
                if (CATALOG.put(def.id, def) != null) throw new IllegalStateException(def.id);
                var block = blocks.register(def.id, () -> new GeneratorBlock(def, BlockBehaviour.Properties.of().strength(1)));
                groups.computeIfAbsent(def.tab, t -> new ArrayList<>()).add(items.registerSimpleBlockItem(block));
            }
        }
        JsonObject icons;
        try (var reader = new InputStreamReader(resource("tabs.json"), StandardCharsets.UTF_8)) {
            icons = JSON.fromJson(reader, JsonObject.class);
        }
        ResourceLocation previous = null;
        for (var tab : icons.keySet()) {
            var preceding = previous;
            previous = ResourceLocation.fromNamespaceAndPath(ID, tab);
            var icon = ResourceLocation.fromNamespaceAndPath(ID, icons.get(tab).getAsString());
            var contents = groups.get(tab);
            tabs.register(tab, () -> {
                var builder = CreativeModeTab.builder();
                if (preceding != null) builder.withTabsBefore(preceding);
                return builder
                    .title(Component.translatable("itemGroup." + ID + "." + tab))
                    .icon(() -> BuiltInRegistries.ITEM.get(icon).getDefaultInstance())
                    .displayItems((params, output) -> contents.forEach(output::accept)).build();
            });
        }
        blocks.register(bus);
        items.register(bus);
        tabs.register(bus);
        container.registerConfig(ModConfig.Type.SERVER, CONFIG);
        NeoForge.EVENT_BUS.addListener(Generation::tick);
        NeoForge.EVENT_BUS.addListener(Generation::unload);
        NeoForge.EVENT_BUS.addListener(Generation::stopping);
        NeoForge.EVENT_BUS.addListener(Controls::register);
        NeoForge.EVENT_BUS.addListener(Controls::legacyRide);
        NeoForge.EVENT_BUS.addListener(Controls::chat);
    }
}
