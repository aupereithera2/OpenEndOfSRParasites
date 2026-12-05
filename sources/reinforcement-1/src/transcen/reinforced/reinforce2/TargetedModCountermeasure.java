package transcen.reinforced.reinforce2;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.ProtectionDomain;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import transcen.reinforced.TranscenOrigins;

public final class TargetedModCountermeasure {
    private static final String[] OWN_PACKAGE_NEEDLES = new String[] {
            "com/example/transcenmod/",
            "com.example.transcenmod.",
            "com/example/transcenmod",
            "com.example.transcenmod",
            "transcen/reinforced/",
            "transcen.reinforced.",
            "transcen/boot/",
            "transcen.boot."
    };
    private static final String MOD_ANNOTATION = "Lnet/minecraftforge/fml/common/Mod;";
    private static final String MIXIN_ANNOTATION = "Lorg/spongepowered/asm/mixin/Mixin;";

    private static final Set<String> SCANNED_JARS = ConcurrentHashMap.newKeySet();
    private static final Set<String> PLATFORM_ARCHIVES = ConcurrentHashMap.newKeySet();
    private static final Map<Path, String> NORMALIZED_PATHS = new ConcurrentHashMap<Path, String>();
    private static final Map<String, String> OFFENDING_JARS = new ConcurrentHashMap<String, String>();
    private static final Set<String> OFFENDING_MAIN_CLASSES = ConcurrentHashMap.newKeySet();
    private static final Set<String> OFFENDING_MOD_IDS = ConcurrentHashMap.newKeySet();
    private static final Set<String> NEUTRALIZED_CLASSES = ConcurrentHashMap.newKeySet();

    private TargetedModCountermeasure() {}

    public static boolean shouldForceRegisterAll() {
        return RuntimeConfiguration.forceRegistry();
    }

    public static List<String> offendingJarPaths() {
        List<String> out = new ArrayList<String>(OFFENDING_JARS.keySet());
        Collections.sort(out);
        return out;
    }

    public static Set<String> offendingModIds() {
        return Collections.unmodifiableSet(OFFENDING_MOD_IDS);
    }

    public static boolean isOffendingJar(Path jar) {
        if (jar == null) return false;
        return OFFENDING_JARS.containsKey(normalizePath(jar));
    }

    public static boolean isOffendingMainClass(String internalName) {
        return internalName != null && OFFENDING_MAIN_CLASSES.contains(internalName);
    }

    public static boolean isNeutralized(String internalName) {
        return internalName != null && (NEUTRALIZED_CLASSES.contains(internalName) || OFFENDING_MAIN_CLASSES.contains(internalName));
    }

