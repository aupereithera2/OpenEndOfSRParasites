package transcen.reinforced;

import java.io.InputStream;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

public final class Defense {
    private static final String LAYER = "transcen/reinforced/ReinforcedLayer";
    private static final String ENTITY = "net/minecraft/world/entity/Entity";
    private static final String REASON = "(Lnet/minecraft/world/entity/Entity$RemovalReason;)V";
    private static final Map<ClassLoader,Map<String,Boolean>> HIERARCHIES = Collections.synchronizedMap(new WeakHashMap<>());
    public static byte[] transform(ClassLoader loader, byte[] bytes) {
        ClassReader reader = new ClassReader(bytes);
        String name = reader.getClassName();
        if (platform(name)) return null;
        boolean entity = entityType(loader, reader.getSuperName(), new HashSet<>());
        ClassNode node = new ClassNode(); reader.accept(node, 0);
        int changed = 0;
        for (MethodNode m : node.methods) {
            if ((m.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
            boolean instance = (m.access & Opcodes.ACC_STATIC) == 0;
            if (entity && instance && ((m.desc.equals("()V") && oneOf(m.name, "kill", "discard", "m_6074_", "m_146870_"))
                    || (m.desc.equals(REASON) && oneOf(m.name, "remove", "setRemoved", "m_142687_", "m_142467_")))) {
                prependGuard(m, 0, "tryRemove", Opcodes.RETURN, false); changed++;
            } else if (entity && instance && m.desc.equals("()Z") && oneOf(m.name, "isRemoved", "m_213877_")) {
                prependGuard(m, 0, "isDead", Opcodes.IRETURN, true); changed++;
            } else if (entity && instance && m.desc.equals("()Z") && oneOf(m.name, "isAlive", "m_6084_")) {
                prependGuard(m, 0, "isDead", Opcodes.IRETURN, false); changed++;
            } else if (entity && instance && !m.name.startsWith("<") && Type.getReturnType(m.desc).getSort() == Type.VOID) {
                prependGuard(m, 0, "isDead", Opcodes.RETURN, false); changed++;
            } else if (!m.name.startsWith("<") && Type.getReturnType(m.desc).getSort() == Type.VOID) {

                int local = instance ? 1 : 0;
                for (Type arg : Type.getArgumentTypes(m.desc)) {
                    if (arg.getSort() == Type.OBJECT && arg.getInternalName().equals(ENTITY)) {
                        prependGuard(m, local, "isDead", Opcodes.RETURN, false); changed++; break;
                    }
                    local += arg.getSize();
                }
            }
        }
        if (changed == 0) return null;
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS); node.accept(writer);
        System.err.println("[reinforced-layer] generic MC guards class=" + name + " methods=" + changed);
        return writer.toByteArray();
    }
    static boolean entityType(ClassLoader loader, String name, Set<String> seen) {
        if (name == null || !seen.add(name)) return false;
        if (name.equals(ENTITY)) return true;
        if (name.equals("java/lang/Object") || nonEntityPackage(name)) return false;
        Map<String,Boolean> cache;
        synchronized (HIERARCHIES) { cache = HIERARCHIES.computeIfAbsent(loader, k -> new HashMap<>()); }
        synchronized (cache) { if (cache.containsKey(name)) return cache.get(name); }
        boolean result = false;
        boolean resolved = false;
        try {
            byte[] bytes = TranscenOrigins.transcenMetadata(loader, name);
            if (bytes != null) {
                resolved = true;
                result = entityType(loader, new ClassReader(bytes).getSuperName(), seen);
            }
        } catch (Throwable ignored) {}
        if (!resolved) {
            try {
                for (Class<?> c = Class.forName(name.replace('/','.'), false, loader); c != null; c = c.getSuperclass())
                    if (c.getName().equals(ENTITY.replace('/','.'))) { result = true; break; }
            } catch (Throwable ignored) {}
        }
        synchronized (cache) { cache.put(name, result); }
        return result;
    }
    private static boolean nonEntityPackage(String name) {

        return name.startsWith("java/");
    }
    public static boolean platform(String name) {
        return name.startsWith("java/") || name.startsWith("javax/") || name.startsWith("jdk/")
                || name.startsWith("sun/") || name.startsWith("com/sun/")
                || name.startsWith("net/minecraft/") || name.startsWith("net/minecraftforge/")
                || name.startsWith("com/example/transcenmod/") || name.startsWith("transcen/");
    }
    private static void prependGuard(MethodNode m, int local, String check, int returnOp, boolean boolValue) {
        LabelNode original = new LabelNode(); InsnList list = new InsnList();
        list.add(new VarInsnNode(Opcodes.ALOAD, local));
        list.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LAYER, check, "(Ljava/lang/Object;)Z", false));
        list.add(new JumpInsnNode(Opcodes.IFEQ, original));
        if (returnOp == Opcodes.IRETURN) list.add(new InsnNode(boolValue ? Opcodes.ICONST_1 : Opcodes.ICONST_0));
        list.add(new InsnNode(returnOp)); list.add(original);
        list.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        m.instructions.insert(list);
    }
    private static boolean oneOf(String s, String... values) { for (String value : values) if (s.equals(value)) return true; return false; }
}
