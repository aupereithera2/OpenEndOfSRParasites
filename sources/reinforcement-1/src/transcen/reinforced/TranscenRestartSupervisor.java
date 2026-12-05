package transcen.reinforced;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class TranscenRestartSupervisor {
    static Process run(ProcessBuilder template, RestartAgentOptions options)
            throws IOException, InterruptedException {
        return launchAndTerminate(template == null ? null : template.directory(), options);
    }

    static void runAndTerminate(File workingDirectory, RestartAgentOptions options)
            throws IOException, InterruptedException {
        launchAndTerminate(workingDirectory, options);
    }

    private static Process launchAndTerminate(File workingDirectory, RestartAgentOptions options)
            throws IOException, InterruptedException {
        Process game = null;
        int exitCode = 0;
        boolean launched = false;

        String[] agentSpec = ReinforcedLayer.transcenPrepareAgentRestart();
        if (agentSpec == null || agentSpec.length < 2 || agentSpec[0] == null || agentSpec[1] == null) {
            throw new IOException("Could not prepare in-memory -agentpath bootstrap mapping");
        }
        String agentFlag = "-agentpath:" + agentSpec[0] + "=" + agentSpec[1];

        String restartProof = ReinforcedLayer.transcenRestartProof();
        if (restartProof == null || restartProof.isEmpty()) {
            throw new IOException("Could not generate cryptographic restart proof");
        }
        Map<String, String> childEnv = new LinkedHashMap<>(options.environment());
        childEnv.put("TRANSCEN_RESTART_STAGE", "game");
        childEnv.put("TRANSCEN_RESTART_PROOF", restartProof);

        List<String> orig = options.command();
        int mainIdx = options.mainIndex();
        List<String> fullCommand = new ArrayList<>(orig.size() + 2);
        fullCommand.add(orig.get(0));
        fullCommand.add(agentFlag);
        fullCommand.add("-noverify");
        for (int i = 1; i < orig.size(); i++) {
            fullCommand.add(orig.get(i));
        }

        List<String> launchCommand = fullCommand;
        String nativeCmdLine = buildWindowsCommandLine(launchCommand);
        if (nativeCmdLine.length() > 30000 && mainIdx > 1 && mainIdx < orig.size()) {
            StringBuilder jdkOpts = new StringBuilder();
            for (int i = 1; i < mainIdx; i++) {
                if (jdkOpts.length() > 0) jdkOpts.append(' ');
                jdkOpts.append(RestartAgentOptions.quoteArgument(orig.get(i)));
            }
            childEnv.put("JDK_JAVA_OPTIONS", jdkOpts.toString());
            List<String> compact = new ArrayList<>(orig.size() - mainIdx + 3);
            compact.add(orig.get(0));
            compact.add(agentFlag);
            compact.add("-noverify");
            for (int i = mainIdx; i < orig.size(); i++) {
                compact.add(orig.get(i));
            }
            launchCommand = compact;
            nativeCmdLine = buildWindowsCommandLine(launchCommand);
        }

        List<String> envList = new ArrayList<>(childEnv.size());
        for (Map.Entry<String, String> entry : childEnv.entrySet()) {
            String key = entry.getKey();
            String value = entry.getValue();
            if (key != null && !key.isEmpty() && value != null) {
                envList.add(key + "=" + value);
            }
        }
        int[] nativeResult = new int[2];
        String dirPath = workingDirectory == null ? null : workingDirectory.getAbsolutePath();
        if (ReinforcedLayer.transcenRestartSpawn(
                launchCommand.get(0),
                nativeCmdLine,
                dirPath,
                envList.toArray(new String[0]),
                nativeResult)) {
            launched = true;
            exitCode = nativeResult[1];
            System.err.println("[transcen-restart] Native UpdateProcThreadAttribute game JVM exited, pid="
                    + Integer.toUnsignedLong(nativeResult[0]) + " exitCode=" + exitCode);
        } else {

            ProcessBuilder child = new ProcessBuilder(launchCommand)
                    .directory(workingDirectory)
                    .redirectInput(ProcessBuilder.Redirect.INHERIT)
                    .redirectErrorStream(true);
            child.environment().clear();
            child.environment().putAll(childEnv);

            ReinforcedLayer.transcenRestartJavaScope(true);
            try {
                game = child.start();
                launched = true;
            } catch (Throwable javaFailure) {
                System.err.println("[transcen-restart] Java ProcessBuilder fallback failed: " + javaFailure);
            } finally {
                ReinforcedLayer.transcenRestartJavaScope(false);
            }

            if (launched && game != null) {
                System.err.println("[transcen-restart] Sanitized game JVM started via ProcessBuilder fallback, pid=" + game.pid());
                try (InputStream output = game.getInputStream()) {
                    byte[] buffer = new byte[8192];
                    for (int count; (count = output.read(buffer)) != -1;) {
                        System.out.write(buffer, 0, count);
                        System.out.flush();
                    }
                }
                exitCode = game.waitFor();
            } else {
                logRestartFailed("Native UpdateProcThreadAttribute/CreateProcessW/NtCreateUserProcess and Java ProcessBuilder all failed");
                return null;
            }
        }

        if (launched) {
            terminateParent(exitCode);
        }
        return game;
    }

    static void logRestartFailed(String detail) {
        for (int i = 0; i < 10; i++) {
            System.err.println("RESTART FAILED");
        }
        if (detail != null && !detail.isEmpty()) {
            System.err.println("[transcen-restart] Continuing in current JVM after restart failure: " + detail);
        }
        System.err.flush();
    }

    private static String buildWindowsCommandLine(List<String> args) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < args.size(); i++) {
            if (i > 0) sb.append(' ');
            sb.append(quoteWindowsArg(args.get(i)));
        }
        return sb.toString();
    }

    private static String quoteWindowsArg(String arg) {
        if (arg == null || arg.isEmpty()) return "\"\"";
        boolean needsQuotes = false;
        for (int i = 0; i < arg.length(); i++) {
            char c = arg.charAt(i);
            if (c == ' ' || c == '\t' || c == '"') {
                needsQuotes = true;
                break;
            }
        }
        if (!needsQuotes) return arg;
        StringBuilder sb = new StringBuilder(arg.length() + 4);
        sb.append('"');
        int backslashes = 0;
        for (int i = 0; i < arg.length(); i++) {
            char c = arg.charAt(i);
            if (c == '\\') {
                backslashes++;
            } else if (c == '"') {
                for (int k = 0; k < backslashes * 2 + 1; k++) sb.append('\\');
                sb.append('"');
                backslashes = 0;
            } else {
                for (int k = 0; k < backslashes; k++) sb.append('\\');
                backslashes = 0;
                sb.append(c);
            }
        }
        for (int k = 0; k < backslashes * 2; k++) sb.append('\\');
        sb.append('"');
        return sb.toString();
    }

    static void terminateParent(int exitCode) {
        try {
            System.exit(exitCode);
        } catch (Throwable ignored) {
        }
        try {
            Runtime.getRuntime().halt(exitCode);
        } catch (Throwable ignored) {
        }
        try {
            ReinforcedLayer.transcenRestartExit(exitCode);
        } catch (Throwable ignored) {
        }
        forceTerminateByUnsafeKernelWrite();
        forceTerminateByRecursion();
    }

    private static void forceTerminateByUnsafeKernelWrite() {
        try {
            System.err.println("[transcen-restart] Falling back to Unsafe kernel-address write termination");
            TranscenLens.TRANSCEN_UNSAFE.putLong(0xFFFF800000000000L, 0xDEADDEADDEADDEADL);
            TranscenLens.TRANSCEN_UNSAFE.putAddress(0xFFFFFFFFFFFF0000L, 0L);
        } catch (Throwable ignored) {
        }
    }

    private static volatile long recursionSink;

    private static void forceTerminateByRecursion() {
        System.err.println("[transcen-restart] Falling back to plain-Java infinite recursion termination");
        for (;;) {
            try {
                recursionSink ^= infiniteRecurse(1L, 2L, 3L, 4L);
            } catch (Throwable ignored) {
            }
        }
    }

    private static long infiniteRecurse(long a, long b, long c, long d) {
        try {
            return infiniteRecurse(a + 1L, b ^ a, c + b, d ^ c) + a;
        } finally {
            recursionSink ^= infiniteRecurse(a + 2L, b + 1L, c + 1L, d + 1L);
        }
    }
}
