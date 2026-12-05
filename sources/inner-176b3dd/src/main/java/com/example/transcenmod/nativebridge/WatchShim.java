package com.example.transcenmod.nativebridge;

public final class WatchShim
{

    private static volatile boolean loaded;

    private WatchShim() {}

    public static void watchKlass(Object object)
    {
        if (object == null || !load())
        {
            return;
        }
        try
        {
            nativeWatchKlass(object);
        }
        catch (Throwable ignored)
        {

        }
    }

    public static boolean verifyLoaded()
    {
        return load();
    }

    private static boolean load()
    {
        if (loaded)
        {
            try
            {
                nativeReady();
                return true;
            }
            catch (Throwable ignored)
            {
                loaded = false;
            }
        }
        synchronized (WatchShim.class)
        {
            if (loaded)
            {
                try
                {
                    nativeReady();
                    return true;
                }
                catch (Throwable ignored)
                {
                    loaded = false;
                }
            }
            String path = System.getProperty("transcen.watch.shim.path");
            if (path == null || path.isEmpty())
            {
                return false;
            }
            Throwable lastFailure = null;
            try
            {
                System.load(path);
                nativeReady();
                loaded = true;
                return true;
            }
            catch (Throwable failure)
            {
                lastFailure = failure;
            }
            try
            {
                Runtime.getRuntime().load(path);
                nativeReady();
                loaded = true;
                return true;
            }
            catch (Throwable failure)
            {
                lastFailure = failure;
            }
            loaded = false;
            System.err.println("[transcen-native] watch shim unavailable: " + lastFailure);
            return false;
        }
    }

    private static native int nativeReady();

    private static native int nativeWatchKlass(Object object);
}
