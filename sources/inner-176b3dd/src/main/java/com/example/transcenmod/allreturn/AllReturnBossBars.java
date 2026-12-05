package com.example.transcenmod.allreturn;

import net.minecraft.server.level.ServerBossEvent;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;

public final class AllReturnBossBars
{

    private static final Set<ServerBossEvent> TRACKED =
            Collections.newSetFromMap(new WeakHashMap<ServerBossEvent, Boolean>());

    private AllReturnBossBars() {}

    public static void track(ServerBossEvent event)
    {
        if (event == null)
        {
            return;
        }
        synchronized (TRACKED)
        {
            TRACKED.add(event);
        }
        if (AllReturn.isActive())
        {
            kill(event);
        }
    }

    public static int killAll()
    {
        int hidden = 0;
        synchronized (TRACKED)
        {
            for (ServerBossEvent event : TRACKED)
            {
                if (kill(event))
                {
                    hidden++;
                }
            }
            TRACKED.clear();
        }
        return hidden;
    }

    public static boolean kill(ServerBossEvent event)
    {
        try
        {

            event.setVisible(false);
            event.removeAllPlayers();
            return true;
        }
        catch (Throwable failure)
        {
            return false;
        }
    }
}
