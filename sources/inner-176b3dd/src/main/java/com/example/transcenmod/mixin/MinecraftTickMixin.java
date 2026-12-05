package com.example.transcenmod.mixin;

import com.example.transcenmod.client.ClientEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Minecraft.class)
public abstract class MinecraftTickMixin
{
    @Inject(method = "tick()V", at = @At("TAIL"))
    private void transcenmod$clientTick(CallbackInfo callbackInfo)
    {
        ClientEvents.clientTick();
    }

    @Inject(method = "setScreen(Lnet/minecraft/client/gui/screens/Screen;)V",
            at = @At("HEAD"), cancellable = true)
    private void transcenmod$screenOpening(Screen screen, CallbackInfo callbackInfo)
    {
        if (ClientEvents.onScreenOpening(screen))
        {
            callbackInfo.cancel();
        }
    }

    @Inject(method = "clearLevel(Lnet/minecraft/client/gui/screens/Screen;)V", at = @At("HEAD"))
    private void transcenmod$loggingOut(Screen screen, CallbackInfo callbackInfo)
    {
        ClientEvents.onLoggingOut();
    }

    @Inject(method = "startAttack()Z", at = @At("HEAD"))
    private void transcenmod$attackInput(CallbackInfoReturnable<Boolean> callbackInfo)
    {
        ClientEvents.onAttackInput();
    }
}
