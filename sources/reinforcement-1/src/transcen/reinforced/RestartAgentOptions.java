package transcen.reinforced;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class RestartAgentOptions {
    private static final String LAUNCHER_ENV = "JDK_JAVA_OPTIONS";
    private static final String[] VM_ENV = {"JAVA_TOOL_OPTIONS", "_JAVA_OPTIONS"};
    private static final Set<String> WITH_VALUE = new HashSet<>(Arrays.asList(
            "-cp", "-classpath", "--class-path", "-p", "--module-path", "--upgrade-module-path",
            "--add-modules", "--limit-modules", "--add-reads", "--add-exports", "--add-opens",
            "--patch-module", "--enable-native-access", "--source"));

    private final List<String> command = new ArrayList<>();
    private final Map<String, String> environment = new java.util.HashMap<>();
    private boolean expandFiles = true;
    private boolean valueExpected;
    private int main = -1;
    private int removed;

    static RestartAgentOptions inspect(ProcessBuilder builder) throws IOException {
        Path directory = builder.directory() == null ? Paths.get("").toAbsolutePath()
                : builder.directory().toPath().toAbsolutePath();
        return inspectCommand(builder.command(), builder.environment(), directory);
    }

    static RestartAgentOptions inspectCurrent(List<String> command, Map<String, String> environment, Path directory)
            throws IOException {
        Path base = directory == null ? Paths.get("").toAbsolutePath() : directory.toAbsolutePath();
        return inspectCommand(command, environment, base);
    }

    private static RestartAgentOptions inspectCommand(List<String> command, Map<String, String> environment,
            Path directory) throws IOException {
        RestartAgentOptions result = new RestartAgentOptions();
        result.environment.putAll(environment);
        result.command.add(command.get(0));
        String launcherOptions = result.environment.remove(LAUNCHER_ENV);
        if (launcherOptions != null) {
            for (Token token : tokens(launcherOptions, false)) result.expand(token.value, directory);
            if (result.main >= 0) throw new IOException("Unexpected main class in launcher environment");
        }
        for (int i = 1; i < command.size(); i++) result.expand(command.get(i), directory);
        for (String name : VM_ENV) result.filterVmEnvironment(name);
        return result;
    }

    static boolean hasAgentOption(String[] arguments, Map<String, String> environment) {
        if (arguments != null) {
            for (String argument : arguments) {
                if (argument != null && agent(argument)) return true;
            }
        }
        if (environment != null) {
            if (envHasAgent(environment.get(LAUNCHER_ENV))) return true;
            for (String name : VM_ENV) {
                if (envHasAgent(environment.get(name))) return true;
            }
        }
        return false;
    }

    private static boolean envHasAgent(String value) {
        if (value == null || value.isEmpty()) return false;
        try {
            for (Token token : tokens(value, false)) {
                if (agent(token.value)) return true;
            }
        } catch (IOException ignored) {
            return value.contains("-javaagent:") || value.contains("-agentpath:") || value.contains("-agentlib:");
        }
        return false;
    }

    private void expand(String argument, Path directory) throws IOException {
        if (main >= 0 || !expandFiles || !argument.startsWith("@") || argument.length() == 1) {
            accept(argument);
        } else if (argument.startsWith("@@")) {
            accept(argument.substring(1));
        } else {
            Path file = directory.resolve(argument.substring(1));
            String contents = charset().newDecoder().decode(java.nio.ByteBuffer.wrap(Files.readAllBytes(file))).toString();
            for (Token token : tokens(contents, true)) accept(token.value);
        }
    }

    private void accept(String argument) {
        if (main >= 0) {
            command.add(argument);
            return;
        }
        if (valueExpected) {
            valueExpected = false;
        } else if (agent(argument)) {
            removed++;
            return;
        } else if (verifyOption(argument)) {
            return;
        } else if (argument.equals("--disable-@files")) {
            expandFiles = false;
        } else if (!argument.startsWith("-") || argument.equals("-jar") || argument.equals("-m")
                || argument.equals("--module") || argument.startsWith("--module=")) {
            main = command.size();
        } else {
            valueExpected = WITH_VALUE.contains(argument);
        }
        command.add(argument);
    }

    private void filterVmEnvironment(String name) throws IOException {
        String value = environment.get(name);
        if (value == null) return;
        StringBuilder filtered = new StringBuilder();
        int previous = 0;
        boolean modified = false;
        for (Token token : tokens(value, false)) {
            boolean isAgent = agent(token.value);
            if (!isAgent && !verifyOption(token.value)) continue;
            filtered.append(value, previous, token.start);
            previous = token.end;
            modified = true;
            if (isAgent) removed++;
        }
        if (!modified) return;
        String replacement = filtered.append(value, previous, value.length()).toString();
        if (replacement.trim().isEmpty()) environment.remove(name);
        else environment.put(name, replacement);
    }

    private static boolean agent(String argument) {
        return argument.startsWith("-agentpath:") || argument.startsWith("-agentlib:")
                || argument.startsWith("-javaagent:");
    }

    private static boolean verifyOption(String argument) {
        return "-noverify".equals(argument) || argument.startsWith("-Xverify:");
    }

    private static List<Token> tokens(String input, boolean argumentFile) throws IOException {
        List<Token> result = new ArrayList<>();
        StringBuilder value = new StringBuilder();
        int start = -1;
        char quote = 0;
        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);
            if (argumentFile && quote == 0 && ch == '#') {
                start = -1;
                value.setLength(0);
                while (i + 1 < input.length() && input.charAt(i + 1) != '\r' && input.charAt(i + 1) != '\n') i++;
                continue;
            }
            if ((quote == 0 && whitespace(ch, argumentFile)) || (argumentFile && (ch == '\r' || ch == '\n'))) {
                if (start >= 0) result.add(new Token(value.toString(), start, i));
                start = -1;
                quote = 0;
                value.setLength(0);
                continue;
            }
            if (start < 0) start = i;
            if (ch == quote) {
                quote = 0;
            } else if (quote == 0 && (ch == '\'' || ch == '"')) {
                quote = ch;
            } else if (argumentFile && quote != 0 && ch == '\\' && i + 1 < input.length()) {
                char escaped = input.charAt(++i);
                if (escaped == '\r' || escaped == '\n') {
                    while (i + 1 < input.length() && whitespace(input.charAt(i + 1), true)) i++;
                } else {
                    switch (escaped) {
                        case 'n': value.append('\n'); break;
                        case 'r': value.append('\r'); break;
                        case 't': value.append('\t'); break;
                        case 'f': value.append('\f'); break;
                        default: value.append(escaped);
                    }
                }
            } else {
                value.append(ch);
            }
        }
        if (quote != 0 && !argumentFile) throw new IOException("Unclosed quotation in JVM environment options");
        if (start >= 0) result.add(new Token(value.toString(), start, input.length()));
        return result;
    }

    private static boolean whitespace(char ch, boolean argumentFile) {
        return ch == ' ' || ch == '\t' || ch == '\f' || ch == '\n' || ch == '\r'
                || (!argumentFile && ch == 11);
    }

    static Charset charset() {
        return Charset.forName(System.getProperty("native.encoding", Charset.defaultCharset().name()));
    }

    static String quoteArgument(String value) {
        return '"' + value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\r", "\\r").replace("\n", "\\n").replace("\t", "\\t").replace("\f", "\\f") + '"';
    }

    List<String> command() { return command; }
    Map<String, String> environment() { return environment; }
    int mainIndex() { return main; }
    int removed() { return removed; }
    boolean changed() { return removed != 0; }

    private static final class Token {
        private final String value;
        private final int start;
        private final int end;

        private Token(String value, int start, int end) {
            this.value = value;
            this.start = start;
            this.end = end;
        }
    }
}
