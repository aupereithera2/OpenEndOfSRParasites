package transcen.nativeagent;

import java.io.File;
import java.lang.instrument.Instrumentation;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarFile;

public final class TranscenAgent {
    public static final String INSTALLED_PROPERTY = "transcenmod.allReturn.installed";
    public static final String ARRAY_DEFENSE_PROPERTY = "transcenmod.arrayDefense.instrumentation";
    private static final int BATCH = 64;
    private static final String[] SKIP_PREFIXES = new String[] {
            "java.", "javax.", "jdk.", "sun.", "com.sun.", "org.objectweb.asm.",
            "org.spongepowered.", "cpw.mods.", "net.minecraft.", "net.minecraftforge.",
            "com.mojang.", "org.apache.", "com.google.", "it.unimi.", "io.netty.",
            "org.lwjgl.", "org.jline.", "org.slf4j.", "com.typesafe.", "org.w3c.",
            "org.xml.", "com.example.transcenmod.", "transcen.nativeagent."
    };

    private TranscenAgent() {}

    public static void premain(String args, Instrumentation inst) {
        install(inst, "premain", args);
    }

    public static void agentmain(String args, Instrumentation inst) {
        install(inst, "agentmain", args);
    }

    private static void install(Instrumentation inst, String entry, String args) {
        AgentLog.announce();
        AgentLog.line(entry + " invoked");
        if (inst == null) {
            AgentLog.line(entry + " received null Instrumentation");
            return;
        }
        boolean jvmtiActive = isNativeJvmtiActive();
        try {
            appendSelfToBootstrap(inst);
            inst.addTransformer(new AllReturnTransformer(), true);
            if (!jvmtiActive) {
                inst.addTransformer(new ArrayDefenseTransformer(), true);
                AgentLog.line("transformer + array-defense fallback registered");
                System.setProperty(ARRAY_DEFENSE_PROPERTY, "true");
            } else {
                AgentLog.line("transformer registered (JVMTI array-defense already active)");
            }
            System.setProperty(INSTALLED_PROPERTY, "true");
        } catch (Throwable t) {
            AgentLog.line("transformer registration failed: " + t);
            return;
        }
        if (!jvmtiActive) {
            retransformArrayDefenseTargets(inst);
        }
        if (args == null || !args.contains("no-retransform")) {
            retransformLoaded(inst);
        }
    }

    private static boolean isNativeJvmtiActive() {
        try {
            Class<?> rl = Class.forName("transcen.reinforced.ReinforcedLayer", false, null);
            return rl != null && rl.getClassLoader() == null;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void appendSelfToBootstrap(Instrumentation inst) {
        try {
            URI loc = TranscenAgent.class.getProtectionDomain().getCodeSource().getLocation().toURI();
            File jar = new File(loc);
            if (jar.isFile()) {
                inst.appendToBootstrapClassLoaderSearch(new JarFile(jar));
                AgentLog.line("bootstrap search appended: " + jar.getName());
            }
        } catch (Throwable t) {
            AgentLog.line("bootstrap append warning: " + t);
        }
    }

    private static void retransformArrayDefenseTargets(Instrumentation inst) {
        List<Class<?>> targets = new ArrayList<Class<?>>();
        for (Class<?> c : inst.getAllLoadedClasses()) {
            if (c == null || c.isArray() || c.isPrimitive() || c.isSynthetic()) continue;
            String internal = c.getName().replace('.', '/');
            if (!ArrayDefenseTransformer.isTarget(internal)) continue;
            if (inst.isModifiableClass(c)) {
                targets.add(c);
            }
        }
        int done = 0;
        for (Class<?> c : targets) {
            try {
                inst.retransformClasses(c);
                done++;
            } catch (Throwable t) {
                AgentLog.line("array-defense retransform failed " + c.getName() + ": " + t);
            }
        }
        AgentLog.line("array-defense retransformed=" + done + "/" + targets.size());
    }

    private static void retransformLoaded(Instrumentation inst) {
        List<Class<?>> batchable = new ArrayList<Class<?>>();
        int skipped = 0, unmodifiable = 0, trivial = 0;
        for (Class<?> c : inst.getAllLoadedClasses()) {
            if (c == null || c.isArray() || c.isPrimitive() || c.isSynthetic()) {
                trivial++;
                continue;
            }
            String name = c.getName();
            if (name.startsWith("[") || name.contains("$$Lambda") || name.contains("/0x")) {
                trivial++;
                continue;
            }
            if (isSkipped(name) || c.getClassLoader() == null) {
                skipped++;
                continue;
            }
            if (!inst.isModifiableClass(c)) {
                unmodifiable++;
                continue;
            }
            batchable.add(c);
        }
        AgentLog.line("retransform scan candidates=" + batchable.size() + " skipped=" + skipped + " unmodifiable=" + unmodifiable + " trivial=" + trivial);
        int done = 0;
        for (int i = 0; i < batchable.size(); i += BATCH) {
            int end = Math.min(i + BATCH, batchable.size());
            List<Class<?>> sub = batchable.subList(i, end);
            try {
                inst.retransformClasses(sub.toArray(new Class<?>[0]));
                done += sub.size();
            } catch (Throwable batchErr) {
                AgentLog.line("batch retransform fallback: " + batchErr);
                for (Class<?> single : sub) {
                    try {
                        inst.retransformClasses(single);
                        done++;
                    } catch (Throwable singleErr) {
                        AgentLog.line("retransform failed " + single.getName() + ": " + singleErr);
                    }
                }
            }
        }
        AgentLog.line("retransform finished=" + done + " calls=" + AllReturnTransformer.calls() + " rewritten=" + AllReturnTransformer.rewritten());
    }

    private static boolean isSkipped(String name) {
        for (String prefix : SKIP_PREFIXES) {
            if (name.startsWith(prefix)) return true;
        }
        return false;
    }
}
