package com.example.transcenmod.mixin;

import com.example.transcenmod.TranscenMod;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.Commands;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Commands.class)
public abstract class CommandsMixin
{
    @Inject(
            method = "<init>(Lnet/minecraft/commands/Commands$CommandSelection;Lnet/minecraft/commands/CommandBuildContext;)V",
            at = @At("TAIL"))
    private void transcenmod$registerCommands(Commands.CommandSelection selection,
            CommandBuildContext buildContext, CallbackInfo callbackInfo)
    {
        TranscenMod.registerCommands(((Commands) (Object) this).getDispatcher());
    }
}
