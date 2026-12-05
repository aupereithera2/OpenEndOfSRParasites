package com.example.transcenmod.util;

import com.example.transcenmod.TranscenMod;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntitySection;
import net.minecraft.world.level.entity.EntitySectionStorage;

public final class EntityBans
{

    private EntityBans() {}

    public static boolean isOwnEntity(Object candidate)
    {
        return candidate instanceof Entity entity
                && entity.getClass().getName().startsWith("com.example.transcenmod.");
    }

    private static final String ZOMBIE_CLASS_NAME = "com.example.transcenmod.entity.TranscenZombie";
    private static volatile Class<?> cachedZombieClass;

    public static boolean isProtectedFromRemoval(Object candidate)
    {
        if (candidate == null)
        {
            return false;
        }
        Class<?> zombieClass = cachedZombieClass;
        if (zombieClass != null)
        {
            return zombieClass.isInstance(candidate);
        }
        for (Class<?> c = candidate.getClass(); c != null && c != Object.class; c = c.getSuperclass())
        {
            String name = c.getName();
            if (ZOMBIE_CLASS_NAME.equals(name))
            {
                cachedZombieClass = c;
                return true;
            }
            if (name.startsWith("net.minecraft.") || name.startsWith("net.minecraftforge."))
            {
                return false;
            }
        }
        return false;
    }

    public static boolean shouldBlockRemoval(Object candidate)
    {
        return isProtectedFromRemoval(candidate) && !RemovalContext.isAllowed();
    }

    public static boolean shouldBlockCallbackRemoval(Object callback)
    {
        return shouldBlockRemoval(UnsafeContainerAccess.getCallbackEntity(callback));
    }

    public static boolean shouldBlockTrackedEntityRemoval(Object trackedEntity)
    {
        return shouldBlockRemoval(UnsafeContainerAccess.getTrackedEntity(trackedEntity));
    }

    public static boolean shouldBlockClientEntityRemoval(Object clientLevel, int entityId)
    {
        if (RemovalContext.isAllowed())
        {
            return false;
        }
        return shouldBlockRemoval(UnsafeContainerAccess.findClientEntity(clientLevel, entityId));
    }

    public static boolean shouldBlockSectionRemoval(Object sectionObj)
    {
        if (RemovalContext.isAllowed() || !(sectionObj instanceof EntitySection<?> section))
        {
            return false;
        }
        for (Object item : UnsafeContainerAccess.getSectionInstances(section))
        {
            if (isProtectedFromRemoval(item))
            {
                return true;
            }
        }
        return false;
    }

    public static boolean shouldBlockSectionKeyRemoval(Object sectionStorageObj, long sectionKey)
    {
        if (RemovalContext.isAllowed() || !(sectionStorageObj instanceof EntitySectionStorage<?> storage))
        {
            return false;
        }
        EntitySection<?> section = UnsafeContainerAccess.getSectionDirect(storage, sectionKey);
        return section != null && shouldBlockSectionRemoval(section);
    }

    public static boolean refuseAdd(Object candidate)
    {
        if (!(candidate instanceof Entity))
        {
            return false;
        }
        Entity entity = (Entity) candidate;

        if (entity.getClass().getName().startsWith("com.example.transcenmod."))
        {
            return false;
        }
        return TranscenMod.BANNED_CLASSES.contains(entity.getClass());
    }
}
