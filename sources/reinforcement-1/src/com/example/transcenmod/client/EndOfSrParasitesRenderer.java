package com.example.transcenmod.client;

import com.example.transcenmod.TranscenMod;
import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.BufferUploader;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.Tesselator;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Matrix4f;

public final class EndOfSrParasitesRenderer extends BlockEntityWithoutLevelRenderer {
    private static final ResourceLocation MASK_TEX =
            new ResourceLocation(TranscenMod.MODID, "textures/item/end_of_srparasites.png");
    private static final ResourceLocation VOXEL_TEX =
            new ResourceLocation(TranscenMod.MODID, "textures/item/srp_save_voxels.png");
    private static final ResourceLocation GLINT_TEX =
            new ResourceLocation(TranscenMod.MODID, "textures/item/bw_glint.png");

    private static final long START_NANOS = System.nanoTime();
    private static final float Z_FRONT = 0.53125F;
    private static final float Z_BACK = 0.46875F;

    private static final String[] SOLID_ROWS = {
            ".............###",
            "............####",
            "...........#####",
            "..........#####.",
            ".........#####..",
            "........#####...",
            "..##...#####....",
            "..###.#####.....",
            "...#######......",
            "...######.......",
            "....####........",
            "...######.......",
            "..###.####......",
            "####....##......",
            "###.............",
            "###............."
    };
    private static final boolean[][] SOLID = buildSolidMask();

    private static boolean[][] buildSolidMask() {
        boolean[][] grid = new boolean[16][16];
        for (int y = 0; y < 16; y++) {
            String row = SOLID_ROWS[y];
            for (int x = 0; x < 16; x++) {
                grid[y][x] = row.charAt(x) == '#';
            }
        }
        return grid;
    }

    private static boolean isSolid(int x, int y) {
        return x >= 0 && x < 16 && y >= 0 && y < 16 && SOLID[y][x];
    }

    public EndOfSrParasitesRenderer() {
        super(Minecraft.m_91087_().m_167982_(), Minecraft.m_91087_().m_167973_());
    }

    @Override
    public void m_108829_(
            ItemStack stack,
            ItemDisplayContext displayContext,
            PoseStack poseStack,
            MultiBufferSource bufferSource,
            int packedLight,
            int packedOverlay) {
        if (bufferSource instanceof MultiBufferSource.BufferSource bs) {
            bs.m_109911_();
        }

        Matrix4f mat = poseStack.m_85850_().m_252922_();

        RenderSystem.enableDepthTest();
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        RenderSystem.disableCull();

        int asyncTex = SrParasitesAsyncSwordRenderer.acquireReadyTexture();
        if (asyncTex != 0) {
            RenderSystem.setShaderTexture(0, asyncTex);
            RenderSystem.setShader(GameRenderer::m_172820_);
            drawFacesFlippedV(mat);

            if (displayContext != ItemDisplayContext.GUI) {
                RenderSystem.setShader(GameRenderer::m_172811_);
                drawExtrudedBlackEdges(mat);
            }
        } else {

            ShaderInstance shader = EndOfSrParasitesClient.getShader();
            RenderSystem.setShaderTexture(0, MASK_TEX);
            if (shader != null) {
                RenderSystem.setShaderTexture(1, VOXEL_TEX);
                RenderSystem.setShaderTexture(2, GLINT_TEX);
                RenderSystem.setShader(() -> shader);

                float seconds = (float) ((System.nanoTime() - START_NANOS) * 1.0e-9D);
                float millis = (float) (System.currentTimeMillis() % 14619000L);
                Uniform uTime = shader.m_173348_("Time");
                if (uTime != null) {
                    uTime.m_5985_(seconds);
                }
                Uniform uMillis = shader.m_173348_("TimeMillis");
                if (uMillis != null) {
                    uMillis.m_5985_(millis);
                }
                Uniform uEdge = shader.m_173348_("EdgeFlag");

                if (uEdge != null) {
                    uEdge.m_5985_(0.0F);
                }
                drawFaces(mat);

                if (displayContext != ItemDisplayContext.GUI) {
                    if (uEdge != null) {
                        uEdge.m_5985_(1.0F);
                    }
                    drawExtrudedEdges(mat);
                    if (uEdge != null) {
                        uEdge.m_5985_(0.0F);
                    }
                }
            } else {
                RenderSystem.setShader(GameRenderer::m_172820_);
                drawFaces(mat);
            }
        }

        RenderSystem.enableCull();
        RenderSystem.disableBlend();
    }

