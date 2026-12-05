package com.example.transcenmod.allreturn;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;

public final class SelfAttach
{

    private static final String GATE_CLASS = "sun.tools.attach.HotSpotVirtualMachine";
    private static final String GATE_FIELD = "ALLOW_ATTACH_SELF";
    private static final String AGENT_RESOURCE = "/META-INF/allreturn_nativeagent.jar";
    private static final String INSTALLED_PROPERTY = "transcenmod.allReturn.installed";

    private static volatile boolean attempted;
    private static volatile boolean asyncStarted;
    private static volatile String outcome = "not attempted";

    private SelfAttach() {}

    public static boolean injectionLive()
    {
        return Boolean.parseBoolean(System.getProperty(INSTALLED_PROPERTY, "false"));
    }

    public static String outcome()
    {
        return outcome;
    }

    public static void ensureAttachedEarlyAsync()
    {
        synchronized (SelfAttach.class)
        {
            if (asyncStarted || attempted || injectionLive())
            {
                return;
            }
            asyncStarted = true;
        }
        Thread worker = new Thread(SelfAttach::ensureAttachedEarly, "allreturn-attach");
        worker.setDaemon(true);
        worker.start();
    }

    public static void ensureAttachedAsync()
    {
        synchronized (SelfAttach.class)
        {
            if (asyncStarted || attempted || injectionLive())
            {
                return;
            }
            asyncStarted = true;
        }
        Thread worker = new Thread(SelfAttach::ensureAttached, "allreturn-attach");
        worker.setDaemon(true);
        worker.start();
    }

    public static synchronized String ensureAttachedEarly()
    {
        if (attempted)
        {
            return outcome;
        }
        attempted = true;
        try
        {
            openGate();
            File agent = extractAgent();
            attach(agent, "no-retransform");
            for (int attempt = 0; attempt < 40 && !injectionLive(); attempt++)
            {
                Thread.sleep(50L);
            }
            outcome = injectionLive() ? "attached early" : "attach returned but the agent never announced itself";
            System.err.println("[allreturn] embedded agent dispatched from " + agent + ", " + outcome);
        }
        catch (Throwable failure)
        {
            outcome = failure.getClass().getSimpleName() + ": " + failure.getMessage();
            System.err.println("[allreturn] could not attach the embedded agent early: " + outcome);
        }
        return outcome;
    }

    public static synchronized String ensureAttached()
    {
        if (injectionLive())
        {

            outcome = "already installed (native)";
            return outcome;
        }
        if (attempted)
        {
            return outcome;
        }
        attempted = true;
        try
        {
            openGate();
            File agent = extractAgent();
            attach(agent, "");

            for (int attempt = 0; attempt < 40 && !injectionLive(); attempt++)
            {
                Thread.sleep(50L);
            }
            outcome = injectionLive() ? "attached" : "attach returned but the agent never announced itself";

            System.err.println("[allreturn] embedded agent dispatched from " + agent + ", " + outcome);
        }
        catch (Throwable failure)
        {

            outcome = failure.getClass().getSimpleName() + ": " + failure.getMessage();
            System.err.println("[allreturn] could not attach the embedded agent: " + outcome);
        }
        return outcome;
    }

    private static void openGate() throws Exception
    {
        Class<?> gate = Class.forName(GATE_CLASS);
        Field field = gate.getDeclaredField(GATE_FIELD);

        Class<?> unsafeClass = Class.forName("sun.misc.Unsafe");
        Field theUnsafe = unsafeClass.getDeclaredField("theUnsafe");
        theUnsafe.setAccessible(true);
        Object unsafe = theUnsafe.get(null);

        Method staticFieldBase = unsafeClass.getMethod("staticFieldBase", Field.class);
        Method staticFieldOffset = unsafeClass.getMethod("staticFieldOffset", Field.class);
        Method putBoolean = unsafeClass.getMethod("putBoolean", Object.class, long.class,
                boolean.class);

        Object base = staticFieldBase.invoke(unsafe, field);
        long offset = (Long) staticFieldOffset.invoke(unsafe, field);
        putBoolean.invoke(unsafe, base, offset, Boolean.TRUE);
    }

    private static File extractAgent() throws Exception
    {
        File temporary = File.createTempFile("allreturn_agent", ".jar");
        temporary.deleteOnExit();
        try (InputStream in = SelfAttach.class.getResourceAsStream(AGENT_RESOURCE))
        {
            if (in == null)
            {
                throw new IllegalStateException("embedded agent jar missing from the mod jar");
            }
            try (OutputStream out = Files.newOutputStream(temporary.toPath()))
            {
                in.transferTo(out);
            }
        }
        return temporary;
    }

    private static void attach(File agent, String options) throws Exception
    {
        String pid = String.valueOf(Long.parseLong(java.lang.management.ManagementFactory.getRuntimeMXBean().getName().split("@")[0]));
        Class<?> vmClass = Class.forName("com.sun.tools.attach.VirtualMachine");
        Object vm = vmClass.getMethod("attach", String.class).invoke(null, pid);
        try
        {
            vmClass.getMethod("loadAgent", String.class, String.class).invoke(vm, agent.getAbsolutePath(), options);
        }
        finally
        {
            vmClass.getMethod("detach").invoke(vm);
        }
    }
}
