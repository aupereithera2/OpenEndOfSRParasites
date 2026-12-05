package com.example.transcenmod.client;

import com.example.transcenmod.TranscenMod;
import com.example.transcenmod.item.EndOfSrParasitesName;
import com.example.transcenmod.item.TranscenItemEffects;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import org.joml.Matrix4f;

public final class EndOfSrParasitesTooltipOverlay {
    private static final ResourceLocation VOXEL_TEX =
            new ResourceLocation(TranscenMod.MODID, "textures/item/srp_save_voxels.png");
    private static final SoundEvent TV_STATIC_SOUND =
            SoundEvent.m_262824_(new ResourceLocation(TranscenMod.MODID, "item.tv_static"));

    private static final int COLOR_GLITCH_CYAN = 0x8800E8FF;
    private static final int COLOR_GLITCH_RED = 0xBBFF1010;
    private static final int COLOR_CURSE_YELLOW = 0xCCE2E260;
    private static final int COLOR_CURSE_BLOOD = 0xAA9E1818;

    private static boolean installed;
    private static boolean hoveredThisFrame;
    private static long hoverStartNanos;
    private static SoundInstance activeBuzz;
    private static int buzzSegment = -1;
    private static boolean drawingGlitch;

    private EndOfSrParasitesTooltipOverlay() {
    }

    public static void install() {
        if (installed) {
            return;
        }
        installed = true;
        MinecraftForge.EVENT_BUS.addListener(EndOfSrParasitesTooltipOverlay::onScreenRenderPre);
        MinecraftForge.EVENT_BUS.addListener(EndOfSrParasitesTooltipOverlay::onScreenRenderPost);
        MinecraftForge.EVENT_BUS.addListener(EndOfSrParasitesTooltipOverlay::onClientTick);
    }

    private static void onScreenRenderPre(ScreenEvent.Render.Pre event) {
        hoveredThisFrame = false;
    }

    private static void onScreenRenderPost(ScreenEvent.Render.Post event) {
        if (!hoveredThisFrame && hoverStartNanos != 0L) {
            resetHover();
        }
    }

