package com.example.transcenmod.client;

import com.example.transcenmod.entity.TranscenZombie;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import java.util.ArrayList;
import java.util.List;

public final class OverlayMeshCache
{
    private static final ResourceLocation TEXTURE =
            new ResourceLocation("transcenmod", "textures/entity/transcenzombie.png");
    private static final List<Vertex> VERTICES = new ArrayList<>();
    private static float captureYaw;
    private static boolean captured;
    private static boolean capturing;

    private OverlayMeshCache() {}

    public static boolean hasMesh()
    {
        return captured && !VERTICES.isEmpty();
    }

    public static float captureYaw()
    {
        return captureYaw;
    }

    public static org.joml.Matrix4f rotatedModelMatrix(PoseStack pose, float bodyYaw)
    {
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(bodyYaw - captureYaw));
        org.joml.Matrix4f out = new org.joml.Matrix4f(pose.last().pose());
        pose.popPose();
        return out;
    }

    public static float[] exportTriangles()
    {
        if (!hasMesh())
        {
            return new float[0];
        }
        int size = VERTICES.size();
        if (size >= 4 && (size % 4) == 0)
        {
            int quads = size / 4;
            float[] out = new float[quads * 6 * 5];
            int idx = 0;
            for (int q = 0; q < quads; q++)
            {
                Vertex v0 = VERTICES.get(q * 4);
                Vertex v1 = VERTICES.get(q * 4 + 1);
                Vertex v2 = VERTICES.get(q * 4 + 2);
                Vertex v3 = VERTICES.get(q * 4 + 3);
                idx = writeTriVert(out, idx, v0);
                idx = writeTriVert(out, idx, v1);
                idx = writeTriVert(out, idx, v2);
                idx = writeTriVert(out, idx, v0);
                idx = writeTriVert(out, idx, v2);
                idx = writeTriVert(out, idx, v3);
            }
            return out;
        }
        int tris = size / 3;
        float[] out = new float[tris * 3 * 5];
        int idx = 0;
        for (int i = 0; i < tris * 3; i++)
        {
            idx = writeTriVert(out, idx, VERTICES.get(i));
        }
        return out;
    }

    private static int writeTriVert(float[] out, int idx, Vertex v)
    {
        out[idx] = v.x;
        out[idx + 1] = v.y;
        out[idx + 2] = v.z;
        out[idx + 3] = v.u;
        out[idx + 4] = v.v;
        return idx + 5;
    }

    public static void capture(TranscenZombieRenderer renderer, TranscenZombie zombie)
    {
        if (renderer == null || captured || capturing)
        {
            return;
        }
        capturing = true;
        try
        {
            CaptureConsumer consumer = new CaptureConsumer();
            PoseStack pose = new PoseStack();
            renderer.render(zombie, zombie.getYRot(), 1.0F, pose, type -> consumer, 0xF000F0);
            if (!consumer.vertices.isEmpty())
            {
                VERTICES.clear();
                VERTICES.addAll(consumer.vertices);
                captureYaw = zombie.getYRot();
                captured = true;
            }
        }
        catch (Throwable ignored)
        {
        }
        finally
        {
            capturing = false;
        }
    }

    public static void render(PoseStack pose, MultiBufferSource.BufferSource buffers, TranscenZombie zombie)
    {
        if (!hasMesh())
        {
            return;
        }
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(zombie.getYRot() - captureYaw));
        VertexConsumer consumer = buffers.getBuffer(RenderType.entityCutoutNoCull(TEXTURE));
        PoseStack.Pose last = pose.last();
        for (Vertex v : VERTICES)
        {
            consumer.vertex(last.pose(), v.x, v.y, v.z)
                    .color(v.r, v.g, v.b, v.a)
                    .uv(v.u, v.v)
                    .overlayCoords(v.overlayU, v.overlayV)
                    .uv2(v.lightU, v.lightV)
                    .normal(last.normal(), v.nx, v.ny, v.nz)
                    .endVertex();
        }
        pose.popPose();
    }

    private static final class Vertex
    {
        float x, y, z;
        float u, v;
        int r = 255, g = 255, b = 255, a = 255;
        int overlayU, overlayV;
        int lightU, lightV;
        float nx, ny, nz;
    }

    private static final class CaptureConsumer implements VertexConsumer
    {
        final List<Vertex> vertices = new ArrayList<>();
        private double x, y, z;
        private float u, v;
        private int r = 255, g = 255, b = 255, a = 255;
        private int overlayU, overlayV;
        private int lightU, lightV;
        private float nx, ny, nz;

        @Override
        public VertexConsumer vertex(double x, double y, double z)
        {
            this.x = x; this.y = y; this.z = z;
            return this;
        }

        @Override
        public VertexConsumer color(int r, int g, int b, int a)
        {
            this.r = r; this.g = g; this.b = b; this.a = a;
            return this;
        }

        @Override
        public VertexConsumer uv(float u, float v)
        {
            this.u = u; this.v = v;
            return this;
        }

        @Override
        public VertexConsumer overlayCoords(int u, int v)
        {
            this.overlayU = u; this.overlayV = v;
            return this;
        }

        @Override
        public VertexConsumer uv2(int u, int v)
        {
            this.lightU = u; this.lightV = v;
            return this;
        }

        @Override
        public void defaultColor(int r, int g, int b, int a)
        {
            this.r = r; this.g = g; this.b = b; this.a = a;
        }

        @Override
        public void unsetDefaultColor()
        {
        }

        @Override
        public VertexConsumer normal(float x, float y, float z)
        {
            this.nx = x; this.ny = y; this.nz = z;
            return this;
        }

        @Override
        public void endVertex()
        {
            Vertex vertex = new Vertex();
            vertex.x = (float) x; vertex.y = (float) y; vertex.z = (float) z;
            vertex.u = u; vertex.v = v;
            vertex.r = r; vertex.g = g; vertex.b = b; vertex.a = a;
            vertex.overlayU = overlayU; vertex.overlayV = overlayV;
            vertex.lightU = lightU; vertex.lightV = lightV;
            vertex.nx = nx; vertex.ny = ny; vertex.nz = nz;
            vertices.add(vertex);
        }
    }
}
