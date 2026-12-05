import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import transcen.boot.reinforce2.BodyArchive;

final class RepairStrongRelease {
    private static final String RUNTIME = "transcen/reinforced-runtime.jar.txt";
    private static final String BASELINE = "transcen/own-baseline.jar.txt";
    private static final String ROOT = "transcen/strings/KWdoFsRxls7";
    private static final String CRYPTO = "transcen/strings/uJ7mSvZA57V5k";
    private static final String OVERLAY_OWNER = "com/example/transcenmod/client/TranscenOffscreenOverlay";
    private static final int SEED = 3303;

    public static void main(String[] args) throws Exception {
        if (args[0].equals("--extract-clean")) {
            var outer = TranscenPackage.read(Files.readAllBytes(Path.of(args[1])));
            byte[] plain = outer.get("payload-mod.jar.txt");
            if (plain == null) throw new IllegalArgumentException("Missing clean body");
            Files.write(Path.of(args[2]), plain, StandardOpenOption.CREATE_NEW);
            return;
        }
        Path input = Path.of(args[0]);
        Path output = Path.of(args[1]);
        Path work = Path.of(args[2]);
        Map<String, byte[]> outer = TranscenPackage.read(Files.readAllBytes(input));
        String zip = BodyArchive.ZIP.substring(1);
        String digest = BodyArchive.DIGEST.substring(1);
        byte[] originalBody;
        try (InputStream stream = new ByteArrayInputStream(outer.get(zip))) {
            originalBody = decode(stream, outer.get(digest));
        }
        var body = TranscenPackage.read(originalBody);
        var runtime = TranscenPackage.read(outer.get(RUNTIME));
        var baseline = TranscenPackage.read(runtime.get(BASELINE));
        String entry = ROOT + ".class";
        byte[] original = body.get(entry);
        if (original == null || !Arrays.equals(original, baseline.get(entry))
                || !body.containsKey(CRYPTO + ".class"))
            throw new IllegalArgumentException("Full 3.3final state-table baseline does not match");
        byte[] repaired = repair(original);
        body.put(entry, repaired);
        baseline.put(entry, repaired);
        repairPredicateVisibility(body, baseline);
        repairOverlayBindings(body, baseline);
        runtime.put(BASELINE, TranscenPackage.zip(baseline));
        outer.put(RUNTIME, TranscenPackage.zip(runtime));

        byte[] newBody = TranscenPackage.zip(body);
        byte[] newDigest = MessageDigest.getInstance("SHA-256").digest(newBody);
        outer.put(zip, PackageBodyArchive.encrypt(newBody, newDigest));
        outer.put(digest, newDigest);
        try (InputStream stream = new ByteArrayInputStream(outer.get(zip))) {
            if (!Arrays.equals(decode(stream, newDigest), newBody))
                throw new IllegalStateException("Repacked body failed verification");
        }
        Files.write(work.resolve("repaired-body.jar"), newBody, StandardOpenOption.CREATE_NEW);
        Files.write(output, TranscenPackage.zip(outer), StandardOpenOption.CREATE_NEW);
        System.out.printf("Preserved AES-256 body and %d class entries; repaired %s%n",
                body.keySet().stream().filter(e -> e.endsWith(".class")).count(), entry);
    }

    private static byte[] decode(InputStream input, byte[] digest) throws Exception {
        var method = BodyArchive.class.getDeclaredMethod("decode", InputStream.class, byte[].class, Class.class);
        method.setAccessible(true);
        return (byte[]) method.invoke(null, input, digest, BodyArchive.class);
    }

