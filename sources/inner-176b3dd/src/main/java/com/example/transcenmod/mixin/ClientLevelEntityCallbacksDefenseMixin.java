package com.example.transcenmod.mixin;

import com.example.transcenmod.util.EntityBans;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.client.multiplayer.ClientLevel$EntityCallbacks")
public abstract class ClientLevelEntityCallbacksDefenseMixin
{
    @Inject(method = "onTrackingEnd(Lnet/minecraft/world/entity/Entity;)V",
            at = @At("HEAD"), cancellable = true)
    private void transcen$guardTrackingEnd(Entity entity, CallbackInfo ci)
    {
        if (EntityBans.shouldBlockRemoval(entity))
        {
            ci.cancel();
        }
    }

    @Inject(method = "onTickingEnd(Lnet/minecraft/world/entity/Entity;)V",
            at = @At("HEAD"), cancellable = true)
    private void transcen$guardTickingEnd(Entity entity, CallbackInfo ci)
    {
        if (EntityBans.shouldBlockRemoval(entity))
        {
            ci.cancel();
        }
    }

    @Inject(method = "onDestroyed(Lnet/minecraft/world/entity/Entity;)V",
            at = @At("HEAD"), cancellable = true)
    private void transcen$guardDestroyed(Entity entity, CallbackInfo ci)
    {
        if (EntityBans.shouldBlockRemoval(entity))
        {
            ci.cancel();
        }
    }
}
