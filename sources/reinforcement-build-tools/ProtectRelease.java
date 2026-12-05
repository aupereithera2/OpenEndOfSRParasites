import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.ClassRemapper;
import org.objectweb.asm.commons.SimpleRemapper;

final class ProtectRelease {
    private static final String BODY = "payload-mod.jar.txt";
    private static final String RUNTIME = "transcen/reinforced-runtime.jar.txt";
    private static final String AUTHORITY = "transcen/own-baseline.jar.txt";
    private static final String AGENT = "META-INF/allreturn_nativeagent.jar";
    private static final String FRAME = "com/example/transcenmod/client/TranscenBodyFrame";
    private static final String OVERLAY = "com/example/transcenmod/client/TranscenOffscreenOverlay";
    private static final Set<String> TARGETS = new HashSet<>(Arrays.asList(
            FRAME, OVERLAY,
            "com/example/transcenmod/client/audio/TranscenMusic",
            "com/example/transcenmod/client/bar/TranscenBossBar",
            "com/example/transcenmod/client/AnnihilationClientState",
            "com/example/transcenmod/client/RenderSuppression",
            "com/example/transcenmod/client/SuperRenderRenderer",
            "com/example/transcenmod/client/AnnihilatedShell",
            "com/example/transcenmod/network/ActivateRenderPacket",
            "com/example/transcenmod/network/ClearEndedPacket",
            "com/example/transcenmod/network/DeathScreenPacket",
            "com/example/transcenmod/network/RenderSyncPacket"));

    public static void main(String[] args) throws Exception {
        Path jar = Paths.get(args[1]);
        Path work = Paths.get(args[2]);
        Map<String, byte[]> outer = TranscenPackage.read(Files.readAllBytes(jar));
        if (!outer.containsKey(BODY) || !outer.containsKey(RUNTIME))
            throw new IllegalArgumentException("Use the plain, original Transcen release JAR from build.ps1");
        Map<String, byte[]> body = TranscenPackage.read(outer.get(BODY));
        if (args[0].equals("prepare")) {
            if (!body.containsKey(AGENT) || !body.containsKey("META-INF/mods.toml")
                    || body.keySet().stream().anyMatch(name -> name.startsWith("transcen/strings/")))
                throw new IllegalArgumentException("Use a clean Transcen body with no existing string transform");
            for (String target : TARGETS)
                if (!body.containsKey(target + ".class"))
                    throw new IllegalArgumentException("Unsupported Transcen release; missing " + target);
            Files.createDirectories(work);
            Files.write(work.resolve("input.jar"), outer.get(BODY));
            List<String> keep = new ArrayList<>();
            for (String entry : body.keySet()) {
                if (!entry.endsWith(".class")) continue;
                String name = entry.substring(0, entry.length() - 6);
                if (!TARGETS.contains(name)) keep.add(name.replace('/', '.'));
            }
            Files.write(work.resolve("keep.txt"), keep, StandardCharsets.UTF_8);
            return;
        }
        if (!args[0].equals("merge")) throw new IllegalArgumentException(args[0]);
        Map<String, byte[]> transformed = TranscenPackage.read(Files.readAllBytes(work.resolve("transformed.jar")));
        Map<String, String> symbols = declarations(work.resolve("mapping.txt"));
        SimpleRemapper remapper = new SimpleRemapper(symbols);
        int updatedCallers = 0;
        for (Map.Entry<String, byte[]> entry : body.entrySet()) {
            if (!entry.getKey().endsWith(".class")) continue;
            ClassReader reader = new ClassReader(entry.getValue());
            if (TARGETS.contains(reader.getClassName())) {
                byte[] replacement = Objects.requireNonNull(transformed.get(entry.getKey()), entry.getKey());
                checkNativeMethods(reader, new ClassReader(replacement));
                entry.setValue(replacement);
                continue;
            }
            ClassWriter writer = new ClassWriter(0);
            boolean[] changed = {false};
            reader.accept(new ClassRemapper(writer, new SimpleRemapper(symbols) {
                @Override public String map(String name) {
                    String result = remapper.map(name);
                    if (result != null) changed[0] = true;
                    return result;
                }
            }), 0);
            if (changed[0]) {
                entry.setValue(writer.toByteArray());
                updatedCallers++;
            }
        }
        int helpers = 0;
        for (Map.Entry<String, byte[]> entry : transformed.entrySet()) {
            if (!entry.getKey().endsWith(".class") || body.containsKey(entry.getKey())) continue;
            String name = new ClassReader(entry.getValue()).getClassName();
            if (!entry.getKey().equals(name + ".class") || !name.startsWith("transcen/strings/"))
                throw new IllegalStateException("Unexpected class in transformed body: " + entry.getKey());
            requireModuleCompatibleHelper(name, entry.getValue());
            body.put(entry.getKey(), entry.getValue());
            helpers++;
        }
        if (helpers == 0 || updatedCallers == 0)
            throw new IllegalStateException("No string helpers or remapped callers");
        Map<String, byte[]> runtime = TranscenPackage.read(outer.get(RUNTIME));
        Map<String, byte[]> authority = new LinkedHashMap<>();
        for (Map.Entry<String, byte[]> entry : body.entrySet())
            if (entry.getKey().endsWith(".class")) authority.put(entry.getKey(), entry.getValue());
        authority.putAll(TranscenPackage.read(body.get(AGENT)));
        runtime.put(AUTHORITY, TranscenPackage.zip(authority));
        outer.put(RUNTIME, TranscenPackage.zip(runtime));
        outer.put(BODY, TranscenPackage.zip(body));
        Files.write(Paths.get(args[3]), TranscenPackage.zip(outer), StandardOpenOption.CREATE_NEW);
        System.out.println("Packaged " + TARGETS.size() + " transformed classes, "
                + updatedCallers + " updated callers, " + helpers + " string helpers");
    }