    private static void drawFaces(Matrix4f mat) {
        BufferBuilder buf = Tesselator.m_85913_().m_85915_();
        buf.m_166779_(VertexFormat.Mode.QUADS, DefaultVertexFormat.f_85819_);

        v(buf, mat, 0.0F, 0.0F, Z_FRONT, 0.0F, 1.0F);
        v(buf, mat, 1.0F, 0.0F, Z_FRONT, 1.0F, 1.0F);
        v(buf, mat, 1.0F, 1.0F, Z_FRONT, 1.0F, 0.0F);
        v(buf, mat, 0.0F, 1.0F, Z_FRONT, 0.0F, 0.0F);

        v(buf, mat, 0.0F, 1.0F, Z_BACK, 0.0F, 0.0F);
        v(buf, mat, 1.0F, 1.0F, Z_BACK, 1.0F, 0.0F);
        v(buf, mat, 1.0F, 0.0F, Z_BACK, 1.0F, 1.0F);
        v(buf, mat, 0.0F, 0.0F, Z_BACK, 0.0F, 1.0F);

        BufferUploader.m_231202_(buf.m_231175_());
    }

    private static void drawFacesFlippedV(Matrix4f mat) {
        BufferBuilder buf = Tesselator.m_85913_().m_85915_();
        buf.m_166779_(VertexFormat.Mode.QUADS, DefaultVertexFormat.f_85819_);

        v(buf, mat, 0.0F, 0.0F, Z_FRONT, 0.0F, 0.0F);
        v(buf, mat, 1.0F, 0.0F, Z_FRONT, 1.0F, 0.0F);
        v(buf, mat, 1.0F, 1.0F, Z_FRONT, 1.0F, 1.0F);
        v(buf, mat, 0.0F, 1.0F, Z_FRONT, 0.0F, 1.0F);

        v(buf, mat, 0.0F, 1.0F, Z_BACK, 0.0F, 1.0F);
        v(buf, mat, 1.0F, 1.0F, Z_BACK, 1.0F, 1.0F);
        v(buf, mat, 1.0F, 0.0F, Z_BACK, 1.0F, 0.0F);
        v(buf, mat, 0.0F, 0.0F, Z_BACK, 0.0F, 0.0F);

        BufferUploader.m_231202_(buf.m_231175_());
    }

