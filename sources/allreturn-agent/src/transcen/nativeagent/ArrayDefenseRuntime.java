package transcen.nativeagent;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.*;

public final class ArrayDefenseRuntime {
    private static final ThreadLocal<Boolean> GUARD = new ThreadLocal<Boolean>();
    private static final Set<UUID> PROTECTED_UUIDS = Collections.newSetFromMap(new java.util.concurrent.ConcurrentHashMap<UUID, Boolean>());
    private static volatile boolean enabled = true;

    private static volatile Method removalContextAllowed;
    private static volatile Class<?> modClass;
    private static volatile Field defenceEnabledField;

    private ArrayDefenseRuntime() {}

    public static void setEnabled(boolean value) {
        enabled = value;
    }

    public static void trackProtectedUuid(UUID uuid) {
        if (uuid != null) PROTECTED_UUIDS.add(uuid);
    }

    public static void untrackProtectedUuid(UUID uuid) {
        if (uuid != null) PROTECTED_UUIDS.remove(uuid);
    }

    private static boolean isRemovalAllowed() {
        Method m = removalContextAllowed;
        if (m != null) {
            try {
                return Boolean.TRUE.equals(m.invoke(null));
            } catch (Throwable ignored) {}
        }
        return false;
    }

    private static void initReflection(Class<?> zombieClass) {
        if (modClass != null) return;
        try {
            ClassLoader cl = zombieClass.getClassLoader();
            Class<?> mc = Class.forName("com.example.transcenmod.TranscenMod", false, cl);
            Field df = mc.getDeclaredField("defenceEnabled");
            df.setAccessible(true);
            defenceEnabledField = df;
            modClass = mc;
            Class<?> rc = Class.forName("com.example.transcenmod.util.RemovalContext", false, cl);
            Method am = rc.getMethod("isAllowed");
            am.setAccessible(true);
            removalContextAllowed = am;
        } catch (Throwable ignored) {}
    }

    private static boolean isProtectedZombie(Object obj) {
        if (obj == null) return false;
        Class<?> cls = obj.getClass();
        String name = cls.getName();
        if (!name.equals("com.example.transcenmod.entity.TranscenZombie")
                && !name.startsWith("com.example.transcenmod.entity.TranscenZombie$")) {
            return false;
        }
        initReflection(cls);
        if (isRemovalAllowed()) return false;
        try {
            Field df = defenceEnabledField;
            if (df != null && !df.getBoolean(null)) return false;
            Object ownGen = readField(obj, "ownGeneration");
            Object curGen = readStaticField(cls, "generation");
            if (ownGen instanceof Long && curGen instanceof Long && !ownGen.equals(curGen)) {
                return false;
            }
            Object uuid = readField(obj, "uuid", "f_19820_");
            if (uuid instanceof UUID) PROTECTED_UUIDS.add((UUID) uuid);
            return true;
        } catch (Throwable ignored) {
            return true;
        }
    }

