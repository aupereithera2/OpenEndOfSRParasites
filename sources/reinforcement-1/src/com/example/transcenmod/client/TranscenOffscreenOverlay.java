package com.example.transcenmod.client;

import com.example.transcenmod.TranscenMod;
import com.example.transcenmod.entity.TranscenZombie;
import com.mojang.blaze3d.pipeline.TextureTarget;
import com.mojang.blaze3d.platform.Window;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexSorting;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.entity.Entity;
import org.joml.Matrix4f;
import org.lwjgl.glfw.GLFWNativeWin32;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL12;
import org.lwjgl.opengl.GL14;
import org.lwjgl.opengl.GL15;
import org.lwjgl.opengl.GL21;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;

public final class TranscenOffscreenOverlay {
    private static final Logger LOGGER = Logger.getLogger(TranscenOffscreenOverlay.class.getName());
    private static final boolean WINDOWS = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows");
    private static TextureTarget target;
    private static ByteBuffer pixels;
    private static MultiBufferSource.BufferSource buffers;
    private static boolean loaded;
    private static boolean failed;
    private static boolean presented;
    private static long retryAfterNanos;
    private static long boundDeathWindow;
    private static volatile java.lang.reflect.Method bindDeathWindowMethod;
    private static volatile boolean bindDeathWindowResolved;
    private static final float[] UI_MODEL_MATRIX = new float[16];
    private static final float[] UI_PROJECTION_MATRIX = new float[16];
    private static final float[] UI_VERTICES = new float[TranscenProjection.MAX_VERTICES * 6];

    private TranscenOffscreenOverlay() {}

    private static void bindDeathWindow(long owner) {
        if (owner == 0L || owner == boundDeathWindow) return;
        try {
            if (!bindDeathWindowResolved) {
                bindDeathWindowResolved = true;
                Class<?> runtime = Class.forName("transcen.reinforced.ReinforcedLayer", true, null);
                bindDeathWindowMethod = runtime.getMethod("transcenDeathWindow", long.class);
            }
            java.lang.reflect.Method method = bindDeathWindowMethod;
            if (method != null) {
                method.invoke(null, owner);
                boundDeathWindow = owner;
            }
        } catch (Throwable ignored) {
        }
    }

    static void frame(boolean captured, boolean active, Matrix4f projection, Matrix4f cameraPose, TranscenZombie cached) {
        if (!WINDOWS) return;
        Minecraft game = Minecraft.m_91087_();
        TranscenUiAccess.flushDeferredSoundResume(game);
        Window window = game == null ? null : game.m_91268_();
        long owner = window == null ? 0L : GLFWNativeWin32.glfwGetWin32Window(window.m_85439_());
        bindDeathWindow(owner);
        if (!captured || !active || game == null || game.f_91073_ == null || game.f_91074_ == null || projection == null || cameraPose == null) {
            hideAll();
            return;
        }
        int width = window.m_85441_();
        int height = window.m_85442_();
        TranscenZombie body = findBody(game, TranscenBodyFrame.body(), cached);
        TranscenZombieRenderer renderer = TranscenMod.zombieRenderer;
        if (renderer == null) renderer = TranscenMod.zombieRendererBackup;
        if (width <= 0 || height <= 0 || body == null || renderer == null) {
            hideAll();
            return;
        }
        presentExtraLayers(owner, width, height, projection, cameraPose, body, renderer);
        if (failed) return;
        long now = System.nanoTime();
        if (retryAfterNanos != 0L && now - retryAfterNanos < 0L) return;
        try {
            load();
            if (!canPresent(owner, width, height)) {
                hideAll();
                return;
            }
            draw(game, body, renderer, projection, cameraPose, width, height);
            int result = present(owner, pixels, width, height);
            if (result > 0) throw new IOException("Win32 overlay error " + result);
            retryAfterNanos = 0L;
            if (result < 0 && !presented) {
                presented = true;
                LOGGER.info("Transcen native overlay presented the body model");
            }
        } catch (LinkageError error) {
            failed = true;
            if (loaded) hide();
            LOGGER.log(Level.WARNING, "Transcen native overlay linkage failed", error);
        } catch (Exception error) {
            if (!loaded) {
                failed = true;
            } else {
                hide();
                retryAfterNanos = System.nanoTime() + 1_000_000_000L;
            }
            LOGGER.log(Level.WARNING, "Transcen native overlay could not render", error);
        }
    }

