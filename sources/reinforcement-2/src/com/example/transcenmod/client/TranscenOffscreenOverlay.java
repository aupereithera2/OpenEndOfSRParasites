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

    private TranscenOffscreenOverlay() {}

    static void frame(boolean captured, boolean active, Matrix4f projection, Matrix4f cameraPose, TranscenZombie cached) {
        if (!WINDOWS || failed) return;
        try {
            Minecraft game = Minecraft.m_91087_();
            if (!captured || !active || game.f_91073_ == null || game.f_91074_ == null || projection == null || cameraPose == null) {
                if (loaded) hide();
                return;
            }
            Window window = game.m_91268_();
            long owner = GLFWNativeWin32.glfwGetWin32Window(window.m_85439_());
            int width = window.m_85441_();
            int height = window.m_85442_();
            load();
            if (width <= 0 || height <= 0 || !canPresent(owner, width, height)) {
                hide();
                return;
            }
            TranscenZombie body = findBody(game, TranscenBodyFrame.body(), cached);
            TranscenZombieRenderer renderer = TranscenMod.zombieRenderer;
            if (renderer == null) renderer = TranscenMod.zombieRendererBackup;
            if (body == null || renderer == null) {
                hide();
                return;
            }
            draw(game, body, renderer, projection, cameraPose, width, height);
            int result = present(owner, pixels, width, height);
            if (result > 0) throw new IOException("Win32 overlay error " + result);
            if (result < 0 && !presented) {
                presented = true;
                LOGGER.info("Transcen native overlay presented the body model");
            }
        } catch (Exception | LinkageError error) {
            failed = true;
            if (loaded) hide();
            LOGGER.log(Level.WARNING, "Transcen native overlay could not render", error);
        }
    }

    private static TranscenZombie findBody(Minecraft game, TranscenZombie rendered, TranscenZombie cached) {
        if (rendered != null && rendered.m_9236_() == game.f_91073_ && !rendered.m_213877_()) return rendered;
        if (cached != null && cached.m_9236_() == game.f_91073_ && !cached.m_213877_()) return cached;
        for (Entity entity : game.f_91073_.m_104735_()) {
            if (entity instanceof TranscenZombie && !entity.m_213877_()) return (TranscenZombie) entity;
        }
        return null;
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
                RenderSystem.depthMask(true);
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

    private static void load() throws IOException {
        if (loaded) return;
        try (InputStream source = TranscenOffscreenOverlay.class.getResourceAsStream("/assets/transcenmod/native/offscreen-overlay.dll")) {
            if (source == null) throw new IOException("Offscreen overlay library is missing");
            Path path = Files.createTempFile("transcen-offscreen-", ".dll");
            path.toFile().deleteOnExit();
            Files.copy(source, path, StandardCopyOption.REPLACE_EXISTING);
            System.load(path.toAbsolutePath().toString());
            loaded = true;
        }
    }

    private static native boolean canPresent(long owner, int width, int height);
    private static native int present(long owner, ByteBuffer pixels, int width, int height);
    private static native void hide();
}
