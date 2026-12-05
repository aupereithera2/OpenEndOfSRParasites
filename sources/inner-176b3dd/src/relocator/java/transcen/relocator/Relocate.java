package transcen.relocator;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.Remapper;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class Relocate
{

    private Relocate() {}

    public static void main(String[] args) throws IOException
    {
        if (args.length < 3)
        {
            System.err.println("usage: Relocate <outputDir> <from=to> <inputPath>...");
            System.exit(2);
        }

        Path outputDir = Paths.get(args[0]);
        List<String[]> mappings = new ArrayList<>();
        List<Path> inputs = new ArrayList<>();
        for (int i = 1; i < args.length; i++)
        {
            String arg = args[i];
            int eq = arg.indexOf('=');
            if (eq > 0 && !Files.exists(Paths.get(arg)))
            {
                mappings.add(new String[] { arg.substring(0, eq), arg.substring(eq + 1) });
            }
            else
            {
                inputs.add(Paths.get(arg));
            }
        }

        if (Files.exists(outputDir))
        {
            try (Stream<Path> walk = Files.walk(outputDir))
            {
                walk.sorted((a, b) -> b.getNameCount() - a.getNameCount())
                        .forEach(path ->
                        {
                            try
                            {
                                Files.deleteIfExists(path);
                            }
                            catch (IOException ignored)
                            {

                            }
                        });
            }
        }
        Files.createDirectories(outputDir);

        Relocator relocator = new Relocator(mappings);
        int copied = 0;
        for (Path input : inputs)
        {
            if (Files.isDirectory(input))
            {
                copied += copyDirectory(input, outputDir, relocator);
            } else if (Files.isRegularFile(input))
            {
                copied += copyJar(input, outputDir, relocator);
            }
            else
            {
                System.err.println("  skipping missing input: " + input);
            }
        }
        System.out.println("  relocated " + copied + " classes into " + outputDir);
    }

    private static int copyDirectory(Path source, Path outputDir, Relocator relocator) throws IOException
    {
        int copied = 0;
        try (Stream<Path> walk = Files.walk(source))
        {
            for (Path path : (Iterable<Path>) walk::iterator)
            {
                if (!Files.isRegularFile(path) || !path.toString().endsWith(".class"))
                {
                    continue;
                }
                String relative = source.relativize(path).toString().replace('\\', '/');
                try (InputStream in = Files.newInputStream(path))
                {
                    write(in, relative, outputDir, relocator);
                    copied++;
                }
            }
        }
        return copied;
    }

    private static int copyJar(Path jar, Path outputDir, Relocator relocator) throws IOException
    {
        int copied = 0;
        try (ZipFile zip = new ZipFile(jar.toFile()))
        {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements())
            {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || !entry.getName().endsWith(".class"))
                {

                    continue;
                }
                try (InputStream in = zip.getInputStream(entry))
                {
                    write(in, entry.getName(), outputDir, relocator);
                    copied++;
                }
            }
        }
        return copied;
    }

    private static void write(InputStream in, String relativeName, Path outputDir, Relocator relocator)
            throws IOException
    {
        ClassReader reader = new ClassReader(in);
        ClassWriter writer = new ClassWriter(0);
        reader.accept(new ClassRemapper(writer, relocator), 0);

        String internalName = reader.getClassName();
        String remappedName = relocator.map(internalName);
        Path target = outputDir.resolve(remappedName + ".class");
        Files.createDirectories(target.getParent());
        try (OutputStream out = Files.newOutputStream(target))
        {
            out.write(writer.toByteArray());
        }
    }

    private static final class Relocator extends Remapper
    {

        private final List<String[]> mappings;

        private Relocator(List<String[]> mappings)
        {
            this.mappings = mappings;
        }

        @Override
        public String map(String internalName)
        {
            for (String[] mapping : mappings)
            {
                String from = mapping[0].replace('.', '/');
                if (internalName.equals(from) || internalName.startsWith(from + "/"))
                {
                    return mapping[1].replace('.', '/') + internalName.substring(from.length());
                }
            }
            return internalName;
        }
    }
}
