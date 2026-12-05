package com.example.transcenmod.util;

import com.example.transcenmod.TranscenMod;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.entity.EntityLookup;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.TransientEntitySectionManager;
import net.minecraft.world.level.entity.Visibility;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.entity.PartEntity;

import java.lang.reflect.Constructor;
import java.util.Set;
import java.util.UUID;

public final class CustomAddEntity
{

    public interface Insert
    {
        boolean transcen$add(Entity entity);
    }

    private CustomAddEntity() {}

    public static boolean add(ServerLevel level, Entity entity)
    {
        if (level == null || entity == null)
        {
            return false;
        }
        return rawAddServer(level, entity);
    }

    public static boolean addFromManager(PersistentEntitySectionManager<?> manager, Entity entity)
    {
        if (manager == null || entity == null)
        {
            return false;
        }
        Object levelObj = UnsafeContainerAccess.readObject(entity, Entity.class, "entity.level", "f_19853_", "level");
        if (levelObj instanceof ServerLevel serverLevel)
        {
            return rawAddServer(serverLevel, entity);
        }
        return rawAddManagerOnly(manager, null, entity);
    }

    public static boolean rawAddServer(ServerLevel level, Entity entity)
    {
        PersistentEntitySectionManager<Entity> manager = UnsafeContainerAccess.getServerEntityManager(level);
        if (manager == null)
        {
            return false;
        }
        return rawAddManagerOnly(manager, level, entity);
    }

    private static boolean rawAddManagerOnly(
            PersistentEntitySectionManager<?> manager, ServerLevel level, Entity entity)
    {
        boolean isProtected = EntityBans.isProtectedFromRemoval(entity);
        if (isProtected)
        {
            UnsafeContainerAccess.clearRemovalState(entity, level);
        }
        else if (UnsafeContainerAccess.readObject(entity, Entity.class, "entity.removalReason", "f_146795_", "removalReason") != null)
        {
            TranscenMod.LOGGER.info(
                    "[transcen-test] custom add rejected removalReason={} entity={}",
                    entity.getRemovalReason(), entity.getClass().getName());
            return false;
        }

        Set<UUID> knownUuids = UnsafeContainerAccess.getKnownUuids(manager);
        EntityLookup<Entity> visible = UnsafeContainerAccess.getVisibleEntityStorage(manager);
        EntitySectionStorage<Entity> sectionStorage = UnsafeContainerAccess.getServerSectionStorage(manager);
        if (knownUuids == null || visible == null || sectionStorage == null)
        {
            return false;
        }

        UUID uuid = UnsafeContainerAccess.getEntityUuid(entity);
        if (knownUuids.contains(uuid))
        {
            if (!isProtected)
            {
                TranscenMod.LOGGER.info(
                        "[transcen-test] custom add rejected duplicate uuid={} entity={}",
                        uuid, entity.getClass().getName());
                return false;
            }
        }
        else
        {
            knownUuids.add(uuid);
        }

        long sectionKey = sectionKey(entity);
        EntitySection<Entity> section = UnsafeContainerAccess.getOrCreateSectionDirect(
                sectionStorage, sectionKey, isProtected ? Visibility.TICKING : Visibility.HIDDEN);
        if (section == null)
        {
            return false;
        }
        UnsafeContainerAccess.addToSectionDirect(section, entity);

        @SuppressWarnings("unchecked")
        PersistentEntitySectionManager<Entity> typedManager = (PersistentEntitySectionManager<Entity>) manager;
        UnsafeContainerAccess.setLevelCallback(entity, new EntityCallback(typedManager, entity, sectionKey, section));

        Visibility status = isProtected
                ? Visibility.TICKING
                : effectiveStatus(entity, UnsafeContainerAccess.getSectionStatus(section));

        if (status.isAccessible())
        {
            UnsafeContainerAccess.addToLookupDirect(visible, entity, isProtected);
            if (level != null)
            {
                if (entity instanceof Mob mob)
                {
                    Set<Mob> nav = UnsafeContainerAccess.getNavigatingMobs(level);
                    if (nav != null)
                    {
                        nav.add(mob);
                    }
                }
                if (entity.isMultipartEntity())
                {
                    @SuppressWarnings("unchecked")
                    it.unimi.dsi.fastutil.ints.Int2ObjectMap<PartEntity<?>> parts =
                            (it.unimi.dsi.fastutil.ints.Int2ObjectMap<PartEntity<?>>) UnsafeContainerAccess.readObject(
                                    level, ServerLevel.class, "server.dragonParts", "f_143247_", "dragonParts");
                    if (parts != null)
                    {
                        for (PartEntity<?> part : entity.getParts())
                        {
                            parts.put(UnsafeContainerAccess.getEntityId(part), part);
                        }
                    }
                }
                UnsafeContainerAccess.ensureTrackedInChunkMap(level, entity);
            }
        }

        if (status.isTicking() && level != null)
        {
            EntityTickList tickList = UnsafeContainerAccess.getServerTickList(level);
            UnsafeContainerAccess.addToTickListDirect(tickList, entity);
        }

        if (isProtected)
        {
            UnsafeContainerAccess.clearRemovalState(entity, level);
        }
        entity.onAddedToWorld();
        TranscenMod.LOGGER.info(
                "[transcen-test] custom unsafe add success uuid={} entity={} unsafe={}",
                uuid, entity.getClass().getName(), UnsafeContainerAccess.isUnsafeActive());
        return true;
    }

