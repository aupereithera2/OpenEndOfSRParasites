package com.example.transcenmod.mixin;

import com.example.transcenmod.event.TranscenEvents;
import com.example.transcenmod.util.EntityBans;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientLevel.class)
public abstract class ClientLevelJoinMixin
{
    @Inject(method = "addEntity(ILnet/minecraft/world/entity/Entity;)V",
            at = @At("HEAD"), cancellable = true)
    private void transcenmod$entityJoining(int id, Entity entity, CallbackInfo callbackInfo)
    {
        if (TranscenEvents.onEntityJoining(entity, true))
        {
            callbackInfo.cancel();
        }
    }

    @Inject(method = "removeEntity(ILnet/minecraft/world/entity/Entity$RemovalReason;)V",
            at = @At("HEAD"), cancellable = true)
    private void transcen$guardRemoveEntity(int entityId, Entity.RemovalReason reason, CallbackInfo ci)
    {
        if (EntityBans.shouldBlockClientEntityRemoval(this, entityId))
        {
            ci.cancel();
        }
    }
}
