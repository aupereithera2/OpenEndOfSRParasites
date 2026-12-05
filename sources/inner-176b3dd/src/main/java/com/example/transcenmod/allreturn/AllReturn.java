package com.example.transcenmod.allreturn;

public final class AllReturn
{

    public static volatile boolean allReturn;

    private AllReturn() {}

    static
    {
        System.setProperty("transcen.allreturn", "false");
    }

    public static boolean isActive()
    {
        return allReturn;
    }

    public static void set(boolean active)
    {
        allReturn = active;
        System.setProperty("transcen.allreturn", Boolean.toString(active));
        com.example.transcenmod.nativebridge.NativeAccess.setAllReturn(active);
        if (active)
        {

            SelfAttach.ensureAttachedAsync();

            AllReturnBossBars.killAll();
        }
    }
}
