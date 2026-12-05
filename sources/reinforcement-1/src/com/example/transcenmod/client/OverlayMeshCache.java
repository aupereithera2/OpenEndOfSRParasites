package com.example.transcenmod.client;

import com.example.transcenmod.entity.TranscenZombie;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;

import java.util.ArrayList;
import java.util.List;

public final class OverlayMeshCache
{
    private static final ResourceLocation TEXTURE =
            new ResourceLocation("transcenmod", "textures/entity/transcenzombie.png");
    private static final ResourceLocation EYE_TEXTURE =
            new ResourceLocation("transcenmod", "textures/entity/transcenzombie_eyes.png");
    private static final RenderType EYE_RENDER_TYPE = RenderType.m_110488_(EYE_TEXTURE);
    private static final List<Vertex> VERTICES = new ArrayList<>(256);
    private static final List<Vertex> EYE_VERTICES = new ArrayList<>(64);
    private static final CaptureConsumer BODY_CONSUMER = new CaptureConsumer();
    private static final CaptureConsumer EYE_CONSUMER = new CaptureConsumer();
    private static float[] exportCache = new float[0];
    private static boolean exportDirty = true;
    private static float captureYaw;
    private static long capturedFrameSeq = Long.MIN_VALUE;
    private static TranscenZombie capturedEntity;
    private static boolean captured;
    private static boolean capturing;

    private OverlayMeshCache() {}

    public static void reset()
    {
        VERTICES.clear();
        EYE_VERTICES.clear();
        exportCache = new float[0];
        exportDirty = true;
        capturedFrameSeq = Long.MIN_VALUE;
        capturedEntity = null;
        captured = false;
    }

    public static boolean hasMesh()
    {
        return captured && !VERTICES.isEmpty();
    }

    public static float captureYaw()
    {
        return captureYaw;
    }

    public static Matrix4f rotatedModelMatrix(PoseStack poseStack, float currentYaw)
    {
        return new Matrix4f(poseStack.m_85850_().m_252922_());
    }

    public static void captureForFrame(TranscenZombieRenderer renderer, TranscenZombie zombie)
    {
        if (renderer == null || zombie == null)
        {
            return;
        }
        long seq = TranscenBodyFrame.frameSeq();
        if (captured && capturedFrameSeq == seq && capturedEntity == zombie && !VERTICES.isEmpty())
        {
            return;
        }
        capture(renderer, zombie);
    }

    public static float[] exportTriangles()
    {
        if (!hasMesh())
        {
            return new float[0];
        }
        int total = VERTICES.size();
        if (total < 4 || (total % 4) != 0)
        {
            return new float[0];
        }
        int quads = total / 4;
        int needed = quads * 6 * 5;
        if (!exportDirty && exportCache.length == needed)
        {
            return exportCache;
        }
        if (exportCache.length != needed)
        {
            exportCache = new float[needed];
        }
        int cursor = 0;
        for (int i = 0; i < quads; i++)
        {
            int base = i * 4;
            Vertex v0 = VERTICES.get(base);
            Vertex v1 = VERTICES.get(base + 1);
            Vertex v2 = VERTICES.get(base + 2);
            Vertex v3 = VERTICES.get(base + 3);
            cursor = writeTriVert(exportCache, cursor, v0);
            cursor = writeTriVert(exportCache, cursor, v1);
            cursor = writeTriVert(exportCache, cursor, v2);
            cursor = writeTriVert(exportCache, cursor, v0);
            cursor = writeTriVert(exportCache, cursor, v2);
            cursor = writeTriVert(exportCache, cursor, v3);
        }
        exportDirty = false;
        return exportCache;
    }

    private static int writeTriVert(float[] out, int index, Vertex v)
    {
        out[index++] = v.x;
        out[index++] = v.y;
        out[index++] = v.z;
        out[index++] = v.u;
        out[index++] = v.v;
        return index;
    }

    private static boolean isEyeRenderType(RenderType type)
    {
        return type != null && (type == EYE_RENDER_TYPE
                || EYE_RENDER_TYPE.equals(type)
                || type.toString().contains("transcenzombie_eyes"));
    }

    public static void capture(TranscenZombieRenderer renderer, TranscenZombie zombie)
    {
        if (renderer == null || zombie == null || capturing)
        {
            return;
        }
        capturing = true;
        try
        {
            BODY_CONSUMER.clear();
            EYE_CONSUMER.clear();
            PoseStack poseStack = new PoseStack();
            float yaw = TranscenBodyFrame.yaw(zombie);
            float partialTick = TranscenBodyFrame.partialTick();
            renderer.m_7392_(zombie, yaw, partialTick, poseStack,
                    type -> isEyeRenderType(type) ? EYE_CONSUMER : BODY_CONSUMER, 0x00F000F0);
            if (!BODY_CONSUMER.vertices.isEmpty())
            {
                VERTICES.clear();
                VERTICES.addAll(BODY_CONSUMER.vertices);
                EYE_VERTICES.clear();
                EYE_VERTICES.addAll(EYE_CONSUMER.vertices);
                captureYaw = yaw;
                capturedFrameSeq = TranscenBodyFrame.frameSeq();
                capturedEntity = zombie;
                captured = true;
                exportDirty = true;
            }
        }
        finally
        {
            capturing = false;
        }
    }

