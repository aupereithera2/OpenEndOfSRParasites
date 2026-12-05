package transcen.reinforced;

import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.lang.module.ModuleDescriptor;
import java.lang.module.ResolvedModule;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

public final class TranscenRestartBridge {
    private static final String PROVIDER_INTERFACE = "net.minecraftforge.fml.loading.ImmediateWindowProvider";
    private static final String HANDLER_CLASS = "net.minecraftforge.fml.loading.ImmediateWindowHandler";
    private static volatile boolean armed;
    private static Path javaBin;
    private static Path gameDirectory;
    private static final ThreadLocal<Boolean> STARTING_CLEAN_CHILD = new ThreadLocal<>();

    public static boolean isVerifiedRestart() {
        if (!TranscenOrigins.transcenBootCaller()) throw new SecurityException("Foreign restart verification check");
        return ReinforcedLayer.transcenVerifiedRestart();
    }

    public static boolean configure(String[] arguments, Class<?> owner) {
        return configure(arguments, owner, true);
    }

    public static boolean configure(String[] arguments, Class<?> owner, boolean controlledWindow) {
        if (!TranscenOrigins.transcenBootCaller()) throw new SecurityException("Foreign restart configuration");
        javaBin = Paths.get(System.getProperty("java.home"), "bin").toAbsolutePath().normalize();
        gameDirectory = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
        if (!ReinforcedLayer.transcenVerifiedRestart()) {
            System.err.println("[transcen-restart] Clean JVM restart armed with highest-priority -agentpath");
            relaunchCurrentClean(false);

            if (!ReinforcedLayer.transcenActivateFullProtection()) {
                throw new IllegalStateException("Could not activate full native protection in fallback JVM");
            }
        }
        armed = controlledWindow && TranscenRestartRewrite.hasOtherProviders(owner);
        if (armed) {
            setProcessHook();
        } else {
            ReinforcedLayer.transcenSealRestartWindow();
        }
        return armed;
    }

    private static String findEarlierForeignProvider(Class<?> owner) {
        if (owner == null) return null;
        Class<?> providerInterface = resolveProviderInterface(owner.getClassLoader());

        Class<?>[] loaded = ReinforcedLayer.transcenClasses();
        if (loaded == null || loaded.length < 10) {
            return "<jvmti-class-enumeration-unavailable>";
        }
        for (Class<?> type : loaded) {
            if (isEarlierForeignProviderClass(type, owner, providerInterface, true)) {
                return "jvmti:" + type.getName();
            }
        }

        String activeProvider = inspectImmediateWindowHandlerField(owner);
        if (activeProvider != null) {
            return activeProvider;
        }

        String modularProvider = inspectLoadedModularProviders(owner, providerInterface);
        if (modularProvider != null) {
            return modularProvider;
        }

        return inspectLoadedServiceFileProviders(owner, providerInterface);
    }

