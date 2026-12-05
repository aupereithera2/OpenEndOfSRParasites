package com.example.transcenmod.client;

import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public final class AnnihilatedRenderer
{

    private static final int HURT_LATCH = 10;

    private AnnihilatedRenderer() {}

    public static void applyAnnihilatedTint(LivingEntity living)
    {
        if (!AnnihilationClientState.isAnnihilated(living.getUUID()))
        {
            return;
        }
        living.hurtTime = HURT_LATCH;
        living.deathTime = HURT_LATCH;
    }

    @SubscribeEvent
    public static void onRenderLivingPre(RenderLivingEvent.Pre<?, ?> event)
    {
        applyAnnihilatedTint(event.getEntity());
    }
}
