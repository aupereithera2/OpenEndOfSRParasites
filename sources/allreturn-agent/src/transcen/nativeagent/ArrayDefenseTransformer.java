package transcen.nativeagent;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.*;
import transcen.nativeagent.shaded.asm.*;
import transcen.nativeagent.shaded.asm.tree.*;

public final class ArrayDefenseTransformer implements ClassFileTransformer {
    private static final String RUNTIME = "transcen/nativeagent/ArrayDefenseRuntime";
    public static final Set<String> JDK_TARGETS = new HashSet<String>(Arrays.asList(
            "java/util/ArrayList",
            "java/util/LinkedList",
            "java/util/HashMap",
            "java/util/LinkedHashMap",
            "java/util/HashSet",
            "java/util/concurrent/CopyOnWriteArrayList",
            "java/util/concurrent/ConcurrentHashMap",
            "java/util/Arrays"
    ));
    private static final Set<String> FASTUTIL_MAPS = new HashSet<String>(Arrays.asList(
            "it/unimi/dsi/fastutil/ints/Int2ObjectOpenHashMap",
            "it/unimi/dsi/fastutil/ints/Int2ObjectLinkedOpenHashMap",
            "it/unimi/dsi/fastutil/longs/Long2ObjectOpenHashMap",
            "it/unimi/dsi/fastutil/objects/Object2ObjectOpenHashMap"
    ));

