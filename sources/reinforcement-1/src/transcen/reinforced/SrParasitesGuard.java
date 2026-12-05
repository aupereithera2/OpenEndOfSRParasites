package transcen.reinforced;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class SrParasitesGuard {
    private static final Map<Object, Boolean> PROTECTED_INSTANCES = new TranscenIdentityMap<>();
    private static final Set<UUID> PROTECTED_SERVER_UUIDS = ConcurrentHashMap.newKeySet();
    private static final Set<UUID> PROTECTED_CLIENT_UUIDS = ConcurrentHashMap.newKeySet();

    private static volatile boolean anyProtected;
    private static volatile boolean clientProtectedActive;
    private static volatile Object clientProtectedPlayer;
    private static volatile UUID clientProtectedUuid;

    private static volatile Class<?> srParasitesItemClass;
    private static volatile Class<?> deathScreenClass;
    private static volatile Object dataHealthAccessor;
    private static volatile Object dataPoseAccessor;
    private static volatile boolean accessorsResolved;
    private static volatile Method defenseServerPulse;
    private static volatile Method defenseClientPulse;
    private static volatile boolean pulseResolved;

    private static final StackWalker STACK_WALKER =
            StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);

    private static final Set<String> PLAYER_LOCKED_FIELDS = new HashSet<>();
    static {
        Collections.addAll(PLAYER_LOCKED_FIELDS,
                "removalReason", "f_146795_",
                "dead", "f_20890_",
                "deathTime", "f_20919_",
                "hurtTime", "f_20916_",
                "hurtDuration", "f_20917_",
                "remainingFireTicks", "f_19831_",
                "levelCallback", "f_146801_",
                "canUpdate", "isAddedToWorld", "valid",
                "uuid", "f_19820_",
                "id", "f_19848_",
                "gameProfile", "f_36084_",
                "inventory", "f_36093_",
                "abilities", "f_36077_",
                "entityData", "f_19804_",
                "dimensions", "f_19815_",
                "noPhysics", "f_19794_",
                "input", "f_108618_");
    }

    private SrParasitesGuard() {
    }

    public static boolean hasAnyProtected() {
        return anyProtected;
    }

    public static boolean isClientProtectedActive() {
        return clientProtectedActive;
    }

    public static synchronized void setPlayerProtected(Object player, boolean clientSide, boolean active) {
        if (player == null) {
            if (clientSide && !active) {
                clientProtectedActive = false;
                clientProtectedPlayer = null;
                clientProtectedUuid = null;
                PROTECTED_CLIENT_UUIDS.clear();
                recomputeAnyProtected();
            }
            return;
        }
        UUID uuid = ReinforcedLayer.transcenUuid(player);
        Set<UUID> uuidSet = clientSide ? PROTECTED_CLIENT_UUIDS : PROTECTED_SERVER_UUIDS;
        if (active) {
            PROTECTED_INSTANCES.put(player, Boolean.TRUE);
            if (uuid != null) {
                uuidSet.add(uuid);
            }
            if (clientSide) {
                clientProtectedActive = true;
                clientProtectedPlayer = player;
                clientProtectedUuid = uuid;
            }
            TranscenLens.transcenEnable();
            anyProtected = true;
            try {
                Object level = ReinforcedLayer.transcenGet(player, "level", "f_19853_");
                if (level != null) {
                    TranscenKlass.transcenWatchLevel(level);
                }
            } catch (Throwable ignored) {
            }
        } else {
            PROTECTED_INSTANCES.remove(player);
            if (uuid != null) {
                uuidSet.remove(uuid);
            }
            if (clientSide && (player == clientProtectedPlayer || (uuid != null && uuid.equals(clientProtectedUuid)))) {
                clientProtectedActive = false;
                clientProtectedPlayer = null;
                clientProtectedUuid = null;
            }
            recomputeAnyProtected();
        }
    }

    public static synchronized void clearSide(boolean clientSide) {
        if (clientSide) {
            clientProtectedActive = false;
            clientProtectedPlayer = null;
            clientProtectedUuid = null;
            PROTECTED_CLIENT_UUIDS.clear();
        } else {
            PROTECTED_SERVER_UUIDS.clear();
        }
        if (PROTECTED_SERVER_UUIDS.isEmpty() && PROTECTED_CLIENT_UUIDS.isEmpty()) {
            PROTECTED_INSTANCES.clear();
        }
        recomputeAnyProtected();
    }

    private static void recomputeAnyProtected() {
        anyProtected = clientProtectedActive
                || !PROTECTED_SERVER_UUIDS.isEmpty()
                || !PROTECTED_CLIENT_UUIDS.isEmpty()
                || !PROTECTED_INSTANCES.isEmpty();
    }

    public static boolean isProtectedPlayer(Object candidate) {
        if (!anyProtected || candidate == null) {
            return false;
        }
        if (PROTECTED_INSTANCES.containsKey(candidate)) {
            return true;
        }
        if (candidate == clientProtectedPlayer) {
            return true;
        }
        if (PROTECTED_SERVER_UUIDS.isEmpty() && PROTECTED_CLIENT_UUIDS.isEmpty()) {
            return false;
        }
        if (!isPlayerType(candidate.getClass())) {
            return false;
        }
        UUID uuid = ReinforcedLayer.transcenUuid(candidate);
        if (uuid == null) {
            return false;
        }
        boolean match = PROTECTED_SERVER_UUIDS.contains(uuid) || PROTECTED_CLIENT_UUIDS.contains(uuid);
        if (match) {
            synchronized (SrParasitesGuard.class) {
                PROTECTED_INSTANCES.put(candidate, Boolean.TRUE);
            }
        }
        return match;
    }

    public static boolean isProtectedUuid(UUID uuid) {
        if (!anyProtected || uuid == null) {
            return false;
        }
        return PROTECTED_SERVER_UUIDS.contains(uuid) || PROTECTED_CLIENT_UUIDS.contains(uuid);
    }

    public static boolean isProtectedPlayerFieldName(String name) {
        return PLAYER_LOCKED_FIELDS.contains(name)
                || "f_91074_".equals(name) || "player".equals(name)
                || "f_91073_".equals(name) || "level".equals(name)
                || "f_91075_".equals(name) || "cameraEntity".equals(name)
                || "f_91080_".equals(name) || "screen".equals(name);
    }

    public static boolean isSrParasitesStack(Object stack) {
        if (stack == null) {
            return false;
        }
        try {
            Object item = ReinforcedLayer.transcenGet(stack, "f_41589_", "item");
            if (item == null) {
                return false;
            }
            Class<?> itemCls = srParasitesItemClass;
            if (itemCls != null) {
                return itemCls.isInstance(item);
            }
            if (item.getClass().getName().equals("com.example.transcenmod.item.EndOfSrParasitesItem")) {
                srParasitesItemClass = item.getClass();
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean isPlayerType(Class<?> cls) {
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            if ("net.minecraft.world.entity.player.Player".equals(c.getName())) {
                return true;
            }
        }
        return false;
    }

    private static boolean isDeathScreenObject(Object screen) {
        if (screen == null) {
            return false;
        }
        Class<?> cls = screen.getClass();
        Class<?> cached = deathScreenClass;
        if (cached != null && cached.isInstance(screen)) {
            return true;
        }
        for (Class<?> c = cls; c != null && c != Object.class; c = c.getSuperclass()) {
            String n = c.getName();
            if ("net.minecraft.client.gui.screens.DeathScreen".equals(n)) {
                deathScreenClass = c;
                return true;
            }
            String lower = n.toLowerCase(java.util.Locale.ROOT);
            if (lower.contains("deathscreen") || lower.contains("gameover")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isLegitimateDimensionOrLogoutCaller() {
        return STACK_WALKER.walk(frames -> {
            java.util.Iterator<StackWalker.StackFrame> it = frames.iterator();
            int depth = 0;
            while (it.hasNext() && depth < 24) {
                StackWalker.StackFrame f = it.next();
                depth++;
                String cn = f.getClassName();
                String mn = f.getMethodName();
                if (cn.startsWith("transcen.reinforced.") || cn.startsWith("com.example.transcenmod.")) {
                    continue;
                }
                if (TranscenOrigins.transcenForeign(f.getDeclaringClass())) {
                    return false;
                }
                if (cn.equals("net.minecraft.world.entity.Entity")
                        && (mn.equals("m_264318_") || mn.equals("changeDimension") || mn.equals("m_5489_"))) {
                    return true;
                }
                if (cn.equals("net.minecraft.server.level.ServerPlayer")
                        && (mn.equals("m_5489_") || mn.equals("changeDimension") || mn.equals("m_9231_") || mn.equals("disconnect"))) {
                    return true;
                }
                if (cn.equals("net.minecraft.server.players.PlayerList")
                        && (mn.equals("m_11286_") || mn.equals("remove") || mn.equals("m_11315_") || mn.equals("removeAll"))) {
                    return true;
                }
                if (cn.equals("net.minecraft.client.Minecraft")
                        && (mn.equals("m_91320_") || mn.equals("clearLevel") || mn.equals("m_91156_") || mn.equals("setLevel"))) {
                    return true;
                }
                if (cn.equals("net.minecraft.server.MinecraftServer")
                        && (mn.equals("m_7041_") || mn.equals("stopServer") || mn.equals("m_7570_"))) {
                    return true;
                }
            }
            return false;
        });
    }

    private static boolean isPlayerSelfInventoryAction() {
        return STACK_WALKER.walk(frames -> {
            java.util.Iterator<StackWalker.StackFrame> it = frames.iterator();
            int depth = 0;
            while (it.hasNext() && depth < 24) {
                StackWalker.StackFrame f = it.next();
                depth++;
                Class<?> decl = f.getDeclaringClass();
                String cn = f.getClassName();
                if (cn.startsWith("transcen.reinforced.") || cn.startsWith("com.example.transcenmod.")) {
                    continue;
                }
                if (TranscenOrigins.transcenForeign(decl)) {
                    return false;
                }
                if (cn.equals("net.minecraft.world.inventory.AbstractContainerMenu")
                        || cn.equals("net.minecraft.world.inventory.Slot")
                        || cn.equals("net.minecraft.server.network.ServerGamePacketListenerImpl")
                        || cn.equals("net.minecraft.client.multiplayer.MultiPlayerGameMode")
                        || cn.equals("net.minecraft.client.gui.screens.inventory.AbstractContainerScreen")
                        || cn.equals("net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen")) {
                    return true;
                }
            }
            return false;
        });
    }

    private static boolean hasForeignFrameOnStack() {
        return STACK_WALKER.walk(frames -> {
            java.util.Iterator<StackWalker.StackFrame> it = frames.iterator();
            int depth = 0;
            while (it.hasNext() && depth < 24) {
                StackWalker.StackFrame f = it.next();
                depth++;
                String cn = f.getClassName();
                if (cn.startsWith("transcen.reinforced.") || cn.startsWith("com.example.transcenmod.")) {
                    continue;
                }
                if (TranscenOrigins.transcenForeign(f.getDeclaringClass())) {
                    return true;
                }
            }
            return false;
        });
    }

    public static float filterHealth(Object entity, float original) {
        if (!isProtectedPlayer(entity)) {
            return original;
        }
        float max = 20.0F;
        if (!Float.isNaN(original) && !Float.isInfinite(original) && original > max) {
            max = original;
        }
        return max;
    }

    public static float filterMaxHealth(Object entity, float original) {
        if (!isProtectedPlayer(entity)) {
            return original;
        }
        if (Float.isNaN(original) || Float.isInfinite(original) || original < 20.0F) {
            return 20.0F;
        }
        return original;
    }

    public static boolean blockSetHealth(Object entity, float proposed) {
        if (!isProtectedPlayer(entity)) {
            return false;
        }
        return Float.isNaN(proposed) || Float.isInfinite(proposed) || proposed < 20.0F;
    }

    public static boolean blockHarmful(Object entity) {
        return isProtectedPlayer(entity);
    }

    public static boolean blockRemoval(Object entity, Object reason) {
        if (!isProtectedPlayer(entity)) {
            return false;
        }
        if (reason != null && "CHANGED_DIMENSION".equals(reason.toString()) && isLegitimateDimensionOrLogoutCaller()) {
            return false;
        }
        return !isLegitimateDimensionOrLogoutCaller();
    }

    public static boolean blockCallbackRemove(Object callback, Object reason) {
        if (!anyProtected || callback == null) {
            return false;
        }
        Object target = ReinforcedLayer.transcenGet(callback, "f_157609_", "entity");
        if (target == null) {
            target = ReinforcedLayer.transcenGet(callback, "f_157668_");
        }
        return target != null && blockRemoval(target, reason);
    }

    public static boolean blockSetInvisible(Object entity, boolean invisible) {
        return invisible && isProtectedPlayer(entity);
    }

    public static boolean blockAddEffect(Object entity, Object effectInstance) {
        if (!isProtectedPlayer(entity) || effectInstance == null) {
            return false;
        }
        try {
            Object mobEffect = ReinforcedLayer.transcenGet(effectInstance, "f_19502_", "effect");
            if (mobEffect == null) {
                return false;
            }
            Object category = ReinforcedLayer.transcenGet(mobEffect, "f_19447_", "category");
            return category != null && "HARMFUL".equals(category.toString());
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static boolean blockDisconnect(Object packetListener) {
        if (!anyProtected || packetListener == null) {
            return false;
        }
        Object player = ReinforcedLayer.transcenGet(packetListener, "f_9743_", "player");
        if (!isProtectedPlayer(player)) {
            return false;
        }

        return !isLegitimateDimensionOrLogoutCaller();
    }

    public static boolean blockUntrack(Object entity) {
        if (!isProtectedPlayer(entity)) {
            return false;
        }
        return !isLegitimateDimensionOrLogoutCaller();
    }

    public static boolean blockSynchedDataSet(Object synchedData, Object accessor, Object value) {
        if (!anyProtected || synchedData == null || accessor == null) {
            return false;
        }
        Object owner = ReinforcedLayer.transcenGet(synchedData, "f_135344_", "entity");
        if (!isProtectedPlayer(owner)) {
            return false;
        }
        resolveAccessors(owner.getClass().getClassLoader());
        if (accessor == dataHealthAccessor) {
            if (!(value instanceof Float)) {
                return true;
            }
            float f = ((Float) value).floatValue();
            return Float.isNaN(f) || Float.isInfinite(f) || f < 20.0F;
        }
        if (accessor == dataPoseAccessor && value != null && "DYING".equals(value.toString())) {
            return true;
        }
        return false;
    }

    private static void resolveAccessors(ClassLoader loader) {
        if (accessorsResolved || loader == null) {
            return;
        }
        accessorsResolved = true;
        try {
            Class<?> living = Class.forName("net.minecraft.world.entity.LivingEntity", false, loader);
            dataHealthAccessor = ReinforcedLayer.transcenGet(living, "f_20961_", "DATA_HEALTH_ID");
        } catch (Throwable ignored) {
        }
        try {
            Class<?> entity = Class.forName("net.minecraft.world.entity.Entity", false, loader);
            dataPoseAccessor = ReinforcedLayer.transcenGet(entity, "f_19806_", "DATA_POSE");
        } catch (Throwable ignored) {
        }
    }

    public static boolean blockInventoryClearOrDropAll(Object inventory) {
        if (!anyProtected || inventory == null) {
            return false;
        }
        Object player = ReinforcedLayer.transcenGet(inventory, "f_35978_", "player");
        return isProtectedPlayer(player);
    }

    public static boolean blockInventorySlotMutation(Object inventory, int slot, Object replacementStack) {
        if (!anyProtected || inventory == null) {
            return false;
        }
        Object player = ReinforcedLayer.transcenGet(inventory, "f_35978_", "player");
        if (!isProtectedPlayer(player)) {
            return false;
        }
        if (isSrParasitesStack(replacementStack)) {
            return false;
        }
        Object current = getInventorySlotStack(inventory, slot);
        if (!isSrParasitesStack(current)) {
            return false;
        }

        return !isPlayerSelfInventoryAction();
    }

    public static boolean blockPlayerDrop(Object player, Object stack) {
        if (!isProtectedPlayer(player) || !isSrParasitesStack(stack)) {
            return false;
        }
        return !isPlayerSelfInventoryAction();
    }

    @SuppressWarnings("rawtypes")
    private static Object getInventorySlotStack(Object inventory, int slot) {
        try {
            if (slot < 0) {
                return null;
            }
            Object items = ReinforcedLayer.transcenGet(inventory, "f_35974_", "items");
            if (items instanceof java.util.List list) {
                if (slot < list.size()) {
                    return list.get(slot);
                }
                slot -= list.size();
            }
            Object armor = ReinforcedLayer.transcenGet(inventory, "f_35975_", "armor");
            if (armor instanceof java.util.List list) {
                if (slot < list.size()) {
                    return list.get(slot);
                }
                slot -= list.size();
            }
            Object offhand = ReinforcedLayer.transcenGet(inventory, "f_35976_", "offhand");
            if (offhand instanceof java.util.List list && slot < list.size()) {
                return list.get(slot);
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static boolean blockSetScreen(Object mc, Object newScreen) {
        if (!clientProtectedActive || newScreen == null) {
            return false;
        }
        return isDeathScreenObject(newScreen);
    }

    public static boolean blockSetCameraEntity(Object mc, Object newTarget) {
        if (!clientProtectedActive || newTarget == null) {
            return false;
        }
        if (newTarget == clientProtectedPlayer || isProtectedPlayer(newTarget)) {
            return false;
        }
        return hasForeignFrameOnStack();
    }

    public static boolean blockHurtCameraBob() {
        return clientProtectedActive;
    }

    public static double sanitizeFov(double fov) {
        if (!clientProtectedActive) {
            return fov;
        }
        if (Double.isNaN(fov) || Double.isInfinite(fov) || fov < 10.0D || fov > 165.0D) {
            return 70.0D;
        }
        return fov;
    }

    public static boolean blockFieldWrite(Object owner, String field, Object proposed, Class<?> caller) {
        if (!anyProtected || owner == null || field == null) {
            return false;
        }
        boolean foreign = caller != null && TranscenOrigins.transcenForeign(caller);

        if (clientProtectedActive && owner.getClass().getName().equals("net.minecraft.client.Minecraft")) {
            if ("f_91080_".equals(field) || "screen".equals(field)) {
                return isDeathScreenObject(proposed);
            }
            if ("f_91074_".equals(field) || "player".equals(field)) {
                return foreign || (proposed == null && !isLegitimateDimensionOrLogoutCaller());
            }
            if ("f_91073_".equals(field) || "level".equals(field)) {
                return foreign;
            }
            if ("f_91075_".equals(field) || "cameraEntity".equals(field)) {
                return foreign && proposed != clientProtectedPlayer;
            }
            return false;
        }

        if (!isProtectedPlayer(owner)) {
            return false;
        }

        switch (field) {
            case "removalReason":
            case "f_146795_":
                if (proposed == null) return false;
                return blockRemoval(owner, proposed);
            case "dead":
            case "f_20890_":
                return Boolean.TRUE.equals(proposed);
            case "deathTime":
            case "f_20919_":
            case "hurtTime":
            case "f_20916_":
            case "hurtDuration":
            case "f_20917_":
            case "remainingFireTicks":
            case "f_19831_":
                return proposed instanceof Number && ((Number) proposed).intValue() > 0;
            case "canUpdate":
            case "isAddedToWorld":
            case "valid":
                return Boolean.FALSE.equals(proposed) && !isLegitimateDimensionOrLogoutCaller();
            case "levelCallback":
            case "f_146801_":
                if (proposed == null || proposed.getClass().getName().endsWith("$1")) {
                    return !isLegitimateDimensionOrLogoutCaller();
                }
                return foreign;
            case "uuid":
            case "f_19820_":
            case "id":
            case "f_19848_":
            case "gameProfile":
            case "f_36084_":
            case "inventory":
            case "f_36093_":
            case "abilities":
            case "f_36077_":
            case "entityData":
            case "f_19804_":
                return foreign || proposed == null;
            case "noPhysics":
            case "f_19794_":
                return foreign && Boolean.TRUE.equals(proposed);
            case "dimensions":
            case "f_19815_":
            case "input":
            case "f_108618_":
                return foreign || proposed == null;
            default:
                return false;
        }
    }

    public static boolean resolveEventBusReturn(Object event, boolean original) {
        if (!anyProtected || event == null) {
            return original;
        }
        try {
            String name = event.getClass().getName();
            if ("net.minecraftforge.event.CommandEvent".equals(name)) {
                Object parseResults = event.getClass().getMethod("getParseResults").invoke(event);
                if (parseResults != null) {
                    Object ctx = parseResults.getClass().getMethod("getContext").invoke(parseResults);
                    if (ctx != null) {
                        Object source = ctx.getClass().getMethod("getSource").invoke(ctx);
                        if (source != null) {
                            Object player = ReinforcedLayer.transcenGet(source, "f_81296_", "entity");
                            if (isProtectedPlayer(player)) {
                                event.getClass().getMethod("setCanceled", boolean.class).invoke(event, Boolean.FALSE);
                                return false;
                            }
                        }
                    }
                }
            } else if ("net.minecraftforge.client.event.ScreenEvent$Opening".equals(name)) {
                if (clientProtectedActive) {
                    Object newScreen = event.getClass().getMethod("getNewScreen").invoke(event);
                    if (isDeathScreenObject(newScreen)) {
                        event.getClass().getMethod("setCanceled", boolean.class).invoke(event, Boolean.TRUE);
                        return true;
                    }
                }
            } else if (name.startsWith("net.minecraftforge.event.entity.living.Living")
                    && (name.endsWith("AttackEvent") || name.endsWith("HurtEvent")
                    || name.endsWith("DamageEvent") || name.endsWith("DeathEvent")
                    || name.endsWith("KnockBackEvent"))) {
                Object entity = event.getClass().getMethod("getEntity").invoke(event);
                if (isProtectedPlayer(entity)) {
                    event.getClass().getMethod("setCanceled", boolean.class).invoke(event, Boolean.TRUE);
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return original;
    }

    public static void pulseFromServerTick() {
        resolvePulses();
        Method m = defenseServerPulse;
        if (m != null) {
            try {
                m.invoke(null);
            } catch (Throwable ignored) {
            }
        }
    }

    public static void pulseFromClientTick() {
        resolvePulses();
        Method m = defenseClientPulse;
        if (m != null) {
            try {
                m.invoke(null);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void resolvePulses() {
        if (pulseResolved) {
            return;
        }
        Class<?> body = TranscenArmor.transcenBodyType();
        if (body == null) {
            return;
        }
        pulseResolved = true;
        try {
            Class<?> def = Class.forName("com.example.transcenmod.item.SrParasitesDefense", true, body.getClassLoader());
            defenseServerPulse = def.getMethod("pulseServer");
            defenseClientPulse = def.getMethod("pulseClient");
        } catch (Throwable ignored) {
            pulseResolved = false;
        }
    }
}
