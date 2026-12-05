package com.example.transcenmod.mixin;

import com.example.transcenmod.client.ClientEvents;
import com.mojang.blaze3d.systems.RenderSystem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(RenderSystem.class)
public abstract class RenderSystemFlipMixin
{
    @Inject(method = "flipFrame(J)V", at = @At("HEAD"))
    private static void transcenmod$overlayBeforeSwap(long window, CallbackInfo callbackInfo)
    {
        ClientEvents.renderOverlayBeforeSwap();
    }
}
