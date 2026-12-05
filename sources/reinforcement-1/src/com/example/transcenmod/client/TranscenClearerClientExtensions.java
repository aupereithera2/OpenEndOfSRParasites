package com.example.transcenmod.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import org.joml.Quaternionf;

public final class TranscenClearerClientExtensions implements IClientItemExtensions {
    private LocalPlayer animationPlayer;
    private GuardMotion rightMotion = new GuardMotion();
    private GuardMotion leftMotion = new GuardMotion();

    @Override
    public HumanoidModel.ArmPose getArmPose(LivingEntity entity, InteractionHand hand, ItemStack stack) {
        if (!entity.m_6117_() || entity.m_7655_() != hand) {
            return null;
        }
        return entity.m_21252_() >= 0 ? HumanoidModel.ArmPose.BLOCK : HumanoidModel.ArmPose.ITEM;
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
        if (this.animationPlayer != player) {
            this.animationPlayer = player;
            this.rightMotion = new GuardMotion();
            this.leftMotion = new GuardMotion();
        }
        boolean usingThis = player.m_6117_() && player.m_21211_() == itemInHand;
        boolean blocking = usingThis && player.m_21252_() >= 0;
        GuardMotion motion = arm == HumanoidArm.RIGHT ? this.rightMotion : this.leftMotion;
        float guard = motion.update((double) player.f_19797_ + (double) partialTick, blocking);
        if (!blocking && guard <= 0.001F) {
            return false;
        }

        int side = arm == HumanoidArm.RIGHT ? 1 : -1;
        float swing = usingThis ? 0.0F : swingProcess * (1.0F - guard);
        float swingSin = Mth.m_14031_(Mth.m_14116_(swing) * (float) Math.PI);

        poseStack.m_252880_(
                (float) side * -0.4F * swingSin,
                0.2F * Mth.m_14031_(Mth.m_14116_(swing) * (float) Math.PI * 2.0F),
                -0.2F * Mth.m_14031_(swing * (float) Math.PI));

        float arc = 0.16F * Mth.m_14031_(guard * (float) Math.PI);
        poseStack.m_252880_(0.0F, 0.3F * guard + arc, -0.15F * guard);

        float lowered = equipProcess + (1.0F - equipProcess) * guard;
        poseStack.m_252880_((float) side * 0.56F, -0.52F - lowered * 0.6F, -0.72F);
        Quaternionf targetRot = new Quaternionf().rotationXYZ(4.6F, (float) side * 0.26000002F, (float) side * -4.9199996F);
        poseStack.m_252781_(new Quaternionf().slerp(targetRot, guard));
        double shiftX = side > 0 ? -0.2599999994039536D : 0.15999999940395354D;
        poseStack.m_85837_(shiftX * (double) guard, 0.23000000059604647D * (double) guard, 0.6000000238418579D * (double) guard);

        poseStack.m_252781_(Axis.f_252436_.m_252977_((float) side * (45.0F - 20.0F * Mth.m_14031_(swing * swing * (float) Math.PI))));
        poseStack.m_252781_(Axis.f_252403_.m_252977_((float) side * swingSin * -20.0F));
        poseStack.m_252781_(Axis.f_252529_.m_252977_(swingSin * -80.0F));
        poseStack.m_252781_(Axis.f_252436_.m_252977_((float) (side * -45)));
        return true;
    }

    private static final class GuardMotion {
        private double lastTime = Double.NaN;
        private double amount;

        float update(double time, boolean blocking) {
            if (Double.isNaN(this.lastTime) || time < this.lastTime || time - this.lastTime > 10.0D) {
                this.amount = 0.0D;
                this.lastTime = time;
            }
            double dt = time - this.lastTime;
            this.lastTime = time;
            double target = blocking ? 1.0D : 0.0D;
            this.amount = target + (this.amount - target) * Math.exp(-dt / (blocking ? 1.4D : 1.8D));
            if (!blocking && this.amount < 0.001D) {
                this.amount = 0.0D;
            }
            return (float) this.amount;
        }
    }
}
