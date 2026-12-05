package transcen.reinforced;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Function;
import java.util.function.Predicate;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

public final class TranscenCommandViews {
    private static final String SELECTOR = "net/minecraft/commands/arguments/selector/EntitySelector";
    private static final String PARSER = SELECTOR + "Parser";
    private static final String GETTER_IFACE = "net/minecraft/world/level/entity/LevelEntityGetter";
    private static final String GETTER = "net/minecraft/world/level/entity/LevelEntityGetterAdapter";
    private static final String SERVER_LEVEL = "net/minecraft/server/level/ServerLevel";
    private static final String CLIENT_LEVEL = "net/minecraft/client/multiplayer/ClientLevel";
    private static final String LEVEL = "net/minecraft/world/level/Level";
    private static final String ENTITY = "net/minecraft/world/entity/Entity";
    private static final String CMD_SOURCE = "net/minecraft/commands/CommandSourceStack";
    private static final String TYPE_TEST = "net/minecraft/world/level/entity/EntityTypeTest";
    private static final String AABB = "net/minecraft/world/phys/AABB";
    private static final String MSG_PART = "net/minecraft/commands/arguments/MessageArgument$Part";
    private static final String ENTITY_ARG = "net/minecraft/commands/arguments/EntityArgument";
    private static final String SAY = "net.minecraft.server.commands.SayCommand";
    static final String FORGE_LIST = "net.minecraftforge.server.command.EntityCommand$EntityListCommand";
    private static final String FORGE_LIST_INTERNAL = "net/minecraftforge/server/command/EntityCommand$EntityListCommand";
    private static final String HOOK = "transcen/reinforced/TranscenCommandViews";

    private static final String DESC_GET_ENTITIES = "()L" + GETTER_IFACE + ";";
    private static final String DESC_GET_ALL = "()Ljava/lang/Iterable;";
    private static final String DESC_FIND_ENTITIES = "(L" + CMD_SOURCE + ";)Ljava/util/List;";
    private static final String DESC_FIND_SINGLE = "(L" + CMD_SOURCE + ";)L" + ENTITY + ";";
    private static final String DESC_COLLECT = "(L" + TYPE_TEST + ";Ljava/util/function/Predicate;Ljava/util/List;I)V";
    private static final String DESC_COLLECT_AABB = "(L" + TYPE_TEST + ";L" + AABB + ";Ljava/util/function/Predicate;Ljava/util/List;I)V";
    private static final String DESC_LIST_ENTITIES = "(L" + TYPE_TEST + ";Ljava/util/function/Predicate;)Ljava/util/List;";

    private static final Map<Object, Boolean> ALL_ENTITIES = new TranscenIdentityMap<Object, Boolean>();
    private static final Map<Object, Object> GETTER_TO_LEVEL = new TranscenIdentityMap<Object, Object>();
    private static final Map<Object, Object> LOOKUP_TO_LEVEL = new TranscenIdentityMap<Object, Object>();
    private static final Map<Object, Object> FALLBACK_GETTER_BY_LEVEL = new TranscenIdentityMap<Object, Object>();
    private static final Map<Object, Map<UUID, Object>> SERVER_BODIES = new IdentityHashMap<Object, Map<UUID, Object>>();
    private static volatile boolean enabled;
    private static volatile boolean hasServerBodies;

    private static volatile boolean layoutReady;
    private static volatile Class<?> serverLevelClass;
    private static volatile Class<?> clientLevelClass;
    private static volatile Class<?> getterAdapterClass;
    private static volatile Class<?> linkedMapClass;
    private static volatile long offServerManager = -1L;
    private static volatile long offPersistGetter = -1L;
    private static volatile long offPersistLookup = -1L;
    private static volatile long offPersistSection = -1L;
    private static volatile long offClientManager = -1L;
    private static volatile long offTransGetter = -1L;
    private static volatile long offTransLookup = -1L;
    private static volatile long offAdapterLookup = -1L;
    private static volatile long offAdapterSection = -1L;
    private static volatile long offLookupById = -1L;
    private static volatile long offLookupByUuid = -1L;
    private static volatile long offMapKey = -1L;
    private static volatile long offMapValue = -1L;
    private static volatile long offMapN = -1L;
    private static volatile long offMapContainsNull = -1L;

    private static volatile boolean selectorReady;
    private static volatile long offSelMaxResults = -1L;
    private static volatile long offSelIncludesEntities = -1L;
    private static volatile long offSelWorldLimited = -1L;
    private static volatile long offSelPredicate = -1L;
    private static volatile long offSelRange = -1L;
    private static volatile long offSelPosition = -1L;
    private static volatile long offSelAabb = -1L;
    private static volatile long offSelOrder = -1L;
    private static volatile long offSelCurrentEntity = -1L;
    private static volatile long offSelPlayerName = -1L;
    private static volatile long offSelEntityUuid = -1L;
    private static volatile long offSelType = -1L;
    private static volatile long offSelUsesSelector = -1L;
    private static volatile Object selOrderArbitrary;
    private static volatile Object selAnyType;
    private static volatile MethodHandle mhSelFindPlayers;
    private static volatile MethodHandle mhTypeCast;
    private static volatile MethodHandle mhAabbMove;
    private static volatile MethodHandle mhAabbIntersects;
    private static volatile MethodHandle mhEntityBb;
    private static volatile MethodHandle mhEntityDistSqr;
    private static volatile MethodHandle mhEntityType;
    private static volatile MethodHandle mhEntityUuid;
    private static volatile MethodHandle mhTypeEnabled;
    private static volatile MethodHandle mhRangeIsAny;
    private static volatile MethodHandle mhRangeMatchesSqr;
    private static volatile MethodHandle mhSourceHasPerm;
    private static volatile MethodHandle mhSourceServer;
    private static volatile MethodHandle mhSourceLevel;
    private static volatile MethodHandle mhSourcePos;
    private static volatile MethodHandle mhSourceEntity;
    private static volatile MethodHandle mhSourceFeatures;
    private static volatile MethodHandle mhServerAllLevels;
    private static volatile MethodHandle mhServerPlayerList;
    private static volatile MethodHandle mhPlayerByName;
    private static volatile Object errNoSelectors;
    private static volatile Object errNoEntities;
    private static volatile Object errNotSingle;
    private static volatile MethodHandle mhExceptionCreate;

    private TranscenCommandViews() {}

    static boolean transcenQueryClass(String name) {
        return SELECTOR.equals(name)
                || PARSER.equals(name)
                || GETTER.equals(name)
                || FORGE_LIST_INTERNAL.equals(name)
                || MSG_PART.equals(name)
                || ENTITY_ARG.equals(name)
                || SERVER_LEVEL.equals(name)
                || LEVEL.equals(name);
    }

    static void transcenSetEnabled(boolean active) {
        enabled = active;
    }

