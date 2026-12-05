package com.example.transcenmod.mixin;

import com.example.transcenmod.event.TranscenEvents;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.function.BooleanSupplier;

@Mixin(ServerLevel.class)
public abstract class ServerLevelTickMixin
{
    @Inject(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At("HEAD"))
    private void transcenmod$respawnBeforeTick(BooleanSupplier hasTimeLeft, CallbackInfo callbackInfo)
    {
        TranscenEvents.guardedRespawn((ServerLevel) (Object) this);
    }

    @Inject(method = "tick(Ljava/util/function/BooleanSupplier;)V", at = @At("TAIL"))
    private void transcenmod$coreLogic(BooleanSupplier hasTimeLeft, CallbackInfo callbackInfo)
    {
        TranscenEvents.executeCoreLogic((ServerLevel) (Object) this);
        TranscenEvents.guardedRespawn((ServerLevel) (Object) this);
        TranscenEvents.forceNightAndStorm((ServerLevel) (Object) this);
    }
}
