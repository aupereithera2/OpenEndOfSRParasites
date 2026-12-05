package com.example.transcenmod.client;

import com.example.transcenmod.TranscenMod;
import com.example.transcenmod.entity.TranscenZombie;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

public final class TranscenBodyFrame {
    private static final Matrix4f POSE = new Matrix4f();
    private static final Matrix3f NORMAL = new Matrix3f();
    private static final float[][] EYE_COLORS = {
        {1.0f, 0.0f, 0.0f},
        {1.0f, 1.0f, 0.0f},
        {0.5f, 0.0f, 0.5f},
        {0.0f, 1.0f, 0.0f},
        {0.0f, 1.0f, 1.0f}
    };
    private static final int[] EYE_ARGB = {
        0xFFFF0000,
        0xFFFFFF00,
        0xFF800080,
        0xFF00FF00,
        0xFF00FFFF
    };
    private static Vec3 cameraPosition;
    private static float tick;
    private static long frameSeq;
    private static TranscenZombie body;
    private static Vec3 offset;
    private static volatile int clientTickCount;
    private static volatile long lastClientTickNanos = System.nanoTime();

    private TranscenBodyFrame() {}

    public static void noteClientTick(int ticks) {
        clientTickCount = ticks;
        lastClientTickNanos = System.nanoTime();
    }

    public static int eyeColorIndex() {
        long step = clientTickCount / 20L;
        long staleMs = (System.nanoTime() - lastClientTickNanos) / 1_000_000L;
        if (staleMs >= 1000L) {
            step += staleMs / 1000L;
        }
        return (int) Math.floorMod(step, EYE_COLORS.length);
    }

    public static int eyeColorArgb() {
        return EYE_ARGB[eyeColorIndex()];
    }

    public static float eyeRed() {
        return EYE_COLORS[eyeColorIndex()][0];
    }

    public static float eyeGreen() {
        return EYE_COLORS[eyeColorIndex()][1];
    }

    public static float eyeBlue() {
        return EYE_COLORS[eyeColorIndex()][2];
    }

    public static int eyeRed255() {
        return (eyeColorArgb() >>> 16) & 0xFF;
    }

    public static int eyeGreen255() {
        return (eyeColorArgb() >>> 8) & 0xFF;
    }

    public static int eyeBlue255() {
        return eyeColorArgb() & 0xFF;
    }

    public static void capture(PoseStack worldPose, float partialTick, Camera camera) {
        POSE.set(worldPose.m_85850_().m_252922_());
        NORMAL.set(worldPose.m_85850_().m_252943_());
        cameraPosition = camera.m_90583_();
        tick = partialTick;
        frameSeq++;
        body = null;
        offset = null;
    }

    public static long frameSeq() {
        return frameSeq;
    }

    public static void reset() {
        cameraPosition = null;
        body = null;
        offset = null;
        frameSeq++;
        OverlayMeshCache.reset();
    }

    public static void onClientDeactivateRender() {
        reset();
        TranscenOffscreenOverlay.hideAll();
        try {
            com.example.transcenmod.util.RetaliationState.clear();
        } catch (Throwable ignored) {}
        try {
            com.example.transcenmod.reinforced.ReinforcedEvents.clearPlayerRetaliation(null);
        } catch (Throwable ignored) {}
    }

    public static boolean isLiveZombie(Minecraft game, TranscenZombie candidate) {
        if (candidate == null || game == null || game.f_91073_ == null) return false;
        if (candidate.m_9236_() != game.f_91073_) return false;
        if (candidate.m_213877_()) return false;
        if (TranscenZombie.isRetired(candidate)) return false;
        return true;
    }

    public static TranscenZombie resolveLiveBody(Minecraft game, TranscenZombie cached) {
        if (game == null || game.f_91073_ == null) return null;
        if (AnnihilationClientState.isProtectionOff()) return null;
        for (Entity entity : game.f_91073_.m_104735_()) {
            if (entity instanceof TranscenZombie zombie && isLiveZombie(game, zombie)) {
                return zombie;
            }
        }
        if (isLiveZombie(game, cached)) {
            return cached;
        }
        return null;
    }

    public static float partialTick() {
        return cameraPosition == null ? Minecraft.m_91087_().m_91296_() : tick;
    }

    public static float partialTick(Minecraft game) {
        return cameraPosition == null ? game.m_91296_() : tick;
    }

    public static float yaw(TranscenZombie entity) {
        return Mth.m_14189_(partialTick(), entity.f_19859_, entity.m_146908_());
    }

    static TranscenZombie body() { return body; }

    public static void place(PoseStack pose, double fallbackX, double fallbackY, double fallbackZ,
                             TranscenZombie entity) {
        if (cameraPosition == null) {
            pose.m_85837_(fallbackX, fallbackY, fallbackZ);
            return;
        }
        if (body != entity || offset == null) {
            TranscenZombieRenderer renderer = TranscenMod.zombieRenderer;
            if (renderer == null) renderer = TranscenMod.zombieRendererBackup;
            Vec3 renderOffset = renderer == null ? Vec3.f_82478_ : renderer.m_7860_(entity, tick);
            offset = new Vec3(
                    Mth.m_14139_(tick, entity.f_19790_, entity.m_20185_()) - cameraPosition.f_82479_ + renderOffset.f_82479_,
                    Mth.m_14139_(tick, entity.f_19791_, entity.m_20186_()) - cameraPosition.f_82480_ + renderOffset.f_82480_,
                    Mth.m_14139_(tick, entity.f_19792_, entity.m_20189_()) - cameraPosition.f_82481_ + renderOffset.f_82481_);
            body = entity;
        }
        pose.m_85850_().m_252922_().set(POSE);
        pose.m_85850_().m_252943_().set(NORMAL);
        pose.m_85837_(offset.f_82479_, offset.f_82480_, offset.f_82481_);
    }
}
