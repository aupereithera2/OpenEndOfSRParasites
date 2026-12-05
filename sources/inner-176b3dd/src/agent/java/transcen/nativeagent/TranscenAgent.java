package transcen.nativeagent;

import java.lang.instrument.Instrumentation;
import java.util.ArrayList;
import java.util.List;

public final class TranscenAgent
{

    public static final String INSTALLED_PROPERTY = "transcenmod.allReturn.installed";

    private static final String[] SKIP_PREFIXES =
    {
            "java.", "javax.", "jdk.", "sun.", "com.sun.", "org.objectweb.asm.",
            "org.spongepowered.", "cpw.mods.", "net.minecraft.", "net.minecraftforge.",
            "com.mojang.", "org.apache.", "com.google.", "it.unimi.", "io.netty.",
            "org.lwjgl.", "org.jline.", "org.slf4j.", "com.typesafe.", "org.w3c.", "org.xml.",
            "com.example.transcenmod.", "transcen.nativeagent.",
    };

    private static final int BATCH = 64;

    private TranscenAgent() {}

    public static void premain(String arguments, Instrumentation instrumentation)
    {
        install(instrumentation, "premain", arguments);
    }

    public static void agentmain(String arguments, Instrumentation instrumentation)
    {
        install(instrumentation, "agentmain", arguments);
    }

    private static void install(Instrumentation instrumentation, String origin, String arguments)
    {

        AgentLog.announce();
        AgentLog.line("agent " + origin + " entered");

        if (instrumentation == null)
        {
            AgentLog.line("agent " + origin + " received no Instrumentation");
            return;
        }
        try
        {

            instrumentation.addTransformer(new AllReturnTransformer(), true);
            AgentLog.line("transformer registered");
            System.setProperty(INSTALLED_PROPERTY, "true");
        }
        catch (Throwable failure)
        {
            AgentLog.line("could not register the transformer: " + failure);
            return;
        }

        if (arguments == null || !arguments.contains("no-retransform"))
        {
            retransformLoaded(instrumentation);
        }
    }

    private static void retransformLoaded(Instrumentation instrumentation)
    {
        List<Class<?>> candidates = new ArrayList<>();
        int skipped = 0;
        int notModifiable = 0;
        int hidden = 0;

        for (Class<?> type : instrumentation.getAllLoadedClasses())
        {
            if (type == null || type.isArray() || type.isPrimitive() || type.isSynthetic())
            {
                hidden++;
                continue;
            }
            String name = type.getName();
            if (name.startsWith("[") || name.contains("$$Lambda") || name.contains("/0x"))
            {
                hidden++;
                continue;
            }
            if (isSkipped(name) || type.getClassLoader() == null)
            {
                skipped++;
                continue;
            }
            if (!instrumentation.isModifiableClass(type))
            {
                notModifiable++;
                continue;
            }
            candidates.add(type);
        }

        AgentLog.line("retransform candidates=" + candidates.size()
                + " vanillaOrOwn=" + skipped + " notModifiable=" + notModifiable
                + " hidden=" + hidden);

        int done = 0;
        for (int start = 0; start < candidates.size(); start += BATCH)
        {
            int end = Math.min(start + BATCH, candidates.size());
            List<Class<?>> slice = candidates.subList(start, end);
            try
            {
                instrumentation.retransformClasses(slice.toArray(new Class<?>[0]));
                done += slice.size();
            }
            catch (Throwable failure)
            {

                AgentLog.line("batch failed, retrying individually: " + failure);
                for (Class<?> one : slice)
                {
                    try
                    {
                        instrumentation.retransformClasses(one);
                        done++;
                    }
                    catch (Throwable individual)
                    {
                        AgentLog.line("could not retransform " + one.getName() + ": " + individual);
                    }
                }
            }
        }
        AgentLog.line("retransform pass done, " + done + " class(es), transform saw "
                + AllReturnTransformer.calls() + " call(s) and rewrote "
                + AllReturnTransformer.rewritten());
    }

    private static boolean isSkipped(String binaryName)
    {
        for (String prefix : SKIP_PREFIXES)
        {
            if (binaryName.startsWith(prefix))
            {
                return true;
            }
        }
        return false;
    }
}
