package transcen.nativeagent;

import java.io.File;
import java.io.FileWriter;
import java.io.PrintWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

public final class AgentLog
{

    private static final Object LOCK = new Object();
    private static final String FILE_NAME = "allreturn-agent.log";

    private static List<File> destinations;
    private static boolean resolved;

    private AgentLog() {}

    public static void line(String message)
    {

        System.out.println("[allreturn] " + message);

        String stamp = new SimpleDateFormat("HH:mm:ss.SSS").format(new Date());
        String text = "[" + stamp + "] " + message;
        synchronized (LOCK)
        {
            try
            {
                if (!resolved)
                {
                    resolved = true;
                    destinations = resolve();
                }
                for (File destination : destinations)
                {
                    try (PrintWriter out = new PrintWriter(new FileWriter(destination, true)))
                    {
                        out.println(text);
                    }
                    catch (Throwable ignored)
                    {

                    }
                }
            }
            catch (Throwable failure)
            {

            }
        }
    }

    public static void announce()
    {
        synchronized (LOCK)
        {
            if (!resolved)
            {
                resolved = true;
                destinations = resolve();
            }
        }
        for (File destination : destinations)
        {
            line("writing to " + destination.getAbsolutePath());
        }
    }

    private static List<File> resolve()
    {
        List<File> found = new ArrayList<>(2);
        try
        {
            File logs = new File(System.getProperty("user.dir", "."), "logs");
            if (logs.isDirectory() || logs.mkdirs())
            {
                found.add(new File(logs, FILE_NAME));
            }
        }
        catch (Throwable ignored)
        {

        }
        try
        {
            found.add(new File(System.getProperty("java.io.tmpdir", "."), FILE_NAME));
        }
        catch (Throwable ignored)
        {

        }
        return found;
    }
}
