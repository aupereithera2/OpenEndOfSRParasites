package com.example.transcenmod.client;

import com.example.transcenmod.TranscenMod;
import com.example.transcenmod.item.TranscenItemEffects;
import com.example.transcenmod.network.SrParasitesLeftClickPacket;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.PoseStack;
import java.io.IOException;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.BlockEntityWithoutLevelRenderer;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.event.RegisterShadersEvent;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.eventbus.api.IEventBus;

public final class EndOfSrParasitesClient {
    private static volatile ShaderInstance swordShader;
    private static volatile ShaderInstance tooltipShader;
    private static volatile boolean registered;

    private EndOfSrParasitesClient() {
    }

    public static void install(IEventBus modEventBus) {
        if (registered) {
            return;
        }
        registered = true;
        if (modEventBus != null) {
            modEventBus.addListener(EndOfSrParasitesClient::onRegisterShaders);
        }
        MinecraftForge.EVENT_BUS.addListener(EndOfSrParasitesClient::onLeftClickEmpty);
        EndOfSrParasitesTooltipOverlay.install();
    }

    public static ShaderInstance getShader() {
        return swordShader;
    }

    public static ShaderInstance getTooltipShader() {
        return tooltipShader;
    }

    private static void onRegisterShaders(RegisterShadersEvent event) {
        try {
            ShaderInstance sword = new ShaderInstance(
                    event.getResourceProvider(),
                    new ResourceLocation(TranscenMod.MODID, "end_of_srparasites"),
                    DefaultVertexFormat.f_85819_);
            event.registerShader(sword, loaded -> swordShader = loaded);
        } catch (IOException ex) {
            TranscenMod.LOGGER.error("[end_of_srparasites] Failed to load sword core shader", ex);
        }
        try {
            ShaderInstance tooltip = new ShaderInstance(
                    event.getResourceProvider(),
                    new ResourceLocation(TranscenMod.MODID, "end_of_srparasites_tooltip"),
                    DefaultVertexFormat.f_85819_);
            event.registerShader(tooltip, loaded -> tooltipShader = loaded);
        } catch (IOException ex) {
            TranscenMod.LOGGER.error("[end_of_srparasites] Failed to load tooltip core shader", ex);
        }
    }

    private static void onLeftClickEmpty(PlayerInteractEvent.LeftClickEmpty event) {
        if (event != null && TranscenItemEffects.isSrParasitesItem(event.getItemStack())) {
            TranscenMod.NETWORK.sendToServer(new SrParasitesLeftClickPacket());
        }
    }

    public static final class ItemExtensions implements IClientItemExtensions {
        private final TranscenClearerClientExtensions blockMotion = new TranscenClearerClientExtensions();
        private EndOfSrParasitesRenderer renderer;

        @Override
        public BlockEntityWithoutLevelRenderer getCustomRenderer() {
            if (this.renderer == null) {
                this.renderer = new EndOfSrParasitesRenderer();
            }
            return this.renderer;
        }

        @Override
        public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
            return this.blockMotion.getArmPose(entity, hand, stack);
        }

        @Override
        public boolean applyForgeHandTransform(
                PoseStack poseStack,
                LocalPlayer player,
                HumanoidArm arm,
                ItemStack itemInHand,
                float partialTick,
                float equipProcess,
                float swingProcess) {
            return this.blockMotion.applyForgeHandTransform(
                    poseStack, player, arm, itemInHand, partialTick, equipProcess, swingProcess);
        }
    }
}