    private static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.m_91087_();
        if (mc == null || mc.f_91080_ == null) {
            if (hoverStartNanos != 0L || activeBuzz != null) {
                resetHover();
            }
        }
    }

    private static void resetHover() {
        hoverStartNanos = 0L;
        buzzSegment = -1;
        EndOfSrParasitesName.setTooltipHoverStartNanos(0L);
        stopBuzz();
    }

    private static void stopBuzz() {
        if (activeBuzz != null) {
            try {
                Minecraft mc = Minecraft.m_91087_();
                if (mc != null && mc.m_91106_() != null) {
                    mc.m_91106_().m_120399_(activeBuzz);
                }
            } catch (Throwable ignored) {
            }
            activeBuzz = null;
        }
    }

    private static void syncBuzzSound(int segment) {
        if (segment == buzzSegment) {
            return;
        }
        stopBuzz();
        buzzSegment = segment;
        if (segment > 0) {
            try {
                Minecraft mc = Minecraft.m_91087_();
                if (mc != null && mc.m_91106_() != null) {
                    SimpleSoundInstance inst = SimpleSoundInstance.m_119755_(TV_STATIC_SOUND, 1.0F, 0.78F);
                    activeBuzz = inst;
                    mc.m_91106_().m_120367_(inst);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public static boolean onVanillaRenderTooltipInternal(
            GuiGraphics gui, ItemStack stack, Font font, int mouseX, int mouseY) {
        if (gui == null || !TranscenItemEffects.isSrParasitesItem(stack)) {
            return false;
        }
        hoveredThisFrame = true;

        long now = System.nanoTime();
        if (hoverStartNanos == 0L) {
            hoverStartNanos = now;
            buzzSegment = -1;
            EndOfSrParasitesName.setTooltipHoverStartNanos(now);
        }
        double t = EndOfSrParasitesName.getLiveTooltipSeconds();

        float mode;
        int targetBuzz;
        if (t < 3.00D) {
            mode = 0.0F;
            targetBuzz = 0;
        } else if (t < 4.00D) {
            mode = 1.0F;
            targetBuzz = 1;
        } else if (t < 5.00D) {
            mode = 0.0F;
            targetBuzz = 0;
        } else if (t < 8.00D) {
            mode = 1.0F;
            targetBuzz = 2;
        } else {
            mode = 2.0F;
            targetBuzz = 0;
        }
        syncBuzzSound(targetBuzz);

        int sw = gui.m_280182_();
        int sh = gui.m_280206_();
        if (sw <= 0 || sh <= 0) {
            return true;
        }

        drawFullscreenBackground(gui, sw, sh, (float) t, mode);

        if (t < 3.00D || t >= 8.00D) {
            Font useFont = font != null ? font : Minecraft.m_91087_().f_91062_;
            EndOfSrParasitesName.Frame frame = EndOfSrParasitesName.getLiveTooltipFrame();
            drawGlitchFrame(gui, useFont, frame, t, sw * 0.5F, sh * 0.34F, 480.0F, 3.2F, true, 255);
        }
        return true;
    }

    public static boolean onVanillaRenderSelectedItemName(
            Gui vanillaGui, GuiGraphics gui, int yShift, ItemStack stack, int timer) {
        if (gui == null || timer <= 0 || !TranscenItemEffects.isSrParasitesItem(stack)) {
            return false;
        }
        int alpha = Math.min(255, (int) ((float) timer * 256.0F / 10.0F));
        if (alpha <= 4) {
            return true;
        }
        Font font = vanillaGui != null ? vanillaGui.m_93082_() : Minecraft.m_91087_().f_91062_;
        if (font == null) {
            return false;
        }
        int sw = gui.m_280182_();
        int sh = gui.m_280206_();
        float xCenter = sw * 0.5F;
        float yPos = sh - Math.max(yShift, 59) + 4.0F;

        double t = EndOfSrParasitesName.globalSeconds();
        EndOfSrParasitesName.Frame frame = EndOfSrParasitesName.getLiveNameFrame();
        drawGlitchFrame(gui, font, frame, t, xCenter, yPos, 0.0F, 1.0F, true, alpha);
        return true;
    }

    public static int onVanillaDrawComponent(
            GuiGraphics gui, Font font, Component component, int x, int y, int color, boolean dropShadow) {
        if (drawingGlitch || gui == null || font == null || component == null) {
            return -1;
        }
        String raw;
        try {
            raw = component.getString();
        } catch (Throwable ignored) {
            return -1;
        }
        if (raw == null || raw.indexOf('\u200D') < 0 || !raw.contains(EndOfSrParasitesName.GLITCH_MARKER)) {
            return -1;
        }
        int alpha = (color >>> 24) & 0xFF;
        if (alpha == 0) {
            alpha = 255;
        }
        double t = EndOfSrParasitesName.globalSeconds();
        EndOfSrParasitesName.Frame frame = EndOfSrParasitesName.getLiveNameFrame();
        int width = drawGlitchFrame(gui, font, frame, t, x, y + 4.0F, 0.0F, 1.0F, false, alpha);
        return x + width;
    }

    private static void drawFullscreenBackground(GuiGraphics gui, int sw, int sh, float timeSec, float mode) {
        gui.m_280262_();
        PoseStack pose = gui.m_280168_();
        pose.m_85836_();
        pose.m_252880_(0.0F, 0.0F, 450.0F);
        Matrix4f mat = pose.m_85850_().m_252922_();

        ShaderInstance shader = EndOfSrParasitesClient.getTooltipShader();
        if (shader != null) {
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            RenderSystem.disableDepthTest();
            RenderSystem.disableCull();

            RenderSystem.setShaderTexture(0, VOXEL_TEX);
            RenderSystem.setShader(() -> shader);

            Uniform uTime = shader.m_173348_("Time");
            if (uTime != null) {
                uTime.m_5985_(timeSec);
            }
            Uniform uMode = shader.m_173348_("Mode");
            if (uMode != null) {
                uMode.m_5985_(mode);
            }
            Uniform uSize = shader.m_173348_("ScreenSize");
            if (uSize != null) {
                Minecraft mc = Minecraft.m_91087_();
                float pw = (mc != null && mc.m_91268_() != null) ? mc.m_91268_().m_85441_() : sw;
                float ph = (mc != null && mc.m_91268_() != null) ? mc.m_91268_().m_85442_() : sh;
                uSize.m_7971_(pw, ph);
            }

            BufferBuilder buf = Tesselator.m_85913_().m_85915_();
            buf.m_166779_(VertexFormat.Mode.QUADS, DefaultVertexFormat.f_85819_);
            buf.m_252986_(mat, 0.0F, sh, 0.0F).m_7421_(0.0F, 1.0F).m_6122_(255, 255, 255, 255).m_5752_();
            buf.m_252986_(mat, sw, sh, 0.0F).m_7421_(1.0F, 1.0F).m_6122_(255, 255, 255, 255).m_5752_();
            buf.m_252986_(mat, sw, 0.0F, 0.0F).m_7421_(1.0F, 0.0F).m_6122_(255, 255, 255, 255).m_5752_();
            buf.m_252986_(mat, 0.0F, 0.0F, 0.0F).m_7421_(0.0F, 0.0F).m_6122_(255, 255, 255, 255).m_5752_();
            BufferUploader.m_231202_(buf.m_231175_());

            RenderSystem.enableCull();
            RenderSystem.enableDepthTest();
            RenderSystem.disableBlend();
        } else {
            gui.m_280509_(0, 0, sw, sh, 0xFF000000);
        }

        pose.m_85849_();
    }

    private static int applyAlpha(int argb, int alpha) {
        int baseA = (argb >>> 24) & 0xFF;
        int outA = (baseA * alpha) / 255;
        return (outA << 24) | (argb & 0x00FFFFFF);
    }

    private static int drawGlitchFrame(
            GuiGraphics gui,
            Font font,
            EndOfSrParasitesName.Frame frame,
            double t,
            float anchorX,
            float anchorY,
            float zOffset,
            float scale,
            boolean centered,
            int alpha) {
        if (font == null) {
            return 0;
        }
        String fullStr = new String(frame.chars);
        int totalW = font.m_92895_(fullStr);

        float shakeScale = (scale > 1.5F) ? 1.0F : 0.45F;
        float jx = (float) (Math.sin(t * 97.1D) * Math.cos(t * 53.7D)) * frame.shakeAmp * shakeScale;
        float jy = (float) (Math.cos(t * 89.3D) * Math.sin(t * 71.9D)) * frame.shakeAmp * shakeScale;

        drawingGlitch = true;
        try {
            gui.m_280262_();
            PoseStack pose = gui.m_280168_();
            pose.m_85836_();
            pose.m_252880_(anchorX + jx, anchorY + jy, zOffset);
            pose.m_85841_(scale, scale, 1.0F);

            int startX = centered ? (-totalW / 2) : 0;
            int drawX = startX;
            int drawY = -4;
            boolean anyGarbled = frame.globalGlitchBurst;

            for (int i = 0; i < frame.chars.length; i++) {
                String s = String.valueOf(frame.chars[i]);
                int cw = font.m_92895_(s);

                if (frame.isGarbled[i]) {
                    anyGarbled = true;
                    float gx = (EndOfSrParasitesName.hashFloat(frame.jitterStep * 29L + i * 31L) - 0.5F) * 2.2F;
                    float gy = (EndOfSrParasitesName.hashFloat(frame.jitterStep * 37L + i * 17L) - 0.5F) * 2.0F;
                    float rgbSplit = 1.1F + EndOfSrParasitesName.hashFloat(frame.jitterStep * 43L + i) * 1.4F;

                    pose.m_85836_();
                    pose.m_252880_(gx - rgbSplit, gy + 0.4F, 0.0F);
                    gui.m_280488_(font, s, drawX, drawY, applyAlpha(COLOR_GLITCH_CYAN, alpha));
                    pose.m_85849_();

                    pose.m_85836_();
                    pose.m_252880_(gx + rgbSplit, gy - 0.4F, 0.0F);
                    gui.m_280488_(font, s, drawX, drawY, applyAlpha(COLOR_GLITCH_RED, alpha));
                    pose.m_85849_();

                    pose.m_85836_();
                    pose.m_252880_(gx, gy, 0.0F);
                    gui.m_280488_(font, s, drawX, drawY, applyAlpha(frame.colors[i], alpha));
                    pose.m_85849_();
                } else {
                    gui.m_280488_(font, s, drawX, drawY, applyAlpha(frame.colors[i], alpha));

                    if (frame.isChineseCursed[i]) {
                        long curseTick = (long) (t * 6.0D);
                        float charCenterX = drawX + cw * 0.5F;
                        float[] dyOffsets = {-5.2F, -9.0F, -12.6F, 5.8F, 9.2F};
                        for (int m = 0; m < dyOffsets.length; m++) {
                            long seed = i * 97L + m * 31L + (m == 2 || m == 4 ? curseTick * 13L : 0L);
                            String mark = String.valueOf(EndOfSrParasitesName.tibetanChar(seed));
                            int mw = font.m_92895_(mark);
                            float ox = (EndOfSrParasitesName.hashFloat(seed + 7L) - 0.5F) * 2.4F;
                            float mScale = (m == 2 || m == 4) ? 0.44F : 0.54F;
                            int mCol = applyAlpha((m == 2 || m == 4) ? COLOR_CURSE_BLOOD : COLOR_CURSE_YELLOW, alpha);

                            pose.m_85836_();
                            pose.m_252880_(charCenterX + ox, drawY + dyOffsets[m], 0.0F);
                            pose.m_85841_(mScale, mScale, 1.0F);
                            gui.m_280488_(font, mark, -mw / 2, 0, mCol);
                            pose.m_85849_();
                        }
                    }
                }
                drawX += cw;
            }

            if (anyGarbled) {
                int bars = frame.globalGlitchBurst ? 4 : 2;
                for (int b = 0; b < bars; b++) {
                    long bs = frame.jitterStep * 61L + b * 23L;
                    int bx1 = startX - 4 + (int) (EndOfSrParasitesName.hashFloat(bs + 1L) * (totalW * 0.55F));
                    int bw = 8 + (int) (EndOfSrParasitesName.hashFloat(bs + 2L) * (totalW * 0.55F));
                    int by = drawY - 3 + (int) (EndOfSrParasitesName.hashFloat(bs + 3L) * 14.0F);
                    int bh = 1 + (EndOfSrParasitesName.hashFloat(bs + 4L) > 0.7F ? 1 : 0);
                    int rawCol = (EndOfSrParasitesName.hashFloat(bs + 5L) > 0.55F) ? 0xBBFF1818
                            : ((EndOfSrParasitesName.hashFloat(bs + 6L) > 0.5F) ? 0xCC000000 : 0x88FFFFFF);
                    gui.m_280509_(bx1, by, bx1 + bw, by + bh, applyAlpha(rawCol, alpha));
                }
            }

            pose.m_85849_();
            gui.m_280262_();
        } finally {
            drawingGlitch = false;
        }
        return totalW;
    }
}
