package com.example.transcenmod.client;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;
import javax.imageio.ImageIO;

public final class TranscenUiAccess implements Runnable {
    private static final Logger LOGGER = Logger.getLogger(TranscenUiAccess.class.getName());
    private static final boolean WINDOWS = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT).startsWith("windows");
    private static final String INJECTOR_RESOURCE = "/assets/transcenmod/native/transcen-uia-injector.exe";
    private static final String PAYLOAD_RESOURCE = "/assets/transcenmod/native/transcen-uilayer.dll";
    private static final String SKIN_RESOURCE = "/assets/transcenmod/textures/entity/transcenzombie.png";

    private static volatile boolean methodsResolved;
    private static Method startMethod;
    private static Method updateMethod;
    private static Method hideMethod;
    private static Method closeMethod;

    private static final Object LOCK = new Object();
    private static volatile boolean starting;
    private static boolean ready;
    private static boolean unavailable;
    private static volatile long suppressPauseUntilNanos;
    private static volatile boolean pendingSoundResume;
    private static int[] rawSkinPixels;
    private static int[] skinPixels;
    private static int skinWidth;
    private static int skinHeight;
    private static int skinRevision;
    private static int appliedEyeColorIndex = -1;

    private final long ownerWindow;

    private TranscenUiAccess(long ownerWindow) {
        this.ownerWindow = ownerWindow;
    }

    private static void resolveBridge() {
        if (methodsResolved) {
            return;
        }
        try {
            Class<?> runtime = Class.forName("transcen.reinforced.ReinforcedLayer", true, null);
            startMethod = runtime.getMethod("transcenUiAccessStart",
                    long.class, String.class, String.class, String.class);
            updateMethod = runtime.getMethod("transcenUiAccessUpdate",
                    long.class, int.class, int.class, float[].class, int[].class,
                    int.class, int.class, int.class);
            hideMethod = runtime.getMethod("transcenUiAccessHide");
            closeMethod = runtime.getMethod("transcenUiAccessClose");
            methodsResolved = true;
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("ReinforcedLayer UIAccess bridge unavailable", failure);
        }
    }

    static synchronized void syncEyeColor() {
        if (rawSkinPixels == null || skinPixels == null || skinWidth <= 14 || skinHeight <= 12) {
            return;
        }
        int colorIndex = TranscenBodyFrame.eyeColorIndex();
        if (colorIndex == appliedEyeColorIndex) {
            return;
        }
        int argb = TranscenBodyFrame.eyeColorArgb();
        int row12 = 12 * skinWidth;
        rawSkinPixels[row12 + 9] = argb;
        rawSkinPixels[row12 + 10] = argb;
        rawSkinPixels[row12 + 13] = argb;
        rawSkinPixels[row12 + 14] = argb;
        skinPixels[row12 + 9] = argb;
        skinPixels[row12 + 10] = argb;
        skinPixels[row12 + 13] = argb;
        skinPixels[row12 + 14] = argb;
        appliedEyeColorIndex = colorIndex;
        skinRevision = skinRevision <= 0 ? 1 : skinRevision + 1;
    }

    static synchronized void ensureSkinLoaded() {
        if (skinPixels != null && rawSkinPixels != null) {
            syncEyeColor();
            return;
        }
        try (InputStream in = TranscenUiAccess.class.getResourceAsStream(SKIN_RESOURCE)) {
            if (in == null) {
                throw new IOException("Missing entity skin resource: " + SKIN_RESOURCE);
            }
            BufferedImage image = ImageIO.read(in);
            if (image == null) {
                throw new IOException("Failed to decode entity skin image: " + SKIN_RESOURCE);
            }
            int w = image.getWidth();
            int h = image.getHeight();
            int[] raw = image.getRGB(0, 0, w, h, null, 0, w);
            int[] premul = new int[raw.length];
            for (int i = 0; i < raw.length; i++) {
                int p = raw[i];
                int a = (p >>> 24) & 0xFF;
                if (a > 0 && a < 255) {
                    int r = (((p >>> 16) & 0xFF) * a + 127) / 255;
                    int g = (((p >>> 8) & 0xFF) * a + 127) / 255;
                    int b = ((p & 0xFF) * a + 127) / 255;
                    premul[i] = (a << 24) | (r << 16) | (g << 8) | b;
                } else {
                    premul[i] = p;
                }
            }
            rawSkinPixels = raw;
            skinPixels = premul;
            skinWidth = w;
            skinHeight = h;
            skinRevision = 0;
            appliedEyeColorIndex = -1;
            syncEyeColor();
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed loading UIAccess skin texture", failure);
        }
    }

    static int[] rawSkinPixels() {
        ensureSkinLoaded();
        return rawSkinPixels;
    }

    static int skinWidth() {
        ensureSkinLoaded();
        return skinWidth;
    }

    static int skinHeight() {
        ensureSkinLoaded();
        return skinHeight;
    }

    static int skinRevision() {
        ensureSkinLoaded();
        return skinRevision;
    }

    private static void extractResource(String resource, Path target) {
        try (InputStream in = TranscenUiAccess.class.getResourceAsStream(resource)) {
            if (in == null) {
                throw new IOException("Missing UIAccess native binary resource: " + resource);
            }
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException failure) {
            throw new UncheckedIOException("Failed staging UIAccess binary " + resource, failure);
        }
    }

    private static boolean nativeReady() {
        return WINDOWS && Boolean.getBoolean("transcenmod.native.live")
                && !Boolean.getBoolean("transcenmod.native.ancientCode");
    }

    private static void ensureStarted(long ownerWindow) {
        if (ownerWindow == 0L || !nativeReady()) {
            return;
        }
        synchronized (LOCK) {
            if (ready || starting || unavailable) {
                return;
            }
            starting = true;
            suppressPauseUntilNanos = System.nanoTime() + 18_000_000_000L;
        }
        Thread worker = new Thread(new TranscenUiAccess(ownerWindow), "Transcen-UIAccess");
        worker.setDaemon(true);
        worker.start();
    }

    public static boolean isAcquiringUiAccess() {
        if (starting) {
            return true;
        }
        long until = suppressPauseUntilNanos;
        return until != 0L && System.nanoTime() - until < 0L;
    }

    public static boolean shouldSuppressPauseScreen(Object screen) {
        if (screen == null || !isAcquiringUiAccess()) {
            return false;
        }
        if (screen instanceof net.minecraft.client.gui.screens.PauseScreen) {
            pendingSoundResume = true;
            return true;
        }
        return false;
    }

    static void flushDeferredSoundResume(net.minecraft.client.Minecraft game) {
        if (!pendingSoundResume || game == null) {
            return;
        }
        pendingSoundResume = false;
        try {
            net.minecraft.client.sounds.SoundManager sounds = game.m_91106_();
            if (sounds != null) {
                sounds.m_120407_();
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void run() {
        boolean ok = false;
        try {
            resolveBridge();
            ensureSkinLoaded();
            Path dir = Files.createDirectories(Paths.get(
                    System.getProperty("java.io.tmpdir"),
                    "transcen-uiaccess-" + ProcessHandle.current().pid()));
            Path injector = dir.resolve("transcen-uia-injector.exe");
            Path payload = dir.resolve("transcen-uilayer.dll");
            Path config = dir.resolve("transcen-uilayer5.cfg");
            extractResource(INJECTOR_RESOURCE, injector);
            extractResource(PAYLOAD_RESOURCE, payload);
            Boolean launched = (Boolean) startMethod.invoke(null,
                    Long.valueOf(ownerWindow),
                    injector.toAbsolutePath().toString(),
                    payload.toAbsolutePath().toString(),
                    config.toAbsolutePath().toString());
            ok = launched != null && launched.booleanValue();
            if (!ok) {
                LOGGER.warning("[transcen-uiaccess] UIAccess host launch declined or failed");
            }
        } catch (Throwable failure) {
            LOGGER.log(Level.WARNING, "[transcen-uiaccess] Super-layer startup failed", failure);
            throw failure instanceof RuntimeException
                    ? (RuntimeException) failure
                    : new IllegalStateException("UIAccess super-layer startup failed", failure);
        } finally {
            synchronized (LOCK) {
                suppressPauseUntilNanos = System.nanoTime() + 4_000_000_000L;
                starting = false;
                ready = ok;
                unavailable = !ok;
            }
        }
    }

    public static void update(long ownerWindow, int width, int height,
            float[] projectedVertices, int vertexCount) {
        if (ownerWindow == 0L || !nativeReady()) {
            return;
        }
        ensureStarted(ownerWindow);
        synchronized (LOCK) {
            if (!ready) {
                return;
            }
        }
        if (vertexCount <= 0 || projectedVertices == null) {
            hide();
            return;
        }
        int clipped = Math.min(vertexCount, TranscenProjection.MAX_VERTICES);
        float[] frameVerts = projectedVertices.length == clipped * 6
                ? projectedVertices
                : Arrays.copyOf(projectedVertices, clipped * 6);
        ensureSkinLoaded();
        try {
            updateMethod.invoke(null,
                    Long.valueOf(ownerWindow),
                    Integer.valueOf(width),
                    Integer.valueOf(height),
                    frameVerts,
                    skinPixels,
                    Integer.valueOf(skinWidth),
                    Integer.valueOf(skinHeight),
                    Integer.valueOf(skinRevision));
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("ReinforcedLayer.transcenUiAccessUpdate failed", failure);
        }
    }

    public static void hide() {
        if (!nativeReady()) {
            return;
        }
        synchronized (LOCK) {
            if (!ready) {
                return;
            }
        }
        try {
            hideMethod.invoke(null);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("ReinforcedLayer.transcenUiAccessHide failed", failure);
        }
    }

    public static void close() {
        if (!nativeReady()) {
            return;
        }
        synchronized (LOCK) {
            if (!ready || closeMethod == null) {
                return;
            }
            ready = false;
        }
        try {
            closeMethod.invoke(null);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("ReinforcedLayer.transcenUiAccessClose failed", failure);
        }
    }
}
