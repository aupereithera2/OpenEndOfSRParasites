package com.example.transcenmod.util;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerPlayerConnection;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.TransientEntitySectionManager;
import net.minecraft.world.level.entity.Visibility;
import net.minecraft.world.level.gameevent.DynamicGameEventListener;
import net.minecraftforge.common.capabilities.CapabilityDispatcher;
import net.minecraftforge.entity.PartEntity;

import java.util.List;
import java.util.Map;

public final class CustomEntityRemover
{

    private CustomEntityRemover() {}

    public static void removeEntity(Entity entity)
    {
        RemovalContext.enter();
        try
        {
        entity.removalReason = Entity.RemovalReason.KILLED;
        entity.stopRiding();
        entity.getPassengers().forEach(Entity::stopRiding);
        if (entity.level().isClientSide)
        {
            ClientLevel clientLevel = (ClientLevel) entity.level();
            TransientEntitySectionManager<Entity> manager = clientLevel.entityStorage;
            long currentSectionKey = CustomAddEntity.sectionKey(entity);
            EntitySection<Entity> currentSection = manager.sectionStorage.getSection(currentSectionKey);
            if (currentSection != null)
            {
                removeFromSection(currentSection, entity);
                Visibility visibility = currentSection.chunkStatus;
                if (visibility.isTicking() || entity.isAlwaysTicking())
                {
                    clientLevel.tickingEntities.ensureActiveIsNotIterated();
                    clientLevel.tickingEntities.active.remove(entity.getId());
                }
            }
            entity.unRide();
            clientLevel.players.remove(entity);
            entity.isAddedToWorld = false;
            if (entity.isMultipartEntity())
            {
                for (PartEntity<?> part : entity.getParts())
                {
                    clientLevel.partEntities.remove(part.getId());
                }
            }
            manager.entityStorage.byUuid.remove(entity.getUUID());
            manager.entityStorage.byId.remove(entity.getId());
            entity.levelCallback = EntityInLevelCallback.NULL;
            if (currentSection != null && currentSection.isEmpty())
            {
                manager.sectionStorage.sections.remove(currentSectionKey);
                manager.sectionStorage.sectionIds.remove(currentSectionKey);
            }
        }
        else
        {
            ServerLevel serverLevel = (ServerLevel) entity.level();
            PersistentEntitySectionManager<Entity> manager = serverLevel.entityManager;
            long currentSectionKey = CustomAddEntity.sectionKey(entity);
            EntitySection<Entity> currentSection = manager.sectionStorage.getSection(currentSectionKey);
            if (currentSection != null)
            {
                removeFromSection(currentSection, entity);
                Visibility visibility = entity.isAlwaysTicking()
                        ? Visibility.TICKING : currentSection.chunkStatus;
                if (visibility.isTicking())
                {
                    serverLevel.entityTickList.ensureActiveIsNotIterated();
                    serverLevel.entityTickList.active.remove(entity.getId());
                }
            }
            if (entity instanceof ServerPlayer)
            {
                ServerPlayer serverplayer = (ServerPlayer) entity;
                serverLevel.getChunkSource().chunkMap.updatePlayerStatus(serverplayer, false);
                for (ChunkMap.TrackedEntity chunkmap$trackedentity
                        : serverLevel.getChunkSource().chunkMap.entityMap.values())
                {
                    if (chunkmap$trackedentity.seenBy.remove(serverplayer.connection))
                    {
                        entity.stopSeenByPlayer(serverplayer);
                    }
                }
            }
            ChunkMap.TrackedEntity chunkmap$trackedentity1 =
                    serverLevel.getChunkSource().chunkMap.entityMap.remove(entity.getId());
            if (chunkmap$trackedentity1 != null)
            {
                for (ServerPlayerConnection serverplayerconnection : chunkmap$trackedentity1.seenBy)
                {
                    entity.stopSeenByPlayer(serverplayerconnection.getPlayer());
                }
            }
            if (entity instanceof ServerPlayer)
            {
                ServerPlayer serverplayer = (ServerPlayer) entity;
                serverLevel.players.remove(serverplayer);
                serverLevel.updateSleepingPlayerList();
            }
            if (entity instanceof Mob)
            {
                Mob mob = (Mob) entity;
                serverLevel.navigatingMobs.remove(mob);
            }
            if (entity.isMultipartEntity())
            {
                for (PartEntity<?> enderdragonpart : entity.getParts())
                {
                    serverLevel.dragonParts.remove(enderdragonpart.getId());
                }
            }
            entity.updateDynamicGameEventListener(DynamicGameEventListener::remove);
            entity.isAddedToWorld = false;

            manager.visibleEntityStorage.byUuid.remove(entity.uuid);
            manager.visibleEntityStorage.byId.remove(entity.id);
            serverLevel.getScoreboard().entityRemoved(entity);
            manager.knownUuids.remove(entity.getUUID());
            entity.levelCallback = EntityInLevelCallback.NULL;
            if (currentSection != null && currentSection.isEmpty())
            {
                manager.sectionStorage.sections.remove(currentSectionKey);
                manager.sectionStorage.sectionIds.remove(currentSectionKey);
            }
        }
        entity.valid = false;
        CapabilityDispatcher disp = entity.capabilities;
        if (disp != null)
        {
            disp.listeners.forEach(Runnable::run);
        }
        if (entity instanceof LivingEntity)
        {
            LivingEntity living = (LivingEntity) entity;
            living.brain.clearMemories();
        }
        }
        finally
        {
            RemovalContext.exit();
        }
    }

    private static void removeFromSection(EntitySection<Entity> section, Entity entity)
    {
        UnsafeContainerAccess.removeFromSectionDirect(section, entity);
    }
}
