package com.kzarshenas.minekraft.imsm.mixin;

import com.google.common.collect.Multimap;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.neoforge.common.CreativeModeTabRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = CreativeModeTabRegistry.class, remap = false)
abstract class CreativeTabOrder {
    @Shadow @Final private static Multimap<ResourceLocation, ResourceLocation> edges;

    // Registration of the first IMSM tab can precede other mods. Add its "tabs before"
    // constraints to NeoForge's graph after all registrants have supplied their edges.
    @Inject(method = "recalculateItemCreativeModeTabs", at = @At("HEAD"))
    private static void minekraft_imsm$orderCategories(CallbackInfo ci) {
        var first = ResourceLocation.fromNamespaceAndPath("minekraft_imsm", "structures");
        var registry = BuiltInRegistries.CREATIVE_MODE_TAB;
        var pinned = CreativeModeTabRegistry.getDefaultTabs();
        // If a foreign mod explicitly requests a spot after IMSM, the inverse edge
        // would be a cycle. Preserve its other ordering constraints in the final list.
        if (edges.entries().stream().anyMatch(edge -> edge.getKey().getNamespace().equals(first.getNamespace())
            && !edge.getValue().getNamespace().equals(first.getNamespace()))) return;
        for (var id : registry.keySet()) {
            if (!id.getNamespace().equals(first.getNamespace()) && !pinned.contains(registry.get(id))) edges.put(id, first);
        }
    }

    // Explicit cross-mod conflicts and complete resource-pack orderings use the
    // resolved non-IMSM order, followed by the original IMSM categories.
    @ModifyVariable(method = "setCreativeModeTabOrder", at = @At("HEAD"), argsOnly = true)
    private static List<CreativeModeTab> minekraft_imsm$appendTabs(List<CreativeModeTab> sorted) {
        var result = new ArrayList<CreativeModeTab>(sorted.size());
        var own = new ArrayList<CreativeModeTab>();
        for (var tab : sorted) {
            var id = BuiltInRegistries.CREATIVE_MODE_TAB.getKey(tab);
            if (id.getNamespace().equals("minekraft_imsm")) own.add(tab);
            else result.add(tab);
        }
        // Insertion order in this registry is the original IMSM creative group order.
        own.sort(java.util.Comparator.comparingInt(BuiltInRegistries.CREATIVE_MODE_TAB::getId));
        result.addAll(own);
        return result;
    }
}
