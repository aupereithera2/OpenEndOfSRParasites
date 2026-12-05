package com.example.transcenmod.mixin;

import com.example.transcenmod.util.EntityBans;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Entity.class)
public abstract class EntityRemovalDefenseMixin
{
    @Inject(method = "setRemoved(Lnet/minecraft/world/entity/Entity$RemovalReason;)V",
            at = @At("HEAD"), cancellable = true)
    private void transcen$guardSetRemoved(Entity.RemovalReason reason, CallbackInfo ci)
    {
        if (EntityBans.shouldBlockRemoval(this))
        {
            ci.cancel();
        }
    }

    @Inject(method = "isRemoved()Z", at = @At("HEAD"), cancellable = true)
    private void transcen$guardIsRemoved(CallbackInfoReturnable<Boolean> cir)
    {
        if (EntityBans.shouldBlockRemoval(this))
        {
            cir.setReturnValue(false);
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

    @Inject(method = "remove(Lnet/minecraft/world/entity/Entity$RemovalReason;)V",
            at = @At("HEAD"), cancellable = true)
    private void transcen$guardRemove(Entity.RemovalReason reason, CallbackInfo ci)
    {
        if (EntityBans.shouldBlockRemoval(this))
        {
            ci.cancel();
        }
    }

    @Inject(method = "discard()V", at = @At("HEAD"), cancellable = true)
    private void transcen$guardDiscard(CallbackInfo ci)
    {
        if (EntityBans.shouldBlockRemoval(this))
        {
            ci.cancel();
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

    @Inject(method = "onRemovedFromWorld()V", at = @At("HEAD"), cancellable = true, remap = false)
    private void transcen$guardOnRemovedFromWorld(CallbackInfo ci)
    {
        if (EntityBans.shouldBlockRemoval(this))
        {
            ci.cancel();
        }
    }

    @Inject(method = "onClientRemoval()V", at = @At("HEAD"), cancellable = true)
    private void transcen$guardOnClientRemoval(CallbackInfo ci)
    {
        if (EntityBans.shouldBlockRemoval(this))
        {
            ci.cancel();
        }
    }

    @Inject(method = "removeAfterChangingDimensions()V", at = @At("HEAD"), cancellable = true)
    private void transcen$guardRemoveAfterDim(CallbackInfo ci)
    {
        if (EntityBans.shouldBlockRemoval(this))
        {
            ci.cancel();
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
