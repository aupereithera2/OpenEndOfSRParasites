package com.example.transcenmod.client;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class AnnihilationClientState
{

    private static final Set<UUID> ANNIHILATED = ConcurrentHashMap.newKeySet();

    private static volatile boolean protectionOff;

    public static void setProtectionOff(boolean off)
    {
        protectionOff = off;
    }

    public static boolean isProtectionOff()
    {
        return protectionOff;
    }

    public static void clearAllAnnihilated()
    {
        ANNIHILATED.clear();
    }

    private static volatile boolean renderActive;
    private static volatile float renderProgress = 1.0F;

    private static volatile boolean renderLatched;

    private AnnihilationClientState() {}

    public static void markAnnihilated(UUID id)
    {
        if (ANNIHILATED.add(id))
        {
            }
    }

    public static void clearAnnihilated(UUID id)
    {
        ANNIHILATED.remove(id);
    }

    public static boolean isAnnihilated(UUID id)
    {
        return ANNIHILATED.contains(id);
    }
    public static void noteTick()
    {
        if (!ANNIHILATED.isEmpty())
        {
            }
    }

    public static void setRender(boolean active, float progress)
    {
        if (active)
        {
            renderLatched = true;
        }
        renderActive = renderLatched || active;
        renderProgress = progress;
    }

    public static void latchRender()
    {
        renderLatched = true;
        renderActive = true;
    }

    public static boolean isRenderLatched()
    {
        return renderLatched;
    }

    public static void unlatchRender()
    {
        renderLatched = false;
        renderActive = false;
    }

    public static boolean isRenderActive()
    {
        return renderActive;
    }

    public static float renderProgress()
    {
        return renderProgress;
    }

    public static void reset()
    {
        ANNIHILATED.clear();
        renderActive = false;
        renderLatched = false;
        renderProgress = 1.0F;
    }
}
