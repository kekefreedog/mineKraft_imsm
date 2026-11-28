package com.kzarshenas.minekraft.imsm;

import com.google.gson.JsonParser;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Items;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.CreativeModeTabRegistry;
import net.neoforged.neoforge.registries.RegisterEvent;

@EventBusSubscriber(modid = Imsm.ID, value = Dist.CLIENT)
public class CreativeTabOrderCheck {
    private static final ResourceLocation FOREIGN = ResourceLocation.fromNamespaceAndPath("zz_imsm_fixture", "late");
    private static final ResourceLocation AFTER = ResourceLocation.fromNamespaceAndPath("zz_imsm_fixture", "after_late");
    @SubscribeEvent
    public static void register(RegisterEvent event) {
        boolean conflict = Boolean.getBoolean("imsm.verifyPreview");
        if (!conflict && !Boolean.getBoolean("imsm.verifyTabOrder")) return;
        event.register(Registries.CREATIVE_MODE_TAB, FOREIGN, () -> {
            var builder = CreativeModeTab.builder();
            if (conflict) builder.withTabsBefore(ResourceLocation.fromNamespaceAndPath(Imsm.ID, "livestructures"));
            return builder.icon(Items.STONE::getDefaultInstance).displayItems((args, output) -> output.accept(Items.STONE)).build();
        });
        event.register(Registries.CREATIVE_MODE_TAB, AFTER, () -> CreativeModeTab.builder().withTabsBefore(FOREIGN)
            .icon(Items.GRASS_BLOCK::getDefaultInstance).displayItems((args, output) -> output.accept(Items.GRASS_BLOCK)).build());
    }

    static void check() {
        var sorted = CreativeModeTabRegistry.getSortedCreativeModeTabs().stream().map(CreativeModeTabRegistry::getName).toList();
        List<ResourceLocation> expected;
        try (var reader = new InputStreamReader(Imsm.resource("tabs.json"), StandardCharsets.UTF_8)) {
            expected = JsonParser.parseReader(reader).getAsJsonObject().keySet().stream()
                .map(id -> ResourceLocation.fromNamespaceAndPath(Imsm.ID, id)).toList();
        } catch (java.io.IOException ex) { throw new java.io.UncheckedIOException(ex); }
        if (expected.size() != 21 || sorted.indexOf(FOREIGN) < 0 || sorted.indexOf(AFTER) <= sorted.indexOf(FOREIGN) || !sorted.subList(sorted.size()-21,sorted.size()).equals(expected))
            throw new AssertionError(sorted);
        System.out.println("IMSM_TAB_TAIL_OK " + sorted);
    }
}
