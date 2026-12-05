package com.example.transcenmod.mixin;

import com.example.transcenmod.event.TranscenEvents;
import com.example.transcenmod.util.EntityBans;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin
{
    @Inject(method = "hurt(Lnet/minecraft/world/damagesource/DamageSource;F)Z",
            at = @At("HEAD"), cancellable = true)
    private void transcenmod$cancelHurt(DamageSource source, float amount,
            CallbackInfoReturnable<Boolean> callbackInfo)
    {
        if (TranscenEvents.cancelHurt((LivingEntity) (Object) this))
        {
            callbackInfo.setReturnValue(false);
        }
    }

    @Inject(method = "actuallyHurt(Lnet/minecraft/world/damagesource/DamageSource;F)V",
            at = @At("HEAD"))
    private void transcenmod$keepEggHolderAlive(DamageSource source, float amount,
            CallbackInfo callbackInfo)
    {
        TranscenEvents.onLivingDamage((LivingEntity) (Object) this);
    }

    @Inject(method = "die(Lnet/minecraft/world/damagesource/DamageSource;)V",
            at = @At("HEAD"), cancellable = true)
    private void transcenmod$cancelDeath(DamageSource source, CallbackInfo callbackInfo)
    {
        if (TranscenEvents.cancelDeath((LivingEntity) (Object) this))
        {
            callbackInfo.cancel();
        }
    }

    @Inject(method = "kill()V", at = @At("HEAD"), cancellable = true)
    private void transcen$guardKill(CallbackInfo ci)
    {
        if (EntityBans.shouldBlockRemoval(this))
        {
            ci.cancel();
        }
    }

    @Inject(method = "remove(Lnet/minecraft/world/entity/Entity$RemovalReason;)V",
            at = @At("HEAD"), cancellable = true)
    private void transcen$guardRemove(Entity.RemovalReason reason, CallbackInfo ci)
    {
        if (EntityBans.shouldBlockRemoval(this))
        {
            ci.cancel();
        }
    }

    @Inject(method = "isAlive()Z", at = @At("HEAD"), cancellable = true)
    private void transcen$guardIsAlive(CallbackInfoReturnable<Boolean> cir)
    {
        if (EntityBans.shouldBlockRemoval(this))
        {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "onBelowWorld()V", at = @At("HEAD"), cancellable = true)
    private void transcen$guardOnBelowWorld(CallbackInfo ci)
    {
        if (EntityBans.shouldBlockRemoval(this))
        {
            ci.cancel();
        }
    }
}
