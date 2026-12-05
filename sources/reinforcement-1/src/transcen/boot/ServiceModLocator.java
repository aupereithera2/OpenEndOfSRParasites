package transcen.boot;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.module.ModuleFinder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;
import net.minecraftforge.fml.loading.ImmediateWindowProvider;
import net.minecraftforge.fml.loading.ModDirTransformerDiscoverer;
import net.minecraftforge.fml.loading.moddiscovery.AbstractJarFileModLocator;

public final class ServiceModLocator extends AbstractJarFileModLocator {
    private static final int MAX_NESTED_PER_CONTAINER = 16;
    private static final long MAX_NESTED_BYTES = 128L * 1024L * 1024L;

    @Override public String name() { return "Transcen window provider mods"; }

    @Override public void initArguments(Map<String, ?> arguments) { }

    @Override public Stream<Path> scanCandidates() {
        if (ReleaseConfiguration.decryptOnly()) return Stream.empty();
        return ModDirTransformerDiscoverer.allExcluded().stream().distinct()
                .flatMap(ServiceModLocator::discoverModCandidates);
    }

    private static Stream<Path> discoverModCandidates(Path path) {
        try (ZipFile jar = new ZipFile(path.toFile())) {
            if (!declaresEarlyService(path)) return Stream.empty();
            if (jar.getEntry("META-INF/mods.toml") != null) return Stream.of(path);
            if (jar.getEntry("transcen/body.sha256") != null) return Stream.empty();
            return extractNestedMods(path, jar).stream();
        } catch (IOException error) {
            throw new UncheckedIOException("Could not inspect early Forge service " + path, error);
        }
    }

    private static boolean declaresEarlyService(Path path) {
        return ModuleFinder.of(path).findAll().stream()
                .flatMap(reference -> reference.descriptor().provides().stream())
                .anyMatch(service -> {
                    String s = service.service();
                    return ImmediateWindowProvider.class.getName().equals(s)
                            || "cpw.mods.modlauncher.api.ITransformationService".equals(s)
                            || "cpw.mods.modlauncher.serviceapi.ILaunchPluginService".equals(s)
                            || "net.minecraftforge.forgespi.locating.IModLocator".equals(s);
                });
    }

    private static List<Path> extractNestedMods(Path outerPath, ZipFile jar) {
        List<Path> found = new ArrayList<>();
        int inspected = 0;
        Enumeration<? extends ZipEntry> entries = jar.entries();
        while (entries.hasMoreElements() && inspected < MAX_NESTED_PER_CONTAINER) {
            ZipEntry entry = entries.nextElement();
            if (entry.isDirectory()) continue;
            String name = entry.getName();
            if (!name.startsWith("META-INF/") || name.startsWith("META-INF/jarjar/") || !name.endsWith(".jar")) continue;
            long size = entry.getSize();
            if (size > MAX_NESTED_BYTES) continue;
            inspected++;
            try (InputStream in = jar.getInputStream(entry)) {
                byte[] bytes = readBounded(in, MAX_NESTED_BYTES);
                if (bytes == null || !containsModsToml(bytes)) continue;
                Path extracted = stageNestedJar(name, bytes);
                System.err.println("[transcen-locator] Recovered nested Forge mod from service container: "
                        + outerPath.getFileName() + "!" + name + " -> " + extracted);
                found.add(extracted);
            } catch (IOException ignored) {

            }
        }
        return found;
    }

    private static byte[] readBounded(InputStream in, long limit) throws IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        long total = 0;
        for (int n; (n = in.read(buf)) != -1; ) {
            total += n;
            if (total > limit) return null;
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static boolean containsModsToml(byte[] jarBytes) {
        try (ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(jarBytes))) {
            for (ZipEntry inner; (inner = zin.getNextEntry()) != null; ) {
                if ("META-INF/mods.toml".equals(inner.getName())) return true;
            }
        } catch (IOException ignored) {
            return false;
        }
        return false;
    }

    private static Path stageNestedJar(String entryName, byte[] bytes) throws IOException {
        Path dir = Paths.get(System.getProperty("java.io.tmpdir", "."), "transcen-nested-mods");
        Files.createDirectories(dir);
        String leaf = entryName.substring(entryName.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9._-]", "_");
        if (leaf.isEmpty() || !leaf.endsWith(".jar")) leaf = "nested.jar";
        String prefix = sha256Prefix(bytes);
        Path target = dir.resolve(prefix + "-" + leaf);
        if (Files.isRegularFile(target) && Files.size(target) == bytes.length) return target;
        Path temp = Files.createTempFile(dir, ".stage-", ".jar");
        try {
            Files.write(temp, bytes);
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (IOException fallback) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException failure) {
            Files.deleteIfExists(temp);
            if (Files.isRegularFile(target) && Files.size(target) == bytes.length) return target;
            throw failure;
        }
        return target;
    }

    private static String sha256Prefix(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder(16);
            for (int i = 0; i < 8; i++) hex.append(String.format(Locale.ROOT, "%02x", digest[i] & 255));
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
