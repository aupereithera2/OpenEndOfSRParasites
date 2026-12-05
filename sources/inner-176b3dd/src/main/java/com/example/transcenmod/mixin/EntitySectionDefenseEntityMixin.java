package com.example.transcenmod.mixin;

import com.example.transcenmod.util.EntityBans;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EntitySection.class)
public abstract class EntitySectionDefenseEntityMixin
{

    @Inject(method = "remove(Lnet/minecraft/world/level/entity/EntityAccess;)Z", at = @At("HEAD"),
            cancellable = true)
    private void transcenmod$protectOwn(EntityAccess entity, CallbackInfoReturnable<Boolean> callbackInfo)
    {
        if (EntityBans.shouldBlockRemoval(entity))
        {
            callbackInfo.setReturnValue(false);
        }
    }

    @Inject(method = "isEmpty()Z", at = @At("HEAD"), cancellable = true)
    private void transcen$protectSectionNonEmpty(CallbackInfoReturnable<Boolean> cir)
    {
        if (EntityBans.shouldBlockSectionRemoval(this))
        {
            cir.setReturnValue(false);
        }
    }
}
