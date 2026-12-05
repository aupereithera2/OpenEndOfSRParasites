package com.example.transcenmod.mixin;

import com.example.transcenmod.util.CustomAddEntity;
import com.example.transcenmod.util.EntityCallback;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.Visibility;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

@Mixin(PersistentEntitySectionManager.class)
public abstract class PersistentEntitySectionManagerMixin implements CustomAddEntity.Insert
{

    @Unique
    @Override
    public boolean transcen$add(Entity entity)
    {
        return CustomAddEntity.addFromManager(
                (PersistentEntitySectionManager<?>) (Object) this, entity);
    }
}
