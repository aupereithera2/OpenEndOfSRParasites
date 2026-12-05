package transcen.boot;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

import net.minecraftforge.fml.loading.ImmediateWindowProvider;

public final class WindowProvider implements ImmediateWindowProvider
{
    static
    {
        System.err.println("[transcen-provider] static init");
        try
        {
            bootstrap();
        }
        catch (Throwable failure)
        {
            System.err.println("[transcen-provider] bootstrap failed: " + failure);
            failure.printStackTrace(System.err);
        }
    }

    private static void bootstrap() throws Exception
    {
        Path mods = findModsDirectory();
        if (mods == null)
        {
            throw new IllegalStateException("could not locate the mods directory");
        }
        try
        {
            String line = "[transcen-provider] mods=" + mods + " cwd="
                    + System.getProperty("user.dir") + System.lineSeparator();
            Files.write(mods.resolve("transcen-provider.log"),
                    line.getBytes(java.nio.charset.StandardCharsets.UTF_8),
                    java.nio.file.StandardOpenOption.CREATE,
                    java.nio.file.StandardOpenOption.APPEND);
        }
        catch (Throwable ignored)
        {
        }
        byte[] payload;
        try (InputStream in = WindowProvider.class.getResourceAsStream("/payload-mod.jar.txt"))
        {
            if (in == null)
            {
                throw new IllegalStateException("payload-mod.jar.txt missing from provider jar");
            }
            payload = readAll(in);
        }
        String hash = sha256(payload);
        String fileName = "transcenzombie-generated-" + hash.substring(0, 16) + ".jar";
        Path target = mods.resolve(fileName);
        Path temporary = mods.resolve(fileName + ".tmp");
        if (!Files.exists(target))
        {
            Files.write(temporary, payload);
            try
            {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            }
            catch (java.nio.file.AtomicMoveNotSupportedException ignored)
            {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        else
        {
            Files.deleteIfExists(temporary);
        }
        deleteStaleGenerated(mods, target);
        try
        {
            Files.setAttribute(target, "dos:hidden", Boolean.TRUE);
        }
        catch (Throwable ignored)
        {
        }
        System.err.println("[transcen-provider] generated " + fileName + " sha256=" + hash);
        NativeAccess.init();
        alignWorkingDirectory(mods);
    }

    private static void alignWorkingDirectory(Path mods)
    {
        try
        {
            Path game = mods.getParent();
            String cwd = System.getProperty("user.dir");
            if (game != null)
            {

                Path neutral = game.resolve(".transcen-cwd");
                Files.createDirectories(neutral);
                boolean changed = NativeAccess.setWorkingDirectory(neutral.toString());
                System.setProperty("user.dir", neutral.toString());
                System.err.println("[transcen-provider] cwd isolated " + cwd + " -> "
                        + neutral + " native=" + changed);
            }
        }
        catch (Throwable failure)
        {
            System.err.println("[transcen-provider] cwd align failed: " + failure);
        }
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException
    {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) >= 0)
        {
            out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    private static String sha256(byte[] data) throws Exception
    {
        byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder text = new StringBuilder(digest.length * 2);
        for (byte value : digest)
        {
            text.append(Character.forDigit((value >>> 4) & 0x0F, 16));
            text.append(Character.forDigit(value & 0x0F, 16));
        }
        return text.toString();
    }

    private static void deleteStaleGenerated(Path mods, Path keep)
    {
        try (java.util.stream.Stream<Path> stream = Files.list(mods))
        {
            stream.filter(path -> path.getFileName().toString().startsWith("transcenzombie-generated"))
                    .filter(path -> !path.getFileName().toString().equals(keep.getFileName().toString()))
                    .forEach(path -> {
                        try
                        {
                            Files.deleteIfExists(path);
                            System.err.println("[transcen-provider] removed stale " + path.getFileName());
                        }
                        catch (Throwable ignored)
                        {
                        }
                    });
        }
        catch (Throwable ignored)
        {
        }
    }

    private static void filterMixinConfigs()
    {
        java.util.List<ClassLoader> loaders = new java.util.ArrayList<ClassLoader>();
        ClassLoader current = WindowProvider.class.getClassLoader();
        while (current != null)
        {
            loaders.add(current);
            current = current.getParent();
        }
        loaders.add(Thread.currentThread().getContextClassLoader());
        loaders.add(ClassLoader.getSystemClassLoader());
        Class<?> bootstrap = null;
        try
        {
            java.util.ArrayDeque<ModuleLayer> layers = new java.util.ArrayDeque<ModuleLayer>();
            ModuleLayer own = WindowProvider.class.getModule().getLayer();
            if (own != null)
            {
                layers.add(own);
            }
            while (!layers.isEmpty())
            {
                ModuleLayer layer = layers.removeFirst();
                for (Module module : layer.modules())
                {
                    if (!module.getName().toLowerCase(java.util.Locale.ENGLISH).contains("mixin"))
                    {
                        continue;
                    }
                    ClassLoader loader = module.getClassLoader();
                    if (loader == null)
                    {
                        continue;
                    }
                    try
                    {
                        bootstrap = Class.forName("org.spongepowered.asm.mixin.MixinBootstrap", true, loader);
                        System.err.println("[transcen-provider] MixinBootstrap via module " + module.getName());
                        break;
                    }
                    catch (Throwable ignored)
                    {
                    }
                }
                if (bootstrap != null)
                {
                    break;
                }
                layers.addAll(layer.parents());
            }
        }
        catch (Throwable failure)
        {
            System.err.println("[transcen-provider] module layer scan failed: " + failure);
        }
        for (ClassLoader loader : loaders)
        {
            if (bootstrap != null)
            {
                break;
            }
            if (loader == null)
            {
                continue;
            }
            try
            {
                bootstrap = Class.forName("org.spongepowered.asm.mixin.MixinBootstrap", true, loader);
                System.err.println("[transcen-provider] MixinBootstrap via " + loader.getClass().getName());
                break;
            }
            catch (Throwable ignored)
            {
            }
        }
        if (bootstrap == null)
        {
            System.err.println("[transcen-provider] MixinBootstrap not visible from provider");
            return;
        }
        try
        {
            Object platform = bootstrap.getMethod("getPlatform").invoke(null);
            if (platform == null)
            {
                System.err.println("[transcen-provider] Mixin platform not initialised yet");
                return;
            }
            Object configs = platform.getClass().getMethod("getMixinConfigs").invoke(platform);
            if (!(configs instanceof java.util.List))
            {
                return;
            }
            java.util.List<?> list = (java.util.List<?>) configs;
            java.util.Iterator<?> iterator = list.iterator();
            while (iterator.hasNext())
            {
                Object config = iterator.next();
                String name = String.valueOf(config);
                if (!name.contains("transcenmod.mixins"))
                {
                    iterator.remove();
                    System.err.println("[transcen-provider] disabled mixin config " + name);
                }
            }
        }
        catch (Throwable failure)
        {
            System.err.println("[transcen-provider] mixin config filter failed: " + failure);
        }
    }

    private static Path findModsDirectory()
    {
        try
        {
            String command = System.getProperty("sun.java.command", "");
            String[] parts = command.split(" ");
            for (int i = 0; i + 1 < parts.length; i++)
            {
                if ("--gameDir".equals(parts[i]))
                {
                    Path game = Paths.get(parts[i + 1].replace("\"", ""));
                    Path mods = game.resolve("mods");
                    if (Files.isDirectory(mods))
                    {
                        return mods;
                    }
                }
            }
        }
        catch (Throwable ignored)
        {
        }
        Path cwd = Paths.get(System.getProperty("user.dir", ".")).toAbsolutePath();
        Path[] candidates =
        {
                cwd.resolve("mods"),
                cwd.resolve(".minecraft").resolve("mods"),
                cwd.getParent() == null ? null : cwd.getParent().resolve("mods"),
        };
        for (Path candidate : candidates)
        {
            if (candidate != null && Files.isDirectory(candidate))
            {
                return candidate;
            }
        }
        return null;
    }

    @Override
    public String name()
    {
        System.err.println("[transcen-provider] name");
        return "transcen-early";
    }

    @Override
    public Runnable initialize(String[] arguments)
    {
        return null;
    }

    @Override
    public void updateFramebufferSize(IntConsumer width, IntConsumer height)
    {
    }

    @Override
    public long setupMinecraftWindow(IntSupplier width, IntSupplier height,
            Supplier<String> title, LongSupplier monitor)
    {
        return 0L;
    }

    @Override
    public boolean positionWindow(Optional<Object> monitor, IntConsumer width, IntConsumer height,
            IntConsumer x, IntConsumer y)
    {
        return false;
    }

    @Override
    public <T> Supplier<T> loadingOverlay(Supplier<?> overlay, Supplier<?> splash,
            Consumer<Optional<Throwable>> exceptionConsumer, boolean fadeOut)
    {
        return null;
    }

    @Override
    public void updateModuleReads(ModuleLayer layer)
    {
    }

    @Override
    public void periodicTick()
    {
    }

    @Override
    public String getGLVersion()
    {
        return "";
    }
}