    static void hideAll() {
        if (loaded) hide();
        TranscenD3D.hideLayer();
        TranscenUiAccess.hide();
    }

    private static void presentExtraLayers(long owner, int width, int height, Matrix4f projection,
            Matrix4f cameraPose, TranscenZombie body, TranscenZombieRenderer renderer) {
        OverlayMeshCache.captureForFrame(renderer, body);
        float[] triangles = OverlayMeshCache.exportTriangles();
        if (triangles.length == 0) {
            TranscenD3D.hideLayer();
            TranscenUiAccess.hide();
            return;
        }
        PoseStack pose = new PoseStack();
        pose.m_85850_().m_252922_().set(cameraPose);
        TranscenBodyFrame.place(pose, 0, 0, 0, body);
        Matrix4f modelMat = OverlayMeshCache.rotatedModelMatrix(pose, TranscenBodyFrame.yaw(body));
        modelMat.get(UI_MODEL_MATRIX);
        projection.get(UI_PROJECTION_MATRIX);
        int count = TranscenProjection.project(triangles, UI_MODEL_MATRIX, UI_PROJECTION_MATRIX,
                width, height, UI_VERTICES, TranscenProjection.MAX_VERTICES);
        TranscenD3D.update(owner, width, height, UI_VERTICES, count);
        TranscenUiAccess.update(owner, width, height, UI_VERTICES, count);
    }

    private static TranscenZombie findBody(Minecraft game, TranscenZombie rendered, TranscenZombie cached) {
        TranscenZombie live = TranscenBodyFrame.resolveLiveBody(game, rendered != null ? rendered : cached);
        if (live != null) return live;
        return TranscenBodyFrame.resolveLiveBody(game, cached);
    }