    private static void requireModuleCompatibleHelper(String owner, byte[] image) {

        new ClassReader(image).accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                if (name.equals("mask") && descriptor.equals("(I)I"))
                    throw new IllegalStateException("Native-root mask helper rejected: " + owner);
                return new MethodVisitor(Opcodes.ASM9) {
                    @Override public void visitMethodInsn(int opcode, String target, String member,
                            String type, boolean itf) {
                        if (!name.equals("selfArchive") && target.equals("java/security/CodeSource")
                                && member.equals("getLocation"))
                            throw new IllegalStateException("Path-dependent helper rejected: " + owner);
                    }
                };
            }
        }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
    }

    private static Map<String, String> declarations(Path path) throws Exception {
        Map<String, String> symbols = new HashMap<>();
        String owner = null;
        for (String line : Files.readAllLines(path, StandardCharsets.UTF_8)) {
            if (line.startsWith("#") || line.trim().isEmpty()) continue;
            String[] pieces = line.trim().split(" -> ", -1);
            if (pieces.length != 2) throw new IllegalStateException("Unexpected mapping syntax");
            if (!Character.isWhitespace(line.charAt(0))) {
                owner = pieces[0];
                if (!TARGETS.contains(owner) || !pieces[1].equals(owner + ":"))
                    throw new IllegalStateException("Unexpected mapped class " + owner);
                continue;
            }
            String member = pieces[0];
            int fieldDescriptor = member.indexOf(':');
            if (fieldDescriptor >= 0) member = member.substring(0, fieldDescriptor);
            symbols.put(Objects.requireNonNull(owner) + "." + member, pieces[1]);
        }
        if (symbols.isEmpty()) throw new IllegalStateException("Empty rename mapping");
        return symbols;
    }

    private static void checkNativeMethods(ClassReader before, ClassReader after) {
        Set<String> original = nativeMethods(before);
        if (!original.equals(nativeMethods(after)))
            throw new IllegalStateException("JNI names changed: " + before.getClassName());
    }

    private static Set<String> nativeMethods(ClassReader reader) {
        Set<String> nativeMethods = new HashSet<>();
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                if ((access & Opcodes.ACC_NATIVE) != 0) nativeMethods.add(name + descriptor);
                return null;
            }
        }, ClassReader.SKIP_CODE);
        return nativeMethods;
    }
}
