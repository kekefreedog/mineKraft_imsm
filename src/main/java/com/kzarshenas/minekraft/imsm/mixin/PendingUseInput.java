package com.kzarshenas.minekraft.imsm.mixin;

import com.kzarshenas.minekraft.imsm.PlacementPreview;
import com.llamalad7.mixinextras.injector.v2.WrapWithCondition;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(Minecraft.class)
abstract class PendingUseInput {
    // handleKeybinds first consumes real clicks, then repeats use every four ticks
    // while the key stays down. Only the repeat could confirm the initial placement.
    @WrapWithCondition(method = "handleKeybinds", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/client/Minecraft;startUseItem()V", ordinal = 1))
    private boolean minekraft_imsm$repeatUse(Minecraft client) {
        return !(client.hitResult instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
            && PlacementPreview.targetsPending(client, hit));
    }
}
