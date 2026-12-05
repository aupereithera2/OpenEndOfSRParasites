package com.example.transcenmod.item;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

public class DeathItem extends Item {
    public DeathItem(Item.Properties properties) {
        super(properties);
    }

    @Override
    public void m_6883_(ItemStack stack, Level level, Entity entity, int slotId, boolean isSelected) {
        if (!level.f_46443_ && entity instanceof ServerPlayer player) {
            TranscenItemEffects.triggerDeathItem(player, stack);
        }
    }
}
