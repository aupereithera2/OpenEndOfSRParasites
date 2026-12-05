package com.example.transcenmod.mixin;

import com.example.transcenmod.event.TranscenEvents;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
public abstract class PlayerTickMixin
{
    @Inject(method = "tick()V", at = @At("TAIL"))
    private void transcenmod$playerTick(CallbackInfo callbackInfo)
    {
        TranscenEvents.onPlayerTick((Player) (Object) this);
    }
}
