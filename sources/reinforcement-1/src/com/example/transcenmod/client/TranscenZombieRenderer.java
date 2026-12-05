package com.example.transcenmod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.model.ZombieModel;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.entity.RenderLayerParent;
import net.minecraft.client.renderer.entity.ZombieRenderer;
import net.minecraft.client.renderer.entity.layers.EyesLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.monster.Zombie;

public class TranscenZombieRenderer extends ZombieRenderer
{
    private static final ResourceLocation TEXTURE =
            new ResourceLocation("transcenmod:textures/entity/transcenzombie.png");
    private static final ResourceLocation EYE_TEXTURE =
            new ResourceLocation("transcenmod:textures/entity/transcenzombie_eyes.png");
    private static final RenderType EYE_RENDER_TYPE = RenderType.m_110488_(EYE_TEXTURE);

    public TranscenZombieRenderer(EntityRendererProvider.Context context)
    {
        super(context);
        this.m_115326_(new EyeLayer(this));
    }

    @Override
    public ResourceLocation m_5478_(Zombie entity)
    {
        return TEXTURE;
    }

    private static final class EyeLayer extends EyesLayer<Zombie, ZombieModel<Zombie>>
    {
        private EyeLayer(RenderLayerParent<Zombie, ZombieModel<Zombie>> parent)
        {
            super(parent);
        }

        @Override
        public void m_6494_(PoseStack poseStack, MultiBufferSource bufferSource, int packedLight,
                            Zombie entity, float limbSwing, float limbSwingAmount,
                            float partialTick, float ageInTicks, float netHeadYaw, float headPitch)
        {
            VertexConsumer consumer = bufferSource.m_6299_(EYE_RENDER_TYPE);
            this.m_117386_().m_7695_(poseStack, consumer, 0x00F000F0, OverlayTexture.f_118083_,
                    TranscenBodyFrame.eyeRed(),
                    TranscenBodyFrame.eyeGreen(),
                    TranscenBodyFrame.eyeBlue(),
                    1.0F);
        }

        @Override
        public RenderType m_5708_()
        {
            return EYE_RENDER_TYPE;
        }
    }
}
