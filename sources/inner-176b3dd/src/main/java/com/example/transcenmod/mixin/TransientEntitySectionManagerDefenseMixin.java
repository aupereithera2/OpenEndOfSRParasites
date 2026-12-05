package com.example.transcenmod.mixin;

import com.example.transcenmod.util.EntityBans;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.TransientEntitySectionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(TransientEntitySectionManager.class)
public abstract class TransientEntitySectionManagerDefenseMixin
{
    @Inject(method = "removeSectionIfEmpty(JLnet/minecraft/world/level/entity/EntitySection;)V",
            at = @At("HEAD"), cancellable = true)
    private void transcen$guardRemoveSectionIfEmpty(long sectionKey, EntitySection<?> section, CallbackInfo ci)
    {
        if (EntityBans.shouldBlockSectionRemoval(section))
        {
            ci.cancel();
        }
    }
}
