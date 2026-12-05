import java.io.*;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import net.lingala.zip4j.io.outputstream.ZipOutputStream;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.enums.AesKeyStrength;
import net.lingala.zip4j.model.enums.EncryptionMethod;
import org.objectweb.asm.*;
import transcen.boot.reinforce2.BodyArchive;

final class PackageBodyArchive {
    private static final String LEGACY_BODY = "payload-mod.jar.txt";
    private static final String PROVIDER = "transcen/boot/WindowProvider.class";
    private static final String READER = "transcen/boot/reinforce2/BodyArchive";
    private static final String NATIVE = "transcen/reinforced-native.dll.txt";
    private static final String RUNTIME = "transcen/reinforced-runtime.jar.txt";

    public static void main(String[] args) throws Exception {
        Map<String, byte[]> outer = TranscenPackage.read(Files.readAllBytes(Path.of(args[0])));
        if (args.length == 2 && args[1].equals("--native-api")) {
            byte[] layer = TranscenPackage.read(outer.get(RUNTIME))
                    .get("transcen/reinforced/ReinforcedLayer.class");
            boolean[] present = {false};
            new ClassReader(layer).accept(new ClassVisitor(Opcodes.ASM9) {
                @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                        String signature, String[] exceptions) {
                    if (name.equals("reinforce2DisableNative") && descriptor.equals("(Ljava/lang/Class;)I"))
                        present[0] = true;
                    return null;
                }
            }, ClassReader.SKIP_CODE);
            System.out.println(present[0] ? "current" : "legacy");
            return;
        }
        if (args.length == 3 && args[2].equals("--authority")) {
            Map<String, byte[]> images = new LinkedHashMap<>();
            addClasses(images, TranscenPackage.read(outer.get(RUNTIME)), "transcen/reinforced/");
            addClasses(images, outer, "transcen/boot/");
            boolean hasLegacyBoot = outer.keySet().stream().anyMatch(k -> k.startsWith("transcen/boot/") && k.endsWith(".class"));
            if (!hasLegacyBoot) {
                for (var entry : outer.entrySet()) {
                    String name = entry.getKey();
                    if (name.endsWith(".class") && (name.startsWith("q7/m2/") || name.startsWith("q7/s0/"))) {
                        images.put(name.substring(0, name.length() - 6), entry.getValue());
                    }
                }
            }
            byte[] baseline=TranscenPackage.read(outer.get(RUNTIME)).get("transcen/own-baseline.jar.txt");
            if(baseline==null||baseline.length<4||baseline[0]!='P'||baseline[1]!='K')throw new IllegalStateException("Unsealed repair archive missing before authority generation");
            SealedAuthorityWriter.write(Path.of(args[1]), images,baseline);
            return;
        }
        if (args.length == 3 && args[2].equals("--verify")) {
            verify(Path.of(args[0]), Path.of(args[1]));
            return;
        }
        if (args.length == 3) {
            var runtime=TranscenPackage.read(outer.get(RUNTIME));
            runtime.put("transcen/own-baseline.jar.txt","sealed-native-authority-v1".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
            outer.put(RUNTIME,TranscenPackage.zip(runtime));
            outer.put(NATIVE, Files.readAllBytes(Path.of(args[2])));
            Files.write(Path.of(args[1]), TranscenPackage.zip(outer), StandardOpenOption.CREATE_NEW);
            return;
        }
        byte[] body = Objects.requireNonNull(outer.remove(LEGACY_BODY), LEGACY_BODY);
        byte[] digest = MessageDigest.getInstance("SHA-256").digest(body);
        outer.put(BodyArchive.ZIP.substring(1), encrypt(body, digest));
        outer.put(BodyArchive.DIGEST.substring(1), digest);
        outer.put(PROVIDER, redirectPayloadRead(Objects.requireNonNull(outer.get(PROVIDER), PROVIDER)));
        outer.put(READER + ".class", Files.readAllBytes(Path.of(args[2])));
        Map<String, byte[]> zip4j = TranscenPackage.read(Files.readAllBytes(Path.of(args[3])));
        for (Map.Entry<String, byte[]> file : zip4j.entrySet()) {
            String name = file.getKey();
            if (name.startsWith("net/lingala/zip4j/") && name.endsWith(".class")
                    && outer.putIfAbsent(name, file.getValue()) != null)
                throw new IOException("Zip4j class collision: " + name);
        }
        outer.put("META-INF/LICENSE-zip4j.txt", Files.readAllBytes(Path.of(args[4])));
        Files.write(Path.of(args[1]), TranscenPackage.zip(outer), StandardOpenOption.CREATE_NEW);
        System.out.println("Embedded AES-256 ZIP: " + body.length + " bytes of inner JAR");
    }