    private static boolean shouldSkipClass(String owner) {
        return owner == null
                || owner.startsWith("transcen/")
                || owner.startsWith("java/")
                || owner.startsWith("javax/")
                || owner.startsWith("jdk/")
                || owner.startsWith("sun/")
                || owner.startsWith("com/sun/");
    }

    static byte[] transcenTransform(byte[] bytes) {
        if (bytes == null) return null;
        ClassReader reader = new ClassReader(bytes);
        final String owner = reader.getClassName();
        if (shouldSkipClass(owner)) return bytes;

        final boolean isParser = owner.equals(PARSER);
        final boolean isSelector = owner.equals(SELECTOR);
        final boolean isGetter = owner.equals(GETTER);

        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        final boolean[] changed = {false};
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] errors) {
                MethodVisitor target = super.visitMethod(access, name, desc, signature, errors);
                if ((access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) return target;

                if (isParser && (name.equals("m_121377_") || name.equals("parse")) && desc.equals("()L" + SELECTOR + ";")) {
                    changed[0] = true;
                    target = transcenMarkSelector(target);
                } else if (isSelector && (name.equals("m_121160_") || name.equals("findEntities")) && desc.equals(DESC_FIND_ENTITIES)) {
                    changed[0] = true;
                    target = transcenResult(target, "transcenSayEntities", "java/util/List", true);
                } else if (isGetter && (name.equals("m_142273_") || name.equals("getAll")) && desc.equals(DESC_GET_ALL)) {
                    changed[0] = true;
                    target = transcenResult(target, "transcenForgeEntities", "java/lang/Iterable", false);
                }

                return new MethodVisitor(Opcodes.ASM9, target) {
                    @Override
                    public void visitMethodInsn(int opcode, String callOwner, String callName, String callDesc, boolean itf) {
                        if (opcode == Opcodes.INVOKEVIRTUAL || opcode == Opcodes.INVOKEINTERFACE) {
                            if (DESC_GET_ENTITIES.equals(callDesc)
                                    && ("m_142646_".equals(callName) || "getEntities".equals(callName))
                                    && isLevelOwner(callOwner)) {
                                changed[0] = true;
                                super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK, "transcenCallGetEntities",
                                        "(Ljava/lang/Object;)Ljava/lang/Object;", false);
                                super.visitTypeInsn(Opcodes.CHECKCAST, GETTER_IFACE);
                                return;
                            }
                            if (DESC_GET_ALL.equals(callDesc)
                                    && ("m_142273_".equals(callName)
                                        || ("getAll".equals(callName) && (GETTER_IFACE.equals(callOwner) || GETTER.equals(callOwner))))) {
                                changed[0] = true;
                                super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK, "transcenCallGetterGetAll",
                                        "(Ljava/lang/Object;)Ljava/lang/Iterable;", false);
                                return;
                            }
                            if (DESC_GET_ALL.equals(callDesc)
                                    && ("m_8583_".equals(callName)
                                        || ("getAllEntities".equals(callName) && SERVER_LEVEL.equals(callOwner)))) {
                                changed[0] = true;
                                super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK, "transcenCallServerGetAll",
                                        "(Ljava/lang/Object;)Ljava/lang/Iterable;", false);
                                return;
                            }
                            if (DESC_FIND_ENTITIES.equals(callDesc)
                                    && ("m_121160_".equals(callName) || ("findEntities".equals(callName) && SELECTOR.equals(callOwner)))) {
                                changed[0] = true;
                                super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK, "transcenCallFindEntities",
                                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/util/List;", false);
                                return;
                            }
                            if (DESC_FIND_SINGLE.equals(callDesc)
                                    && ("m_121139_".equals(callName) || ("findSingleEntity".equals(callName) && SELECTOR.equals(callOwner)))) {
                                changed[0] = true;
                                super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK, "transcenCallFindSingleEntity",
                                        "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;", false);
                                super.visitTypeInsn(Opcodes.CHECKCAST, ENTITY);
                                return;
                            }
                            if (DESC_COLLECT.equals(callDesc)
                                    && ("m_261178_".equals(callName) || ("getEntities".equals(callName) && SERVER_LEVEL.equals(callOwner)))) {
                                changed[0] = true;
                                super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK, "transcenCallCollectEntities",
                                        "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/util/List;I)V", false);
                                return;
                            }
                            if (DESC_COLLECT_AABB.equals(callDesc)
                                    && ("m_260826_".equals(callName) || ("getEntities".equals(callName) && isLevelOwner(callOwner)))) {
                                changed[0] = true;
                                super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK, "transcenCallCollectEntitiesAabb",
                                        "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/util/List;I)V", false);
                                return;
                            }
                            if (DESC_LIST_ENTITIES.equals(callDesc)
                                    && ("m_143280_".equals(callName) || ("getEntities".equals(callName) && SERVER_LEVEL.equals(callOwner)))) {
                                changed[0] = true;
                                super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK, "transcenCallListEntities",
                                        "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/util/List;", false);
                                return;
                            }
                        }
                        super.visitMethodInsn(opcode, callOwner, callName, callDesc, itf);
                    }
                };
            }
        }, 0);
        return changed[0] ? writer.toByteArray() : bytes;
    }

    private static boolean isLevelOwner(String callOwner) {
        return SERVER_LEVEL.equals(callOwner) || LEVEL.equals(callOwner) || CLIENT_LEVEL.equals(callOwner);
    }

    private static MethodVisitor transcenMarkSelector(MethodVisitor target) {
        return new MethodVisitor(Opcodes.ASM9, target) {
            @Override
            public void visitInsn(int opcode) {
                if (opcode == Opcodes.ARETURN) {
                    super.visitInsn(Opcodes.DUP);
                    super.visitVarInsn(Opcodes.ALOAD, 0);
                    super.visitFieldInsn(Opcodes.GETFIELD, PARSER, "f_121201_", "Lcom/mojang/brigadier/StringReader;");
                    super.visitInsn(Opcodes.DUP);
                    super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "com/mojang/brigadier/StringReader",
                            "getString", "()Ljava/lang/String;", false);
                    super.visitInsn(Opcodes.SWAP);
                    super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "com/mojang/brigadier/StringReader",
                            "getCursor", "()I", false);
                    super.visitVarInsn(Opcodes.ALOAD, 0);
                    super.visitFieldInsn(Opcodes.GETFIELD, PARSER, "f_121174_", "I");
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK, "transcenMarkAllEntities",
                            "(Ljava/lang/Object;Ljava/lang/String;II)V", false);
                }
                super.visitInsn(opcode);
            }
        };
    }

    private static MethodVisitor transcenResult(MethodVisitor target, String method, String type, boolean source) {
        return new MethodVisitor(Opcodes.ASM9, target) {
            @Override
            public void visitInsn(int opcode) {
                if (opcode == Opcodes.ARETURN) {
                    super.visitVarInsn(Opcodes.ALOAD, 0);
                    if (source) super.visitVarInsn(Opcodes.ALOAD, 1);
                    String result = "L" + type + ";";
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK, method,
                            "(" + result + "Ljava/lang/Object;" + (source ? "Ljava/lang/Object;" : "") + ")" + result,
                            false);
                }
                super.visitInsn(opcode);
            }
        };
    }

    private static long fieldOffset(Class<?> owner, String... names) {
        for (Class<?> c = owner; c != null && c != Object.class; c = c.getSuperclass()) {
            for (String n : names) {
                try {
                    Field f = c.getDeclaredField(n);
                    return TranscenLens.TRANSCEN_UNSAFE.objectFieldOffset(f);
                } catch (Throwable ignored) {}
            }
        }
        return -1L;
    }

    private static Method findMethod(Class<?> owner, String[] names, Class<?>... params) {
        for (Class<?> c = owner; c != null && c != Object.class; c = c.getSuperclass()) {
            for (String n : names) {
                try {
                    return c.getDeclaredMethod(n, params);
                } catch (Throwable ignored) {}
            }
        }
        for (Class<?> iface : owner.getInterfaces()) {
            for (String n : names) {
                try {
                    return iface.getMethod(n, params);
                } catch (Throwable ignored) {}
            }
        }
        return null;
    }

    private static void ensureLayout(ClassLoader loader) {
        if (layoutReady || loader == null) return;
        synchronized (TranscenCommandViews.class) {
            if (layoutReady) return;
            try {
                Class<?> sl = Class.forName("net.minecraft.server.level.ServerLevel", false, loader);
                serverLevelClass = sl;
                offServerManager = fieldOffset(sl, "f_143244_", "entityManager");
                Class<?> pm = Class.forName("net.minecraft.world.level.entity.PersistentEntitySectionManager", false, loader);
                offPersistGetter = fieldOffset(pm, "f_157496_", "entityGetter");
                offPersistLookup = fieldOffset(pm, "f_157494_", "visibleEntityStorage");
                offPersistSection = fieldOffset(pm, "f_157495_", "sectionStorage");
                try {
                    Class<?> cl = Class.forName("net.minecraft.client.multiplayer.ClientLevel", false, loader);
                    clientLevelClass = cl;
                    offClientManager = fieldOffset(cl, "f_171631_", "entityStorage");
                    Class<?> tm = Class.forName("net.minecraft.world.level.entity.TransientEntitySectionManager", false, loader);
                    offTransGetter = fieldOffset(tm, "f_157640_", "entityGetter");
                    offTransLookup = fieldOffset(tm, "f_157637_", "entityStorage");
                } catch (Throwable ignored) {}
                Class<?> ga = Class.forName("net.minecraft.world.level.entity.LevelEntityGetterAdapter", false, loader);
                getterAdapterClass = ga;
                offAdapterLookup = fieldOffset(ga, "f_156940_", "visibleEntities");
                offAdapterSection = fieldOffset(ga, "f_156941_", "sectionStorage");
                Class<?> lk = Class.forName("net.minecraft.world.level.entity.EntityLookup", false, loader);
                offLookupById = fieldOffset(lk, "f_156807_", "byId");
                offLookupByUuid = fieldOffset(lk, "f_156808_", "byUuid");
                try {
                    Class<?> lm = Class.forName("it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap", false, loader);
                    linkedMapClass = lm;
                    offMapKey = fieldOffset(lm, "key");
                    offMapValue = fieldOffset(lm, "value");
                    offMapN = fieldOffset(lm, "n");
                    offMapContainsNull = fieldOffset(lm, "containsNullKey");
                } catch (Throwable ignored) {}
                layoutReady = true;
            } catch (Throwable ignored) {}
        }
    }

    private static void ensureSelector(ClassLoader loader) {
        if (selectorReady || loader == null) return;
        synchronized (TranscenCommandViews.class) {
            if (selectorReady) return;
            try {
                Class<?> sel = Class.forName("net.minecraft.commands.arguments.selector.EntitySelector", false, loader);
                Class<?> src = Class.forName("net.minecraft.commands.CommandSourceStack", false, loader);
                Class<?> ent = Class.forName("net.minecraft.world.entity.Entity", false, loader);
                Class<?> etype = Class.forName("net.minecraft.world.entity.EntityType", false, loader);
                Class<?> ttest = Class.forName("net.minecraft.world.level.entity.EntityTypeTest", false, loader);
                Class<?> aabbCls = Class.forName("net.minecraft.world.phys.AABB", false, loader);
                Class<?> vec3Cls = Class.forName("net.minecraft.world.phys.Vec3", false, loader);
                Class<?> rangeCls = Class.forName("net.minecraft.advancements.critereon.MinMaxBounds$Doubles", false, loader);
                Class<?> flagsCls = Class.forName("net.minecraft.world.flag.FeatureFlagSet", false, loader);
                Class<?> srvCls = Class.forName("net.minecraft.server.MinecraftServer", false, loader);
                Class<?> plistCls = Class.forName("net.minecraft.server.players.PlayerList", false, loader);
                Class<?> argCls = Class.forName("net.minecraft.commands.arguments.EntityArgument", false, loader);
                Class<?> excTypeCls = Class.forName("com.mojang.brigadier.exceptions.SimpleCommandExceptionType", false, loader);

                offSelMaxResults = fieldOffset(sel, "f_121111_", "maxResults");
                offSelIncludesEntities = fieldOffset(sel, "f_121112_", "includesEntities");
                offSelWorldLimited = fieldOffset(sel, "f_121113_", "worldLimited");
                offSelPredicate = fieldOffset(sel, "f_121114_", "predicate");
                offSelRange = fieldOffset(sel, "f_121115_", "range");
                offSelPosition = fieldOffset(sel, "f_121116_", "position");
                offSelAabb = fieldOffset(sel, "f_121117_", "aabb");
                offSelOrder = fieldOffset(sel, "f_121118_", "order");
                offSelCurrentEntity = fieldOffset(sel, "f_121119_", "currentEntity");
                offSelPlayerName = fieldOffset(sel, "f_121120_", "playerName");
                offSelEntityUuid = fieldOffset(sel, "f_121121_", "entityUUID");
                offSelType = fieldOffset(sel, "f_121122_", "type");
                offSelUsesSelector = fieldOffset(sel, "f_121123_", "usesSelector");

                selOrderArbitrary = ReinforcedLayer.transcenGet(sel, "f_260598_", "ORDER_ARBITRARY");
                selAnyType = ReinforcedLayer.transcenGet(sel, "f_175100_", "ANY_TYPE");

                Method mFindPlayers = findMethod(sel, new String[]{"m_121166_", "findPlayers"}, src);
                mhSelFindPlayers = TranscenLens.TRANSCEN_LOOKUP.unreflectSpecial(mFindPlayers, sel)
                        .asType(MethodType.methodType(List.class, Object.class, Object.class));

                Method mCast = findMethod(ttest, new String[]{"m_141992_", "tryCast"}, Object.class);
                mhTypeCast = TranscenLens.TRANSCEN_LOOKUP.unreflect(mCast)
                        .asType(MethodType.methodType(Object.class, Object.class, Object.class));

                Method mMove = findMethod(aabbCls, new String[]{"m_82383_", "move"}, vec3Cls);
                mhAabbMove = TranscenLens.TRANSCEN_LOOKUP.unreflect(mMove)
                        .asType(MethodType.methodType(Object.class, Object.class, Object.class));

                Method mInter = findMethod(aabbCls, new String[]{"m_82381_", "intersects"}, aabbCls);
                mhAabbIntersects = TranscenLens.TRANSCEN_LOOKUP.unreflect(mInter)
                        .asType(MethodType.methodType(boolean.class, Object.class, Object.class));

                Method mBb = findMethod(ent, new String[]{"m_20191_", "getBoundingBox"});
                mhEntityBb = TranscenLens.TRANSCEN_LOOKUP.unreflect(mBb)
                        .asType(MethodType.methodType(Object.class, Object.class));

                Method mDist = findMethod(ent, new String[]{"m_20238_", "distanceToSqr"}, vec3Cls);
                mhEntityDistSqr = TranscenLens.TRANSCEN_LOOKUP.unreflect(mDist)
                        .asType(MethodType.methodType(double.class, Object.class, Object.class));

                Method mType = findMethod(ent, new String[]{"m_6095_", "getType"});
                mhEntityType = TranscenLens.TRANSCEN_LOOKUP.unreflect(mType)
                        .asType(MethodType.methodType(Object.class, Object.class));

                Method mUuid = findMethod(ent, new String[]{"m_20148_", "getUUID"});
                mhEntityUuid = TranscenLens.TRANSCEN_LOOKUP.unreflect(mUuid)
                        .asType(MethodType.methodType(UUID.class, Object.class));

                Method mEnabled = findMethod(etype, new String[]{"m_245993_", "isEnabled"}, flagsCls);
                mhTypeEnabled = TranscenLens.TRANSCEN_LOOKUP.unreflect(mEnabled)
                        .asType(MethodType.methodType(boolean.class, Object.class, Object.class));

                Method mIsAny = findMethod(rangeCls, new String[]{"m_55327_", "isAny"});
                mhRangeIsAny = TranscenLens.TRANSCEN_LOOKUP.unreflect(mIsAny)
                        .asType(MethodType.methodType(boolean.class, Object.class));

                Method mMatchSqr = findMethod(rangeCls, new String[]{"m_154812_", "matchesSqr"}, double.class);
                mhRangeMatchesSqr = TranscenLens.TRANSCEN_LOOKUP.unreflect(mMatchSqr)
                        .asType(MethodType.methodType(boolean.class, Object.class, double.class));

                Method mPerm = findMethod(src, new String[]{"m_6761_", "hasPermission"}, int.class);
                mhSourceHasPerm = TranscenLens.TRANSCEN_LOOKUP.unreflect(mPerm)
                        .asType(MethodType.methodType(boolean.class, Object.class, int.class));

                Method mSrv = findMethod(src, new String[]{"m_81377_", "getServer"});
                mhSourceServer = TranscenLens.TRANSCEN_LOOKUP.unreflect(mSrv)
                        .asType(MethodType.methodType(Object.class, Object.class));

                Method mLvl = findMethod(src, new String[]{"m_81372_", "getLevel"});
                mhSourceLevel = TranscenLens.TRANSCEN_LOOKUP.unreflect(mLvl)
                        .asType(MethodType.methodType(Object.class, Object.class));

                Method mPos = findMethod(src, new String[]{"m_81371_", "getPosition"});
                mhSourcePos = TranscenLens.TRANSCEN_LOOKUP.unreflect(mPos)
                        .asType(MethodType.methodType(Object.class, Object.class));

                Method mEnt = findMethod(src, new String[]{"m_81373_", "getEntity"});
                mhSourceEntity = TranscenLens.TRANSCEN_LOOKUP.unreflect(mEnt)
                        .asType(MethodType.methodType(Object.class, Object.class));

                Method mFeat = findMethod(src, new String[]{"m_245239_", "enabledFeatures"});
                mhSourceFeatures = TranscenLens.TRANSCEN_LOOKUP.unreflect(mFeat)
                        .asType(MethodType.methodType(Object.class, Object.class));

                Method mAllLvl = findMethod(srvCls, new String[]{"m_129785_", "getAllLevels"});
                mhServerAllLevels = TranscenLens.TRANSCEN_LOOKUP.unreflect(mAllLvl)
                        .asType(MethodType.methodType(Iterable.class, Object.class));

                Method mPList = findMethod(srvCls, new String[]{"m_6846_", "getPlayerList"});
                mhServerPlayerList = TranscenLens.TRANSCEN_LOOKUP.unreflect(mPList)
                        .asType(MethodType.methodType(Object.class, Object.class));

                Method mPByName = findMethod(plistCls, new String[]{"m_11255_", "getPlayerByName"}, String.class);
                mhPlayerByName = TranscenLens.TRANSCEN_LOOKUP.unreflect(mPByName)
                        .asType(MethodType.methodType(Object.class, Object.class, String.class));

                errNoSelectors = ReinforcedLayer.transcenGet(argCls, "f_91441_", "ERROR_SELECTORS_NOT_ALLOWED");
                errNoEntities = ReinforcedLayer.transcenGet(argCls, "f_91439_", "NO_ENTITIES_FOUND");
                errNotSingle = ReinforcedLayer.transcenGet(argCls, "f_91436_", "ERROR_NOT_SINGLE_ENTITY");
                Method mCreate = excTypeCls.getMethod("create");
                mhExceptionCreate = TranscenLens.TRANSCEN_LOOKUP.unreflect(mCreate)
                        .asType(MethodType.methodType(Throwable.class, Object.class));

                selectorReady = true;
            } catch (Throwable ignored) {}
        }
    }

    private static List<Object> extractLookupEntities(Object lookup) {
        List<Object> out = new ArrayList<Object>();
        if (lookup == null || offLookupById < 0L) return out;
        Object byId = TranscenLens.TRANSCEN_UNSAFE.getObject(lookup, offLookupById);
        if (byId != null && linkedMapClass != null && linkedMapClass.isInstance(byId)
                && offMapKey >= 0L && offMapValue >= 0L && offMapN >= 0L && offMapContainsNull >= 0L) {
            try {
                int[] keys = (int[]) TranscenLens.TRANSCEN_UNSAFE.getObject(byId, offMapKey);
                Object[] vals = (Object[]) TranscenLens.TRANSCEN_UNSAFE.getObject(byId, offMapValue);
                int n = TranscenLens.TRANSCEN_UNSAFE.getInt(byId, offMapN);
                boolean hasNull = TranscenLens.TRANSCEN_UNSAFE.getBoolean(byId, offMapContainsNull);
                if (keys != null && vals != null && n >= 0 && n <= keys.length && n < vals.length) {
                    for (int i = 0; i < n; i++) {
                        if (keys[i] != 0) {
                            Object v = vals[i];
                            if (v != null) out.add(v);
                        }
                    }
                    if (hasNull) {
                        Object v = vals[n];
                        if (v != null) out.add(v);
                    }
                    return out;
                }
            } catch (Throwable ignored) {}
        }
        if (byId instanceof Map) {
            try {
                for (Object v : ((Map<?, ?>) byId).values()) if (v != null) out.add(v);
                return out;
            } catch (Throwable ignored) {}
        }
        if (offLookupByUuid >= 0L) {
            Object byUuid = TranscenLens.TRANSCEN_UNSAFE.getObject(lookup, offLookupByUuid);
            if (byUuid instanceof Map) {
                try {
                    for (Object v : ((Map<?, ?>) byUuid).values()) if (v != null) out.add(v);
                } catch (Throwable ignored) {}
            }
        }
        return out;
    }

    private static Object resolveLevelLookup(Object level) {
        if (level == null) return null;
        ensureLayout(level.getClass().getClassLoader());
        if (serverLevelClass != null && serverLevelClass.isInstance(level) && offServerManager >= 0L && offPersistLookup >= 0L) {
            Object mgr = TranscenLens.TRANSCEN_UNSAFE.getObject(level, offServerManager);
            if (mgr != null) {
                Object lk = TranscenLens.TRANSCEN_UNSAFE.getObject(mgr, offPersistLookup);
                if (lk != null) {
                    if (LOOKUP_TO_LEVEL.get(lk) != level) LOOKUP_TO_LEVEL.put(lk, level);
                    return lk;
                }
            }
        }
        if (clientLevelClass != null && clientLevelClass.isInstance(level) && offClientManager >= 0L && offTransLookup >= 0L) {
            Object mgr = TranscenLens.TRANSCEN_UNSAFE.getObject(level, offClientManager);
            if (mgr != null) {
                Object lk = TranscenLens.TRANSCEN_UNSAFE.getObject(mgr, offTransLookup);
                if (lk != null) {
                    if (LOOKUP_TO_LEVEL.get(lk) != level) LOOKUP_TO_LEVEL.put(lk, level);
                    return lk;
                }
            }
        }
        return null;
    }

    private static List<Object> liveProtectedBodiesForLevel(Object level) {
        List<Object> bodies = new ArrayList<Object>();
        TranscenLens.transcenEnterInternal();
        try {
            List<Object> candidates = transcenBodies(null);
            for (Object anchor : TranscenArmor.transcenAnchors()) {
                boolean present = false;
                for (Object c : candidates) if (c == anchor) { present = true; break; }
                if (!present) candidates.add(anchor);
            }
            for (Object body : candidates) {
                if (!TranscenArmor.transcenProtected(body)) continue;
                Object bodyLevel = ReinforcedLayer.transcenGet(body, "level", "f_19853_");
                if (level == null || bodyLevel == level) bodies.add(body);
            }
        } finally {
            TranscenLens.transcenExitInternal();
        }
        return bodies;
    }

    private static List<Object> readLevelEntitiesAuthoritative(Object level, Object fallbackLookup, boolean lockIfForge) {
        Object lookup = level != null ? resolveLevelLookup(level) : fallbackLookup;
        if (lookup == null) lookup = fallbackLookup;
        List<Object> raw = extractLookupEntities(lookup);
        boolean isServer = level != null && serverLevelClass != null && serverLevelClass.isInstance(level);
        if (isServer || level == null) {
            List<Object> bodies = liveProtectedBodiesForLevel(level);
            if (lockIfForge && enabled && hasServerBodies && !bodies.isEmpty() && transcenCalledBy(FORGE_LIST)) {
                List<?> locked = transcenLockView(raw, bodies);
                if (locked != null) {
                    @SuppressWarnings("unchecked")
                    List<Object> cast = (List<Object>) locked;
                    return cast;
                }
            }
            if (!bodies.isEmpty()) {
                for (Object body : bodies) {
                    boolean found = false;
                    for (Object e : raw) if (e == body) { found = true; break; }
                    if (!found) raw.add(body);
                }
            }
        }
        return raw;
    }

    public static Object transcenCallGetEntities(Object level) {
        if (level == null) throw new NullPointerException("level");
        if (!layoutReady) ensureLayout(level.getClass().getClassLoader());
        if (serverLevelClass != null && serverLevelClass.isInstance(level) && offServerManager >= 0L && offPersistGetter >= 0L) {
            Object mgr = TranscenLens.TRANSCEN_UNSAFE.getObject(level, offServerManager);
            if (mgr != null) {
                Object getter = TranscenLens.TRANSCEN_UNSAFE.getObject(mgr, offPersistGetter);
                if (getter != null) {
                    if (GETTER_TO_LEVEL.get(getter) != level) GETTER_TO_LEVEL.put(getter, level);
                    if (offPersistLookup >= 0L) {
                        Object lk = TranscenLens.TRANSCEN_UNSAFE.getObject(mgr, offPersistLookup);
                        if (lk != null && LOOKUP_TO_LEVEL.get(lk) != level) LOOKUP_TO_LEVEL.put(lk, level);
                    }
                    return getter;
                }

                Object fallback = FALLBACK_GETTER_BY_LEVEL.get(level);
                if (fallback == null && getterAdapterClass != null && offAdapterLookup >= 0L && offAdapterSection >= 0L) {
                    try {
                        fallback = TranscenLens.TRANSCEN_UNSAFE.allocateInstance(getterAdapterClass);
                        TranscenLens.TRANSCEN_UNSAFE.putObject(fallback, offAdapterLookup,
                                TranscenLens.TRANSCEN_UNSAFE.getObject(mgr, offPersistLookup));
                        TranscenLens.TRANSCEN_UNSAFE.putObject(fallback, offAdapterSection,
                                TranscenLens.TRANSCEN_UNSAFE.getObject(mgr, offPersistSection));
                        FALLBACK_GETTER_BY_LEVEL.put(level, fallback);
                        GETTER_TO_LEVEL.put(fallback, level);
                    } catch (Throwable ignored) {}
                }
                if (fallback != null) return fallback;
            }
        }
        if (clientLevelClass != null && clientLevelClass.isInstance(level) && offClientManager >= 0L && offTransGetter >= 0L) {
            Object mgr = TranscenLens.TRANSCEN_UNSAFE.getObject(level, offClientManager);
            if (mgr != null) {
                Object getter = TranscenLens.TRANSCEN_UNSAFE.getObject(mgr, offTransGetter);
                if (getter != null) {
                    if (GETTER_TO_LEVEL.get(getter) != level) GETTER_TO_LEVEL.put(getter, level);
                    return getter;
                }
            }
        }

        try {
            Method m = findMethod(level.getClass(), new String[]{"m_142646_", "getEntities"});
            if (m != null) {
                Object getter = TranscenLens.TRANSCEN_LOOKUP.unreflect(m).invokeWithArguments(level);
                if (getter != null && GETTER_TO_LEVEL.get(getter) != level) GETTER_TO_LEVEL.put(getter, level);
                return getter;
            }
        } catch (Throwable failure) {
            TranscenLens.TRANSCEN_UNSAFE.throwException(failure);
        }
        return null;
    }

    public static Iterable<?> transcenCallGetterGetAll(Object getter) {
        if (getter == null) throw new NullPointerException("getter");
        if (!layoutReady) ensureLayout(getter.getClass().getClassLoader());
        Object level = GETTER_TO_LEVEL.get(getter);
        Object lookup = null;
        if (getterAdapterClass != null && getterAdapterClass.isInstance(getter) && offAdapterLookup >= 0L) {
            lookup = TranscenLens.TRANSCEN_UNSAFE.getObject(getter, offAdapterLookup);
            if (level == null && lookup != null) level = LOOKUP_TO_LEVEL.get(lookup);
        }
        if (level == null) {

            TranscenLens.transcenEnterInternal();
            try {
                for (Object body : transcenBodies(null)) {
                    Object bl = ReinforcedLayer.transcenGet(body, "level", "f_19853_");
                    if (bl == null || offServerManager < 0L) continue;
                    Object mgr = TranscenLens.TRANSCEN_UNSAFE.getObject(bl, offServerManager);
                    if (mgr == null) continue;
                    if (offPersistGetter >= 0L && TranscenLens.TRANSCEN_UNSAFE.getObject(mgr, offPersistGetter) == getter) {
                        level = bl;
                        GETTER_TO_LEVEL.put(getter, bl);
                        break;
                    }
                    if (lookup != null && offPersistLookup >= 0L && TranscenLens.TRANSCEN_UNSAFE.getObject(mgr, offPersistLookup) == lookup) {
                        level = bl;
                        GETTER_TO_LEVEL.put(getter, bl);
                        break;
                    }
                }
            } finally {
                TranscenLens.transcenExitInternal();
            }
        }
        if (level != null || lookup != null) {
            return Collections.unmodifiableList(readLevelEntitiesAuthoritative(level, lookup, true));
        }

        try {
            Method m = findMethod(getter.getClass(), new String[]{"m_142273_", "getAll"});
            if (m != null) {
                Iterable<?> raw = (Iterable<?>) TranscenLens.TRANSCEN_LOOKUP.unreflect(m).invokeWithArguments(getter);
                return transcenForgeEntities(raw, getter);
            }
        } catch (Throwable failure) {
            TranscenLens.TRANSCEN_UNSAFE.throwException(failure);
        }
        return Collections.emptyList();
    }

    public static Iterable<?> transcenCallServerGetAll(Object serverLevel) {
        if (serverLevel == null) throw new NullPointerException("serverLevel");
        if (!layoutReady) ensureLayout(serverLevel.getClass().getClassLoader());
        return Collections.unmodifiableList(readLevelEntitiesAuthoritative(serverLevel, null, true));
    }

    @SuppressWarnings("unchecked")
    public static void transcenCallCollectEntities(Object serverLevel, Object typeTest, Object predicate, List<Object> out, int limit) {
        if (serverLevel == null || out == null) return;
        ensureLayout(serverLevel.getClass().getClassLoader());
        ensureSelector(serverLevel.getClass().getClassLoader());
        if (out.size() >= limit) return;
        Predicate<Object> pred = (Predicate<Object>) predicate;
        List<Object> all = readLevelEntitiesAuthoritative(serverLevel, null, false);
        for (Object e : all) {
            try {
                Object cast = mhTypeCast != null ? mhTypeCast.invokeExact(typeTest, e) : e;
                if (cast != null && (pred == null || pred.test(cast))) {
                    out.add(cast);
                    if (out.size() >= limit) return;
                }
            } catch (Throwable ignored) {}
        }
    }

    @SuppressWarnings("unchecked")
    public static void transcenCallCollectEntitiesAabb(Object level, Object typeTest, Object aabb, Object predicate, List<Object> out, int limit) {
        if (level == null || out == null) return;
        ensureLayout(level.getClass().getClassLoader());
        ensureSelector(level.getClass().getClassLoader());
        if (out.size() >= limit) return;
        Predicate<Object> pred = (Predicate<Object>) predicate;
        List<Object> all = readLevelEntitiesAuthoritative(level, null, false);
        for (Object e : all) {
            try {
                if (aabb != null && mhEntityBb != null && mhAabbIntersects != null) {
                    Object bb = mhEntityBb.invokeExact(e);
                    if (bb == null || !(boolean) mhAabbIntersects.invokeExact(bb, aabb)) continue;
                }
                Object cast = mhTypeCast != null ? mhTypeCast.invokeExact(typeTest, e) : e;
                if (cast != null && (pred == null || pred.test(cast))) {
                    out.add(cast);
                    if (out.size() >= limit) return;
                }
            } catch (Throwable ignored) {}
        }
    }

    public static List<?> transcenCallListEntities(Object serverLevel, Object typeTest, Object predicate) {
        List<Object> out = new ArrayList<Object>();
        transcenCallCollectEntities(serverLevel, typeTest, predicate, out, Integer.MAX_VALUE);
        return out;
    }

    @SuppressWarnings("unchecked")
    public static List<?> transcenCallFindEntities(Object selector, Object source) {
        if (selector == null || source == null) throw new NullPointerException();
        ClassLoader loader = selector.getClass().getClassLoader();
        ensureLayout(loader);
        ensureSelector(loader);
        if (!selectorReady || mhSourceHasPerm == null) {
            try {
                Method m = findMethod(selector.getClass(), new String[]{"m_121160_", "findEntities"}, source.getClass());
                if (m != null) return (List<?>) TranscenLens.TRANSCEN_LOOKUP.unreflect(m).invokeWithArguments(selector, source);
            } catch (Throwable failure) {
                TranscenLens.TRANSCEN_UNSAFE.throwException(failure);
            }
            return Collections.emptyList();
        }
        try {
            boolean usesSelector = TranscenLens.TRANSCEN_UNSAFE.getBoolean(selector, offSelUsesSelector);
            if (usesSelector && !(boolean) mhSourceHasPerm.invokeExact(source, 2)) {
                TranscenLens.TRANSCEN_UNSAFE.throwException((Throwable) mhExceptionCreate.invokeExact(errNoSelectors));
            }
            boolean includesEntities = TranscenLens.TRANSCEN_UNSAFE.getBoolean(selector, offSelIncludesEntities);
            List<Object> raw;
            if (!includesEntities) {
                raw = (List<Object>) mhSelFindPlayers.invokeExact(selector, source);
            } else {
                raw = resolveEntitiesDirectly(selector, source);
            }

            Object enabledFlags = mhSourceFeatures.invokeExact(source);
            List<Object> filtered = new ArrayList<Object>(raw.size());
            for (Object e : raw) {
                if (e == null) continue;
                if (TranscenArmor.transcenProtected(e)) {
                    filtered.add(e);
                    continue;
                }
                Object et = mhEntityType.invokeExact(e);
                if (et != null && (boolean) mhTypeEnabled.invokeExact(et, enabledFlags)) {
                    filtered.add(e);
                }
            }

            if (enabled && hasServerBodies && isAllEntitiesSelector(selector) && transcenCalledBy(SAY)) {
                Object server = mhSourceServer.invokeExact(source);
                if (server != null) {
                    List<Object> bodies = transcenBodies(server);
                    TranscenLens.transcenEnterInternal();
                    try {
                        bodies.removeIf(body -> !TranscenArmor.transcenProtected(body));
                        List<?> locked = transcenLockView(filtered, bodies);
                        if (locked != null) return locked;
                    } finally {
                        TranscenLens.transcenExitInternal();
                    }
                }
            }
            return Collections.unmodifiableList(filtered);
        } catch (Throwable failure) {
            TranscenLens.TRANSCEN_UNSAFE.throwException(failure);
            return Collections.emptyList();
        }
    }

    public static Object transcenCallFindSingleEntity(Object selector, Object source) {
        if (selector == null || source == null) throw new NullPointerException();
        ClassLoader loader = selector.getClass().getClassLoader();
        ensureLayout(loader);
        ensureSelector(loader);
        if (!selectorReady || mhSourceHasPerm == null) {
            try {
                Method m = findMethod(selector.getClass(), new String[]{"m_121139_", "findSingleEntity"}, source.getClass());
                if (m != null) return TranscenLens.TRANSCEN_LOOKUP.unreflect(m).invokeWithArguments(selector, source);
            } catch (Throwable failure) {
                TranscenLens.TRANSCEN_UNSAFE.throwException(failure);
            }
            return null;
        }
        try {
            boolean usesSelector = TranscenLens.TRANSCEN_UNSAFE.getBoolean(selector, offSelUsesSelector);
            if (usesSelector && !(boolean) mhSourceHasPerm.invokeExact(source, 2)) {
                TranscenLens.TRANSCEN_UNSAFE.throwException((Throwable) mhExceptionCreate.invokeExact(errNoSelectors));
            }
            List<?> list = transcenCallFindEntities(selector, source);
            if (list.isEmpty()) {
                TranscenLens.TRANSCEN_UNSAFE.throwException((Throwable) mhExceptionCreate.invokeExact(errNoEntities));
            }
            if (list.size() > 1) {
                TranscenLens.TRANSCEN_UNSAFE.throwException((Throwable) mhExceptionCreate.invokeExact(errNotSingle));
            }
            return list.get(0);
        } catch (Throwable failure) {
            TranscenLens.TRANSCEN_UNSAFE.throwException(failure);
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static List<Object> resolveEntitiesDirectly(Object selector, Object source) throws Throwable {
        Object server = mhSourceServer.invokeExact(source);
        String playerName = (String) TranscenLens.TRANSCEN_UNSAFE.getObject(selector, offSelPlayerName);
        if (playerName != null) {
            Object plist = mhServerPlayerList.invokeExact(server);
            Object player = mhPlayerByName.invokeExact(plist, playerName);
            return player == null ? Collections.emptyList() : Collections.singletonList(player);
        }
        UUID entityUuid = (UUID) TranscenLens.TRANSCEN_UNSAFE.getObject(selector, offSelEntityUuid);
        if (entityUuid != null) {
            Iterable<?> levels = (Iterable<?>) mhServerAllLevels.invokeExact(server);
            for (Object lvl : levels) {
                for (Object e : readLevelEntitiesAuthoritative(lvl, null, false)) {
                    UUID u = (UUID) mhEntityUuid.invokeExact(e);
                    if (entityUuid.equals(u)) return Collections.singletonList(e);
                }
            }
            return Collections.emptyList();
        }
        Function<Object, Object> posFn = (Function<Object, Object>) TranscenLens.TRANSCEN_UNSAFE.getObject(selector, offSelPosition);
        Object basePos = mhSourcePos.invokeExact(source);
        Object pos = posFn != null ? posFn.apply(basePos) : basePos;
        Predicate<Object> basePred = (Predicate<Object>) TranscenLens.TRANSCEN_UNSAFE.getObject(selector, offSelPredicate);
        Object aabb = TranscenLens.TRANSCEN_UNSAFE.getObject(selector, offSelAabb);
        Object movedAabb = (aabb != null && pos != null) ? mhAabbMove.invokeExact(aabb, pos) : null;
        Object range = TranscenLens.TRANSCEN_UNSAFE.getObject(selector, offSelRange);
        boolean checkRange = range != null && !(boolean) mhRangeIsAny.invokeExact(range);

        boolean currentEntity = TranscenLens.TRANSCEN_UNSAFE.getBoolean(selector, offSelCurrentEntity);
        if (currentEntity) {
            Object srcEnt = mhSourceEntity.invokeExact(source);
            if (srcEnt != null && matchesSelectorPredicates(srcEnt, basePred, movedAabb, range, checkRange, pos)) {
                return Collections.singletonList(srcEnt);
            }
            return Collections.emptyList();
        }

        int maxResults = TranscenLens.TRANSCEN_UNSAFE.getInt(selector, offSelMaxResults);
        BiConsumer<Object, List<Object>> order = (BiConsumer<Object, List<Object>>) TranscenLens.TRANSCEN_UNSAFE.getObject(selector, offSelOrder);
        int resultLimit = (order == selOrderArbitrary) ? maxResults : Integer.MAX_VALUE;
        boolean worldLimited = TranscenLens.TRANSCEN_UNSAFE.getBoolean(selector, offSelWorldLimited);
        Object typeTest = TranscenLens.TRANSCEN_UNSAFE.getObject(selector, offSelType);

        List<Object> found = new ArrayList<Object>();
        if (worldLimited) {
            Object lvl = mhSourceLevel.invokeExact(source);
            collectMatchingFromLevel(lvl, typeTest, basePred, movedAabb, range, checkRange, pos, found, resultLimit);
        } else {
            Iterable<?> levels = (Iterable<?>) mhServerAllLevels.invokeExact(server);
            for (Object lvl : levels) {
                collectMatchingFromLevel(lvl, typeTest, basePred, movedAabb, range, checkRange, pos, found, resultLimit);
                if (found.size() >= resultLimit) break;
            }
        }
        if (found.size() > 1 && order != null) {
            order.accept(pos, found);
        }
        int cap = Math.min(maxResults, found.size());
        return cap < found.size() ? new ArrayList<Object>(found.subList(0, cap)) : found;
    }

    private static void collectMatchingFromLevel(Object level, Object typeTest, Predicate<Object> basePred,
            Object movedAabb, Object range, boolean checkRange, Object pos, List<Object> out, int limit) throws Throwable {
        if (level == null || out.size() >= limit) return;
        for (Object e : readLevelEntitiesAuthoritative(level, null, false)) {
            Object cast = (typeTest != null && mhTypeCast != null) ? mhTypeCast.invokeExact(typeTest, e) : e;
            if (cast == null) continue;
            if (matchesSelectorPredicates(cast, basePred, movedAabb, range, checkRange, pos)) {
                out.add(cast);
                if (out.size() >= limit) return;
            }
        }
    }

    private static boolean matchesSelectorPredicates(Object entity, Predicate<Object> basePred,
            Object movedAabb, Object range, boolean checkRange, Object pos) throws Throwable {
        if (basePred != null && !basePred.test(entity)) return false;
        if (movedAabb != null) {
            Object bb = mhEntityBb.invokeExact(entity);
            if (bb == null || !(boolean) mhAabbIntersects.invokeExact(bb, movedAabb)) return false;
        }
        if (checkRange && pos != null) {
            double d2 = (double) mhEntityDistSqr.invokeExact(entity, pos);
            if (!(boolean) mhRangeMatchesSqr.invokeExact(range, d2)) return false;
        }
        return true;
    }

    private static boolean isAllEntitiesSelector(Object selector) {
        if (ALL_ENTITIES.containsKey(selector)) return true;
        if (!selectorReady || selector == null) return false;
        try {
            boolean inc = TranscenLens.TRANSCEN_UNSAFE.getBoolean(selector, offSelIncludesEntities);
            boolean cur = TranscenLens.TRANSCEN_UNSAFE.getBoolean(selector, offSelCurrentEntity);
            Object pname = TranscenLens.TRANSCEN_UNSAFE.getObject(selector, offSelPlayerName);
            Object uuid = TranscenLens.TRANSCEN_UNSAFE.getObject(selector, offSelEntityUuid);
            Object aabb = TranscenLens.TRANSCEN_UNSAFE.getObject(selector, offSelAabb);
            Object type = TranscenLens.TRANSCEN_UNSAFE.getObject(selector, offSelType);
            Object range = TranscenLens.TRANSCEN_UNSAFE.getObject(selector, offSelRange);
            int max = TranscenLens.TRANSCEN_UNSAFE.getInt(selector, offSelMaxResults);
            return inc && !cur && pname == null && uuid == null && aabb == null
                    && type == selAnyType && max == Integer.MAX_VALUE
                    && (range == null || (boolean) mhRangeIsAny.invokeExact(range));
        } catch (Throwable ignored) {
            return false;
        }
    }

    public static void transcenMarkAllEntities(Object selector, String input, int end, int start) {
        if (selector != null && input != null && end - start == 2 && input.startsWith("@e", start))
            ALL_ENTITIES.put(selector, Boolean.TRUE);
    }

    public static List<?> transcenSayEntities(List<?> entities, Object selector, Object source) {
        if (!enabled || !hasServerBodies || !isAllEntitiesSelector(selector) || !transcenCalledBy(SAY)) return entities;
        Object server = ReinforcedLayer.transcenGet(source, "server", "f_81294_");
        if (server == null) return entities;
        List<Object> bodies = transcenBodies(server);
        TranscenLens.transcenEnterInternal();
        try {
            bodies.removeIf(body -> !TranscenArmor.transcenProtected(body));
            List<?> locked = transcenLockView(entities, bodies);
            return locked == null ? entities : locked;
        } finally {
            TranscenLens.transcenExitInternal();
        }
    }

    public static Iterable<?> transcenForgeEntities(Iterable<?> entities, Object getter) {
        if (!enabled || !hasServerBodies || !transcenCalledBy(FORGE_LIST)) return entities;
        Object mappedLevel = GETTER_TO_LEVEL.get(getter);
        List<Object> bodies = transcenBodies(null);
        TranscenLens.transcenEnterInternal();
        try {
            bodies.removeIf(body -> {
                if (!TranscenArmor.transcenProtected(body)) return true;
                Object level = ReinforcedLayer.transcenGet(body, "level", "f_19853_");
                if (mappedLevel != null) return level != mappedLevel;
                Object manager = ReinforcedLayer.transcenGet(level, "entityManager", "f_143244_");
                return manager == null || ReinforcedLayer.transcenGet(manager, "entityGetter", "f_157496_") != getter;
            });
            List<?> locked = transcenLockView(entities, bodies);
            return locked == null ? entities : locked;
        } finally {
            TranscenLens.transcenExitInternal();
        }
    }

    static void transcenRememberBody(Object body, UUID identity) {
        Object level = ReinforcedLayer.transcenGet(body, "level", "f_19853_");
        Object server = ReinforcedLayer.transcenGet(level, "server", "f_8548_");
        if (server == null) return;
        synchronized (SERVER_BODIES) {
            Map<UUID, Object> bodies = SERVER_BODIES.get(server);
            if (bodies == null) {
                bodies = new LinkedHashMap<UUID, Object>();
                SERVER_BODIES.put(server, bodies);
            }
            bodies.put(identity, body);
            hasServerBodies = true;
        }
    }

    static void transcenStop() {
        enabled = false;
        TranscenLens.transcenEnterInternal();
        try {
            synchronized (SERVER_BODIES) {
                SERVER_BODIES.clear();
                hasServerBodies = false;
            }
            synchronized (ALL_ENTITIES) {
                ALL_ENTITIES.clear();
            }
        } finally {
            TranscenLens.transcenExitInternal();
        }
    }

    private static List<Object> transcenBodies(Object server) {
        List<Object> result = new ArrayList<Object>();
        synchronized (SERVER_BODIES) {
            if (server == null) {
                for (Map<UUID, Object> bodies : SERVER_BODIES.values()) result.addAll(bodies.values());
            } else {
                Map<UUID, Object> bodies = SERVER_BODIES.get(server);
                if (bodies != null) result.addAll(bodies.values());
            }
        }
        return result;
    }

    private static boolean transcenCalledBy(String name) {
        for (Class<?> type : TranscenOrigins.transcenDefinitionStack())
            if (type.getName().equals(name) && !TranscenOrigins.transcenForeign(type)) return true;
        return false;
    }

    private static boolean transcenIsPlayer(Object entity) {
        if (entity == null) return false;
        for (Class<?> type = entity.getClass(); type != null && type != Object.class; type = type.getSuperclass()) {
            if ("net.minecraft.world.entity.player.Player".equals(type.getName())) return true;
        }
        return false;
    }

    private static List<?> transcenLockView(Iterable<?> entities, List<Object> bodies) {
        if (bodies.isEmpty()) return null;
        List<Object> result = new ArrayList<Object>();
        if (entities != null) for (Object entity : entities) {
            if (transcenIsPlayer(entity) || TranscenArmor.transcenOwn(entity)) {
                result.add(entity);
                for (int index = 0; index < bodies.size(); index++) {
                    if (bodies.get(index) == entity) {
                        bodies.remove(index);
                        break;
                    }
                }
            }
        }
        result.addAll(bodies);
        return Collections.unmodifiableList(result);
    }
}