    public static boolean ensurePresentServer(ServerLevel level, Entity entity)
    {
        if (level == null || entity == null || !EntityBans.isProtectedFromRemoval(entity))
        {
            return false;
        }
        PersistentEntitySectionManager<Entity> manager = UnsafeContainerAccess.getServerEntityManager(level);
        if (manager == null)
        {
            return false;
        }
        UnsafeContainerAccess.clearRemovalState(entity, level);

        Set<UUID> knownUuids = UnsafeContainerAccess.getKnownUuids(manager);
        EntityLookup<Entity> visible = UnsafeContainerAccess.getVisibleEntityStorage(manager);
        EntitySectionStorage<Entity> sectionStorage = UnsafeContainerAccess.getServerSectionStorage(manager);
        EntityTickList tickList = UnsafeContainerAccess.getServerTickList(level);
        if (knownUuids == null || visible == null || sectionStorage == null || tickList == null)
        {
            return false;
        }

        UUID uuid = UnsafeContainerAccess.getEntityUuid(entity);
        boolean repaired = false;
        if (!knownUuids.contains(uuid))
        {
            knownUuids.add(uuid);
            repaired = true;
        }

        long sectionKey = sectionKey(entity);
        EntitySection<Entity> section = UnsafeContainerAccess.getOrCreateSectionDirect(
                sectionStorage, sectionKey, Visibility.TICKING);
        if (section != null && !UnsafeContainerAccess.getSectionInstances(section).contains(entity))
        {
            UnsafeContainerAccess.addToSectionDirect(section, entity);
            repaired = true;
        }

        EntityInLevelCallback cb = UnsafeContainerAccess.getLevelCallback(entity);
        if (!(cb instanceof EntityCallback) && section != null)
        {
            UnsafeContainerAccess.setLevelCallback(entity, new EntityCallback(manager, entity, sectionKey, section));
            repaired = true;
        }

        if (!UnsafeContainerAccess.containsInLookup(visible, entity))
        {
            UnsafeContainerAccess.addToLookupDirect(visible, entity, true);
            repaired = true;
        }

        if (!UnsafeContainerAccess.containsInTickList(tickList, entity))
        {
            UnsafeContainerAccess.addToTickListDirect(tickList, entity);
            repaired = true;
        }

        if (entity instanceof Mob mob)
        {
            Set<Mob> nav = UnsafeContainerAccess.getNavigatingMobs(level);
            if (nav != null && !nav.contains(mob))
            {
                nav.add(mob);
                repaired = true;
            }
        }

        UnsafeContainerAccess.ensureTrackedInChunkMap(level, entity);
        return repaired;
    }

