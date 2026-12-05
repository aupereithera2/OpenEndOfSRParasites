package com.example.transcenmod.mixin;

import com.example.transcenmod.client.RenderSuppression;
import com.example.transcenmod.client.SuperRenderRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraftforge.client.gui.overlay.ForgeGui;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value = ForgeGui.class, remap = false)
public abstract class ForgeGuiOverlayMixin
{

    @Inject(method = "m_280421_", at = @At("HEAD"), cancellable = true, remap = false)
    private void transcenmod$suppressForeignRender(GuiGraphics graphics, float partialTick, CallbackInfo ci)
    {
        if (!RenderSuppression.isEncounterPresent())
        {
            return;
        }
        if (SuperRenderRenderer.isUnavailable())
        {
            return;
        }
        SuperRenderRenderer.render((Gui) (Object) this, graphics, partialTick);
        ci.cancel();
    }
}
