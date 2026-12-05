package com.example.transcenmod.item;

import java.util.function.Consumer;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.UseAnim;
import net.minecraft.world.level.Level;
import net.minecraftforge.client.extensions.common.IClientItemExtensions;
import net.minecraftforge.common.ToolAction;
import net.minecraftforge.common.ToolActions;
import net.minecraftforge.common.extensions.IForgeItem;

public class EndOfSrParasitesItem extends Item implements IForgeItem {
    public EndOfSrParasitesItem(Item.Properties properties) {
        super(properties);
    }

    @Override
    public Component m_7626_(ItemStack stack) {
        return EndOfSrParasitesName.buildDynamicNameComponent();
    }

    @Override
    public Component m_41466_() {
        return EndOfSrParasitesName.buildDynamicNameComponent();
    }

    @Override
    public boolean m_5812_(ItemStack stack) {

        return false;
    }

    @Override
    public UseAnim m_6164_(ItemStack stack) {
        return UseAnim.BLOCK;
    }

    @Override
    public int m_8105_(ItemStack stack) {
        return 72000;
    }

    @Override
    public boolean canPerformAction(ItemStack stack, ToolAction toolAction) {
        return ToolActions.DEFAULT_SHIELD_ACTIONS.contains(toolAction) || super.canPerformAction(stack, toolAction);
    }

    @Override
    public InteractionResultHolder<ItemStack> m_7203_(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.m_21120_(hand);
        player.m_6672_(hand);
        if (!level.f_46443_ && player instanceof ServerPlayer serverPlayer) {
            TranscenItemEffects.executeSrParasitesRightClick(serverPlayer);
        }
        return InteractionResultHolder.m_19096_(stack);
    }

    @Override
    public void m_6883_(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        if (entity instanceof Player player) {
            SrParasitesDefense.healPlayer(player, level != null && level.f_46443_);
        }
    }

    @Override
    public boolean onLeftClickEntity(ItemStack stack, Player player, Entity entity) {
        if (player instanceof ServerPlayer serverPlayer) {
            TranscenItemEffects.executeSrParasitesLeftClick(serverPlayer);
        }
        return true;
    }

    @Override
    public void initializeClient(Consumer<IClientItemExtensions> consumer) {
        consumer.accept(new com.example.transcenmod.client.EndOfSrParasitesClient.ItemExtensions());
    }
}
