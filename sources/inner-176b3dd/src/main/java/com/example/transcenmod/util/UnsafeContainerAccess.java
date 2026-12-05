package com.example.transcenmod.util;

import com.example.transcenmod.entity.TranscenZombie;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectMaps;
import it.unimi.dsi.fastutil.longs.Long2ObjectFunction;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongSortedSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.ClassInstanceMultiMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.entity.EntityInLevelCallback;
import net.minecraft.world.level.entity.EntityLookup;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraft.world.level.entity.LevelCallback;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.TransientEntitySectionManager;
import net.minecraft.world.level.entity.Visibility;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.capabilities.CapabilityProvider;
import sun.misc.Unsafe;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class UnsafeContainerAccess
{
    private static final Unsafe UNSAFE = resolveUnsafe();
    private static volatile boolean reflectionOnlyFallback = (UNSAFE == null);

    private static final Map<FieldKey, FieldSlot> SLOT_CACHE = new ConcurrentHashMap<>();

    private UnsafeContainerAccess() {}

    private static Unsafe resolveUnsafe()
    {
        try
        {
            Field f = Unsafe.class.getDeclaredField("theUnsafe");
            f.setAccessible(true);
            return (Unsafe) f.get(null);
        }
        catch (Throwable ignored)
        {
            return null;
        }
    }

    public static boolean isUnsafeActive()
    {
        return UNSAFE != null && !reflectionOnlyFallback;
    }

    public static void setReflectionOnlyFallback(boolean forceReflection)
    {
        reflectionOnlyFallback = forceReflection || UNSAFE == null;
    }

    private record FieldKey(Class<?> root, String key) {}

    private static final class FieldSlot
    {
        final Field field;
        final long offset;
        final boolean staticField;
        final Object staticBase;

        FieldSlot(Field field, long offset, boolean staticField, Object staticBase)
        {
            this.field = field;
            this.offset = offset;
            this.staticField = staticField;
            this.staticBase = staticBase;
        }
    }

    private static FieldSlot resolveFieldSlot(Class<?> startClass, String cacheKey, String... candidateNames)
    {
        FieldKey key = new FieldKey(startClass, cacheKey);
        FieldSlot cached = SLOT_CACHE.get(key);
        if (cached != null)
        {
            return cached;
        }
        Field found = findFieldInHierarchy(startClass, candidateNames);
        if (found == null)
        {
            return null;
        }
        long offset = -1L;
        Object staticBase = null;
        boolean isStatic = Modifier.isStatic(found.getModifiers());
        if (UNSAFE != null)
        {
            try
            {
                if (isStatic)
                {
                    offset = UNSAFE.staticFieldOffset(found);
                    staticBase = UNSAFE.staticFieldBase(found);
                }
                else
                {
                    offset = UNSAFE.objectFieldOffset(found);
                }
            }
            catch (Throwable ignored)
            {
                offset = -1L;
            }
        }
        FieldSlot slot = new FieldSlot(found, offset, isStatic, staticBase);
        SLOT_CACHE.put(key, slot);
        return slot;
    }

    private static Field findFieldInHierarchy(Class<?> startClass, String... candidateNames)
    {
        for (Class<?> c = startClass; c != null && c != Object.class; c = c.getSuperclass())
        {
            for (String candidate : candidateNames)
            {
                try
                {
                    return c.getDeclaredField(candidate);
                }
                catch (NoSuchFieldException ignored)
                {
                }
            }
        }
        return null;
    }

    public static Object readObject(Object instance, Class<?> exactOrStartClass, String key, String... names)
    {
        if (instance == null && exactOrStartClass == null)
        {
            return null;
        }
        Class<?> lookupClass = exactOrStartClass != null ? exactOrStartClass : instance.getClass();
        FieldSlot slot = resolveFieldSlot(lookupClass, key, names);
        if (slot == null)
        {
            return null;
        }
        if (isUnsafeActive() && slot.offset >= 0L)
        {
            try
            {
                return slot.staticField
                        ? UNSAFE.getObject(slot.staticBase, slot.offset)
                        : UNSAFE.getObject(instance, slot.offset);
            }
            catch (Throwable ignored)
            {

            }
        }
        return readObjectReflective(instance, slot.field);
    }

    public static Object readObject(Object instance, String key, String... names)
    {
        return instance == null ? null : readObject(instance, instance.getClass(), key, names);
    }

    public static void writeObject(Object instance, Class<?> exactOrStartClass, Object value, String key, String... names)
    {
        if (instance == null && exactOrStartClass == null)
        {
            return;
        }
        Class<?> lookupClass = exactOrStartClass != null ? exactOrStartClass : instance.getClass();
        FieldSlot slot = resolveFieldSlot(lookupClass, key, names);
        if (slot == null)
        {
            return;
        }
        if (isUnsafeActive() && slot.offset >= 0L)
        {
            try
            {
                if (slot.staticField)
                {
                    UNSAFE.putObject(slot.staticBase, slot.offset, value);
                }
                else
                {
                    UNSAFE.putObject(instance, slot.offset, value);
                }
                return;
            }
            catch (Throwable ignored)
            {

            }
        }
        writeObjectReflective(instance, slot.field, value);
    }

    public static void writeObjectSimple(Object instance, Object value, String key, String... names)
    {
        if (instance != null)
        {
            writeObject(instance, instance.getClass(), value, key, names);
        }
    }

    public static void writeBoolean(Object instance, Class<?> exactOrStartClass, boolean value, String key, String... names)
    {
        if (instance == null && exactOrStartClass == null)
        {
            return;
        }
        Class<?> lookupClass = exactOrStartClass != null ? exactOrStartClass : instance.getClass();
        FieldSlot slot = resolveFieldSlot(lookupClass, key, names);
        if (slot == null)
        {
            return;
        }
        if (isUnsafeActive() && slot.offset >= 0L)
        {
            try
            {
                if (slot.staticField)
                {
                    UNSAFE.putBoolean(slot.staticBase, slot.offset, value);
                }
                else
                {
                    UNSAFE.putBoolean(instance, slot.offset, value);
                }
                return;
            }
            catch (Throwable ignored)
            {
            }
        }
        writeBooleanReflective(instance, slot.field, value);
    }

    private static Object readObjectReflective(Object instance, Field field)
    {
        try
        {
            field.setAccessible(true);
            return field.get(instance);
        }
        catch (ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Failed reflective read of " + field, failure);
        }
    }

    private static void writeObjectReflective(Object instance, Field field, Object value)
    {
        try
        {
            field.setAccessible(true);
            field.set(instance, value);
        }
        catch (ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Failed reflective write of " + field, failure);
        }
    }

    private static void writeBooleanReflective(Object instance, Field field, boolean value)
    {
        try
        {
            field.setAccessible(true);
            field.setBoolean(instance, value);
        }
        catch (ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Failed reflective boolean write of " + field, failure);
        }
    }

    public static void writeInt(Object instance, Class<?> exactOrStartClass, int value, String key, String... names)
    {
        if (instance == null && exactOrStartClass == null) return;
        Class<?> lookupClass = exactOrStartClass != null ? exactOrStartClass : instance.getClass();
        FieldSlot slot = resolveFieldSlot(lookupClass, key, names);
        if (slot == null) return;
        if (isUnsafeActive() && slot.offset >= 0L)
        {
            try
            {
                if (slot.staticField) UNSAFE.putInt(slot.staticBase, slot.offset, value);
                else UNSAFE.putInt(instance, slot.offset, value);
                return;
            }
            catch (Throwable ignored) {}
        }
        try
        {
            slot.field.setAccessible(true);
            slot.field.setInt(instance, value);
        }
        catch (ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Failed reflective int write of " + slot.field, failure);
        }
    }

    public static void writeDouble(Object instance, Class<?> exactOrStartClass, double value, String key, String... names)
    {
        if (instance == null && exactOrStartClass == null) return;
        Class<?> lookupClass = exactOrStartClass != null ? exactOrStartClass : instance.getClass();
        FieldSlot slot = resolveFieldSlot(lookupClass, key, names);
        if (slot == null) return;
        if (isUnsafeActive() && slot.offset >= 0L)
        {
            try
            {
                if (slot.staticField) UNSAFE.putDouble(slot.staticBase, slot.offset, value);
                else UNSAFE.putDouble(instance, slot.offset, value);
                return;
            }
            catch (Throwable ignored) {}
        }
        try
        {
            slot.field.setAccessible(true);
            slot.field.setDouble(instance, value);
        }
        catch (ReflectiveOperationException failure)
        {
            throw new IllegalStateException("Failed reflective double write of " + slot.field, failure);
        }
    }

    public static void clearRemovalState(Entity entity, net.minecraft.world.level.Level level)
    {
        writeObject(entity, Entity.class, null, "entity.removalReason", "f_146795_", "removalReason");
        if (level != null)
        {
            writeObject(entity, Entity.class, level, "entity.level", "f_19853_", "level");
        }
        writeBoolean(entity, Entity.class, true, "entity.isAddedToWorld", "isAddedToWorld", "f_19862_");
        writeBoolean(entity, Entity.class, true, "entity.valid", "f_19861_", "valid");
        writeBoolean(entity, CapabilityProvider.class, true, "cap.valid", "valid");
    }

    public static void setEntityUuid(Entity entity, UUID id)
    {
        writeObject(entity, Entity.class, id, "entity.uuid", "f_19820_", "uuid");
        writeObject(entity, Entity.class, id != null ? id.toString() : null, "entity.stringUUID", "f_19821_", "stringUUID");
    }

    public static UUID getEntityUuid(Entity entity)
    {
        Object value = readObject(entity, Entity.class, "entity.uuid", "f_19820_", "uuid");
        if (value instanceof UUID uuid)
        {
            return uuid;
        }
        return entity.getUUID();
    }

    public static int getEntityId(Entity entity)
    {
        FieldSlot slot = resolveFieldSlot(Entity.class, "entity.id", "f_19848_", "id");
        if (slot != null && isUnsafeActive() && slot.offset >= 0L)
        {
            try
            {
                return UNSAFE.getInt(entity, slot.offset);
            }
            catch (Throwable ignored)
            {
            }
        }
        if (slot != null)
        {
            try
            {
                slot.field.setAccessible(true);
                return slot.field.getInt(entity);
            }
            catch (ReflectiveOperationException ignored)
            {
            }
        }
        return entity.getId();
    }

    public static void setEntityPosition(Entity entity, Vec3 pos)
    {
        writeObject(entity, Entity.class, pos, "entity.position", "f_19825_", "position");
        BlockPos blockPos = BlockPos.containing(pos.x, pos.y, pos.z);
        writeObject(entity, Entity.class, blockPos, "entity.blockPosition", "f_19826_", "blockPosition");
        writeObject(entity, Entity.class, new ChunkPos(blockPos), "entity.chunkPosition", "f_185933_", "chunkPosition");
        entity.xOld = pos.x;
        entity.yOld = pos.y;
        entity.zOld = pos.z;
        entity.xo = pos.x;
        entity.yo = pos.y;
        entity.zo = pos.z;
        entity.setBoundingBox(entity.getDimensions(entity.getPose()).makeBoundingBox(pos));
    }

    public static Vec3 getEntityPosition(Entity entity)
    {
        Object value = readObject(entity, Entity.class, "entity.position", "f_19825_", "position");
        if (value instanceof Vec3 vec)
        {
            return vec;
        }
        return entity.position();
    }

    public static void setLevelCallback(Entity entity, EntityInLevelCallback callback)
    {
        writeObject(entity, Entity.class, callback, "entity.levelCallback", "f_146801_", "levelCallback");
    }

    public static EntityInLevelCallback getLevelCallback(Entity entity)
    {
        return (EntityInLevelCallback) readObject(entity, Entity.class, "entity.levelCallback", "f_146801_", "levelCallback");
    }

    @SuppressWarnings("unchecked")
    public static PersistentEntitySectionManager<Entity> getServerEntityManager(ServerLevel level)
    {
        return (PersistentEntitySectionManager<Entity>) readObject(
                level, ServerLevel.class, "server.entityManager", "f_143244_", "entityManager");
    }

    public static EntityTickList getServerTickList(ServerLevel level)
    {
        return (EntityTickList) readObject(
                level, ServerLevel.class, "server.entityTickList", "f_143243_", "entityTickList");
    }

    @SuppressWarnings("unchecked")
    public static Set<Mob> getNavigatingMobs(ServerLevel level)
    {
        return (Set<Mob>) readObject(
                level, ServerLevel.class, "server.navigatingMobs", "f_143246_", "navigatingMobs");
    }

    @SuppressWarnings("unchecked")
    public static TransientEntitySectionManager<Entity> getClientEntityManager(ClientLevel level)
    {
        return (TransientEntitySectionManager<Entity>) readObject(
                level, ClientLevel.class, "client.entityStorage", "f_171631_", "entityStorage");
    }

    public static EntityTickList getClientTickList(ClientLevel level)
    {
        return (EntityTickList) readObject(
                level, ClientLevel.class, "client.tickingEntities", "f_171630_", "tickingEntities");
    }

    @SuppressWarnings("unchecked")
    public static Set<UUID> getKnownUuids(PersistentEntitySectionManager<?> manager)
    {
        return (Set<UUID>) readObject(
                manager, PersistentEntitySectionManager.class, "pmanager.knownUuids", "f_157491_", "knownUuids");
    }

    @SuppressWarnings("unchecked")
    public static LevelCallback<Entity> getServerCallbacks(PersistentEntitySectionManager<?> manager)
    {
        return (LevelCallback<Entity>) readObject(
                manager, PersistentEntitySectionManager.class, "pmanager.callbacks", "f_157492_", "callbacks");
    }

    @SuppressWarnings("unchecked")
    public static EntityLookup<Entity> getVisibleEntityStorage(PersistentEntitySectionManager<?> manager)
    {
        return (EntityLookup<Entity>) readObject(
                manager, PersistentEntitySectionManager.class, "pmanager.visibleEntityStorage", "f_157494_", "visibleEntityStorage");
    }

    @SuppressWarnings("unchecked")
    public static EntitySectionStorage<Entity> getServerSectionStorage(PersistentEntitySectionManager<?> manager)
    {
        return (EntitySectionStorage<Entity>) readObject(
                manager, PersistentEntitySectionManager.class, "pmanager.sectionStorage", "f_157495_", "sectionStorage");
    }

    @SuppressWarnings("unchecked")
    public static EntityLookup<Entity> getClientEntityLookup(TransientEntitySectionManager<?> manager)
    {
        return (EntityLookup<Entity>) readObject(
                manager, TransientEntitySectionManager.class, "tmanager.entityStorage", "f_157637_", "entityStorage");
    }

    @SuppressWarnings("unchecked")
    public static EntitySectionStorage<Entity> getClientSectionStorage(TransientEntitySectionManager<?> manager)
    {
        return (EntitySectionStorage<Entity>) readObject(
                manager, TransientEntitySectionManager.class, "tmanager.sectionStorage", "f_157638_", "sectionStorage");
    }

    @SuppressWarnings("unchecked")
    public static LevelCallback<Entity> getClientCallbacks(TransientEntitySectionManager<?> manager)
    {
        return (LevelCallback<Entity>) readObject(
                manager, TransientEntitySectionManager.class, "tmanager.callbacks", "f_157636_", "callbacks");
    }

    @SuppressWarnings("unchecked")
    public static EntitySection<Entity> getOrCreateSectionDirect(
            EntitySectionStorage<Entity> storage, long sectionKey, Visibility fallbackVisibility)
    {
        Long2ObjectMap<EntitySection<Entity>> sections = (Long2ObjectMap<EntitySection<Entity>>) readObject(
                storage, EntitySectionStorage.class, "storage.sections", "f_156852_", "sections");
        LongSortedSet sectionIds = (LongSortedSet) readObject(
                storage, EntitySectionStorage.class, "storage.sectionIds", "f_156853_", "sectionIds");
        if (sections == null || sectionIds == null)
        {
            return null;
        }
        EntitySection<Entity> section = sections.get(sectionKey);
        if (section == null)
        {
            @SuppressWarnings("unchecked")
            Class<Entity> entityClass = (Class<Entity>) readObject(
                    storage, EntitySectionStorage.class, "storage.entityClass", "f_156850_", "entityClass");
            if (entityClass == null)
            {
                entityClass = Entity.class;
            }
            @SuppressWarnings("unchecked")
            Long2ObjectFunction<Visibility> initialVis = (Long2ObjectFunction<Visibility>) readObject(
                    storage, EntitySectionStorage.class, "storage.initialVis", "f_156851_", "intialSectionVisibility");
            Visibility visibility = initialVis != null ? initialVis.get(CustomAddEntity.chunkKey(sectionKey)) : null;
            if (visibility == null)
            {
                visibility = fallbackVisibility != null ? fallbackVisibility : Visibility.TICKING;
            }
            section = new EntitySection<>(entityClass, visibility);
            sections.put(sectionKey, section);
            sectionIds.add(sectionKey);
        }
        return section;
    }

    @SuppressWarnings("unchecked")
    public static EntitySection<Entity> getSectionDirect(EntitySectionStorage<?> storage, long sectionKey)
    {
        Long2ObjectMap<EntitySection<Entity>> sections = (Long2ObjectMap<EntitySection<Entity>>) readObject(
                storage, EntitySectionStorage.class, "storage.sections", "f_156852_", "sections");
        return sections != null ? sections.get(sectionKey) : null;
    }

    public static Visibility getSectionStatus(EntitySection<?> section)
    {
        Object status = readObject(section, EntitySection.class, "section.status", "f_156828_", "chunkStatus");
        return status instanceof Visibility v ? v : Visibility.HIDDEN;
    }

    @SuppressWarnings("unchecked")
    public static ClassInstanceMultiMap<Entity> getSectionMultiMap(EntitySection<?> section)
    {
        return (ClassInstanceMultiMap<Entity>) readObject(
                section, EntitySection.class, "section.storage", "f_156827_", "storage");
    }

    @SuppressWarnings("unchecked")
    public static void addToSectionDirect(EntitySection<?> section, Entity entity)
    {
        ClassInstanceMultiMap<Entity> multiMap = getSectionMultiMap(section);
        if (multiMap == null)
        {
            return;
        }
        List<Entity> allInstances = (List<Entity>) readObject(
                multiMap, ClassInstanceMultiMap.class, "cimm.allInstances", "f_13529_", "allInstances");
        Map<Class<?>, List<Entity>> byClass = (Map<Class<?>, List<Entity>>) readObject(
                multiMap, ClassInstanceMultiMap.class, "cimm.byClass", "f_13527_", "byClass");
        if (byClass != null)
        {
            for (Map.Entry<Class<?>, List<Entity>> entry : byClass.entrySet())
            {
                if (entry.getKey().isInstance(entity) && !entry.getValue().contains(entity))
                {
                    entry.getValue().add(entity);
                }
            }
        }
        if (allInstances != null && !allInstances.contains(entity))
        {
            allInstances.add(entity);
        }
    }

    @SuppressWarnings("unchecked")
    public static boolean removeFromSectionDirect(EntitySection<?> section, Object entity)
    {
        ClassInstanceMultiMap<Entity> multiMap = getSectionMultiMap(section);
        if (multiMap == null)
        {
            return false;
        }
        boolean removed = false;
        Map<Class<?>, List<Entity>> byClass = (Map<Class<?>, List<Entity>>) readObject(
                multiMap, ClassInstanceMultiMap.class, "cimm.byClass", "f_13527_", "byClass");
        if (byClass != null)
        {
            for (Map.Entry<Class<?>, List<Entity>> entry : byClass.entrySet())
            {
                if (entry.getKey().isInstance(entity))
                {
                    removed |= entry.getValue().remove(entity);
                }
            }
        }
        List<Entity> allInstances = (List<Entity>) readObject(
                multiMap, ClassInstanceMultiMap.class, "cimm.allInstances", "f_13529_", "allInstances");
        if (allInstances != null)
        {
            removed |= allInstances.remove(entity);
        }
        return removed;
    }

    @SuppressWarnings("unchecked")
    public static Collection<?> getSectionInstances(EntitySection<?> section)
    {
        ClassInstanceMultiMap<?> multiMap = getSectionMultiMap(section);
        if (multiMap == null)
        {
            return List.of();
        }
        List<?> allInstances = (List<?>) readObject(
                multiMap, ClassInstanceMultiMap.class, "cimm.allInstances", "f_13529_", "allInstances");
        if (allInstances != null)
        {
            return allInstances;
        }
        Map<Class<?>, List<?>> byClass = (Map<Class<?>, List<?>>) readObject(
                multiMap, ClassInstanceMultiMap.class, "cimm.byClass", "f_13527_", "byClass");
        if (byClass != null)
        {
            List<Object> merged = new ArrayList<>();
            for (List<?> bucket : byClass.values())
            {
                merged.addAll(bucket);
            }
            return merged;
        }
        return List.of();
    }

    @SuppressWarnings("unchecked")
    public static void addToLookupDirect(EntityLookup<Entity> lookup, Entity entity, boolean overwriteExisting)
    {
        Map<UUID, Entity> byUuid = (Map<UUID, Entity>) readObject(
                lookup, EntityLookup.class, "lookup.byUuid", "f_156808_", "byUuid");
        Int2ObjectMap<Entity> byId = (Int2ObjectMap<Entity>) readObject(
                lookup, EntityLookup.class, "lookup.byId", "f_156807_", "byId");
        UUID uuid = getEntityUuid(entity);
        int id = getEntityId(entity);
        if (byUuid != null)
        {
            if (overwriteExisting || !byUuid.containsKey(uuid))
            {
                byUuid.put(uuid, entity);
            }
            else if (byUuid.get(uuid) != entity)
            {
                return;
            }
        }
        if (byId != null)
        {
            byId.put(id, entity);
        }
    }

    @SuppressWarnings("unchecked")
    public static void removeFromLookupDirect(EntityLookup<?> lookup, Entity entity)
    {
        Map<UUID, ?> byUuid = (Map<UUID, ?>) readObject(
                lookup, EntityLookup.class, "lookup.byUuid", "f_156808_", "byUuid");
        Int2ObjectMap<?> byId = (Int2ObjectMap<?>) readObject(
                lookup, EntityLookup.class, "lookup.byId", "f_156807_", "byId");
        if (byUuid != null)
        {
            byUuid.remove(getEntityUuid(entity));
        }
        if (byId != null)
        {
            byId.remove(getEntityId(entity));
        }
    }

    @SuppressWarnings("unchecked")
    public static void addToTickListDirect(EntityTickList tickList, Entity entity)
    {
        Int2ObjectMap<Entity> active = ensureTickListMutable(tickList);
        if (active != null)
        {
            active.put(getEntityId(entity), entity);
        }
    }

    public static void removeFromTickListDirect(EntityTickList tickList, int entityId)
    {
        Int2ObjectMap<Entity> active = ensureTickListMutable(tickList);
        if (active != null)
        {
            active.remove(entityId);
        }
    }

    @SuppressWarnings("unchecked")
    private static Int2ObjectMap<Entity> ensureTickListMutable(EntityTickList tickList)
    {
        if (tickList == null)
        {
            return null;
        }
        Int2ObjectMap<Entity> active = (Int2ObjectMap<Entity>) readObject(
                tickList, EntityTickList.class, "tick.active", "f_156903_", "active");
        Int2ObjectMap<Entity> passive = (Int2ObjectMap<Entity>) readObject(
                tickList, EntityTickList.class, "tick.passive", "f_156904_", "passive");
        Int2ObjectMap<Entity> iterated = (Int2ObjectMap<Entity>) readObject(
                tickList, EntityTickList.class, "tick.iterated", "f_156905_", "iterated");
        if (active != null && iterated == active && passive != null)
        {
            passive.clear();
            for (Int2ObjectMap.Entry<Entity> entry : Int2ObjectMaps.fastIterable(active))
            {
                passive.put(entry.getIntKey(), entry.getValue());
            }
            writeObject(tickList, EntityTickList.class, passive, "tick.active", "f_156903_", "active");
            writeObject(tickList, EntityTickList.class, active, "tick.passive", "f_156904_", "passive");
            return passive;
        }
        return active;
    }

    @SuppressWarnings("unchecked")
    public static boolean containsInTickList(EntityTickList tickList, Entity entity)
    {
        if (tickList == null)
        {
            return false;
        }
        Int2ObjectMap<Entity> active = (Int2ObjectMap<Entity>) readObject(
                tickList, EntityTickList.class, "tick.active", "f_156903_", "active");
        return active != null && active.get(getEntityId(entity)) == entity;
    }

    @SuppressWarnings("unchecked")
    public static boolean containsInLookup(EntityLookup<?> lookup, Entity entity)
    {
        if (lookup == null)
        {
            return false;
        }
        Map<UUID, ?> byUuid = (Map<UUID, ?>) readObject(
                lookup, EntityLookup.class, "lookup.byUuid", "f_156808_", "byUuid");
        Int2ObjectMap<?> byId = (Int2ObjectMap<?>) readObject(
                lookup, EntityLookup.class, "lookup.byId", "f_156807_", "byId");
        return byUuid != null && byUuid.get(getEntityUuid(entity)) == entity
                && byId != null && byId.get(getEntityId(entity)) == entity;
    }

    public static void ensureTrackedInChunkMap(ServerLevel level, Entity entity)
    {
        ServerChunkCache chunkSource = level.getChunkSource();
        if (chunkSource == null)
        {
            return;
        }
        ChunkMap chunkMap = (ChunkMap) readObject(chunkSource, ServerChunkCache.class, "scc.chunkMap", "f_8325_", "chunkMap");
        if (chunkMap == null)
        {
            chunkMap = chunkSource.chunkMap;
        }
        if (chunkMap == null)
        {
            return;
        }
        @SuppressWarnings("unchecked")
        Int2ObjectMap<Object> entityMap = (Int2ObjectMap<Object>) readObject(
                chunkMap, ChunkMap.class, "chunkMap.entityMap", "f_140150_", "entityMap");
        int entityId = getEntityId(entity);
        if (entityMap != null && entityMap.containsKey(entityId))
        {
            return;
        }
        LevelCallback<Entity> callbacks = null;
        PersistentEntitySectionManager<Entity> manager = getServerEntityManager(level);
        if (manager != null)
        {
            callbacks = getServerCallbacks(manager);
        }
        if (callbacks != null)
        {
            try
            {
                callbacks.onTrackingStart(entity);
            }
            catch (RuntimeException alreadyTrackedOrHooked)
            {

            }
        }
        if (entityMap != null && !entityMap.containsKey(entityId))
        {
            insertTrackedEntityDirect(chunkMap, entityMap, level, entity);
        }
    }

    private static void insertTrackedEntityDirect(
            ChunkMap chunkMap, Int2ObjectMap<Object> entityMap, ServerLevel level, Entity entity)
    {
        try
        {
            Class<?> trackedClass = Class.forName(
                    "net.minecraft.server.level.ChunkMap$TrackedEntity", false, ChunkMap.class.getClassLoader());
            Constructor<?> ctor = trackedClass.getDeclaredConstructor(
                    ChunkMap.class, Entity.class, int.class, int.class, boolean.class);
            ctor.setAccessible(true);
            net.minecraft.world.entity.EntityType<?> type = entity.getType();
            int range = type.clientTrackingRange() * 16;
            if (range <= 0)
            {
                return;
            }
            Object tracked = ctor.newInstance(
                    chunkMap, entity, range, type.updateInterval(), type.trackDeltas());
            entityMap.put(getEntityId(entity), tracked);
            java.lang.reflect.Method updatePlayers = findMethod(trackedClass, "m_140487_", "updatePlayers", List.class);
            if (updatePlayers != null)
            {
                updatePlayers.setAccessible(true);
                updatePlayers.invoke(tracked, level.players());
            }
        }
        catch (Throwable ignored)
        {
        }
    }

    private static java.lang.reflect.Method findMethod(Class<?> clazz, String srg, String mapped, Class<?>... params)
    {
        for (String name : new String[]{mapped, srg})
        {
            try
            {
                return clazz.getDeclaredMethod(name, params);
            }
            catch (NoSuchMethodException ignored)
            {
            }
        }
        return null;
    }

    public static Object getCallbackEntity(Object callback)
    {
        if (callback == null)
        {
            return null;
        }
        Object direct = readObject(callback, callback.getClass(), "cb.entity", "f_157609_", "f_157668_", "entity");
        if (direct != null)
        {
            return direct;
        }
        return readObject(callback, callback.getClass(), "cb.realEntity", "realEntity");
    }

    public static Object getTrackedEntity(Object trackedEntity)
    {
        if (trackedEntity == null)
        {
            return null;
        }
        return readObject(trackedEntity, trackedEntity.getClass(), "tracked.entity", "f_140472_", "entity");
    }

    public static Entity findClientEntity(Object clientLevelObj, int entityId)
    {
        if (!(clientLevelObj instanceof ClientLevel clientLevel))
        {
            return null;
        }
        TransientEntitySectionManager<Entity> manager = getClientEntityManager(clientLevel);
        if (manager != null)
        {
            EntityLookup<Entity> lookup = getClientEntityLookup(manager);
            if (lookup != null)
            {
                @SuppressWarnings("unchecked")
                Int2ObjectMap<Entity> byId = (Int2ObjectMap<Entity>) readObject(
                        lookup, EntityLookup.class, "lookup.byId", "f_156807_", "byId");
                if (byId != null)
                {
                    Entity found = byId.get(entityId);
                    if (found != null)
                    {
                        return found;
                    }
                }
            }
        }
        return clientLevel.getEntity(entityId);
    }

    @SuppressWarnings("unchecked")
    public static List<TranscenZombie> findAllTranscenZombiesAcrossContainers(ServerLevel level)
    {
        Set<TranscenZombie> found = new LinkedHashSet<>();
        PersistentEntitySectionManager<Entity> manager = getServerEntityManager(level);
        if (manager != null)
        {
            EntityLookup<Entity> lookup = getVisibleEntityStorage(manager);
            if (lookup != null)
            {
                Map<UUID, ?> byUuid = (Map<UUID, ?>) readObject(
                        lookup, EntityLookup.class, "lookup.byUuid", "f_156808_", "byUuid");
                if (byUuid != null)
                {
                    for (Object o : byUuid.values())
                    {
                        if (o instanceof TranscenZombie z)
                        {
                            found.add(z);
                        }
                    }
                }
                Int2ObjectMap<?> byId = (Int2ObjectMap<?>) readObject(
                        lookup, EntityLookup.class, "lookup.byId", "f_156807_", "byId");
                if (byId != null)
                {
                    for (Object o : byId.values())
                    {
                        if (o instanceof TranscenZombie z)
                        {
                            found.add(z);
                        }
                    }
                }
            }
            EntitySectionStorage<Entity> sectionStorage = getServerSectionStorage(manager);
            if (sectionStorage != null)
            {
                Long2ObjectMap<EntitySection<?>> sections = (Long2ObjectMap<EntitySection<?>>) readObject(
                        sectionStorage, EntitySectionStorage.class, "storage.sections", "f_156852_", "sections");
                if (sections != null)
                {
                    for (EntitySection<?> sec : sections.values())
                    {
                        for (Object o : getSectionInstances(sec))
                        {
                            if (o instanceof TranscenZombie z)
                            {
                                found.add(z);
                            }
                        }
                    }
                }
            }
        }
        EntityTickList tickList = getServerTickList(level);
        if (tickList != null)
        {
            Int2ObjectMap<?> active = (Int2ObjectMap<?>) readObject(
                    tickList, EntityTickList.class, "tick.active", "f_156903_", "active");
            if (active != null)
            {
                for (Object o : active.values())
                {
                    if (o instanceof TranscenZombie z)
                    {
                        found.add(z);
                    }
                }
            }
        }
        Set<Mob> nav = getNavigatingMobs(level);
        if (nav != null)
        {
            for (Mob m : nav)
            {
                if (m instanceof TranscenZombie z)
                {
                    found.add(z);
                }
            }
        }
        return new ArrayList<>(found);
    }
}
