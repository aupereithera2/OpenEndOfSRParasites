package transcen.boot;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class ReinforcedBoot {
    private static volatile boolean installed;
    private static volatile byte[] installedDllSha256;
    private static boolean controlledWindow;
    private static boolean providerComplete;
    private static Class<?> pendingProvider;
    private static final SecureRandom HANDSHAKE_RNG = new SecureRandom();
    private static native boolean start(String runtimeJar, byte[] ownBaseline, int flags, byte[] extraDigests, String[] extraPaths);
    private static native byte[] nativeHandshake(byte[] nonce);

    private static void verifyProviderContext(Class<?> provider) {
        ClassLoader loader = provider == null ? null : provider.getClassLoader();
        if (loader != null) {
            String loaderName = loader.getClass().getName();
            if (!"cpw.mods.cl.ModuleClassLoader".equals(loaderName)
                    && !"jdk.internal.loader.ClassLoaders$AppClassLoader".equals(loaderName)) {
                throw new SecurityException("Untrusted provider classloader rejected: " + loaderName);
            }
        }
        String ownPkg = ReinforcedBoot.class.getPackageName();
        String ownPrefix = ownPkg.isEmpty() ? null : (ownPkg + ".");
        String violation = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).walk(frames -> {
            boolean sawBootstrap = false;
            boolean sawImmediate = false;
            for (java.util.Iterator<StackWalker.StackFrame> it = frames.iterator(); it.hasNext(); ) {
                String n = it.next().getDeclaringClass().getName();
                if (n.equals("net.minecraftforge.fml.loading.ImmediateWindowHandler")) {
                    sawImmediate = true;
                }
                if (n.equals("cpw.mods.bootstraplauncher.BootstrapLauncher")) {
                    sawBootstrap = true;

                    break;
                }
                boolean trusted = n.startsWith("java.") || n.startsWith("javax.")
                        || n.startsWith("jdk.") || n.startsWith("sun.")
                        || n.startsWith("transcen.")
                        || (ownPrefix != null && n.startsWith(ownPrefix))
                        || n.startsWith("net.minecraftforge.fml.")
                        || n.startsWith("cpw.mods.modlauncher.")
                        || n.startsWith("cpw.mods.bootstraplauncher.")
                        || n.startsWith("cpw.mods.cl.");
                if (!trusted) {
                    return n;
                }
            }
            if (!sawBootstrap || !sawImmediate) {
                return "missing-forge-bootstrap-chain";
            }
            return null;
        });
        if (violation != null) {
            throw new SecurityException("Untrusted sandboxed invocation of early provider rejected: " + violation);
        }
    }

    public static void initializeProvider(Class<?> provider) throws Exception {
        verifyProviderContext(provider);
        install();
        if (installed && !ReleaseConfiguration.decryptOnly() && !isVerifiedRestart() && (Boolean) restartBridge()
                .getMethod("configure", String[].class, Class.class, boolean.class)
                .invoke(null, ManagementFactory.getRuntimeMXBean().getInputArguments().toArray(new String[0]), provider, controlledWindow)) {
            pendingProvider = provider;
            System.err.println("[transcen-restart] Early provider handoff armed");
            return;
        }
        if (installed && !ReleaseConfiguration.decryptOnly()) {
            restartBridge().getMethod("seal").invoke(null);
        }
        completeProvider(provider);
    }

    static boolean isVerifiedRestart() {
        if (ReleaseConfiguration.decryptOnly()) return false;
        if (!installed) install();
        if (!installed) return false;
        try {
            return Boolean.TRUE.equals(restartBridge().getMethod("isVerifiedRestart").invoke(null));
        } catch (Throwable failure) {
            throw new IllegalStateException("Verified restart state check failed", failure);
        }
    }

    public static boolean isInstalled() {
        return installed;
    }

    public static void tamperTerminate(int code) {
        System.err.println("[transcen-integrity] Fatal integrity violation code=0x" + Integer.toHexString(code));
        System.err.flush();
        try {
            Class<?> layer = Class.forName("transcen.reinforced.ReinforcedLayer", false, null);
            layer.getMethod("transcenTamperTerminate", int.class).invoke(null, code);
        } catch (Throwable ignored) {
        }
        try {
            Runtime.getRuntime().halt(code);
        } catch (Throwable ignored) {
        }
        System.exit(code);
    }

    public static void verifyExtractedPayload(Path target, byte[] expectedBody) {
        try {
            if (target == null || expectedBody == null || !Files.isRegularFile(target)) {
                tamperTerminate(0xDEAD2001);
                return;
            }
            byte[] expectedDigest = MessageDigest.getInstance("SHA-256").digest(expectedBody);
            byte[] diskDigest = sha256(target);
            if (!MessageDigest.isEqual(expectedDigest, diskDigest)) {
                System.err.println("[transcen-integrity] Extracted payload JAR tampered on disk: " + target);
                tamperTerminate(0xDEAD2001);
                return;
            }
            System.setProperty("transcen.payload.jar", target.toAbsolutePath().normalize().toString());
            Path mother = resolveSelfMotherJar();
            if (mother != null) {
                System.setProperty("transcen.mother.jar", mother.toAbsolutePath().normalize().toString());
            }
        } catch (Throwable t) {
            System.err.println("[transcen-integrity] Extracted payload verification error: " + t);
            tamperTerminate(0xDEAD2001);
        }
    }

    private static Path resolveSelfMotherJar() {
        try {
            java.security.CodeSource cs = ReinforcedBoot.class.getProtectionDomain().getCodeSource();
            java.net.URL loc = cs == null ? null : cs.getLocation();
            if (loc == null) return null;
            if ("jar".equalsIgnoreCase(loc.getProtocol())) {
                loc = ((java.net.JarURLConnection) loc.openConnection()).getJarFileURL();
            }
            String s = loc.toString();
            if (s.regionMatches(true, 0, "union:", 0, 6)) {
                s = s.substring(6);
                int bang = s.indexOf("!/");
                if (bang >= 0) s = s.substring(0, bang);
                int hash = s.lastIndexOf('#');
                if (hash >= 0) s = s.substring(0, hash);
                if (!s.startsWith("file:")) s = "file:" + s;
                return Paths.get(new java.net.URI(s)).toAbsolutePath().normalize();
            }
            Path p = Paths.get(loc.toURI()).toAbsolutePath().normalize();
            return Files.isRegularFile(p) ? p : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static boolean isVerifiedLive() {
        byte[] digest = installedDllSha256;
        return installed && digest != null && verifyHandshake(digest, true);
    }

    static void enterControlledWindow() throws ClassNotFoundException {
        controlledWindow = true;
        ensureProvider();
    }

    static void ensureProvider() throws ClassNotFoundException {
        if (providerComplete || pendingProvider != null) return;
        String providerName = "transcen.boot.WindowProviderA266585";
        try (InputStream in = ReinforcedBoot.class.getResourceAsStream(
                "/META-INF/services/net.minecraftforge.fml.loading.ImmediateWindowProvider")) {
            if (in != null) {
                String raw = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
                int nl = raw.indexOf('\n');
                if (nl >= 0) raw = raw.substring(0, nl).trim();
                if (!raw.isEmpty()) providerName = raw;
            }
        } catch (IOException ignored) {
        }
        Class.forName(providerName, true, ReinforcedBoot.class.getClassLoader());
        if (!providerComplete && pendingProvider == null)
            throw new IllegalStateException("Transcen early provider did not complete bootstrap");
    }

    static void resumeProvider() throws Exception {
        if (pendingProvider == null) return;
        Class<?> provider = pendingProvider;
        pendingProvider = null;
        restartBridge().getMethod("disarm").invoke(null);
        completeProvider(provider);
    }

    private static Class<?> restartBridge() throws ClassNotFoundException {
        return Class.forName("transcen.reinforced.TranscenRestartBridge", true, null);
    }

    public static void alignWorkingDirectory() {
        if(!installed||ReleaseConfiguration.decryptOnly())return;
        try {
            Class.forName("transcen.reinforced.ReinforcedLayer",true,null)
                    .getMethod("transcenAlignDirectory",String.class)
                    .invoke(null,System.getProperty("user.dir"));
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Isolated working directory alignment failed",failure);
        }
    }

    private static void completeProvider(Class<?> provider) throws Exception {
        Method bootstrap = provider.getDeclaredMethod("bootstrap");
        bootstrap.setAccessible(true);
        bootstrap.invoke(null);
        providerComplete = true;
    }

    public static synchronized void install() {
        if(installed)return;
        installed = false;
        installedDllSha256 = null;
        if(ReleaseConfiguration.decryptOnly())return;
        try {
            Class<?> preloadedLayer = null;
            try {
                preloadedLayer = Class.forName("transcen.reinforced.ReinforcedLayer", false, null);
            } catch (ClassNotFoundException ignored) {
            }
            if (preloadedLayer != null && preloadedLayer.getClassLoader() == null) {
                byte[] dllSha256 = sha256Resource("/transcen/reinforced-native.dll.txt");
                boolean adopted = Boolean.TRUE.equals(
                        preloadedLayer.getMethod("transcenAdoptAgentBoot", Class.class).invoke(null, ReinforcedBoot.class));
                if (!adopted || !verifyHandshake(dllSha256, true))
                    throw new IllegalStateException("Agent_OnLoad native fortress handshake failed");
                installedDllSha256 = dllSha256;
                installed = true;
                System.setProperty("transcenmod.allReturn.installed", "true");
                System.setProperty("transcenmod.native.live", "true");
                System.clearProperty("transcenmod.native.ancientCode");
                System.err.println("[reinforced-layer] adopted highest-priority Agent_OnLoad native fortress");
                return;
            }
            String runtimeId=ManagementFactory.getRuntimeMXBean().getName().replaceAll("[^0-9A-Za-z_.-]","_");
            Path root = Paths.get(System.getProperty("java.io.tmpdir"), "transcen-reinforced-" + runtimeId);
            Files.createDirectories(root);
            Path runtime = extract(root, "reinforced-runtime.jar", "/transcen/reinforced-runtime.jar.txt");
            byte[] ownBaseline = readBaseline(runtime);
            Path dll = extract(root, "transcen_reinforced.dll", "/transcen/reinforced-native.dll.txt");
            byte[] dllSha256 = sha256(dll);
            loadNativeWithFallback(dll, dllSha256);
            if(!start(runtime.toAbsolutePath().toString(), ownBaseline,ReleaseConfiguration.flags(),ReleaseConfiguration.digests(),ReleaseConfiguration.dllPaths()))
                throw new IllegalStateException("Native guards did not reach ready state");
            if(!verifyHandshake(dllSha256, true))
                throw new IllegalStateException("Native library failed cryptographic handshake");
            installedDllSha256 = dllSha256;
            installed=true;
            System.setProperty("transcenmod.allReturn.installed", "true");
            System.setProperty("transcenmod.native.live", "true");
            System.clearProperty("transcenmod.native.ancientCode");
            System.err.println("[reinforced-layer] independent native layer installed and verified");
        } catch (Throwable t) {
            installed = false;
            installedDllSha256 = null;
            System.clearProperty("transcenmod.allReturn.installed");
            System.clearProperty("transcenmod.native.live");
            System.clearProperty("transcenmod.native.ancientCode");
            System.err.println("[reinforced-layer] INSTALL FAILED; cascading to inner native fallback: " + t);
            t.printStackTrace();
        }
    }

    private static void loadNativeWithFallback(Path dll, byte[] dllSha256) throws Exception {
        String absolutePath = dll.toAbsolutePath().toString();
        Throwable lastFailure = null;

        try {
            System.load(absolutePath);
            if (verifyHandshake(dllSha256, false)) return;
            lastFailure = new IllegalStateException("System.load returned without passing native handshake");
            System.err.println("[reinforced-layer] System.load failed live handshake verification; escalating to fallback");
        } catch (Throwable failure) {
            lastFailure = failure;
            System.err.println("[reinforced-layer] System.load failed, trying Runtime.load fallback: " + failure);
        }

        try {
            Runtime.getRuntime().load(absolutePath);
            if (verifyHandshake(dllSha256, false)) {
                System.err.println("[reinforced-layer] Verified native load via Runtime.load fallback");
                return;
            }
            lastFailure = new IllegalStateException("Runtime.load returned without passing native handshake");
            System.err.println("[reinforced-layer] Runtime.load failed live handshake verification; escalating to OS loader");
        } catch (Throwable failure) {
            lastFailure = failure;
            System.err.println("[reinforced-layer] Runtime.load failed, trying LoadLibraryExW fallback: " + failure);
        }

        try {
            loadViaWindowsOsLoader(absolutePath, false);
            if (verifyHandshake(dllSha256, false)) {
                System.err.println("[reinforced-layer] Verified native load via LoadLibraryExW fallback");
                return;
            }
            lastFailure = new IllegalStateException("LoadLibraryExW returned without passing native handshake");
        } catch (Throwable failure) {
            lastFailure = failure;
            System.err.println("[reinforced-layer] LoadLibraryExW fallback failed, trying ntdll!LdrLoadDll fallback: " + failure);
        }

        try {
            loadViaWindowsOsLoader(absolutePath, true);
            if (verifyHandshake(dllSha256, false)) {
                System.err.println("[reinforced-layer] Verified native load via LWJGL ntdll!LdrLoadDll fallback");
                return;
            }
            lastFailure = new IllegalStateException("LWJGL LdrLoadDll returned without passing native handshake");
        } catch (Throwable failure) {
            lastFailure = failure;
            System.err.println("[reinforced-layer] LWJGL ntdll!LdrLoadDll fallback failed, trying JNA LoadLibraryExW fallback: " + failure);
        }

        try {
            loadViaJnaOsLoader(absolutePath, false);
            if (verifyHandshake(dllSha256, false)) {
                System.err.println("[reinforced-layer] Verified native load via JNA LoadLibraryExW fallback");
                return;
            }
            lastFailure = new IllegalStateException("JNA LoadLibraryExW returned without passing native handshake");
        } catch (Throwable failure) {
            lastFailure = failure;
            System.err.println("[reinforced-layer] JNA LoadLibraryExW fallback failed, trying JNA ntdll!LdrLoadDll fallback: " + failure);
        }

        try {
            loadViaJnaOsLoader(absolutePath, true);
            if (verifyHandshake(dllSha256, false)) {
                System.err.println("[reinforced-layer] Verified native load via JNA ntdll!LdrLoadDll fallback");
                return;
            }
            lastFailure = new IllegalStateException("JNA LdrLoadDll returned without passing native handshake");
        } catch (Throwable failure) {
            lastFailure = failure;
            System.err.println("[reinforced-layer] JNA ntdll!LdrLoadDll fallback failed: " + failure);
        }

        throw new IllegalStateException("Native DLL failed verification across all OS loader paths", lastFailure);
    }

    private static void loadViaJnaOsLoader(String absolutePath, boolean useLdrLoadDll) throws Exception {
        Class<?> nativeLibraryCls = findBridgeClass("com.sun.jna.NativeLibrary");
        Class<?> functionCls = findBridgeClass("com.sun.jna.Function");
        Class<?> memoryCls = findBridgeClass("com.sun.jna.Memory");
        Class<?> pointerCls = findBridgeClass("com.sun.jna.Pointer");
        Class<?> wstringCls = findBridgeClass("com.sun.jna.WString");

        Method getInstance = nativeLibraryCls.getMethod("getInstance", String.class);
        Method libGetFunction = nativeLibraryCls.getMethod("getFunction", String.class);
        Method fnFromPointer = functionCls.getMethod("getFunction", pointerCls);
        Method invokePointer = functionCls.getMethod("invokePointer", Object[].class);
        Method invokeInt = functionCls.getMethod("invokeInt", Object[].class);
        Method ptrNativeValue = pointerCls.getMethod("nativeValue", pointerCls);
        Method ptrGetPointer = pointerCls.getMethod("getPointer", long.class);
        Method ptrGetInt = pointerCls.getMethod("getInt", long.class);
        Method ptrSetShort = pointerCls.getMethod("setShort", long.class, short.class);
        Method ptrSetInt = pointerCls.getMethod("setInt", long.class, int.class);
        Method ptrSetPointer = pointerCls.getMethod("setPointer", long.class, pointerCls);
        Method ptrWriteBytes = pointerCls.getMethod("write", long.class, byte[].class, int.class, int.class);
        java.lang.reflect.Constructor<?> memoryCtor = memoryCls.getConstructor(long.class);
        java.lang.reflect.Constructor<?> wstringCtor = wstringCls.getConstructor(String.class);

        Object kernel32 = getInstance.invoke(null, "kernel32");
        Object kernelBase = null;
        try {
            kernelBase = getInstance.invoke(null, "kernelbase");
        } catch (Throwable ignored) {
        }
        Object getProcAddressFn = libGetFunction.invoke(kernel32, "GetProcAddress");
        Object getModuleHandleWFn = libGetFunction.invoke(kernel32, "GetModuleHandleW");

        Object hmodPtr;
        if (!useLdrLoadDll) {
            Object loaderLib = kernelBase != null ? kernelBase : kernel32;
            Object loadLibExWFn = libGetFunction.invoke(loaderLib, "LoadLibraryExW");
            Object pathW = wstringCtor.newInstance(absolutePath);
            hmodPtr = invokePointer.invoke(loadLibExWFn, new Object[] { new Object[] { pathW, null, Integer.valueOf(0) } });
        } else {
            Object ntdll = getInstance.invoke(null, "ntdll");
            Object ldrLoadDllFn = libGetFunction.invoke(ntdll, "LdrLoadDll");
            byte[] utf16 = absolutePath.getBytes(StandardCharsets.UTF_16LE);
            int byteLen = utf16.length;
            int maxLen = utf16.length + 2;
            if (maxLen > 0xFFFF) throw new IOException("DLL path exceeds UNICODE_STRING maximum length");
            Object pathMem = memoryCtor.newInstance(Long.valueOf(maxLen));
            ptrWriteBytes.invoke(pathMem, Long.valueOf(0L), utf16, Integer.valueOf(0), Integer.valueOf(utf16.length));
            ptrSetShort.invoke(pathMem, Long.valueOf(utf16.length), Short.valueOf((short) 0));
            Object ustrMem = memoryCtor.newInstance(Long.valueOf(16L));
            ptrSetShort.invoke(ustrMem, Long.valueOf(0L), Short.valueOf((short) byteLen));
            ptrSetShort.invoke(ustrMem, Long.valueOf(2L), Short.valueOf((short) maxLen));
            ptrSetInt.invoke(ustrMem, Long.valueOf(4L), Integer.valueOf(0));
            ptrSetPointer.invoke(ustrMem, Long.valueOf(8L), pathMem);
            Object outModMem = memoryCtor.newInstance(Long.valueOf(8L));
            ptrSetPointer.invoke(outModMem, Long.valueOf(0L), null);
            int status = ((Integer) invokeInt.invoke(ldrLoadDllFn,
                    new Object[] { new Object[] { null, null, ustrMem, outModMem } })).intValue();
            if (((Long) ptrNativeValue.invoke(null, pathMem)).longValue() == 0L
                    || ((Long) ptrNativeValue.invoke(null, ustrMem)).longValue() == 0L) throw new AssertionError();
            if (status < 0) throw new UnsatisfiedLinkError("JNA LdrLoadDll failed status=0x" + Integer.toHexString(status));
            hmodPtr = ptrGetPointer.invoke(outModMem, Long.valueOf(0L));
        }

        if (hmodPtr == null || ((Long) ptrNativeValue.invoke(null, hmodPtr)).longValue() == 0L) {
            throw new UnsatisfiedLinkError("JNA Windows OS loader returned null module handle");
        }
        Object onLoadPtr = invokePointer.invoke(getProcAddressFn, new Object[] { new Object[] { hmodPtr, "JNI_OnLoad" } });
        if (onLoadPtr == null || ((Long) ptrNativeValue.invoke(null, onLoadPtr)).longValue() == 0L) {
            throw new UnsatisfiedLinkError("Loaded DLL missing JNI_OnLoad export");
        }

        Object jvmHmod = invokePointer.invoke(getModuleHandleWFn,
                new Object[] { new Object[] { wstringCtor.newInstance("jvm.dll") } });
        if (jvmHmod == null || ((Long) ptrNativeValue.invoke(null, jvmHmod)).longValue() == 0L) {
            throw new UnsatisfiedLinkError("jvm.dll module handle unavailable");
        }
        Object getVmsPtr = invokePointer.invoke(getProcAddressFn,
                new Object[] { new Object[] { jvmHmod, "JNI_GetCreatedJavaVMs" } });
        if (getVmsPtr == null || ((Long) ptrNativeValue.invoke(null, getVmsPtr)).longValue() == 0L) {
            throw new UnsatisfiedLinkError("jvm.dll!JNI_GetCreatedJavaVMs unavailable");
        }
        Object getVmsFn = fnFromPointer.invoke(null, getVmsPtr);
        Object vmBufMem = memoryCtor.newInstance(Long.valueOf(8L));
        Object countMem = memoryCtor.newInstance(Long.valueOf(4L));
        ptrSetPointer.invoke(vmBufMem, Long.valueOf(0L), null);
        ptrSetInt.invoke(countMem, Long.valueOf(0L), Integer.valueOf(0));
        int vmRes = ((Integer) invokeInt.invoke(getVmsFn,
                new Object[] { new Object[] { vmBufMem, Integer.valueOf(1), countMem } })).intValue();
        int vmCount = ((Integer) ptrGetInt.invoke(countMem, Long.valueOf(0L))).intValue();
        Object vmPtr = (vmRes == 0 && vmCount > 0) ? ptrGetPointer.invoke(vmBufMem, Long.valueOf(0L)) : null;
        if (vmPtr == null || ((Long) ptrNativeValue.invoke(null, vmPtr)).longValue() == 0L) {
            throw new UnsatisfiedLinkError("JNI_GetCreatedJavaVMs returned no active JVM");
        }

        Object onLoadFn = fnFromPointer.invoke(null, onLoadPtr);
        int jniVersion = ((Integer) invokeInt.invoke(onLoadFn, new Object[] { new Object[] { vmPtr, null } })).intValue();
        if (jniVersion <= 0) throw new UnsatisfiedLinkError("JNA JNI_OnLoad returned error " + jniVersion);
    }

    private static void loadViaWindowsOsLoader(String absolutePath, boolean useLdrLoadDll) throws Exception {
        Class<?> winBase = findBridgeClass("org.lwjgl.system.windows.WinBase");
        Class<?> jni = findBridgeClass("org.lwjgl.system.JNI");
        Class<?> memoryUtil = findBridgeClass("org.lwjgl.system.MemoryUtil");

        Method getModuleHandle = winBase.getMethod("GetModuleHandle", CharSequence.class);
        Method getProcAddress = winBase.getMethod("GetProcAddress", long.class, CharSequence.class);
        Method memAddress = memoryUtil.getMethod("memAddress", ByteBuffer.class);
        Method invokeLoadLibraryExW = jni.getMethod("invokePPP", long.class, long.class, int.class, long.class);
        Method invokeLdrLoadDll = jni.getMethod("invokePPPPI", long.class, long.class, long.class, long.class, long.class);
        Method invokeGetCreatedVms = jni.getMethod("invokePPI", long.class, int.class, long.class, long.class);
        Method invokeJniOnLoad = jni.getMethod("invokePPI", long.class, long.class, long.class);

        byte[] utf16 = absolutePath.getBytes(StandardCharsets.UTF_16LE);
        ByteBuffer pathBuf = ByteBuffer.allocateDirect(utf16.length + 2).order(ByteOrder.nativeOrder());
        pathBuf.put(utf16);
        pathBuf.putShort((short) 0);
        pathBuf.flip();
        long pathAddr = ((Long) memAddress.invoke(null, pathBuf)).longValue();

        long hmod;
        if (!useLdrLoadDll) {
            long loaderMod = ((Long) getModuleHandle.invoke(null, "kernelbase.dll")).longValue();
            if (loaderMod == 0L) loaderMod = ((Long) getModuleHandle.invoke(null, "kernel32.dll")).longValue();
            long fn = loaderMod == 0L ? 0L : ((Long) getProcAddress.invoke(null, loaderMod, "LoadLibraryExW")).longValue();
            if (fn == 0L) throw new UnsatisfiedLinkError("LoadLibraryExW unavailable");
            hmod = ((Long) invokeLoadLibraryExW.invoke(null, pathAddr, 0L, 0, fn)).longValue();
            if (pathBuf.limit() < 0) throw new AssertionError();
        } else {
            long ntdll = ((Long) getModuleHandle.invoke(null, "ntdll.dll")).longValue();
            long fn = ntdll == 0L ? 0L : ((Long) getProcAddress.invoke(null, ntdll, "LdrLoadDll")).longValue();
            if (fn == 0L) throw new UnsatisfiedLinkError("ntdll!LdrLoadDll unavailable");
            int byteLen = utf16.length;
            int maxLen = utf16.length + 2;
            if (maxLen > 0xFFFF) throw new IOException("DLL path exceeds UNICODE_STRING maximum length");
            ByteBuffer ustrBuf = ByteBuffer.allocateDirect(16).order(ByteOrder.nativeOrder());
            ustrBuf.putShort(0, (short) byteLen);
            ustrBuf.putShort(2, (short) maxLen);
            ustrBuf.putInt(4, 0);
            ustrBuf.putLong(8, pathAddr);
            ByteBuffer outModBuf = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder());
            long ustrAddr = ((Long) memAddress.invoke(null, ustrBuf)).longValue();
            long outModAddr = ((Long) memAddress.invoke(null, outModBuf)).longValue();
            int status = ((Integer) invokeLdrLoadDll.invoke(null, 0L, 0L, ustrAddr, outModAddr, fn)).intValue();
            if (pathBuf.limit() < 0 || ustrBuf.limit() < 0) throw new AssertionError();
            if (status < 0) throw new UnsatisfiedLinkError("LdrLoadDll failed status=0x" + Integer.toHexString(status));
            hmod = outModBuf.getLong(0);
        }

        if (hmod == 0L) throw new UnsatisfiedLinkError("Windows OS loader returned null module handle");
        long onLoad = ((Long) getProcAddress.invoke(null, hmod, "JNI_OnLoad")).longValue();
        if (onLoad == 0L) throw new UnsatisfiedLinkError("Loaded DLL missing JNI_OnLoad export");

        long jvmMod = ((Long) getModuleHandle.invoke(null, "jvm.dll")).longValue();
        long getVms = jvmMod == 0L ? 0L : ((Long) getProcAddress.invoke(null, jvmMod, "JNI_GetCreatedJavaVMs")).longValue();
        if (getVms == 0L) throw new UnsatisfiedLinkError("jvm.dll!JNI_GetCreatedJavaVMs unavailable");

        ByteBuffer vmBuf = ByteBuffer.allocateDirect(8).order(ByteOrder.nativeOrder());
        ByteBuffer countBuf = ByteBuffer.allocateDirect(4).order(ByteOrder.nativeOrder());
        long vmBufAddr = ((Long) memAddress.invoke(null, vmBuf)).longValue();
        long countBufAddr = ((Long) memAddress.invoke(null, countBuf)).longValue();
        int vmRes = ((Integer) invokeGetCreatedVms.invoke(null, vmBufAddr, 1, countBufAddr, getVms)).intValue();
        long vm = (vmRes == 0 && countBuf.getInt(0) > 0) ? vmBuf.getLong(0) : 0L;
        if (vm == 0L) throw new UnsatisfiedLinkError("JNI_GetCreatedJavaVMs returned no active JVM");

        int jniVersion = ((Integer) invokeJniOnLoad.invoke(null, vm, 0L, onLoad)).intValue();
        if (jniVersion <= 0) throw new UnsatisfiedLinkError("JNI_OnLoad returned error " + jniVersion);
    }

    private static Class<?> findBridgeClass(String name) throws ClassNotFoundException {
        ClassLoader[] loaders = new ClassLoader[] {
            ReinforcedBoot.class.getClassLoader(),
            Thread.currentThread().getContextClassLoader(),
            ClassLoader.getSystemClassLoader()
        };
        for (ClassLoader loader : loaders) {
            if (loader == null) continue;
            try {
                return Class.forName(name, true, loader);
            } catch (ClassNotFoundException ignored) {
            }
        }
        return Class.forName(name);
    }

    private static boolean verifyHandshake(byte[] dllSha256, boolean expectReady) {
        if (dllSha256 == null || dllSha256.length != 32) return false;
        try {
            byte[] nonce = new byte[32];
            HANDSHAKE_RNG.nextBytes(nonce);
            byte[] response = nativeHandshake(nonce);
            if (response == null || response.length != 32) return false;

            MessageDigest sha = MessageDigest.getInstance("SHA-256");
            sha.update("transcen-native-live-v1".getBytes(StandardCharsets.US_ASCII));
            sha.update(nonce);
            sha.update(dllSha256);
            ByteBuffer tail = ByteBuffer.allocate(12).order(ByteOrder.LITTLE_ENDIAN);
            tail.putLong(currentPid());
            tail.putInt(expectReady ? 1 : 0);
            sha.update(tail.array());
            return MessageDigest.isEqual(sha.digest(), response);
        } catch (Throwable failure) {
            return false;
        }
    }

    private static long currentPid() {
        try {
            return ProcessHandle.current().pid();
        } catch (Throwable ignored) {
            String runtimeName = ManagementFactory.getRuntimeMXBean().getName();
            int at = runtimeName.indexOf('@');
            return Long.parseLong(at > 0 ? runtimeName.substring(0, at) : runtimeName);
        }
    }

    private static byte[] sha256(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(file)) {
            byte[] buffer = new byte[65536];
            for (int count; (count = in.read(buffer)) != -1;) {
                digest.update(buffer, 0, count);
            }
        }
        return digest.digest();
    }

    private static byte[] sha256Resource(String resource) throws Exception {
        byte[] plain = transcen.boot.reinforce2.DynamicKeyVault.openBytes(ReinforcedBoot.class, resource);
        return MessageDigest.getInstance("SHA-256").digest(plain);
    }

    private static byte[] readBaseline(Path runtime) throws IOException {
        try (ZipFile archive = new ZipFile(runtime.toFile())) {
            ZipEntry entry = archive.getEntry("transcen/own-baseline.jar.txt");
            if (entry == null) throw new IllegalStateException("Own code baseline missing from " + runtime);
            try (InputStream input = archive.getInputStream(entry);
                 ByteArrayOutputStream output = new ByteArrayOutputStream()) {
                byte[] buffer = new byte[8192];
                for (int count; (count = input.read(buffer)) != -1;) output.write(buffer, 0, count);
                return output.toByteArray();
            }
        }
    }
    public static Path resolveModsDirectory(Class<?> providerClass) {

        if (providerClass != null) {
            try {
                java.security.ProtectionDomain pd = providerClass.getProtectionDomain();
                java.security.CodeSource cs = pd == null ? null : pd.getCodeSource();
                java.net.URL loc = cs == null ? null : cs.getLocation();
                if (loc != null) {
                    if ("jar".equalsIgnoreCase(loc.getProtocol())) {
                        loc = ((java.net.JarURLConnection) loc.openConnection()).getJarFileURL();
                    }
                    String ext = loc.toExternalForm();
                    Path jarPath = null;
                    if (ext.startsWith("union:")) {
                        String raw = ext.substring("union:".length());
                        int bang = raw.indexOf('!');
                        if (bang >= 0) raw = raw.substring(0, bang);
                        int hash = raw.lastIndexOf('#');
                        if (hash >= 0) raw = raw.substring(0, hash);
                        raw = java.net.URLDecoder.decode(raw, StandardCharsets.UTF_8);
                        if (raw.length() >= 3 && raw.charAt(0) == '/' && raw.charAt(2) == ':') raw = raw.substring(1);
                        jarPath = Paths.get(raw).toAbsolutePath().normalize();
                    } else if ("file".equalsIgnoreCase(loc.getProtocol())) {
                        jarPath = Paths.get(loc.toURI()).toAbsolutePath().normalize();
                    }
                    if (jarPath != null && Files.isRegularFile(jarPath)) {
                        Path parent = jarPath.getParent();
                        if (parent != null && Files.isDirectory(parent)) {
                            return parent;
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }

        try {
            String cmd = System.getProperty("sun.java.command", "");
            int idx = cmd.indexOf("--gameDir ");
            if (idx >= 0) {
                String rest = cmd.substring(idx + "--gameDir ".length()).trim();
                String value;
                if (rest.startsWith("\"")) {
                    int end = rest.indexOf('"', 1);
                    value = end > 1 ? rest.substring(1, end) : rest.substring(1);
                } else {
                    int nextFlag = rest.indexOf(" --");
                    value = (nextFlag > 0 ? rest.substring(0, nextFlag) : rest).trim();
                }
                if (!value.isEmpty()) {
                    Path mods = Paths.get(value).resolve("mods").toAbsolutePath().normalize();
                    if (Files.isDirectory(mods)) {
                        return mods;
                    }
                }
            }
        } catch (Throwable ignored) {}

        Path cwd = Paths.get(System.getProperty("user.dir", ".")).toAbsolutePath().normalize();
        Path[] candidates = new Path[] {
            cwd.resolve("mods"),
            cwd.resolve(".minecraft").resolve("mods"),
            cwd.getParent() == null ? null : cwd.getParent().resolve("mods")
        };
        for (Path candidate : candidates) {
            if (candidate != null && Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    private static Path extract(Path dir, String name, String resource) throws Exception {
        Path target = dir.resolve(name);
        byte[] plain = transcen.boot.reinforce2.DynamicKeyVault.openBytes(ReinforcedBoot.class, resource);
        Files.write(target, plain);
        return target;
    }
}
