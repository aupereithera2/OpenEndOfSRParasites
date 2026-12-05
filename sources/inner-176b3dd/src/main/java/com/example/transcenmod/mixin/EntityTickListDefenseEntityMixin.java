package com.example.transcenmod.mixin;

import com.example.transcenmod.util.EntityBans;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTickList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityTickList.class)
public abstract class EntityTickListDefenseEntityMixin
{

    @Inject(method = "remove(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"),
            cancellable = true)
    private void transcenmod$protectOwn(Entity entity, CallbackInfo callbackInfo)
    {
        if (EntityBans.shouldBlockRemoval(entity))
        {
            callbackInfo.cancel();
        }
    }
}