    private static void drawExtrudedBlackEdges(Matrix4f mat) {
        BufferBuilder buf = Tesselator.m_85913_().m_85915_();
        buf.m_166779_(VertexFormat.Mode.QUADS, DefaultVertexFormat.f_85815_);

        final float step = 1.0F / 16.0F;
        for (int py = 0; py < 16; py++) {
            float yTop = 1.0F - py * step;
            float yBot = yTop - step;
            for (int px = 0; px < 16; px++) {
                if (!SOLID[py][px]) {
                    continue;
                }
                float xLeft = px * step;
                float xRight = xLeft + step;

                if (!isSolid(px - 1, py)) {
                    vc(buf, mat, xLeft, yBot, Z_BACK);
                    vc(buf, mat, xLeft, yBot, Z_FRONT);
                    vc(buf, mat, xLeft, yTop, Z_FRONT);
                    vc(buf, mat, xLeft, yTop, Z_BACK);
                }
                if (!isSolid(px + 1, py)) {
                    vc(buf, mat, xRight, yBot, Z_FRONT);
                    vc(buf, mat, xRight, yBot, Z_BACK);
                    vc(buf, mat, xRight, yTop, Z_BACK);
                    vc(buf, mat, xRight, yTop, Z_FRONT);
                }
                if (!isSolid(px, py - 1)) {
                    vc(buf, mat, xLeft, yTop, Z_FRONT);
                    vc(buf, mat, xRight, yTop, Z_FRONT);
                    vc(buf, mat, xRight, yTop, Z_BACK);
                    vc(buf, mat, xLeft, yTop, Z_BACK);
                }
                if (!isSolid(px, py + 1)) {
                    vc(buf, mat, xLeft, yBot, Z_BACK);
                    vc(buf, mat, xRight, yBot, Z_BACK);
                    vc(buf, mat, xRight, yBot, Z_FRONT);
                    vc(buf, mat, xLeft, yBot, Z_FRONT);
                }
            }
        }
        BufferUploader.m_231202_(buf.m_231175_());
    }

    private static void drawExtrudedEdges(Matrix4f mat) {
        BufferBuilder buf = Tesselator.m_85913_().m_85915_();
        buf.m_166779_(VertexFormat.Mode.QUADS, DefaultVertexFormat.f_85819_);

        final float step = 1.0F / 16.0F;
        for (int py = 0; py < 16; py++) {
            float yTop = 1.0F - py * step;
            float yBot = yTop - step;
            float vMid = (py + 0.5F) * step;
            for (int px = 0; px < 16; px++) {
                if (!SOLID[py][px]) {
                    continue;
                }
                float xLeft = px * step;
                float xRight = xLeft + step;
                float uMid = (px + 0.5F) * step;

                if (!isSolid(px - 1, py)) {
                    v(buf, mat, xLeft, yBot, Z_BACK, uMid, vMid);
                    v(buf, mat, xLeft, yBot, Z_FRONT, uMid, vMid);
                    v(buf, mat, xLeft, yTop, Z_FRONT, uMid, vMid);
                    v(buf, mat, xLeft, yTop, Z_BACK, uMid, vMid);
                }
                if (!isSolid(px + 1, py)) {
                    v(buf, mat, xRight, yBot, Z_FRONT, uMid, vMid);
                    v(buf, mat, xRight, yBot, Z_BACK, uMid, vMid);
                    v(buf, mat, xRight, yTop, Z_BACK, uMid, vMid);
                    v(buf, mat, xRight, yTop, Z_FRONT, uMid, vMid);
                }
                if (!isSolid(px, py - 1)) {
                    v(buf, mat, xLeft, yTop, Z_FRONT, uMid, vMid);
                    v(buf, mat, xRight, yTop, Z_FRONT, uMid, vMid);
                    v(buf, mat, xRight, yTop, Z_BACK, uMid, vMid);
                    v(buf, mat, xLeft, yTop, Z_BACK, uMid, vMid);
                }
                if (!isSolid(px, py + 1)) {
                    v(buf, mat, xLeft, yBot, Z_BACK, uMid, vMid);
                    v(buf, mat, xRight, yBot, Z_BACK, uMid, vMid);
                    v(buf, mat, xRight, yBot, Z_FRONT, uMid, vMid);
                    v(buf, mat, xLeft, yBot, Z_FRONT, uMid, vMid);
                }
            }
        }
        BufferUploader.m_231202_(buf.m_231175_());
    }

    private static void v(BufferBuilder buf, Matrix4f mat, float x, float y, float z, float u, float vCoord) {
        buf.m_252986_(mat, x, y, z).m_7421_(u, vCoord).m_6122_(255, 255, 255, 255).m_5752_();
    }

    private static void vc(BufferBuilder buf, Matrix4f mat, float x, float y, float z) {
        buf.m_252986_(mat, x, y, z).m_6122_(5, 5, 8, 255).m_5752_();
    }
}
