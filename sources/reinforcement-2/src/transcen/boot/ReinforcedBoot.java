package transcen.boot;

import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.nio.file.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class ReinforcedBoot {
    private static boolean installed;
    private static boolean controlledWindow;
    private static boolean providerComplete;
    private static Class<?> pendingProvider;
    private static native boolean start(String runtimeJar, byte[] ownBaseline);

    public static void initializeProvider(Class<?> provider) throws Exception {
        String stage = System.getenv("TRANSCEN_RESTART_STAGE");
        if ("original".equals(stage)) return;
        install();
        if (controlledWindow && stage == null && (Boolean) restartBridge().getMethod("configure", String[].class, Class.class)
                .invoke(null, ManagementFactory.getRuntimeMXBean().getInputArguments().toArray(new String[0]), provider)) {
            pendingProvider = provider;
            System.err.println("[transcen-restart] Early provider handoff armed");
            return;
        }
        completeProvider(provider);
    }

    static void enterControlledWindow() throws ClassNotFoundException {
        controlledWindow = true;
        ensureProvider();
    }

    static void ensureProvider() throws ClassNotFoundException {
        Class.forName("transcen.boot.WindowProvider", true, ReinforcedBoot.class.getClassLoader());
        if (!providerComplete && pendingProvider == null)
            throw new IllegalStateException("Transcen early provider did not complete bootstrap");
    }

    static void resumeProvider() throws Exception {
        if (pendingProvider == null) return;
        Class<?> provider = pendingProvider;
        pendingProvider = null;
        restartBridge().getMethod("disarm").invoke(null);
        completeProvider(provider);
    }

    private static Class<?> restartBridge() throws ClassNotFoundException {
        return Class.forName("transcen.reinforced.TranscenRestartBridge", true, null);
    }

    public static void alignWorkingDirectory() {
        try {
            Class.forName("transcen.reinforced.ReinforcedLayer",true,null)
                    .getMethod("transcenAlignDirectory",String.class)
                    .invoke(null,System.getProperty("user.dir"));
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Isolated working directory alignment failed",failure);
        }
    }

    private static void completeProvider(Class<?> provider) throws Exception {
        Method bootstrap = provider.getDeclaredMethod("bootstrap");
        bootstrap.setAccessible(true);
        bootstrap.invoke(null);
        providerComplete = true;
    }

    public static synchronized void install() {
        if(installed)return;
        try {
            String runtimeId=java.lang.management.ManagementFactory.getRuntimeMXBean().getName().replaceAll("[^0-9A-Za-z_.-]","_");
            Path root = Paths.get(System.getProperty("java.io.tmpdir"), "transcen-reinforced-" + runtimeId);
            Files.createDirectories(root);
            Path runtime = extract(root, "reinforced-runtime.jar", "/transcen/reinforced-runtime.jar.txt");
            byte[] ownBaseline = readBaseline(runtime);
            Path dll = extract(root, "transcen_reinforced.dll", "/transcen/reinforced-native.dll.txt");
            System.load(dll.toAbsolutePath().toString());
            if(!start(runtime.toAbsolutePath().toString(), ownBaseline))throw new IllegalStateException("Native guards did not reach ready state");
            installed=true;
            System.err.println("[reinforced-layer] independent native layer installed");
        } catch (Throwable t) {
            System.err.println("[reinforced-layer] INSTALL FAILED: " + t);
            t.printStackTrace();
            throw new IllegalStateException("Mandatory main-body native augmentation failed",t);
        }
    }

    private static byte[] readBaseline(Path runtime) throws java.io.IOException {
        try (ZipFile archive = new ZipFile(runtime.toFile())) {
            ZipEntry entry = archive.getEntry("transcen/own-baseline.jar.txt");
            if (entry == null) throw new IllegalStateException("Own code baseline missing from " + runtime);
            try (InputStream input = archive.getInputStream(entry);
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                for (int count; (count = input.read(buffer)) != -1;) output.write(buffer, 0, count);
                return output.toByteArray();
            }
        }
    }
    private static Path extract(Path dir, String name, String resource) throws Exception {
        Path target = dir.resolve(name);
        try (InputStream in = ReinforcedBoot.class.getResourceAsStream(resource)) {
            if (in == null) throw new IllegalStateException("Missing " + resource);
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return target;
    }
}