    private static void repairOverlayBindings(Map<String, byte[]> body, Map<String, byte[]> baseline) {
        String ownerEntry = "com/example/transcenmod/client/l.class";
        byte[] image = body.get(ownerEntry);
        if (image == null || !Arrays.equals(image, baseline.get(ownerEntry)))
            throw new IllegalStateException("Unexpected overlay JNI binding layout");
        byte[] previousOwner = body.get(OVERLAY_OWNER + ".class");
        if (previousOwner != null && !Arrays.equals(previousOwner, baseline.get(OVERLAY_OWNER + ".class")))
            throw new IllegalStateException("Unattested original overlay JNI owner");
        var reader = new ClassReader(image);
        var writer = new ClassWriter(reader, 0);
        var bridge = new ClassWriter(0);
        bridge.visit(Opcodes.V1_8, Opcodes.ACC_FINAL | Opcodes.ACC_SUPER, OVERLAY_OWNER,
                null, "java/lang/Object", null);
        Map<String, String> bindings = Map.of(
                "canPresent", "(JII)Z", "present", "(JLjava/nio/ByteBuffer;II)I", "hide", "()V");
        Set<String> seen = new HashSet<>();
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String name, String desc,
                    String signature, String[] exceptions) {
                if ((access & Opcodes.ACC_NATIVE) == 0)
                    return super.visitMethod(access, name, desc, signature, exceptions);
                if ((access & Opcodes.ACC_STATIC) == 0 || !desc.equals(bindings.get(name)) || !seen.add(name))
                    throw new IllegalStateException("Unexpected overlay JNI method: " + name + desc);
                bridge.visitMethod(Opcodes.ACC_STATIC | Opcodes.ACC_NATIVE, name, desc, null, null).visitEnd();
                MethodVisitor method = super.visitMethod(access & ~Opcodes.ACC_NATIVE, name, desc,
                        signature, exceptions);
                method.visitCode();
                int locals = 0;
                for (var argument : org.objectweb.asm.Type.getArgumentTypes(desc)) {
                    method.visitVarInsn(argument.getOpcode(Opcodes.ILOAD), locals);
                    locals += argument.getSize();
                }
                method.visitMethodInsn(Opcodes.INVOKESTATIC, OVERLAY_OWNER, name, desc, false);
                var result = org.objectweb.asm.Type.getReturnType(desc);
                method.visitInsn(result.getOpcode(Opcodes.IRETURN));
                method.visitMaxs(Math.max(locals, result.getSize()), locals);
                method.visitEnd();
                return null;
            }
        }, 0);
        if (!seen.equals(bindings.keySet())) throw new IllegalStateException("Overlay JNI methods are incomplete");
        bridge.visitEnd();
        byte[] overlay = writer.toByteArray();
        byte[] shim = bridge.toByteArray();
        body.put(ownerEntry, overlay);
        baseline.put(ownerEntry, overlay);
        body.put(OVERLAY_OWNER + ".class", shim);
        baseline.put(OVERLAY_OWNER + ".class", shim);
        System.out.println("Restored overlay JNI owner while preserving the obfuscated implementation");
    }

    private static String packageName(String type) {
        return type.substring(0, type.lastIndexOf('/') + 1);
    }

    private static void repairPredicateVisibility(Map<String, byte[]> body, Map<String, byte[]> baseline) {
        Set<String> hosts = new HashSet<>();
        for (var file : body.entrySet()) {
            if (!file.getKey().endsWith(".class")) continue;
            var reader = new ClassReader(file.getValue());
            String pkg = packageName(reader.getClassName());
            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                        String signature, String[] exceptions) {
                    return new MethodVisitor(Opcodes.ASM9) {
                        @Override public void visitFieldInsn(int opcode, String owner, String field, String desc) {
                            byte[] host = body.get(owner + ".class");
                            if (opcode == Opcodes.GETSTATIC && field.startsWith("z$x") && desc.equals("I")
                                    && host != null && !packageName(owner).equals(pkg)
                                    && (new ClassReader(host).getAccess() & Opcodes.ACC_PUBLIC) == 0) {
                                hosts.add(owner);
                            }
                        }
                    };
                }
            }, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        for (var file : body.entrySet()) {
            if (!file.getKey().endsWith(".class")) continue;
            var reader = new ClassReader(file.getValue());
            var writer = new ClassWriter(reader, 0);
            boolean[] changed = {hosts.contains(reader.getClassName())};
            reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
                @Override public void visit(int version, int access, String name, String signature,
                        String superName, String[] interfaces) {
                    super.visit(version, hosts.contains(name) ? access | Opcodes.ACC_PUBLIC : access,
                            name, signature, superName, interfaces);
                }

                @Override public void visitInnerClass(String name, String outer, String inner, int access) {
                    if (hosts.contains(name)) {
                        access = (access & ~(Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED)) | Opcodes.ACC_PUBLIC;
                        changed[0] = true;
                    }
                    super.visitInnerClass(name, outer, inner, access);
                }
            }, 0);
            if (changed[0]) {
                if (!Arrays.equals(file.getValue(), baseline.get(file.getKey())))
                    throw new IllegalStateException("Unattested predicate host: " + file.getKey());
                byte[] image = writer.toByteArray();
                file.setValue(image);
                baseline.put(file.getKey(), image);
                System.out.println("Repaired predicate host access: " + file.getKey());
            }
        }
    }

    private static byte[] repair(byte[] image) {
        ClassWriter writer = new ClassWriter(0);
        int[] replaced = {0};
        new ClassReader(image).accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                MethodVisitor method = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (!name.equals("nativeRoot") || !descriptor.equals("()[B")) return method;
                if ((access & Opcodes.ACC_STATIC) == 0)
                    throw new IllegalStateException("Unexpected root helper signature");
                replaced[0]++;

                method.visitCode();
                method.visitLdcInsn("SHA-256");
                method.visitMethodInsn(Opcodes.INVOKESTATIC, "java/security/MessageDigest",
                        "getInstance", "(Ljava/lang/String;)Ljava/security/MessageDigest;", false);
                method.visitInsn(Opcodes.DUP);
                method.visitLdcInsn("umbra.flow.mask.v1");
                method.visitFieldInsn(Opcodes.GETSTATIC, "java/nio/charset/StandardCharsets",
                        "UTF_8", "Ljava/nio/charset/Charset;");
                method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/String", "getBytes",
                        "(Ljava/nio/charset/Charset;)[B", false);
                method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/security/MessageDigest",
                        "update", "([B)V", false);
                method.visitIntInsn(Opcodes.BIPUSH, 8);
                method.visitIntInsn(Opcodes.NEWARRAY, Opcodes.T_BYTE);
                for (int i = 0; i < 8; i++) {
                    method.visitInsn(Opcodes.DUP);
                    method.visitIntInsn(Opcodes.BIPUSH, i);
                    method.visitIntInsn(Opcodes.BIPUSH, (byte) ((long) SEED >>> (8 * i)));
                    method.visitInsn(Opcodes.BASTORE);
                }
                method.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/security/MessageDigest",
                        "digest", "([B)[B", false);
                method.visitMethodInsn(Opcodes.INVOKESTATIC, CRYPTO, "nativeKeyRoot", "([B)[B", false);
                method.visitInsn(Opcodes.ARETURN);
                method.visitMaxs(5, 0);
                method.visitEnd();
                return null;
            }
        }, 0);
        if (replaced[0] != 1) throw new IllegalStateException("Expected one state-table root helper");
        return writer.toByteArray();
    }
}