    private static void addClasses(Map<String, byte[]> images, Map<String, byte[]> archive, String prefix) {
        for (var entry : archive.entrySet()) {
            String name = entry.getKey();
            if (name.startsWith(prefix) && name.endsWith(".class"))
                images.put(name.substring(0, name.length() - 6), entry.getValue());
        }
    }

    private static void verify(Path input, Path reference) throws Exception {
        Map<String, byte[]> stored = TranscenPackage.read(Files.readAllBytes(input));
        byte[] expected = TranscenPackage.read(Files.readAllBytes(reference)).get(LEGACY_BODY);
        byte[] actual = stored.get(LEGACY_BODY);
        String mode = "plain";
        if (actual == null) {
            mode = "AES-256 ZIP";

            try (var loader = new java.net.URLClassLoader(new java.net.URL[]{input.toUri().toURL()}, null)) {
                Class<?> archive = Class.forName(READER.replace('/', '.'), true, loader);
                try (var stream = (InputStream) archive.getMethod("open", Class.class, String.class)
                        .invoke(null, archive, BodyArchive.ZIP)) {
                    actual = stream.readAllBytes();
                }
            }
        }
        if (!Arrays.equals(expected, actual)) throw new IOException("Body bytes changed");
        System.out.printf("Body archive=%s, JAR bytes=%d, SHA-256=%s%n", mode, actual.length,
                HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(actual)));
    }

    static char[] hexPassword(byte[] sha256) {
        char[] text = new char[sha256.length * 2];
        for (int i = 0; i < sha256.length; i++) {
            text[i * 2] = Character.forDigit((sha256[i] & 255) >>> 4, 16);
            text[i * 2 + 1] = Character.forDigit(sha256[i] & 15, 16);
        }
        return text;
    }

    static byte[] encrypt(byte[] body, byte[] digest) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ZipParameters entry = new ZipParameters();
        entry.setFileNameInZip(BodyArchive.ENTRY);
        entry.setEncryptFiles(true);
        entry.setEncryptionMethod(EncryptionMethod.AES);
        entry.setAesKeyStrength(AesKeyStrength.KEY_STRENGTH_256);
        char[] password = hexPassword(digest);
        try (ZipOutputStream zip = new ZipOutputStream(output, password)) {
            zip.putNextEntry(entry);
            zip.write(body);
            zip.closeEntry();
        } finally {
            Arrays.fill(password, '\0');
        }
        return output.toByteArray();
    }

    private static byte[] redirectPayloadRead(byte[] provider) {
        ClassReader reader = new ClassReader(provider);
        ClassWriter writer = new ClassWriter(0);
        int[] replaced = {0};
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor,
                                             String signature, String[] exceptions) {
                MethodVisitor visitor = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (!name.equals("bootstrap") || !descriptor.equals("()V")) return visitor;
                return new MethodVisitor(Opcodes.ASM9, visitor) {
                    private boolean bodyResource;

                    @Override
                    public void visitLdcInsn(Object value) {
                        bodyResource = ("/" + LEGACY_BODY).equals(value);
                        if (bodyResource) value = BodyArchive.ZIP;
                        if ((LEGACY_BODY + " missing from provider jar").equals(value))
                            value = "Encrypted body missing from provider jar";
                        super.visitLdcInsn(value);
                    }

                    @Override
                    public void visitMethodInsn(int opcode, String owner, String member,
                                                String type, boolean itf) {
                        if (bodyResource && opcode == Opcodes.INVOKEVIRTUAL && owner.equals("java/lang/Class")
                                && member.equals("getResourceAsStream")
                                && type.equals("(Ljava/lang/String;)Ljava/io/InputStream;")) {
                            replaced[0]++;
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, READER, "open",
                                    "(Ljava/lang/Class;Ljava/lang/String;)Ljava/io/InputStream;", false);
                        } else {
                            super.visitMethodInsn(opcode, owner, member, type, itf);
                        }
                        bodyResource = false;
                    }
                };
            }
        }, 0);
        if (replaced[0] != 1) throw new IllegalStateException("Expected one WindowProvider body read");
        return writer.toByteArray();
    }
}