    private static Object readField(Object obj, String... names) {
        if (obj == null) return null;
        for (Class<?> c = obj.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
            for (String n : names) {
                try {
                    Field f = c.getDeclaredField(n);
                    f.setAccessible(true);
                    return f.get(obj);
                } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    private static Object readStaticField(Class<?> cls, String name) {
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            try {
                Field f = c.getDeclaredField(name);
                f.setAccessible(true);
                return f.get(null);
            } catch (Throwable ignored) {}
        }
        return null;
    }

    public static boolean isProtectedEntry(Object item) {
        if (!enabled || item == null) return false;
        if (Boolean.TRUE.equals(GUARD.get())) return false;
        GUARD.set(Boolean.TRUE);
        try {
            if (isProtectedZombie(item)) return true;
            if (item instanceof UUID) {
                return PROTECTED_UUIDS.contains(item) && !isRemovalAllowed();
            }
            if (item instanceof Map.Entry) {
                Map.Entry<?, ?> e = (Map.Entry<?, ?>) item;
                Object val = e.getValue();
                if (val != null && isProtectedEntryInner(val)) return true;
                Object key = e.getKey();
                if (key instanceof UUID && PROTECTED_UUIDS.contains(key) && !isRemovalAllowed()) return true;
                return false;
            }
            return isProtectedEntryInner(item);
        } finally {
            GUARD.remove();
        }
    }

    private static boolean isProtectedEntryInner(Object item) {
        if (isProtectedZombie(item)) return true;
        String cn = item.getClass().getName();
        if (cn.equals("net.minecraft.server.level.ChunkMap$TrackedEntity")) {
            Object ent = readField(item, "entity", "f_140472_");
            return isProtectedZombie(ent);
        }
        if (cn.equals("java.util.LinkedList$Node")) {
            Object inner = readField(item, "item");
            return inner != null && (isProtectedZombie(inner) || (inner instanceof UUID && PROTECTED_UUIDS.contains(inner) && !isRemovalAllowed()));
        }
        if (cn.equals("net.minecraft.world.level.entity.EntitySection")) {
            Object storage = readField(item, "storage", "f_156827_");
            if (storage instanceof Iterable) {
                for (Object e : (Iterable<?>) storage) {
                    if (isProtectedZombie(e)) return true;
                }
            }
        }
        return false;
    }

    public static boolean denyArrayStore(Object[] array, int index, Object newValue) {
        if (!enabled || array == null || index < 0 || index >= array.length) return false;
        Object old = array[index];
        if (old == null || old == newValue) return false;
        if (Boolean.TRUE.equals(GUARD.get())) return false;
        return isProtectedEntry(old);
    }

    public static boolean denyFastutilRemove(Object map, int pos) {
        if (!enabled || map == null || pos < 0) return false;
        if (Boolean.TRUE.equals(GUARD.get())) return false;
        GUARD.set(Boolean.TRUE);
        try {
            Object values = readField(map, "value");
            if (values instanceof Object[]) {
                Object[] arr = (Object[]) values;
                if (pos < arr.length && arr[pos] != null) {
                    return isProtectedEntryInner(arr[pos]);
                }
            }
            return false;
        } finally {
            GUARD.remove();
        }
    }

    public static boolean denyMapKeyRemove(Object map, Object key) {
        if (!enabled || !(map instanceof Map) || key == null) return false;
        if (Boolean.TRUE.equals(GUARD.get())) return false;
        GUARD.set(Boolean.TRUE);
        try {
            if (key instanceof UUID && PROTECTED_UUIDS.contains(key) && !isRemovalAllowed()) return true;
            Object val = ((Map<?, ?>) map).get(key);
            return val != null && isProtectedEntryInner(val);
        } finally {
            GUARD.remove();
        }
    }

    public static boolean denyListRemoveAt(Object list, int index) {
        if (!enabled || !(list instanceof List) || index < 0) return false;
        if (Boolean.TRUE.equals(GUARD.get())) return false;
        GUARD.set(Boolean.TRUE);
        try {
            List<?> l = (List<?>) list;
            if (index >= l.size()) return false;
            return isProtectedEntryInner(l.get(index));
        } finally {
            GUARD.remove();
        }
    }

    public static boolean denyClearCollection(Object col) {
        if (!enabled || !(col instanceof Collection)) return false;
        if (Boolean.TRUE.equals(GUARD.get())) return false;
        GUARD.set(Boolean.TRUE);
        try {
            Collection<?> c = (Collection<?>) col;
            if (c.isEmpty()) return false;
            boolean hasProtected = false;
            for (Object item : c) {
                if (item != null && isProtectedEntryInner(item)) {
                    hasProtected = true;
                    break;
                }
            }
            if (!hasProtected) return false;
            Iterator<?> it = c.iterator();
            while (it.hasNext()) {
                Object item = it.next();
                if (item == null || !isProtectedEntryInner(item)) {
                    try { it.remove(); } catch (Throwable ignored) {}
                }
            }
            return true;
        } finally {
            GUARD.remove();
        }
    }

    public static boolean denyClearMap(Object map) {
        if (!enabled || !(map instanceof Map)) return false;
        if (Boolean.TRUE.equals(GUARD.get())) return false;
        GUARD.set(Boolean.TRUE);
        try {
            Map<?, ?> m = (Map<?, ?>) map;
            if (m.isEmpty()) return false;
            boolean hasProtected = false;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                Object k = e.getKey(), v = e.getValue();
                if ((k != null && isProtectedEntryInner(k)) || (v != null && isProtectedEntryInner(v))) {
                    hasProtected = true;
                    break;
                }
            }
            if (!hasProtected) return false;
            Iterator<? extends Map.Entry<?, ?>> it = m.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<?, ?> e = it.next();
                Object k = e.getKey(), v = e.getValue();
                if ((k == null || !isProtectedEntryInner(k)) && (v == null || !isProtectedEntryInner(v))) {
                    try { it.remove(); } catch (Throwable ignored) {}
                }
            }
            return true;
        } finally {
            GUARD.remove();
        }
    }

    public static void guardedArrayCopy(Object src, int srcPos, Object dest, int destPos, int length) {
        if (!enabled || !(dest instanceof Object[]) || !(src instanceof Object[]) || length <= 0 || Boolean.TRUE.equals(GUARD.get())) {
            System.arraycopy(src, srcPos, dest, destPos, length);
            return;
        }
        Object[] destArr = (Object[]) dest;
        Object[] srcArr = (Object[]) src;
        if (srcPos < 0 || destPos < 0 || srcPos + length > srcArr.length || destPos + length > destArr.length) {
            System.arraycopy(src, srcPos, dest, destPos, length);
            return;
        }
        boolean hasProtected = false;
        for (int i = 0; i < length; i++) {
            Object existing = destArr[destPos + i];
            if (existing != null && existing != srcArr[srcPos + i] && isProtectedEntry(existing)) {
                hasProtected = true;
                break;
            }
        }
        if (!hasProtected) {
            System.arraycopy(src, srcPos, dest, destPos, length);
            return;
        }
        if (srcArr == destArr && destPos > srcPos) {
            for (int i = length - 1; i >= 0; i--) {
                Object existing = destArr[destPos + i];
                Object incoming = srcArr[srcPos + i];
                if (existing == null || existing == incoming || !isProtectedEntry(existing)) {
                    destArr[destPos + i] = incoming;
                }
            }
        } else {
            for (int i = 0; i < length; i++) {
                Object existing = destArr[destPos + i];
                Object incoming = srcArr[srcPos + i];
                if (existing == null || existing == incoming || !isProtectedEntry(existing)) {
                    destArr[destPos + i] = incoming;
                }
            }
        }
    }

    public static void guardedArraysFillAll(Object[] a, Object val) {
        if (!enabled || a == null || Boolean.TRUE.equals(GUARD.get())) {
            Arrays.fill(a, val);
            return;
        }
        guardedArraysFill(a, 0, a.length, val);
    }

    public static void guardedArraysFill(Object[] a, int fromIndex, int toIndex, Object val) {
        if (!enabled || a == null || fromIndex < 0 || toIndex > a.length || fromIndex > toIndex || Boolean.TRUE.equals(GUARD.get())) {
            Arrays.fill(a, fromIndex, toIndex, val);
            return;
        }
        for (int i = fromIndex; i < toIndex; i++) {
            Object existing = a[i];
            if (existing == null || existing == val || !isProtectedEntry(existing)) {
                a[i] = val;
            }
        }
    }
}