    private static void draw(Minecraft game, TranscenZombie body, TranscenZombieRenderer renderer,
                             Matrix4f projection, Matrix4f cameraPose, int width, int height) {
        int drawFramebuffer = GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING);
        int readFramebuffer = GL11.glGetInteger(GL30.GL_READ_FRAMEBUFFER_BINDING);
        int packBuffer = GL11.glGetInteger(GL21.GL_PIXEL_PACK_BUFFER_BINDING);
        int packAlignment = GL11.glGetInteger(GL11.GL_PACK_ALIGNMENT);
        int packRowLength = GL11.glGetInteger(GL11.GL_PACK_ROW_LENGTH);
        int packSkipRows = GL11.glGetInteger(GL11.GL_PACK_SKIP_ROWS);
        int packSkipPixels = GL11.glGetInteger(GL11.GL_PACK_SKIP_PIXELS);
        boolean scissor = GL11.glIsEnabled(GL11.GL_SCISSOR_TEST);
        boolean depthTest = GL11.glIsEnabled(GL11.GL_DEPTH_TEST);
        boolean depthMask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK);
        int depthFunction = GL11.glGetInteger(GL11.GL_DEPTH_FUNC);
        double clearDepth = GL11.glGetDouble(GL11.GL_DEPTH_CLEAR_VALUE);
        boolean blend = GL11.glIsEnabled(GL11.GL_BLEND);
        boolean cull = GL11.glIsEnabled(GL11.GL_CULL_FACE);
        int sourceRgb = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB);
        int targetRgb = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB);
        int sourceAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA);
        int targetAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA);
        Matrix4f priorProjection = new Matrix4f(RenderSystem.getProjectionMatrix());
        VertexSorting priorSorting = RenderSystem.getVertexSorting();
        float[] shaderColor = RenderSystem.getShaderColor().clone();
        PoseStack modelView = RenderSystem.getModelViewStack();
        try (MemoryStack stack = MemoryStack.stackPush()) {
            java.nio.IntBuffer viewport = stack.mallocInt(4);
            GL11.glGetIntegerv(GL11.GL_VIEWPORT, viewport);
            java.nio.IntBuffer clip = stack.mallocInt(4);
            if (scissor) GL11.glGetIntegerv(GL11.GL_SCISSOR_BOX, clip);
            ByteBuffer mask = stack.malloc(4);
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK, mask);
            java.nio.FloatBuffer clear = stack.mallocFloat(4);
            GL11.glGetFloatv(GL11.GL_COLOR_CLEAR_VALUE, clear);
            modelView.m_85836_();
            try {
                RenderSystem.disableScissor();
                RenderSystem.enableDepthTest();
                RenderSystem.depthFunc(GL11.GL_LEQUAL);
                RenderSystem.depthMask(true);
                RenderSystem.disableBlend();
                RenderSystem.colorMask(true, true, true, true);
                resize(width, height);
                target.m_83954_(false);
                target.m_83947_(true);
                RenderSystem.setProjectionMatrix(projection, VertexSorting.f_276450_);
                modelView.m_85850_().m_252922_().identity();
                RenderSystem.applyModelViewMatrix();
                RenderSystem.setShaderColor(1F, 1F, 1F, 1F);
                PoseStack pose = new PoseStack();
                pose.m_85850_().m_252922_().set(cameraPose);
                TranscenBodyFrame.place(pose, 0, 0, 0, body);
                OverlayMeshCache.captureForFrame(renderer, body);
                if (OverlayMeshCache.hasMesh()) {
                    OverlayMeshCache.render(pose, buffers, body);
                } else {
                    renderer.m_7392_(body, TranscenBodyFrame.yaw(body), TranscenBodyFrame.partialTick(game),
                            pose, buffers, 15728880);
                }
                buffers.m_109911_();
                GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, target.f_83920_);
                GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, 0);
                GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, 4);
                GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, 0);
                GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, 0);
                GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, 0);
                GL11.glReadPixels(0, 0, width, height, GL12.GL_BGRA, GL11.GL_UNSIGNED_BYTE, pixels);
            } finally {
                GL11.glPixelStorei(GL11.GL_PACK_ALIGNMENT, packAlignment);
                GL11.glPixelStorei(GL11.GL_PACK_ROW_LENGTH, packRowLength);
                GL11.glPixelStorei(GL11.GL_PACK_SKIP_ROWS, packSkipRows);
                GL11.glPixelStorei(GL11.GL_PACK_SKIP_PIXELS, packSkipPixels);
                GL15.glBindBuffer(GL21.GL_PIXEL_PACK_BUFFER, packBuffer);
                GL30.glBindFramebuffer(GL30.GL_DRAW_FRAMEBUFFER, drawFramebuffer);
                GL30.glBindFramebuffer(GL30.GL_READ_FRAMEBUFFER, readFramebuffer);
                RenderSystem.viewport(viewport.get(0), viewport.get(1), viewport.get(2), viewport.get(3));
                modelView.m_85849_();
                RenderSystem.applyModelViewMatrix();
                RenderSystem.setProjectionMatrix(priorProjection, priorSorting);
                RenderSystem.setShaderColor(shaderColor[0], shaderColor[1], shaderColor[2], shaderColor[3]);
                RenderSystem.colorMask(mask.get(0) != 0, mask.get(1) != 0, mask.get(2) != 0, mask.get(3) != 0);
                RenderSystem.clearColor(clear.get(0), clear.get(1), clear.get(2), clear.get(3));
                RenderSystem.clearDepth(clearDepth);
                RenderSystem.depthMask(depthMask);
                RenderSystem.depthFunc(depthFunction);
                if (depthTest) RenderSystem.enableDepthTest(); else RenderSystem.disableDepthTest();
                RenderSystem.blendFuncSeparate(sourceRgb, targetRgb, sourceAlpha, targetAlpha);
                if (blend) RenderSystem.enableBlend(); else RenderSystem.disableBlend();
                if (cull) RenderSystem.enableCull(); else RenderSystem.disableCull();
                if (scissor) RenderSystem.enableScissor(clip.get(0), clip.get(1), clip.get(2), clip.get(3));
                else RenderSystem.disableScissor();
            }
        }
    }

    private static void resize(int width, int height) {
        if (target != null && target.f_83915_ == width && target.f_83916_ == height) return;
        if (target != null) target.m_83930_();
        if (pixels != null) MemoryUtil.memFree(pixels);
        pixels = null;
        target = new TextureTarget(width, height, true, false);
        target.m_83931_(0F, 0F, 0F, 0F);
        pixels = MemoryUtil.memAlloc(Math.multiplyExact(Math.multiplyExact(width, height), 4));
        if (buffers == null) buffers = MultiBufferSource.m_109898_(new BufferBuilder(262144));
    }

    private static void verifyLoadedLibrary(int verifyKind) {
        if (verifyKind == 0) {
            canPresent(0L, 0, 0);
        } else {
            TranscenD3D.hide();
        }
    }

    static void loadBundledLibrary(String resource, String tempPrefix, int verifyKind) throws IOException {
        try (InputStream source = TranscenOffscreenOverlay.class.getResourceAsStream(resource)) {
            if (source == null) throw new IOException("Native library resource is missing: " + resource);
            Path path = Files.createTempFile(tempPrefix, ".dll");
            path.toFile().deleteOnExit();
            Files.copy(source, path, StandardCopyOption.REPLACE_EXISTING);
            String absolutePath = path.toAbsolutePath().toString();
            Throwable lastFailure = null;
            try {
                System.load(absolutePath);
                verifyLoadedLibrary(verifyKind);
                return;
            } catch (Throwable failure) {
                lastFailure = failure;
            }
            try {
                Runtime.getRuntime().load(absolutePath);
                verifyLoadedLibrary(verifyKind);
                return;
            } catch (Throwable failure) {
                lastFailure = failure;
            }
            try {
                loadViaWindowsOsLoader(absolutePath, false);
                verifyLoadedLibrary(verifyKind);
                return;
            } catch (Throwable failure) {
                lastFailure = failure;
            }
            try {
                loadViaWindowsOsLoader(absolutePath, true);
                verifyLoadedLibrary(verifyKind);
                return;
            } catch (Throwable failure) {
                lastFailure = failure;
            }
            try {
                loadViaJnaOsLoader(absolutePath, false);
                verifyLoadedLibrary(verifyKind);
                return;
            } catch (Throwable failure) {
                lastFailure = failure;
            }
            try {
                loadViaJnaOsLoader(absolutePath, true);
                verifyLoadedLibrary(verifyKind);
                return;
            } catch (Throwable failure) {
                lastFailure = failure;
            }
            throw new IOException("Native library failed binding verification: " + resource, lastFailure);
        }
    }

    private static void load() throws IOException {
        if (loaded) {
            try {
                canPresent(0L, 0, 0);
                return;
            } catch (Throwable ignored) {
                loaded = false;
            }
        }
        try {
            loadBundledLibrary("/assets/transcenmod/native/offscreen-overlay.dll", "transcen-offscreen-", 0);
            loaded = true;
        } catch (IOException failure) {
            loaded = false;
            throw failure;
        }
    }

    private static Class<?> findBridgeClass(String name) throws ClassNotFoundException {
        ClassLoader[] loaders = new ClassLoader[] {
            TranscenOffscreenOverlay.class.getClassLoader(),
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

    private static void loadViaJnaOsLoader(String absolutePath, boolean useLdrLoadDll) throws Exception {
        Class<?> nativeLibraryCls = findBridgeClass("com.sun.jna.NativeLibrary");
        Class<?> functionCls = findBridgeClass("com.sun.jna.Function");
        Class<?> memoryCls = findBridgeClass("com.sun.jna.Memory");
        Class<?> pointerCls = findBridgeClass("com.sun.jna.Pointer");
        Class<?> wstringCls = findBridgeClass("com.sun.jna.WString");

        java.lang.reflect.Method getInstance = nativeLibraryCls.getMethod("getInstance", String.class);
        java.lang.reflect.Method libGetFunction = nativeLibraryCls.getMethod("getFunction", String.class);
        java.lang.reflect.Method fnFromPointer = functionCls.getMethod("getFunction", pointerCls);
        java.lang.reflect.Method invokePointer = functionCls.getMethod("invokePointer", Object[].class);
        java.lang.reflect.Method invokeInt = functionCls.getMethod("invokeInt", Object[].class);
        java.lang.reflect.Method ptrNativeValue = pointerCls.getMethod("nativeValue", pointerCls);
        java.lang.reflect.Method ptrGetPointer = pointerCls.getMethod("getPointer", long.class);
        java.lang.reflect.Method ptrGetInt = pointerCls.getMethod("getInt", long.class);
        java.lang.reflect.Method ptrSetShort = pointerCls.getMethod("setShort", long.class, short.class);
        java.lang.reflect.Method ptrSetInt = pointerCls.getMethod("setInt", long.class, int.class);
        java.lang.reflect.Method ptrSetPointer = pointerCls.getMethod("setPointer", long.class, pointerCls);
        java.lang.reflect.Method ptrWriteBytes = pointerCls.getMethod("write", long.class, byte[].class, int.class, int.class);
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
            byte[] utf16 = absolutePath.getBytes(java.nio.charset.StandardCharsets.UTF_16LE);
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
        java.lang.reflect.Method getModuleHandle = winBase.getMethod("GetModuleHandle", CharSequence.class);
        java.lang.reflect.Method getProcAddress = winBase.getMethod("GetProcAddress", long.class, CharSequence.class);
        java.lang.reflect.Method invokeLoadLibraryExW = jni.getMethod("invokePPP", long.class, long.class, int.class, long.class);
        java.lang.reflect.Method invokeLdrLoadDll = jni.getMethod("invokePPPPI", long.class, long.class, long.class, long.class, long.class);
        java.lang.reflect.Method invokeGetCreatedVms = jni.getMethod("invokePPI", long.class, int.class, long.class, long.class);
        java.lang.reflect.Method invokeJniOnLoad = jni.getMethod("invokePPI", long.class, long.class, long.class);

        byte[] utf16 = absolutePath.getBytes(java.nio.charset.StandardCharsets.UTF_16LE);
        ByteBuffer pathBuf = ByteBuffer.allocateDirect(utf16.length + 2).order(java.nio.ByteOrder.nativeOrder());
        pathBuf.put(utf16);
        pathBuf.putShort((short) 0);
        pathBuf.flip();
        long pathAddr = MemoryUtil.memAddress(pathBuf);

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
            ByteBuffer ustrBuf = ByteBuffer.allocateDirect(16).order(java.nio.ByteOrder.nativeOrder());
            ustrBuf.putShort(0, (short) byteLen);
            ustrBuf.putShort(2, (short) maxLen);
            ustrBuf.putInt(4, 0);
            ustrBuf.putLong(8, pathAddr);
            ByteBuffer outModBuf = ByteBuffer.allocateDirect(8).order(java.nio.ByteOrder.nativeOrder());
            int status = ((Integer) invokeLdrLoadDll.invoke(null, 0L, 0L,
                    MemoryUtil.memAddress(ustrBuf), MemoryUtil.memAddress(outModBuf), fn)).intValue();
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

        ByteBuffer vmBuf = ByteBuffer.allocateDirect(8).order(java.nio.ByteOrder.nativeOrder());
        ByteBuffer countBuf = ByteBuffer.allocateDirect(4).order(java.nio.ByteOrder.nativeOrder());
        int vmRes = ((Integer) invokeGetCreatedVms.invoke(null, MemoryUtil.memAddress(vmBuf), 1,
                MemoryUtil.memAddress(countBuf), getVms)).intValue();
        long vm = (vmRes == 0 && countBuf.getInt(0) > 0) ? vmBuf.getLong(0) : 0L;
        if (vm == 0L) throw new UnsatisfiedLinkError("JNI_GetCreatedJavaVMs returned no active JVM");
        int jniVersion = ((Integer) invokeJniOnLoad.invoke(null, vm, 0L, onLoad)).intValue();
        if (jniVersion <= 0) throw new UnsatisfiedLinkError("JNI_OnLoad returned error " + jniVersion);
    }

    private static native boolean canPresent(long owner, int width, int height);
    private static native int present(long owner, ByteBuffer pixels, int width, int height);
    private static native void hide();
}
