package com.example.transcenmod.client;

import com.example.transcenmod.TranscenMod;
import com.example.transcenmod.entity.TranscenZombie;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

public final class TranscenBodyFrame {
    private static final Matrix4f POSE = new Matrix4f();
    private static final Matrix3f NORMAL = new Matrix3f();
    private static Vec3 cameraPosition;
    private static float tick;
    private static TranscenZombie body;
    private static Vec3 offset;

    private TranscenBodyFrame() {}

    public static void capture(PoseStack worldPose, float partialTick, Camera camera) {
        POSE.set(worldPose.m_85850_().m_252922_());
        NORMAL.set(worldPose.m_85850_().m_252943_());
        cameraPosition = camera.m_90583_();
        tick = partialTick;
        body = null;
        offset = null;
    }

    public static float partialTick() {
        return cameraPosition == null ? Minecraft.m_91087_().m_91296_() : tick;
    }

    public static float partialTick(Minecraft game) {
        return cameraPosition == null ? game.m_91296_() : tick;
    }

    public static float yaw(TranscenZombie entity) {
        return Mth.m_14179_(partialTick(), entity.f_19859_, entity.m_146908_());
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
