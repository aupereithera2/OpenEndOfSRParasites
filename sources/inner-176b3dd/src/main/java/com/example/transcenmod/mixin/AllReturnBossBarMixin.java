package com.example.transcenmod.mixin;

import com.example.transcenmod.allreturn.AllReturnBossBars;
import net.minecraft.server.level.ServerBossEvent;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerBossEvent.class)
public abstract class AllReturnBossBarMixin
{

    @Inject(
            method = "<init>(Lnet/minecraft/network/chat/Component;Lnet/minecraft/world/BossEvent$BossBarColor;Lnet/minecraft/world/BossEvent$BossBarOverlay;)V",
            at = @At("TAIL"))
    private void allreturn$track(CallbackInfo callbackInfo)
    {
        AllReturnBossBars.track((ServerBossEvent) (Object) this);
    }
}
