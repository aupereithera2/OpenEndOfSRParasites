package com.example.transcenmod.mixin;

import com.example.transcenmod.util.EntityBans;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class ChunkMapTrackedEntityDefenseMixin
{
    @Inject(method = "broadcastRemoved()V", at = @At("HEAD"), cancellable = true)
    private void transcen$guardBroadcastRemoved(CallbackInfo ci)
    {
        if (EntityBans.shouldBlockTrackedEntityRemoval(this))
        {
            ci.cancel();
        }
    }
}
