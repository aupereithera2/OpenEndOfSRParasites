package transcen.reinforced;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.List;

public final class TranscenRestartBridge {
    private static volatile boolean armed;
    private static Path javaBin;
    private static Path gameDirectory;
    private static final ThreadLocal<Boolean> STARTING_CLEAN_CHILD = new ThreadLocal<>();

    public static boolean configure(String[] arguments, Class<?> owner) {
        javaBin = Paths.get(System.getProperty("java.home"), "bin").toAbsolutePath().normalize();
        gameDirectory = Paths.get(System.getProperty("user.dir")).toAbsolutePath().normalize();
        armed = TranscenRestartRewrite.hasOtherProviders(owner);
        if (armed) setProcessHook();
        return armed;
    }

    public static void disarm() {
        armed = false;
        setProcessHook();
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
