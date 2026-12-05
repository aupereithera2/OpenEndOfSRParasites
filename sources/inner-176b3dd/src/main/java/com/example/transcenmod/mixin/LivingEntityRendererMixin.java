package com.example.transcenmod.mixin;

import com.example.transcenmod.client.AnnihilatedRenderer;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LivingEntityRenderer.class)
public abstract class LivingEntityRendererMixin
{
    @Inject(
            method = "render(Lnet/minecraft/world/entity/LivingEntity;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"))
    private void transcenmod$annihilatedTint(LivingEntity entity, float yRot, float partialTick,
            PoseStack poseStack, MultiBufferSource buffers, int packedLight, CallbackInfo callbackInfo)
    {
        AnnihilatedRenderer.applyAnnihilatedTint(entity);
    }
}