    public static boolean isTarget(String className) {
        if (className == null) return false;
        if (JDK_TARGETS.contains(className)) return true;
        if (className.startsWith("it/unimi/dsi/fastutil/")) return true;
        if (className.startsWith("net/minecraft/world/level/entity/")) return true;
        if (className.equals("net/minecraft/util/ClassInstanceMultiMap")) return true;
        if (className.equals("net/minecraft/server/level/ChunkMap")) return true;
        return !className.startsWith("java/")
                && !className.startsWith("javax/")
                && !className.startsWith("jdk/")
                && !className.startsWith("sun/")
                && !className.startsWith("com/sun/")
                && !className.startsWith("org/objectweb/")
                && !className.startsWith("org/spongepowered/")
                && !className.startsWith("cpw/mods/")
                && !className.startsWith("net/minecraft/")
                && !className.startsWith("net/minecraftforge/")
                && !className.startsWith("transcen/")
                && !className.startsWith("com/example/transcenmod/");
    }

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> classBeingRedefined,
                            ProtectionDomain protectionDomain, byte[] classfileBuffer) {
        if (className == null || classfileBuffer == null || !isTarget(className)) return null;
        try {
            ClassReader reader = new ClassReader(classfileBuffer);
            ClassNode node = new ClassNode();
            reader.accept(node, ClassReader.EXPAND_FRAMES);
            boolean changed = false;
            for (int i = 0; i < node.methods.size(); i++) {
                MethodNode m = node.methods.get(i);
                if ((m.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
                if (m.name.equals("<clinit>") || m.name.equals("<init>")) continue;
                if (className.equals("java/util/Arrays") && !m.name.equals("fill")) continue;
                changed |= weaveMethod(className, m);
            }
            if (!changed) return null;
            ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS) {
                @Override
                protected ClassLoader getClassLoader() {
                    return loader != null ? loader : ClassLoader.getSystemClassLoader();
                }
            };
            node.accept(cw);
            return cw.toByteArray();
        } catch (Throwable t) {
            AgentLog.line("array-defense skip " + className + ": " + t);
            return null;
        }
    }

    private static boolean weaveMethod(String owner, MethodNode method) {
        boolean changed = false;
        if (FASTUTIL_MAPS.contains(owner)
                && method.name.equals("removeEntry")
                && method.desc.equals("(I)Ljava/lang/Object;")
                && !hasHook(method, "denyFastutilRemove")) {
            InsnList guard = new InsnList();
            LabelNode proceed = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new VarInsnNode(Opcodes.ILOAD, 1));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME, "denyFastutilRemove", "(Ljava/lang/Object;I)Z", false));
            guard.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
            guard.add(new InsnNode(Opcodes.ACONST_NULL));
            guard.add(new InsnNode(Opcodes.ARETURN));
            guard.add(proceed);
            method.instructions.insert(guard);
            changed = true;
        }
        if (owner.equals("java/util/LinkedList")
                && method.name.equals("unlink")
                && method.desc.equals("(Ljava/util/LinkedList$Node;)Ljava/lang/Object;")
                && !hasHook(method, "isProtectedEntry")) {
            InsnList guard = new InsnList();
            LabelNode proceed = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 1));
            guard.add(new JumpInsnNode(Opcodes.IFNULL, proceed));
            guard.add(new VarInsnNode(Opcodes.ALOAD, 1));
            guard.add(new FieldInsnNode(Opcodes.GETFIELD, "java/util/LinkedList$Node", "item", "Ljava/lang/Object;"));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME, "isProtectedEntry", "(Ljava/lang/Object;)Z", false));
            guard.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
            guard.add(new InsnNode(Opcodes.ACONST_NULL));
            guard.add(new InsnNode(Opcodes.ARETURN));
            guard.add(proceed);
            method.instructions.insert(guard);
            changed = true;
        }
        if (owner.equals("java/util/HashMap")
                && method.name.equals("removeNode")
                && method.desc.equals("(ILjava/lang/Object;Ljava/lang/Object;ZZ)Ljava/util/HashMap$Node;")
                && !hasHook(method, "denyMapKeyRemove")) {
            InsnList guard = new InsnList();
            LabelNode proceed = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new VarInsnNode(Opcodes.ALOAD, 2));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME, "denyMapKeyRemove", "(Ljava/lang/Object;Ljava/lang/Object;)Z", false));
            guard.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
            guard.add(new InsnNode(Opcodes.ACONST_NULL));
            guard.add(new InsnNode(Opcodes.ARETURN));
            guard.add(proceed);
            method.instructions.insert(guard);
            changed = true;
        }
        if (owner.equals("java/util/ArrayList")
                && method.name.equals("fastRemove")
                && method.desc.equals("([Ljava/lang/Object;I)V")
                && !hasHook(method, "denyArrayStore")) {
            InsnList guard = new InsnList();
            LabelNode proceed = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 1));
            guard.add(new VarInsnNode(Opcodes.ILOAD, 2));
            guard.add(new InsnNode(Opcodes.ACONST_NULL));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME, "denyArrayStore", "([Ljava/lang/Object;ILjava/lang/Object;)Z", false));
            guard.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
            guard.add(new InsnNode(Opcodes.RETURN));
            guard.add(proceed);
            method.instructions.insert(guard);
            changed = true;
        }
        if ((owner.equals("java/util/ArrayList") || owner.equals("java/util/concurrent/CopyOnWriteArrayList"))
                && method.name.equals("remove")
                && method.desc.equals("(I)Ljava/lang/Object;")
                && !hasHook(method, "denyListRemoveAt")) {
            InsnList guard = new InsnList();
            LabelNode proceed = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new VarInsnNode(Opcodes.ILOAD, 1));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME, "denyListRemoveAt", "(Ljava/lang/Object;I)Z", false));
            guard.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
            guard.add(new InsnNode(Opcodes.ACONST_NULL));
            guard.add(new InsnNode(Opcodes.ARETURN));
            guard.add(proceed);
            method.instructions.insert(guard);
            changed = true;
        }
        if ((owner.equals("java/util/ArrayList") || owner.equals("java/util/LinkedList")
                || owner.equals("java/util/concurrent/CopyOnWriteArrayList"))
                && method.name.equals("clear")
                && method.desc.equals("()V")
                && !hasHook(method, "denyClearCollection")) {
            InsnList guard = new InsnList();
            LabelNode proceed = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME, "denyClearCollection", "(Ljava/lang/Object;)Z", false));
            guard.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
            guard.add(new InsnNode(Opcodes.RETURN));
            guard.add(proceed);
            method.instructions.insert(guard);
            changed = true;
        }
        if ((owner.equals("java/util/HashMap") || owner.equals("java/util/concurrent/ConcurrentHashMap"))
                && method.name.equals("clear")
                && method.desc.equals("()V")
                && !hasHook(method, "denyClearMap")) {
            InsnList guard = new InsnList();
            LabelNode proceed = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME, "denyClearMap", "(Ljava/lang/Object;)Z", false));
            guard.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
            guard.add(new InsnNode(Opcodes.RETURN));
            guard.add(proceed);
            method.instructions.insert(guard);
            changed = true;
        }
        if (owner.equals("java/util/concurrent/ConcurrentHashMap")
                && method.name.equals("replaceNode")
                && method.desc.equals("(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;")
                && !hasHook(method, "denyMapKeyRemove")) {
            InsnList guard = new InsnList();
            LabelNode proceed = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 2));
            guard.add(new JumpInsnNode(Opcodes.IFNONNULL, proceed));
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new VarInsnNode(Opcodes.ALOAD, 1));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME, "denyMapKeyRemove", "(Ljava/lang/Object;Ljava/lang/Object;)Z", false));
            guard.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
            guard.add(new InsnNode(Opcodes.ACONST_NULL));
            guard.add(new InsnNode(Opcodes.ARETURN));
            guard.add(proceed);
            method.instructions.insert(guard);
            changed = true;
        }

        int base = method.maxLocals;
        for (AbstractInsnNode insn : method.instructions.toArray()) {
            if (insn.getOpcode() == Opcodes.AASTORE) {
                method.maxLocals = Math.max(method.maxLocals, base + 3);
                InsnList rep = new InsnList();
                LabelNode done = new LabelNode();
                rep.add(new VarInsnNode(Opcodes.ASTORE, base));
                rep.add(new VarInsnNode(Opcodes.ISTORE, base + 1));
                rep.add(new VarInsnNode(Opcodes.ASTORE, base + 2));
                rep.add(new VarInsnNode(Opcodes.ALOAD, base + 2));
                rep.add(new VarInsnNode(Opcodes.ILOAD, base + 1));
                rep.add(new VarInsnNode(Opcodes.ALOAD, base));
                rep.add(new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME, "denyArrayStore", "([Ljava/lang/Object;ILjava/lang/Object;)Z", false));
                rep.add(new JumpInsnNode(Opcodes.IFNE, done));
                rep.add(new VarInsnNode(Opcodes.ALOAD, base + 2));
                rep.add(new VarInsnNode(Opcodes.ILOAD, base + 1));
                rep.add(new VarInsnNode(Opcodes.ALOAD, base));
                rep.add(new InsnNode(Opcodes.AASTORE));
                rep.add(done);
                method.instructions.insertBefore(insn, rep);
                method.instructions.remove(insn);
                changed = true;
            } else if (insn instanceof MethodInsnNode && insn.getOpcode() == Opcodes.INVOKESTATIC) {
                MethodInsnNode call = (MethodInsnNode) insn;
                if (call.owner.equals("java/lang/System")
                        && call.name.equals("arraycopy")
                        && call.desc.equals("(Ljava/lang/Object;ILjava/lang/Object;II)V")) {
                    method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME,
                            "guardedArrayCopy", "(Ljava/lang/Object;ILjava/lang/Object;II)V", false));
                    changed = true;
                } else if (call.owner.equals("java/util/Arrays")
                        && call.name.equals("fill")
                        && !owner.equals("java/util/Arrays")) {
                    if (call.desc.equals("([Ljava/lang/Object;Ljava/lang/Object;)V")) {
                        method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME,
                                "guardedArraysFillAll", "([Ljava/lang/Object;Ljava/lang/Object;)V", false));
                        changed = true;
                    } else if (call.desc.equals("([Ljava/lang/Object;IILjava/lang/Object;)V")) {
                        method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, RUNTIME,
                                "guardedArraysFill", "([Ljava/lang/Object;IILjava/lang/Object;)V", false));
                        changed = true;
                    }
                }
            }
        }
        return changed;
    }

    private static boolean hasHook(MethodNode method, String name) {
        for (AbstractInsnNode i : method.instructions.toArray()) {
            if (i instanceof MethodInsnNode) {
                MethodInsnNode m = (MethodInsnNode) i;
                if (m.owner.equals(RUNTIME) && m.name.equals(name)) return true;
            }
        }
        return false;
    }
}
