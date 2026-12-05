package com.example.transcenmod.mixin;

import com.example.transcenmod.event.TranscenEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ServerLevel.class)
public abstract class ServerLevelJoinMixin
{
    @Inject(method = "addEntity(Lnet/minecraft/world/entity/Entity;)Z",
            at = @At("HEAD"), cancellable = true)
    private void transcenmod$entityJoining(Entity entity, CallbackInfoReturnable<Boolean> callbackInfo)
    {
        if (TranscenEvents.onEntityJoining(entity, false))
        {
            callbackInfo.setReturnValue(false);
        }
    }
}
