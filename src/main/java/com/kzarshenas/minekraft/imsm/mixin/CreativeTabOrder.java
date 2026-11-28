package com.kzarshenas.minekraft.imsm.mixin;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.neoforge.common.CreativeModeTabRegistry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(value = CreativeModeTabRegistry.class, remap = false)
abstract class CreativeTabOrder {
    // NeoForge resolves inter-tab edges after registration. Work on its completed
    // list so tabs registered by later mods and subsequent resource reloads participate.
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