    public static void scanModsDirectory(Path modsDir) {
        if (modsDir == null || !Files.isDirectory(modsDir)) return;
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(modsDir, "*.jar")) {
            for (Path jar : stream) {
                if (Files.isRegularFile(jar)) {
                    scanModJar(jar);
                }
            }
        } catch (IOException ignored) {}
    }

    public static boolean scanModJar(Path jar) {
        if (jar == null || !Files.isRegularFile(jar)) return false;
        String key = normalizePath(jar);
        if (OFFENDING_JARS.containsKey(key)) return true;
        if (!SCANNED_JARS.add(key)) return false;

        if (isOwnOrPlatformArchive(jar, key)) return false;

        String violation = null;
        List<String> modMains = new ArrayList<String>();
        List<String> modIds = new ArrayList<String>();
        boolean isOwnJarByContent = false;

        try (ZipFile zip = new ZipFile(jar.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) continue;
                String name = entry.getName();
                if (name.equals("com/example/transcenmod/TranscenMod.class")
                        || name.equals("transcen/boot/ReinforcedBoot.class")
                        || name.equals("transcen/reinforced-runtime.jar.txt")) {
                    isOwnJarByContent = true;
                    break;
                }
                if (name.endsWith(".class") && !name.startsWith("META-INF/")) {
                    byte[] bytes = readBounded(zip, entry, 2 * 1024 * 1024);
                    if (bytes == null) continue;
                    ClassInspect info;
                    try {
                        info = inspectClassBytes(bytes);
                    } catch (IllegalArgumentException | IndexOutOfBoundsException invalid) {
                        if (violation == null) {
                            String hit = findOwnPackageNeedle(new String(bytes, StandardCharsets.ISO_8859_1));
                            if (hit != null) violation = name + " (raw-entry references " + hit + ")";
                        }
                        continue;
                    }
                    if (info.modId != null) {
                        modMains.add(info.internalName);
                        modIds.add(info.modId);
                    }
                    if (violation == null && info.violationReason != null) {
                        violation = info.internalName + " (" + info.violationReason + ")";
                    }
                } else if (name.endsWith(".json") && name.toLowerCase(Locale.ROOT).contains("mixin")) {
                    byte[] bytes = readBounded(zip, entry, 512 * 1024);
                    if (bytes == null) continue;
                    String json = new String(bytes, StandardCharsets.UTF_8);
                    String hit = findOwnPackageNeedle(json);
                    if (hit != null && violation == null) {
                        violation = name + " (mixin-config references " + hit + ")";
                    }
                }
            }
        } catch (Throwable ignored) {
            return false;
        }

        if (!isOwnJarByContent && violation != null && !violation.isEmpty() && key != null) {
            OFFENDING_JARS.put(key, violation);
            OFFENDING_MAIN_CLASSES.addAll(modMains);
            OFFENDING_MOD_IDS.addAll(modIds);
            System.err.println("[transcen-countermeasure] Targeted foreign mod detected! jar=" + jar.getFileName()
                    + " reason=" + violation + " modIds=" + modIds + " mainClasses=" + modMains);
            return true;
        }
        return false;
    }

    public static byte[] maybeNeutralizeOnLoad(ClassLoader loader, byte[] bytes, ProtectionDomain domain) {
        return maybeNeutralizeOnLoad(loader, bytes, domain, false);
    }

    public static byte[] maybeNeutralizeOnLoad(ClassLoader loader, byte[] bytes, ProtectionDomain domain, boolean redefined) {
        if (bytes == null || bytes.length < 32) return null;
        ClassReader reader;
        try {
            reader = new ClassReader(bytes);
        } catch (Throwable invalid) {
            return null;
        }
        String internalName = reader.getClassName();
        if (internalName == null || isTrustedNamespace(internalName)) return null;
        if (TranscenOrigins.transcenOwnName(loader, internalName)) return null;
        if (internalName.startsWith("org/openjdk/nashorn/internal/scripts/")
                && CoremodAdmissionPolicy.isOwnCoremodActive()
                && loader != null
                && "org.openjdk.nashorn.internal.runtime.ScriptLoader".equals(loader.getClass().getName())
                && TranscenOrigins.transcenTrustedService(loader.getClass())) {
            return null;
        }

        if (TranscenOrigins.transcenVerifiedArchiveClass(loader, domain, internalName, bytes)) return null;
        Path archive = TranscenOrigins.transcenDomainArchive(domain);
        if (archive != null) {
            String key = normalizePath(archive);
            if (!SCANNED_JARS.contains(key) && Files.isRegularFile(archive)) {
                scanModJar(archive);
            }
        }

        boolean neutralize = OFFENDING_MAIN_CLASSES.contains(internalName) || NEUTRALIZED_CLASSES.contains(internalName);
        String reason = neutralize ? "offending-mod-main-class" : null;

        if (!neutralize) {
            ClassInspect info = inspectClassBytes(bytes, redefined);
            if (info.violationReason != null) {
                neutralize = true;
                reason = info.violationReason;
                if (archive != null) {
                    String key = normalizePath(archive);
                    if (!isOwnOrPlatformArchive(archive, key)) {
                        OFFENDING_JARS.putIfAbsent(key, internalName + " (" + info.violationReason + ")");
                    }
                }
                if (info.modId != null) {
                    OFFENDING_MAIN_CLASSES.add(internalName);
                    OFFENDING_MOD_IDS.add(info.modId);
                }
            }
        }

        if (!neutralize) return null;
        NEUTRALIZED_CLASSES.add(internalName);
        System.err.println("[transcen-countermeasure] Neutralizing offending class=" + internalName + " reason=" + reason);
        return NeutralReturn.neutralizeClass(loader, bytes);
    }

    private static boolean isOwnOrPlatformArchive(Path jar, String normalized) {
        if (PLATFORM_ARCHIVES.contains(normalized)) return true;
        if (TranscenOrigins.transcenProtectedArchive(normalized)) {
            PLATFORM_ARCHIVES.add(normalized);
            return true;
        }
        return false;
    }

    static boolean isTrustedNamespace(String internalName) {
        return internalName.startsWith("java/")
                || internalName.startsWith("javax/")
                || internalName.startsWith("jdk/")
                || internalName.startsWith("sun/")
                || internalName.startsWith("com/sun/")
                || internalName.startsWith("net/minecraft/")
                || internalName.startsWith("net/minecraftforge/")
                || internalName.startsWith("cpw/mods/")
                || internalName.startsWith("org/spongepowered/")
                || internalName.startsWith("org/objectweb/")
                || internalName.startsWith("com/mojang/")
                || internalName.startsWith("it/unimi/")
                || internalName.startsWith("io/netty/")
                || internalName.startsWith("org/apache/")
                || internalName.startsWith("com/google/")
                || internalName.startsWith("org/slf4j/")
                || internalName.startsWith("org/lwjgl/")
                || internalName.startsWith("com/electronwill/")
                || internalName.startsWith("joptsimple/")
                || internalName.startsWith("net/minecrell/")
                || internalName.startsWith("org/jline/")
                || internalName.startsWith("org/antlr/")
                || internalName.startsWith("com/typesafe/")
                || internalName.startsWith("net/lingala/zip4j/")
                || internalName.startsWith("com/example/transcenmod/")
                || internalName.startsWith("transcen/");
    }

    private static final class ClassInspect {
        final String internalName;
        String modId;
        String violationReason;
        ClassInspect(String internalName) { this.internalName = internalName; }
    }

    private static ClassInspect inspectClassBytes(byte[] bytes) {
        return inspectClassBytes(bytes, false);
    }

    private static boolean isOwnWovenHookUtf8(String text) {
        return text.equals("transcen/reinforced/ReinforcedLayer")
                || text.equals("transcen/reinforced/TranscenLens")
                || text.equals("transcen/reinforced/TranscenArmor")
                || text.equals("transcen/reinforced/TranscenFinality")
                || text.equals("transcen/reinforced/TranscenArrayDefense")
                || text.equals("transcen/reinforced/TranscenReturn")
                || text.equals("transcen/reinforced/TranscenCells")
                || text.equals("transcen/reinforced/TranscenCensus")
                || text.equals("transcen/reinforced/TranscenCommandViews")
                || text.equals("transcen/reinforced/TranscenKlass")
                || text.equals("transcen/reinforced/TranscenOrigins")
                || text.equals("transcen/reinforced/TranscenRestartBridge")
                || text.equals("transcen/reinforced/Defense")
                || text.equals("transcen/reinforced/reinforce2/NativeGate")
                || text.equals("transcen/reinforced/reinforce2/TransformLookupGate")
                || text.equals("transcen/reinforced/reinforce2/ExitPolicy")
                || text.equals("transcen/reinforced/reinforce2/ThreadStartPolicy")
                || text.equals("transcen/reinforced/reinforce2/UnsafeEntryPolicy")
                || text.equals("transcen/reinforced/reinforce2/NeutralReturn")
                || text.equals("transcen/reinforced/reinforce2/ForgeFailurePolicy")
                || text.equals("transcen/reinforced/reinforce2/CoremodAdmissionPolicy")
                || text.equals("transcen/reinforced/reinforce2/MixinAdmissionPolicy")
                || text.equals("transcen/reinforced/reinforce2/InstrumentationTransformPolicy")
                || text.equals("transcen/reinforced/reinforce2/ModuleResolutionPolicy")
                || text.equals("transcen/reinforced/reinforce2/NativeReferencePolicy")
                || text.equals("transcen/reinforced/reinforce2/OwnTargetPolicy")
                || text.equals("transcen/reinforced/reinforce2/ServiceTransformPolicy");
    }

    private static ClassInspect inspectClassBytes(byte[] bytes, boolean allowOwnWovenHooks) {
        ClassReader reader = new ClassReader(bytes);
        String name = reader.getClassName();
        ClassInspect result = new ClassInspect(name);
        if (isTrustedNamespace(name)) return result;

        int itemCount = reader.getItemCount();
        for (int i = 1; i < itemCount; i++) {
            int offset = reader.getItem(i);
            if (offset <= 0 || offset + 2 > bytes.length) continue;
            int tag = bytes[offset - 1] & 0xFF;
            if (tag == 1) {
                int utfLen = ((bytes[offset] & 0xFF) << 8) | (bytes[offset + 1] & 0xFF);
                if (utfLen >= 14 && offset + 2 + utfLen <= bytes.length) {
                    String s = new String(bytes, offset + 2, utfLen, StandardCharsets.UTF_8);
                    if (allowOwnWovenHooks && isOwnWovenHookUtf8(s)) continue;
                    String hit = findOwnPackageNeedle(s);
                    if (hit != null) {
                        result.violationReason = "hardcodes " + hit;
                        break;
                    }
                }
            }
        }

        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override
            public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                if (MOD_ANNOTATION.equals(descriptor)) {
                    return new AnnotationVisitor(Opcodes.ASM9) {
                        @Override
                        public void visit(String attr, Object value) {
                            if ("value".equals(attr) && value instanceof String) {
                                result.modId = (String) value;
                            }
                        }
                    };
                }
                if (MIXIN_ANNOTATION.equals(descriptor) && result.violationReason == null) {
                    return new AnnotationVisitor(Opcodes.ASM9) {
                        @Override
                        public AnnotationVisitor visitArray(String attr) {
                            return new AnnotationVisitor(Opcodes.ASM9) {
                                @Override
                                public void visit(String ignoredName, Object value) {
                                    String text = value instanceof Type
                                            ? ((Type) value).getInternalName()
                                            : String.valueOf(value);
                                    String hit = findOwnPackageNeedle(text);
                                    if (hit != null && result.violationReason == null) {
                                        result.violationReason = "@Mixin targets " + hit;
                                    }
                                }
                            };
                        }
                    };
                }
                return null;
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);

        return result;
    }

    static String findOwnPackageNeedle(String text) {
        if (text == null || text.length() < 14) return null;
        for (String needle : OWN_PACKAGE_NEEDLES) {
            if (text.contains(needle)) return needle;
        }
        return null;
    }

    private static byte[] readBounded(ZipFile zip, ZipEntry entry, int maxBytes) throws IOException {
        long size = entry.getSize();
        if (size > maxBytes) return null;
        try (InputStream in = zip.getInputStream(entry);
             ByteArrayOutputStream out = new ByteArrayOutputStream(size > 0 ? (int) size : 4096)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                if (out.size() + n > maxBytes) return null;
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private static String normalizePath(Path path) {
        String cached = NORMALIZED_PATHS.get(path);
        if (cached != null) return cached;
        String resolved;
        try {
            resolved = path.toRealPath().toString().toLowerCase(Locale.ROOT);
        } catch (IOException fallback) {
            resolved = path.toAbsolutePath().normalize().toString().toLowerCase(Locale.ROOT);
        }
        NORMALIZED_PATHS.putIfAbsent(path, resolved);
        return resolved;
    }
}
