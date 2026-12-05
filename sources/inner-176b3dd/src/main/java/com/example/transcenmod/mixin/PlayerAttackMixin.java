package com.example.transcenmod.mixin;

import com.example.transcenmod.entity.TranscenZombie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Player.class)
public abstract class PlayerAttackMixin
{
    @Inject(method = "attack(Lnet/minecraft/world/entity/Entity;)V", at = @At("HEAD"),
            cancellable = true)
    private void transcenmod$onLeftClickEntity(Entity target, CallbackInfo callbackInfo)
    {
        if (target instanceof TranscenZombie zombie)
        {
            zombie.reflectPlayerHit((Player) (Object) this);
            callbackInfo.cancel();
        }
    }
}
