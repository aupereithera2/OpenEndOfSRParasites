package com.example.transcenmod.mixin;

import com.example.transcenmod.util.EntityBans;
import net.minecraft.world.level.entity.EntitySectionStorage;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EntitySectionStorage.class)
public abstract class EntitySectionStorageDefenseMixin
{
    @Inject(method = "remove(J)V", at = @At("HEAD"), cancellable = true)
    private void transcen$guardRemoveSection(long sectionKey, CallbackInfo ci)
    {
        if (EntityBans.shouldBlockSectionKeyRemoval(this, sectionKey))
        {
            ci.cancel();
        }
    }
}
