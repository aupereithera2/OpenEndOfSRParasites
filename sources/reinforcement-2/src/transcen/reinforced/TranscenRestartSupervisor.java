package transcen.reinforced;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

final class TranscenRestartSupervisor {
    static Process run(ProcessBuilder template, RestartAgentOptions options)
            throws IOException, InterruptedException {
        Path argumentFile = Files.createTempFile("transcen-launch-", ".args");
        try {
            List<String> arguments = new ArrayList<>();
            for (String argument : options.command().subList(1, options.command().size())) {
                arguments.add(RestartAgentOptions.quoteArgument(argument));
            }
            Files.write(argumentFile, arguments, RestartAgentOptions.charset());
            ProcessBuilder child = new ProcessBuilder(options.command().get(0), "@" + argumentFile)
                    .directory(template.directory()).redirectInput(ProcessBuilder.Redirect.INHERIT)
                    .redirectErrorStream(true);
            child.environment().clear();
            child.environment().putAll(options.environment());
            child.environment().put("TRANSCEN_RESTART_STAGE", "game");
            Process game = child.start();
            System.err.println("[transcen-restart] Sanitized game JVM started, pid=" + game.pid());
            try (InputStream output = game.getInputStream()) {
                byte[] buffer = new byte[8192];
                for (int count; (count = output.read(buffer)) != -1;) {
                    System.out.write(buffer, 0, count);
                    System.out.flush();
                }
            }
            game.waitFor();
            return game;
        } finally {
            Files.deleteIfExists(argumentFile);
        }
    }
}
