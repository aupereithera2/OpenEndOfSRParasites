package com.example.transcenmod.mixin;

import com.example.transcenmod.client.ClientEvents;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin
{
    @Inject(
            method = "renderSky(Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;FLnet/minecraft/client/Camera;ZLjava/lang/Runnable;)V",
            at = @At("TAIL"))
    private void transcenmod$renderSky(PoseStack poseStack, Matrix4f projection, float partialTick,
            Camera camera, boolean isFoggy, Runnable setupFog, CallbackInfo callbackInfo)
    {
        ClientEvents.renderSky();
    }

    @Inject(method = "renderLevel", at = @At("TAIL"))
    private void transcenmod$captureOverlayFrame(PoseStack poseStack, float partialTick, long finishNanoTime,
            boolean renderBlockOutline, Camera camera,
            net.minecraft.client.renderer.GameRenderer gameRenderer,
            net.minecraft.client.renderer.LightTexture lightTexture,
            Matrix4f projection, CallbackInfo callbackInfo)
    {
        ClientEvents.captureOverlayFrame(poseStack, projection);
    }
}
