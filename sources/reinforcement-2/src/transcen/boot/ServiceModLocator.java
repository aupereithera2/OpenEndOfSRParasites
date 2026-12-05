package transcen.boot;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.module.ModuleFinder;
import java.nio.file.Path;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipFile;
import net.minecraftforge.fml.loading.ImmediateWindowProvider;
import net.minecraftforge.fml.loading.ModDirTransformerDiscoverer;
import net.minecraftforge.fml.loading.moddiscovery.AbstractJarFileModLocator;

public final class ServiceModLocator extends AbstractJarFileModLocator {
    @Override public String name() { return "Transcen window provider mods"; }

    @Override public void initArguments(Map<String, ?> arguments) { }

    @Override public Stream<Path> scanCandidates() {
        if ("original".equals(System.getenv("TRANSCEN_RESTART_STAGE"))) return Stream.empty();
        return ModDirTransformerDiscoverer.allExcluded().stream().distinct().filter(ServiceModLocator::isWindowMod);
    }

    private static boolean isWindowMod(Path path) {
        try (ZipFile jar = new ZipFile(path.toFile())) {
            if (jar.getEntry("META-INF/mods.toml") == null) return false;
            return ModuleFinder.of(path).findAll().stream()
                    .flatMap(reference -> reference.descriptor().provides().stream())
                    .anyMatch(service -> ImmediateWindowProvider.class.getName().equals(service.service()));
        } catch (IOException error) {
            throw new UncheckedIOException("Could not inspect early Forge service " + path, error);
        }
    }
}