    private static Class<?> resolveProviderInterface(ClassLoader loader) {
        try {
            return Class.forName(PROVIDER_INTERFACE, false, loader);
        } catch (ClassNotFoundException unavailable) {
            try {
                return ReinforcedLayer.reinforce2Loaded(PROVIDER_INTERFACE, loader);
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    private static boolean isEarlierForeignProviderClass(Class<?> type, Class<?> owner, Class<?> providerInterface,
            boolean requireInterface) {
        if (type == null || type == owner || type.isInterface() || type.isArray() || type.isPrimitive()) return false;
        if (Modifier.isAbstract(type.getModifiers())) return false;
        if (requireInterface) {
            if (providerInterface == null || !providerInterface.isAssignableFrom(type)) return false;
        } else if (providerInterface != null && !providerInterface.isAssignableFrom(type)) {
            return false;
        }
        return !TranscenOrigins.transcenOwn(type) && !TranscenOrigins.transcenTrustedService(type);
    }

    private static String inspectImmediateWindowHandlerField(Class<?> owner) {
        try {
            Class<?> handler = ReinforcedLayer.reinforce2Loaded(HANDLER_CLASS, owner.getClassLoader());
            if (handler == null) return null;
            Field providerField = findFieldByName(handler, "provider");
            if (providerField == null) return null;
            Object current = ReinforcedLayer.transcenRead(null, providerField);
            for (int depth = 0; depth < 4 && current != null; depth++) {
                Class<?> type = current.getClass();
                if (type != owner && !TranscenOrigins.transcenOwn(type) && !TranscenOrigins.transcenTrustedService(type)) {
                    return "handler-field:" + type.getName();
                }
                Field innerField = findFieldByName(type, "provider");
                if (innerField == null || Modifier.isStatic(innerField.getModifiers())) break;
                Object next = ReinforcedLayer.transcenRead(current, innerField);
                if (next == current) break;
                current = next;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static Field findFieldByName(Class<?> type, String name) {
        for (Class<?> cursor = type; cursor != null; cursor = cursor.getSuperclass()) {
            Field[] fields = ReinforcedLayer.transcenFields(cursor);
            if (fields == null) continue;
            for (Field field : fields) {
                if (field != null && name.equals(field.getName())) return field;
            }
        }
        return null;
    }

    private static String inspectLoadedModularProviders(Class<?> owner, Class<?> providerInterface) {
        Module ownModule = owner.getModule();
        ModuleLayer rootLayer = ownModule == null ? null : ownModule.getLayer();
        if (rootLayer == null) return null;
        Set<ModuleLayer> visited = Collections.newSetFromMap(new IdentityHashMap<ModuleLayer, Boolean>());
        Deque<ModuleLayer> pending = new ArrayDeque<ModuleLayer>();
        pending.add(rootLayer);
        while (!pending.isEmpty()) {
            ModuleLayer layer = pending.removeFirst();
            if (!visited.add(layer)) continue;
            for (ResolvedModule module : layer.configuration().modules()) {
                if (ownModule.getName() != null && ownModule.getName().equals(module.name())) continue;
                ClassLoader modLoader = null;
                try {
                    modLoader = layer.findLoader(module.name());
                } catch (Throwable ignored) {
                }
                for (ModuleDescriptor.Provides provides : module.reference().descriptor().provides()) {
                    if (!PROVIDER_INTERFACE.equals(provides.service())) continue;
                    for (String providerName : provides.providers()) {
                        if (owner.getName().equals(providerName)) continue;
                        Class<?> candidate = probeLoaded(providerName, modLoader, owner.getClassLoader());
                        if (isEarlierForeignProviderClass(candidate, owner, providerInterface, false)) {
                            return "module-provides:" + candidate.getName();
                        }
                    }
                }
            }
            pending.addAll(layer.parents());
        }
        return null;
    }

    private static String inspectLoadedServiceFileProviders(Class<?> owner, Class<?> providerInterface) {
        ClassLoader[] loaders = new ClassLoader[] {
            owner.getClassLoader(),
            ClassLoader.getSystemClassLoader()
        };
        for (int i = 0; i < loaders.length; i++) {
            ClassLoader loader = loaders[i];
            if (loader == null || (i > 0 && loader == loaders[0])) continue;
            try {
                Enumeration<URL> resources = loader.getResources("META-INF/services/" + PROVIDER_INTERFACE);
                while (resources.hasMoreElements()) {
                    URL url = resources.nextElement();
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(url.openStream(), StandardCharsets.UTF_8))) {
                        for (String raw; (raw = reader.readLine()) != null;) {
                            int hash = raw.indexOf('#');
                            String providerName = (hash >= 0 ? raw.substring(0, hash) : raw).trim();
                            if (providerName.isEmpty() || owner.getName().equals(providerName)) continue;
                            Class<?> candidate = probeLoaded(providerName, loader, owner.getClassLoader());
                            if (isEarlierForeignProviderClass(candidate, owner, providerInterface, false)) {
                                return "service-file:" + candidate.getName();
                            }
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static Class<?> probeLoaded(String className, ClassLoader primary, ClassLoader secondary) {
        if (primary != null) {
            try {
                Class<?> found = ReinforcedLayer.reinforce2Loaded(className, primary);
                if (found != null) return found;
            } catch (Throwable ignored) {
            }
        }
        if (secondary != null && secondary != primary) {
            try {
                return ReinforcedLayer.reinforce2Loaded(className, secondary);
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    public static void seal() {
        if (!TranscenOrigins.transcenBootCaller()) throw new SecurityException("Foreign restart seal");
        armed = false;
        ReinforcedLayer.transcenSealRestartWindow();
    }

    public static void disarm() {
        if (!TranscenOrigins.transcenBootCaller()) throw new SecurityException("Foreign restart disarm");
        boolean wasArmed = armed;
        armed = false;
        if (wasArmed) setProcessHook();
        ReinforcedLayer.transcenSealRestartWindow();
    }

    private static void relaunchCurrentClean(boolean earlierProvider) {
        try {
            String[] argv = ReinforcedLayer.transcenCommandLine();
            if (argv == null || argv.length < 2) return;
            List<String> command = new ArrayList<>(Arrays.asList(argv));
            String resolvedExe = resolveOwnJavaExecutable(command.get(0));
            if (resolvedExe == null) return;
            command.set(0, resolvedExe);
            RestartAgentOptions options = RestartAgentOptions.inspectCurrent(command, System.getenv(), gameDirectory);
            if (!matchesCurrentForgeLaunch(options.command(), options.mainIndex())) return;

            STARTING_CLEAN_CHILD.set(Boolean.TRUE);
            try {
                System.err.println("[transcen-restart] Relaunching clean Forge child with highest-priority -agentpath, removedAgentOptions="
                        + options.removed() + " earlierProviderDetected=" + earlierProvider);
                TranscenRestartSupervisor.runAndTerminate(new File(gameDirectory.toString()), options);
            } finally {
                STARTING_CLEAN_CHILD.remove();
            }
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            TranscenRestartSupervisor.logRestartFailed("Interrupted: " + error);
        } catch (Throwable error) {
            TranscenRestartSupervisor.logRestartFailed(error.toString());
        }
    }

    private static String resolveOwnJavaExecutable(String rawExe) {
        String current = ProcessHandle.current().info().command().orElse(null);
        if (current != null) {
            Path path = Paths.get(current).toAbsolutePath().normalize();
            if (javaBin.resolve("java.exe").equals(path) || javaBin.resolve("javaw.exe").equals(path)) {
                return path.toString();
            }
        }
        if (rawExe != null && !rawExe.isEmpty()) {
            String lower = rawExe.toLowerCase(java.util.Locale.ROOT);
            Path preferred = (lower.endsWith("javaw") || lower.endsWith("javaw.exe"))
                    ? javaBin.resolve("javaw.exe")
                    : javaBin.resolve("java.exe");
            if (Files.isRegularFile(preferred)) return preferred.toString();
        }
        Path javaw = javaBin.resolve("javaw.exe");
        if (Files.isRegularFile(javaw)) return javaw.toString();
        Path java = javaBin.resolve("java.exe");
        return Files.isRegularFile(java) ? java.toString() : null;
    }

    private static boolean matchesCurrentForgeLaunch(List<String> command, int main) {
        if (main < 1 || main >= command.size()) return false;
        int argsStart;
        String entry = command.get(main);
        if ("cpw.mods.bootstraplauncher.BootstrapLauncher".equals(entry)) {
            argsStart = main + 1;
        } else if ("-jar".equals(entry) && main + 2 < command.size()
                && "cpw.mods.bootstraplauncher.BootstrapLauncher".equals(command.get(main + 2))) {
            argsStart = main + 3;
        } else {
            return false;
        }
        String directory = option(command, argsStart, "--gameDir");
        return directory != null && "forgeclient".equals(option(command, argsStart, "--launchTarget"));
    }

    private static void setProcessHook() {
        if (!ReinforcedLayer.nativeRetransform(new Class<?>[]{ProcessBuilder.class})) {
            throw new IllegalStateException("Could not update the early process handoff");
        }
    }

    static boolean isArmed() {
        return armed;
    }

    public static Process intercept(ProcessBuilder builder) throws IOException {
        if (!armed || Boolean.TRUE.equals(STARTING_CLEAN_CHILD.get()) || !matchesJavaChild(builder)) return null;
        RestartAgentOptions options = RestartAgentOptions.inspect(builder);
        if (!options.changed() || !matchesGame(options.command(), options.mainIndex())) return null;

        try {
            STARTING_CLEAN_CHILD.set(Boolean.TRUE);
            System.err.println("[transcen-restart] Starting sanitized Forge child, removed agent options=" + options.removed());
            return TranscenRestartSupervisor.run(builder, options);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for the game JVM", error);
        } finally {
            STARTING_CLEAN_CHILD.remove();
        }
    }

    private static boolean matchesJavaChild(ProcessBuilder builder) {
        List<String> command = builder.command();
        if (command.isEmpty() || builder.redirectErrorStream()
                || builder.redirectInput() != ProcessBuilder.Redirect.INHERIT
                || builder.redirectOutput() != ProcessBuilder.Redirect.INHERIT
                || builder.redirectError() != ProcessBuilder.Redirect.INHERIT) return false;

        Path executable = Paths.get(command.get(0)).toAbsolutePath().normalize();
        return javaBin.resolve("java.exe").equals(executable) || javaBin.resolve("javaw.exe").equals(executable);
    }

    private static boolean matchesGame(List<String> command, int main) {
        if (main < 1 || !"cpw.mods.bootstraplauncher.BootstrapLauncher".equals(command.get(main))) return false;
        String directory = option(command, main + 1, "--gameDir");
        return directory != null && gameDirectory.equals(Paths.get(directory).toAbsolutePath().normalize())
                && "forgeclient".equals(option(command, main + 1, "--launchTarget"));
    }

    private static String option(List<String> command, int start, String name) {
        for (int i = start; i + 1 < command.size(); i++) {
            if (command.get(i).equals(name)) return command.get(i + 1);
        }
        return null;
    }
}
