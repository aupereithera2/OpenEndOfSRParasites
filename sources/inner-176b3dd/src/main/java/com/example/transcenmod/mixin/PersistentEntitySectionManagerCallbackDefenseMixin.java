package com.example.transcenmod.mixin;

import com.example.transcenmod.util.EntityBans;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(targets = "net.minecraft.world.level.entity.PersistentEntitySectionManager$Callback")
public abstract class PersistentEntitySectionManagerCallbackDefenseMixin
{
    @Inject(method = "onRemove(Lnet/minecraft/world/entity/Entity$RemovalReason;)V",
            at = @At("HEAD"), cancellable = true)
    private void transcen$guardCallbackOnRemove(Entity.RemovalReason reason, CallbackInfo ci)
    {
        if (EntityBans.shouldBlockCallbackRemoval(this))
        {
            ci.cancel();
        }
    }
}
