package com.example.transcenmod.mixin;

import com.example.transcenmod.util.EntityBans;
import net.minecraft.util.ClassInstanceMultiMap;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(ClassInstanceMultiMap.class)
public abstract class ClassInstanceMultiMapDefenseEntityMixin
{

    @Inject(method = "remove", at = @At("HEAD"), cancellable = true)
    private void transcenmod$protectOwn(Object candidate, CallbackInfoReturnable<Boolean> callbackInfo)
    {
        if (EntityBans.shouldBlockRemoval(candidate))
        {
            callbackInfo.setReturnValue(false);
        }
    }
}
