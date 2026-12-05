package com.example.transcenmod.mixin;

import com.example.transcenmod.util.EntityBans;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntityLookup;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntityLookup.class)
public abstract class EntityLookupDefenseEntityMixin
{

    @Inject(method = "remove(Lnet/minecraft/world/level/entity/EntityAccess;)V", at = @At("HEAD"),
            cancellable = true)
    private void transcenmod$protectOwn(EntityAccess entity, CallbackInfo callbackInfo)
    {
        if (EntityBans.shouldBlockRemoval(entity))
        {
            callbackInfo.cancel();
        }
    }
}
