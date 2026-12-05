package com.example.transcenmod.mixin;

import com.example.transcenmod.util.EntityBans;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(PersistentEntitySectionManager.class)
public abstract class PersistentEntitySectionManagerBanEntityMixin
{

    @Inject(method = "addEntity(Lnet/minecraft/world/level/entity/EntityAccess;Z)Z", at = @At("HEAD"),
            cancellable = true)
    private void transcenmod$refuseBanned(EntityAccess entity, boolean existing,
            CallbackInfoReturnable<Boolean> callbackInfo)
    {
        if (EntityBans.refuseAdd(entity))
        {
            callbackInfo.setReturnValue(false);
        }
    }
}
