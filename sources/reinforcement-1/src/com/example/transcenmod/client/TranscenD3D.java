package com.example.transcenmod.client;

import java.io.IOException;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class TranscenD3D {
    private static final Logger LOGGER = Logger.getLogger(TranscenD3D.class.getName());
    private static final boolean WINDOWS = System.getProperty("os.name", "")
            .toLowerCase(Locale.ROOT).startsWith("windows");
    private static final String LIBRARY_RESOURCE = "/assets/transcenmod/native/transcen-d3d.dll";

    private static boolean loaded;
    private static boolean failed;
    private static boolean logged;

    private TranscenD3D() {}

    static void update(long ownerWindow, int width, int height,
            float[] projectedVertices, int vertexCount) {
        if (!WINDOWS || ownerWindow == 0L || failed) {
            return;
        }
        if (vertexCount <= 0 || projectedVertices == null) {
            hideLayer();
            return;
        }
        if (!loaded) {
            try {
                TranscenOffscreenOverlay.loadBundledLibrary(LIBRARY_RESOURCE, "transcen-d3d-", 1);
                loaded = true;
            } catch (LinkageError | IOException error) {
                failed = true;
                LOGGER.log(Level.WARNING, "[transcen-d3d] Hardware D3D11 overlay unavailable", error);
                return;
            }
        }
        int status = present(
                ownerWindow,
                width,
                height,
                projectedVertices,
                vertexCount,
                TranscenUiAccess.rawSkinPixels(),
                TranscenUiAccess.skinWidth(),
                TranscenUiAccess.skinHeight(),
                TranscenUiAccess.skinRevision());
        if (status > 0 && !logged) {
            logged = true;
            LOGGER.info("[transcen-d3d] D3D11 zombie offscreen layer active mode="
                    + (status == 2 ? "DirectComposition" : "DXGI-ColorKey"));
        } else if (status < 0) {
            LOGGER.warning("[transcen-d3d] D3D11 present failed code=" + status);
        }
    }

    static void hideLayer() {
        if (!WINDOWS || !loaded) {
            return;
        }
        hide();
    }

    static void shutdown() {
        if (!WINDOWS || !loaded) {
            return;
        }
        close();
    }

    private static native int present(long owner, int width, int height,
            float[] vertices, int vertexCount, int[] skin, int skinWidth, int skinHeight, int skinRevision);
    static native void hide();
    private static native void close();
}
