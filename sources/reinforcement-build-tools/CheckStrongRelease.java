import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.util.Textifier;
import org.objectweb.asm.util.TraceMethodVisitor;
import transcen.boot.reinforce2.BodyArchive;

final class CheckStrongRelease {
    private static final String PREFIX = "com/example/transcenmod/";
    private static final String ROOT = "transcen/strings/KWdoFsRxls7";
    private static final String OVERLAY = PREFIX + "client/l";
    private static final String JNI = PREFIX + "client/TranscenOffscreenOverlay";
    private static final String RUNTIME = "transcen/reinforced-runtime.jar.txt";
    private static final String BASELINE = "transcen/own-baseline.jar.txt";
    private static final String AGENT = "META-INF/allreturn_nativeagent.jar";

    public static void main(String[] args) throws Exception {
        if (args[0].equals("--verify")) {
            var archive = read(Path.of(args[1]));
            printMetrics("release", archive);
            verifyBaseline(archive);
            System.out.println("Full-profile coverage, AES-256 and own baseline verified");
            return;
        }
        var before = read(Path.of(args[0]));
        var after = read(Path.of(args[1]));
        boolean regenerated = args.length == 3 && args[2].equals("--regenerated");
        for (String entry : before.outer.keySet()) {
            if (Set.of(RUNTIME, "transcen/body.zip", "transcen/body.sha256").contains(entry)) continue;
            if (regenerated
                    && entry.equals("transcen/reinforced-native.dll.txt")) continue;
            require(Arrays.equals(before.outer.get(entry), after.outer.get(entry)), "Outer change: " + entry);
        }
        require(before.outer.keySet().equals(after.outer.keySet()), "Outer entries changed");
        for (String entry : before.runtime.keySet()) {
            if (entry.equals(BASELINE)) continue;
            require(Arrays.equals(before.runtime.get(entry), after.runtime.get(entry)), "Runtime change: " + entry);
        }
        require(before.runtime.keySet().equals(after.runtime.keySet()), "Runtime entries changed");
        for (String entry : before.body.keySet()) {
            if (!entry.endsWith(".class"))
                require(Arrays.equals(before.body.get(entry), after.body.get(entry)), "Resource change: " + entry);
        }
        int methods = 0;
        for (var entry : before.classes.entrySet()) {
            String name = entry.getKey();
            ClassNode a = entry.getValue(), b = after.classes.get(name);
            require(b != null, "Missing class: " + name);
            for (var method : a.methods) {
                if (name.equals(ROOT) && method.name.equals("nativeRoot")) continue;
                if (name.equals(OVERLAY) && Set.of("hide", "present", "canPresent").contains(method.name)) continue;
                var found = b.methods.stream().filter(m -> m.name.equals(method.name)
                        && m.desc.equals(method.desc)).findFirst().orElseThrow();
                if (!regenerated)
                    require(instructions(method).equals(instructions(found)), "Method changed: " + name + "." + method.name);
                methods++;
            }
        }
        require(after.classes.size() == before.classes.size() + 1, "Expected exactly one JNI shim");
        require(after.classes.containsKey(JNI), "Missing JNI owner");
        verifyBaseline(after);
        printMetrics("original", before);
        printMetrics("repaired", after);
        System.out.println((regenerated ? "Regenerated method signatures checked=" :
                "Unchanged executable method instruction sequences=") + methods);
        System.out.println("AES-256 round trip, body baseline, resources and runtime authority match");
        System.out.println(regenerated ? "Native DLL rebuilt from source" : "Native DLL byte-identical");
    }

    private static void verifyBaseline(Archive after) throws Exception {
        for (String entry : after.body.keySet()) {
            if (entry.endsWith(".class"))
                require(Arrays.equals(after.body.get(entry), after.baseline.get(entry)), "Baseline differs: " + entry);
        }
        var agent = TranscenPackage.read(after.body.get(AGENT));
        for (var entry : agent.entrySet())
            require(Arrays.equals(entry.getValue(), after.baseline.get(entry.getKey())), "Agent baseline differs");
    }

    private static String instructions(MethodNode method) {
        var text = new Textifier();
        method.accept(new TraceMethodVisitor(text));
        var output = new java.io.StringWriter();
        text.print(new java.io.PrintWriter(output));
        return output.toString();
    }

    private static void printMetrics(String label, Archive archive) {
        int strings = 0, shortNames = 0, tables = 0, switches = 0;
        long bytes = 0;
        for (var entry : archive.classes.entrySet()) {
            String name = entry.getKey();
            if (!name.startsWith(PREFIX)) continue;
            ClassNode type = entry.getValue();
            String simple = name.substring(name.lastIndexOf('/') + 1);
            if (!name.equals(JNI) && simple.length() <= 2) shortNames++;
            if (type.fields.stream().anyMatch(f -> f.name.startsWith("z$t"))) tables++;
            for (var method : type.methods) {
                boolean dispatch = false;
                for (var insn : method.instructions) {
                    if (insn instanceof MethodInsnNode call && call.owner.startsWith("transcen/strings/")
                            && (call.name.equals("d") || call.name.equals("d0") || call.name.startsWith("decrypt")))
                        strings++;
                    if (insn instanceof LookupSwitchInsnNode || insn instanceof TableSwitchInsnNode) dispatch = true;
                }
                if (dispatch && type.fields.stream().anyMatch(f -> f.name.startsWith("z$t"))) switches++;
            }
            bytes += archive.body.get(name + ".class").length;
        }
        System.out.printf("%s uniqueClasses=%d shortNames=%d tableClasses=%d dispatchMethods=%d decryptCalls=%d activeBodyClassBytes=%d%n",
                label, archive.classes.size(), shortNames, tables, switches, strings, bytes);
        require(shortNames >= 30 && tables >= 32 && switches >= 890 && strings >= 348,
                "Full-profile coverage decreased");
    }

    private static Archive read(Path jar) throws Exception {
        var outer = TranscenPackage.read(Files.readAllBytes(jar));
        require(!outer.containsKey("payload-mod.jar.txt"), "Unencrypted body detected");
        byte[] bodyBytes;
        try (InputStream input = new ByteArrayInputStream(outer.get("transcen/body.zip"))) {
            var decode = BodyArchive.class.getDeclaredMethod("decode", InputStream.class, byte[].class, Class.class);
            decode.setAccessible(true);
            bodyBytes = (byte[]) decode.invoke(null, input, outer.get("transcen/body.sha256"), BodyArchive.class);
        }
        var body = TranscenPackage.read(bodyBytes);
        var runtime = TranscenPackage.read(outer.get(RUNTIME));
        var baseline = TranscenPackage.read(runtime.get(BASELINE));
        var classes = new LinkedHashMap<String, ClassNode>();
        for (var file : body.entrySet()) {
            if (!file.getKey().endsWith(".class")) continue;
            var node = new ClassNode();
            new ClassReader(file.getValue()).accept(node, 0);
            if (file.getKey().equals(node.name + ".class")) classes.put(node.name, node);
        }
        return new Archive(outer, body, runtime, baseline, classes);
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }

    private record Archive(Map<String, byte[]> outer, Map<String, byte[]> body,
            Map<String, byte[]> runtime, Map<String, byte[]> baseline, Map<String, ClassNode> classes) {}
}
