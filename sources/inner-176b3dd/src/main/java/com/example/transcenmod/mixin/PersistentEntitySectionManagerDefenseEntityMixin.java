package com.example.transcenmod.mixin;

import com.example.transcenmod.util.EntityBans;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(PersistentEntitySectionManager.class)
public abstract class PersistentEntitySectionManagerDefenseEntityMixin
{

    @Inject(method = "stopTracking(Lnet/minecraft/world/level/entity/EntityAccess;)V",
            at = @At("HEAD"), cancellable = true)
    private void transcenmod$protectTracking(EntityAccess entity, CallbackInfo callbackInfo)
    {
        if (EntityBans.shouldBlockRemoval(entity))
        {
            callbackInfo.cancel();
        }
    }

    @Inject(method = "stopTicking(Lnet/minecraft/world/level/entity/EntityAccess;)V",
            at = @At("HEAD"), cancellable = true)
    private void transcenmod$protectTicking(EntityAccess entity, CallbackInfo callbackInfo)
    {
        if (EntityBans.shouldBlockRemoval(entity))
        {
            callbackInfo.cancel();
        }
    }

    @Inject(method = "unloadEntity(Lnet/minecraft/world/level/entity/EntityAccess;)V",
            at = @At("HEAD"), cancellable = true)
    private void transcen$protectUnloadEntity(EntityAccess entity, CallbackInfo ci)
    {
        if (EntityBans.shouldBlockRemoval(entity))
        {
            ci.cancel();
        }
    }

    @Inject(method = "removeSectionIfEmpty(JLnet/minecraft/world/level/entity/EntitySection;)V",
            at = @At("HEAD"), cancellable = true)
    private void transcen$protectSectionIfNonEmpty(long sectionKey, EntitySection<?> section, CallbackInfo ci)
    {
        if (EntityBans.shouldBlockSectionRemoval(section))
        {
            ci.cancel();
        }
    }
}
