package com.example.transcenmod.client;

import com.example.transcenmod.TranscenMod;
import net.minecraft.client.Minecraft;

public final class RenderSuppression
{

    private RenderSuppression() {}

    public static boolean isEncounterPresent()
    {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null)
        {
            return false;
        }
        return TranscenMod.RENDER_ACTIVE
                || AnnihilationClientState.isRenderActive()
                || AnnihilationClientState.isRenderLatched()
                || ClientEvents.zombiePresent(mc.level);
    }
}