    public static boolean addClient(ClientLevel level, Entity entity)
    {
        if (level == null || entity == null)
        {
            return false;
        }
        TransientEntitySectionManager<Entity> manager = UnsafeContainerAccess.getClientEntityManager(level);
        if (manager == null)
        {
            return false;
        }
        boolean isProtected = EntityBans.isProtectedFromRemoval(entity);
        UnsafeContainerAccess.clearRemovalState(entity, level);

        EntityLookup<Entity> lookup = UnsafeContainerAccess.getClientEntityLookup(manager);
        EntitySectionStorage<Entity> sectionStorage = UnsafeContainerAccess.getClientSectionStorage(manager);
        if (lookup == null || sectionStorage == null)
        {
            return false;
        }

        UnsafeContainerAccess.addToLookupDirect(lookup, entity, isProtected);
        long sectionKey = sectionKey(entity);
        EntitySection<Entity> section = UnsafeContainerAccess.getOrCreateSectionDirect(
                sectionStorage, sectionKey, Visibility.TICKING);
        if (section != null)
        {
            UnsafeContainerAccess.addToSectionDirect(section, entity);
            installClientCallback(manager, entity, sectionKey, section);
        }

        EntityTickList tickList = UnsafeContainerAccess.getClientTickList(level);
        if (tickList != null && (isProtected || entity.isAlwaysTicking()
                || (section != null && UnsafeContainerAccess.getSectionStatus(section).isTicking())))
        {
            UnsafeContainerAccess.addToTickListDirect(tickList, entity);
        }

        entity.onAddedToWorld();
        return true;
    }

    private static void installClientCallback(
            TransientEntitySectionManager<Entity> manager,
            Entity entity,
            long sectionKey,
            EntitySection<Entity> section)
    {
        try
        {
            Class<?> cbClass = Class.forName(
                    "net.minecraft.world.level.entity.TransientEntitySectionManager$Callback",
                    false,
                    TransientEntitySectionManager.class.getClassLoader());
            for (Constructor<?> ctor : cbClass.getDeclaredConstructors())
            {
                if (ctor.getParameterCount() == 4)
                {
                    ctor.setAccessible(true);
                    Object cb = ctor.newInstance(manager, entity, sectionKey, section);
                    if (cb instanceof EntityInLevelCallback inLevelCb)
                    {
                        UnsafeContainerAccess.setLevelCallback(entity, inLevelCb);
                        return;
                    }
                }
            }
        }
        catch (ReflectiveOperationException ignored)
        {
        }
        UnsafeContainerAccess.setLevelCallback(entity, EntityInLevelCallback.NULL);
    }

    public static EntitySection<Entity> getOrCreateSection(
            PersistentEntitySectionManager<Entity> manager, long sectionKey)
    {
        EntitySectionStorage<Entity> storage = UnsafeContainerAccess.getServerSectionStorage(manager);
        return UnsafeContainerAccess.getOrCreateSectionDirect(storage, sectionKey, Visibility.TICKING);
    }

    public static void addToSection(EntitySection<Entity> section, Entity entity)
    {
        UnsafeContainerAccess.addToSectionDirect(section, entity);
    }

    public static boolean removeFromSection(EntitySection<Entity> section, Entity entity)
    {
        if (EntityBans.shouldBlockRemoval(entity))
        {
            return false;
        }
        return UnsafeContainerAccess.removeFromSectionDirect(section, entity);
    }

    public static void addToLookup(EntityLookup<Entity> lookup, Entity entity)
    {
        UnsafeContainerAccess.addToLookupDirect(lookup, entity, EntityBans.isProtectedFromRemoval(entity));
    }

    public static void removeFromLookup(EntityLookup<Entity> lookup, Entity entity)
    {
        if (EntityBans.shouldBlockRemoval(entity))
        {
            return;
        }
        UnsafeContainerAccess.removeFromLookupDirect(lookup, entity);
    }

    public static Visibility effectiveStatus(Entity entity, Visibility sectionStatus)
    {
        return entity.isAlwaysTicking() ? Visibility.TICKING : sectionStatus;
    }

    public static long sectionKey(Entity entity)
    {
        Vec3 pos = UnsafeContainerAccess.getEntityPosition(entity);
        int x = (int) Math.floor(pos.x) >> 4;
        int y = (int) Math.floor(pos.y) >> 4;
        int z = (int) Math.floor(pos.z) >> 4;
        return ((long) x & 0x3FFFFFL) << 42
                | ((long) y & 0xFFFFFL)
                | ((long) z & 0x3FFFFFL) << 20;
    }

    public static long chunkKey(long sectionKey)
    {
        int chunkX = (int) (sectionKey << 0 >> 42);
        int chunkZ = (int) (sectionKey << 22 >> 42);
        return ((long) chunkX & 0xFFFFFFFFL) | (((long) chunkZ & 0xFFFFFFFFL) << 32);
    }
}
