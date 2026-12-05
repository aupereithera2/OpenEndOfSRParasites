package com.example.transcenmod.client;

import com.example.transcenmod.TranscenMod;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;

public final class SuperRenderRenderer
{

    private SuperRenderRenderer() {}

    private static final String VANILLA_RENDER = "m_280421_";

    private static MethodHandle superRender;
    private static boolean resolved;
    private static boolean unavailable;

    public static void render(Gui gui, GuiGraphics graphics, float partialTick)
    {
        MethodHandle handle = handle();
        if (handle == null)
        {
            return;
        }
        try
        {

            handle.invoke(gui, graphics, partialTick);
        }
        catch (Throwable failure)
        {
            TranscenMod.LOGGER.warn("[transcenmod] vanilla RENDER pass failed", failure);
        }
    }

    private static synchronized MethodHandle handle()
    {
        if (resolved)
        {
            return superRender;
        }
        resolved = true;
        try
        {
            Method declared = Gui.class.getDeclaredMethod(VANILLA_RENDER, GuiGraphics.class, float.class);
            MethodHandles.Lookup lookup = MethodHandles.privateLookupIn(Gui.class, MethodHandles.lookup());
            superRender = lookup.findSpecial(
                    Gui.class, VANILLA_RENDER,
                    MethodType.methodType(void.class, GuiGraphics.class, float.class),
                    Gui.class);
            TranscenMod.LOGGER.info("[transcenmod] vanilla RENDER pass resolved ({})", declared);
        }
        catch (Throwable failure)
        {
            unavailable = true;
            TranscenMod.LOGGER.warn(
                    "[transcenmod] could not resolve the vanilla RENDER pass; the encounter will suppress "
                            + "the RENDER without redrawing it", failure);
        }
        return superRender;
    }

    public static boolean isUnavailable()
    {
        handle();
        return unavailable;
    }
}
