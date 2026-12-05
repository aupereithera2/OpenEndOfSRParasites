package com.example.transcenmod.mixin;

import com.example.transcenmod.client.ClientEvents;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Gui.class)
public abstract class GuiRenderMixin
{
    @Inject(method = "render(Lnet/minecraft/client/gui/GuiGraphics;F)V", at = @At("TAIL"))
    private void transcenmod$drawOwnBar(GuiGraphics graphics, float partialTick,
            CallbackInfo callbackInfo)
    {
        ClientEvents.renderOwnBarDirectly(graphics);
    }
}
