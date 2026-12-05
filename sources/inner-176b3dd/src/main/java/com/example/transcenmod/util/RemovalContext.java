package com.example.transcenmod.util;

public final class RemovalContext
{
    private static final ThreadLocal<Boolean> ALLOWED = new ThreadLocal<Boolean>();

    private RemovalContext() {}

    public static void enter()
    {
        ALLOWED.set(Boolean.TRUE);
    }

    public static void exit()
    {
        ALLOWED.remove();
    }

    public static boolean isAllowed()
    {
        return Boolean.TRUE.equals(ALLOWED.get());
    }
}