    public static void render(PoseStack poseStack, MultiBufferSource.BufferSource buffers,
                              TranscenZombie zombie)
    {
        if (!hasMesh())
        {
            return;
        }
        poseStack.m_85836_();
        PoseStack.Pose last = poseStack.m_85850_();
        RenderType bodyType = RenderType.m_110458_(TEXTURE);
        VertexConsumer bodyOut = buffers.m_6299_(bodyType);
        for (Vertex vertex : VERTICES)
        {
            bodyOut.m_252986_(last.m_252922_(), vertex.x, vertex.y, vertex.z)
                    .m_6122_(vertex.r, vertex.g, vertex.b, vertex.a)
                    .m_7421_(vertex.u, vertex.v)
                    .m_7122_(vertex.overlayU, vertex.overlayV)
                    .m_7120_(vertex.lightU, vertex.lightV)
                    .m_252939_(last.m_252943_(), vertex.nx, vertex.ny, vertex.nz)
                    .m_5752_();
        }
        buffers.m_109912_(bodyType);
        if (!EYE_VERTICES.isEmpty())
        {
            int er = TranscenBodyFrame.eyeRed255();
            int eg = TranscenBodyFrame.eyeGreen255();
            int eb = TranscenBodyFrame.eyeBlue255();
            VertexConsumer eyeOut = buffers.m_6299_(EYE_RENDER_TYPE);
            for (Vertex vertex : EYE_VERTICES)
            {
                eyeOut.m_252986_(last.m_252922_(), vertex.x, vertex.y, vertex.z)
                        .m_6122_(er, eg, eb, 255)
                        .m_7421_(vertex.u, vertex.v)
                        .m_7122_(0, 10)
                        .m_7120_(240, 240)
                        .m_252939_(last.m_252943_(), vertex.nx, vertex.ny, vertex.nz)
                        .m_5752_();
            }
        }
        poseStack.m_85849_();
    }

    private static final class CaptureConsumer implements VertexConsumer
    {
        final List<Vertex> vertices = new ArrayList<>(256);
        private double x;
        private double y;
        private double z;
        private float u;
        private float v;
        private int r = 255;
        private int g = 255;
        private int b = 255;
        private int a = 255;
        private int overlayU;
        private int overlayV;
        private int lightU;
        private int lightV;
        private float nx;
        private float ny;
        private float nz;

        void clear()
        {
            vertices.clear();
            r = 255; g = 255; b = 255; a = 255;
            overlayU = 0; overlayV = 0; lightU = 0; lightV = 0;
            nx = 0.0F; ny = 1.0F; nz = 0.0F;
        }

        @Override
        public VertexConsumer m_5483_(double x, double y, double z)
        {
            this.x = x;
            this.y = y;
            this.z = z;
            return this;
        }

        @Override
        public VertexConsumer m_6122_(int r, int g, int b, int a)
        {
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
            return this;
        }

        @Override
        public VertexConsumer m_7421_(float u, float v)
        {
            this.u = u;
            this.v = v;
            return this;
        }

        @Override
        public VertexConsumer m_7122_(int u, int v)
        {
            this.overlayU = u;
            this.overlayV = v;
            return this;
        }

        @Override
        public VertexConsumer m_7120_(int u, int v)
        {
            this.lightU = u;
            this.lightV = v;
            return this;
        }

        @Override
        public void m_7404_(int r, int g, int b, int a)
        {
            this.r = r;
            this.g = g;
            this.b = b;
            this.a = a;
        }

        @Override
        public void m_141991_()
        {
        }

        @Override
        public VertexConsumer m_5601_(float nx, float ny, float nz)
        {
            this.nx = nx;
            this.ny = ny;
            this.nz = nz;
            return this;
        }

        @Override
        public void m_5752_()
        {
            vertices.add(new Vertex(
                    (float) x, (float) y, (float) z,
                    u, v,
                    r, g, b, a,
                    overlayU, overlayV,
                    lightU, lightV,
                    nx, ny, nz));
        }
    }

    private static final class Vertex
    {
        final float x, y, z;
        final float u, v;
        final int r, g, b, a;
        final int overlayU, overlayV;
        final int lightU, lightV;
        final float nx, ny, nz;

        Vertex(float x, float y, float z,
               float u, float v,
               int r, int g, int b, int a,
               int overlayU, int overlayV,
               int lightU, int lightV,
               float nx, float ny, float nz)
        {
            this.x = x; this.y = y; this.z = z;
            this.u = u; this.v = v;
            this.r = r; this.g = g; this.b = b; this.a = a;
            this.overlayU = overlayU; this.overlayV = overlayV;
            this.lightU = lightU; this.lightV = lightV;
            this.nx = nx; this.ny = ny; this.nz = nz;
        }
    }
}
