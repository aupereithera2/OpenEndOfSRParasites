package transcen.reinforced;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

public final class TranscenCommandViews {
    private static final String SELECTOR = "net/minecraft/commands/arguments/selector/EntitySelector";
    private static final String PARSER = SELECTOR + "Parser";
    private static final String GETTER = "net/minecraft/world/level/entity/LevelEntityGetterAdapter";
    private static final String SAY = "net.minecraft.server.commands.SayCommand";
    static final String FORGE_LIST = "net.minecraftforge.server.command.EntityCommand$EntityListCommand";
    private static final String HOOK = "transcen/reinforced/TranscenCommandViews";
    private static final Map<Object, Boolean> ALL_ENTITIES = new TranscenIdentityMap<Object, Boolean>();
    private static final Map<Object, Map<UUID, Object>> SERVER_BODIES = new IdentityHashMap<Object, Map<UUID, Object>>();
    private static volatile boolean hasServerBodies;

    private TranscenCommandViews() {}

    static boolean transcenQueryClass(String name) {
        return SELECTOR.equals(name) || PARSER.equals(name) || GETTER.equals(name);
    }

    static byte[] transcenTransform(byte[] bytes) {
        ClassReader reader = new ClassReader(bytes);
        final String owner = reader.getClassName();
        if (!transcenQueryClass(owner)) return bytes;
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String desc, String signature, String[] errors) {
                MethodVisitor target = super.visitMethod(access, name, desc, signature, errors);
                if (owner.equals(PARSER) && name.equals("m_121377_") && desc.equals("()L" + SELECTOR + ";"))
                    return transcenMarkSelector(target);
                if (owner.equals(SELECTOR) && name.equals("m_121160_")
                        && desc.equals("(Lnet/minecraft/commands/CommandSourceStack;)Ljava/util/List;"))
                    return transcenResult(target, "transcenSayEntities", "java/util/List", true);
                if (owner.equals(GETTER) && name.equals("m_142273_") && desc.equals("()Ljava/lang/Iterable;"))
                    return transcenResult(target, "transcenForgeEntities", "java/lang/Iterable", false);
                return target;
            }
        }, 0);
        return writer.toByteArray();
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

    public static void transcenMarkAllEntities(Object selector, String input, int end, int start) {
        if (selector != null && input != null && end - start == 2 && input.startsWith("@e", start))
            ALL_ENTITIES.put(selector, Boolean.TRUE);
    }

    public static List<?> transcenSayEntities(List<?> entities, Object selector, Object source) {
        if (!ALL_ENTITIES.containsKey(selector) || !transcenCalledBy(SAY)) return entities;
        Object server = ReinforcedLayer.transcenGet(source, "server", "f_81294_");
        if (server == null) return entities;
        return (List<?>) transcenInclude(entities, transcenBodies(server));
    }

    public static Iterable<?> transcenForgeEntities(Iterable<?> entities, Object getter) {
        if (!hasServerBodies || !transcenCalledBy(FORGE_LIST)) return entities;
        List<Object> bodies = transcenBodies(null);
        bodies.removeIf(body -> {
            Object level = ReinforcedLayer.transcenGet(body, "level", "f_19853_");
            Object manager = ReinforcedLayer.transcenGet(level, "entityManager", "f_143244_");
            return manager == null || ReinforcedLayer.transcenGet(manager, "entityGetter", "f_157496_") != getter;
        });
        return transcenInclude(entities, bodies);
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
        synchronized (SERVER_BODIES) {
            SERVER_BODIES.clear();
            hasServerBodies = false;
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

    private static Iterable<?> transcenInclude(Iterable<?> entities, List<Object> bodies) {
        if (bodies.isEmpty()) return entities;
        List<Object> result = new ArrayList<Object>();
        if (entities != null) for (Object entity : entities) {
            result.add(entity);
            for (int index = 0; index < bodies.size(); index++) {
                if (bodies.get(index) == entity) {
                    bodies.remove(index);
                    break;
                }
            }
        }
        result.addAll(bodies);
        return Collections.unmodifiableList(result);
    }
}
