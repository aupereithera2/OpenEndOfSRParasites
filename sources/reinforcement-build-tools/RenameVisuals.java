import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;

final class RenameVisuals {
    private static final String CLIENT = "com/example/transcenmod/client/";
    private static final String NETWORK = "com/example/transcenmod/network/";
    private static final String BODY = "payload-mod.jar.txt";
    private static final String RUNTIME = "transcen/reinforced-runtime.jar.txt";
    private static final String AUTHORITY = "transcen/own-baseline.jar.txt";
    private static final String AGENT = "META-INF/allreturn_nativeagent.jar";

    private static final Map<String, String> NAMES = Map.ofEntries(
            Map.entry(CLIENT + "AnnihilatedShell", "r3/a"),
            Map.entry(CLIENT + "AnnihilationClientState", "r3/b"),
            Map.entry(CLIENT + "RenderSuppression", "r3/c"),
            Map.entry(CLIENT + "SuperRenderRenderer", "r3/d"),
            Map.entry(CLIENT + "audio/TranscenMusic", "r3/e"),
            Map.entry(CLIENT + "bar/TranscenBossBar", "r3/f"),
            Map.entry(CLIENT + "AnnihilatedRenderer", "r3/g"),
            Map.entry(CLIENT + "OverlayMeshCache", "r3/h"),
            Map.entry(CLIENT + "OverlayMeshCache$CaptureConsumer", "r3/h$a"),
            Map.entry(CLIENT + "OverlayMeshCache$Vertex", "r3/h$b"),
            Map.entry(CLIENT + "TranscenLightningRenderer", "r3/i"),
            Map.entry(CLIENT + "TranscenZombieRenderer", "r3/j"),
            Map.entry(NETWORK + "ActivateRenderPacket", "r3/k"),
            Map.entry(NETWORK + "ClearEndedPacket", "r3/l"),
            Map.entry(NETWORK + "DeathScreenPacket", "r3/m"),
            Map.entry(NETWORK + "RenderSyncPacket", "r3/n"),

            Map.entry(CLIENT + "TranscenBodyFrame", CLIENT + "a"));

    public static void main(String[] args) throws Exception {
        Map<String, byte[]> outer = TranscenPackage.read(Files.readAllBytes(Path.of(args[0])));
        Map<String, byte[]> body = TranscenPackage.read(outer.get(BODY));
        Map<String, byte[]> agent = TranscenPackage.read(body.get(AGENT));
        Map<String, byte[]> runtime = TranscenPackage.read(outer.get(RUNTIME));
        for (String from : NAMES.keySet()) {
            if (!body.containsKey(from + ".class") || body.containsKey(NAMES.get(from) + ".class"))
                throw new IOException("Unexpected relocation input: " + from);
        }

        body = relocateBody(body);
        checkUnchangedReferences(outer, Set.of(BODY, RUNTIME));

        checkUnchangedReferences(runtime, Set.of(AUTHORITY,
                "transcen/reinforced/TranscenOriginsData.class"));
        checkUnchangedReferences(agent, Set.of());
        Map<String, byte[]> authority = new LinkedHashMap<>();
        for (var entry : body.entrySet()) {
            if (entry.getKey().endsWith(".class"))
                authority.put(entry.getKey(), entry.getValue());
        }
        authority.putAll(agent);
        runtime.put(AUTHORITY, TranscenPackage.zip(authority));
        outer.put(RUNTIME, TranscenPackage.zip(runtime));
        outer.put(BODY, TranscenPackage.zip(body));
        Files.write(Path.of(args[1]), TranscenPackage.zip(outer), StandardOpenOption.CREATE_NEW);
        NAMES.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(e -> System.out.println(e.getKey() + " -> " + e.getValue()));
    }

    private static Map<String, byte[]> relocateBody(Map<String, byte[]> body) throws IOException {
        Map<String, byte[]> updated = new LinkedHashMap<>();
        for (var entry : body.entrySet()) {
            String path = entry.getKey();
            byte[] data = entry.getValue();
            if (!path.endsWith(".class")) {
                if (isText(path)) requireNoOldName(path, data);
                updated.put(path, data);
                continue;
            }
            ClassReader reader = new ClassReader(data);
            String owner = reader.getClassName();
            if (!containsOldName(data)) {
                updated.put(path, data);
                continue;
            }
            ClassWriter writer = new ClassWriter(0);
            int flags = NAMES.containsKey(owner) ? ClassReader.SKIP_DEBUG : 0;
            reader.accept(new ClassRemapper(writer, new SimpleRemapper(NAMES)), flags);
            byte[] result = writer.toByteArray();
            requireNoOldName(path, result);
            updated.put(NAMES.getOrDefault(owner, owner) + ".class", result);
        }
        return updated;
    }

    private static void checkUnchangedReferences(Map<String, byte[]> files, Set<String> skip)
            throws IOException {
        for (var entry : files.entrySet()) {
            String name = entry.getKey();
            if (!skip.contains(name) && (name.endsWith(".class") || isText(name)))
                requireNoOldName(name, entry.getValue());
        }
    }

    private static boolean isText(String name) {
        return name.endsWith(".json") || name.endsWith(".js") || name.endsWith(".cfg")
                || name.endsWith(".toml") || name.endsWith(".MF") || name.startsWith("META-INF/services/");
    }

    private static void requireNoOldName(String owner, byte[] bytes) throws IOException {
        if (containsOldName(bytes)) throw new IOException("Unresolved class name in " + owner);
    }

    private static boolean containsOldName(byte[] bytes) {
        String contents = new String(bytes, StandardCharsets.ISO_8859_1);
        for (String name : NAMES.keySet()) {
            if (contents.contains(name) || contents.contains(name.replace('/', '.'))) return true;
        }
        return false;
    }
}
