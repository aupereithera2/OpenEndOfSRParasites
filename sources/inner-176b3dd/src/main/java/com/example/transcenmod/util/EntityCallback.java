package com.example.transcenmod.util;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.Visibility;
import net.minecraftforge.common.ForgeHooks;

public final class EntityCallback implements EntityInLevelCallback
{

    private final PersistentEntitySectionManager<Entity> manager;
    private final Entity entity;
    private long currentSectionKey;
    private EntitySection<Entity> currentSection;

    public EntityCallback(PersistentEntitySectionManager<Entity> manager, Entity entity,
            long currentSectionKey, EntitySection<Entity> currentSection)
    {
        this.manager = manager;
        this.entity = entity;
        this.currentSectionKey = currentSectionKey;
        this.currentSection = currentSection;
    }

    @Override
    public void onMove()
    {
        long sectionKey = CustomAddEntity.sectionKey(this.entity);
        if (sectionKey == this.currentSectionKey)
        {
            return;
        }
        Visibility oldStatus = UnsafeContainerAccess.getSectionStatus(this.currentSection);
        if (!UnsafeContainerAccess.removeFromSectionDirect(this.currentSection, this.entity))
        {
            com.example.transcenmod.TranscenMod.LOGGER.warn(
                    "Entity {} wasn't found in section {} (moving to {})",
                    this.entity, this.currentSectionKey, sectionKey);
        }
        this.manager.removeSectionIfEmpty(this.currentSectionKey, this.currentSection);
        EntitySection<Entity> section = CustomAddEntity.getOrCreateSection(this.manager, sectionKey);
        CustomAddEntity.addToSection(section, this.entity);
        long oldSectionKey = this.currentSectionKey;
        this.currentSection = section;
        this.currentSectionKey = sectionKey;
        updateStatus(oldStatus, UnsafeContainerAccess.getSectionStatus(section));
        ForgeHooks.onEntityEnterSection(this.entity, oldSectionKey, sectionKey);
    }

    @Override
    public void onRemove(Entity.RemovalReason reason)
    {
        if (EntityBans.shouldBlockRemoval(this.entity))
        {
            return;
        }
        if (!CustomAddEntity.removeFromSection(this.currentSection, this.entity))
        {
            com.example.transcenmod.TranscenMod.LOGGER.warn(
                    "Entity {} wasn't found in section {} (destroying due to {})",
                    this.entity, this.currentSectionKey, reason);
        }
        Visibility status = CustomAddEntity.effectiveStatus(this.entity,
                this.currentSection.chunkStatus);
        if (status.isTicking())
        {
            this.manager.callbacks.onTickingEnd(this.entity);
        }
        if (status.isAccessible())
        {
            this.manager.callbacks.onTrackingEnd(this.entity);
            CustomAddEntity.removeFromLookup(this.manager.visibleEntityStorage, this.entity);
        }
        if (reason.shouldDestroy())
        {
            this.manager.callbacks.onDestroyed(this.entity);
        }
        this.manager.knownUuids.remove(this.entity.uuid);
        this.entity.setLevelCallback(net.minecraft.world.level.entity.EntityInLevelCallback.NULL);
        this.manager.removeSectionIfEmpty(this.currentSectionKey, this.currentSection);
    }

    private void updateStatus(Visibility oldStatus, Visibility newStatus)
    {
        Visibility oldEffective = CustomAddEntity.effectiveStatus(this.entity, oldStatus);
        Visibility newEffective = EntityBans.shouldBlockRemoval(this.entity)
                ? Visibility.TICKING
                : CustomAddEntity.effectiveStatus(this.entity, newStatus);
        if (oldEffective == newEffective)
        {
            if (newEffective.isAccessible())
            {
                this.manager.callbacks.onSectionChange(this.entity);
            }
            return;
        }
        boolean oldAccessible = oldEffective.isAccessible();
        boolean newAccessible = newEffective.isAccessible();
        if (oldAccessible && !newAccessible)
        {
            this.manager.callbacks.onTrackingEnd(this.entity);
            CustomAddEntity.removeFromLookup(this.manager.visibleEntityStorage, this.entity);
        }
        else if (!oldAccessible && newAccessible)
        {
            CustomAddEntity.addToLookup(this.manager.visibleEntityStorage, this.entity);
            this.manager.callbacks.onTrackingStart(this.entity);
        }
        boolean oldTicking = oldEffective.isTicking();
        boolean newTicking = newEffective.isTicking();
        if (oldTicking && !newTicking)
        {
            this.manager.callbacks.onTickingEnd(this.entity);
        }
        else if (!oldTicking && newTicking)
        {
            this.manager.callbacks.onTickingStart(this.entity);
        }
        if (newAccessible)
        {
            this.manager.callbacks.onSectionChange(this.entity);
        }
    }
}
