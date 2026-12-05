package transcen.reinforced;

import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

public final class TranscenArrayDefense {
    private static final String LENS = "transcen/reinforced/TranscenLens";
    private static final Set<String> JDK_TARGETS = new HashSet<String>(Arrays.asList(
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

    private TranscenArrayDefense() {}

    public static void warm() {
        TranscenLens.transcenArrayEntryProtected(null);
    }

    public static boolean isJdkCollectionTarget(String internalName) {
        return internalName != null && JDK_TARGETS.contains(internalName);
    }

    public static boolean isArrayGuardScope(String internalName) {
        if (internalName == null) return false;
        if (JDK_TARGETS.contains(internalName)) return true;
        if (internalName.startsWith("it/unimi/dsi/fastutil/")) return true;
        if (internalName.startsWith("net/minecraft/")) return true;
        return !internalName.startsWith("java/")
                && !internalName.startsWith("javax/")
                && !internalName.startsWith("jdk/")
                && !internalName.startsWith("sun/")
                && !internalName.startsWith("com/sun/")
                && !internalName.startsWith("org/objectweb/")
                && !internalName.startsWith("cpw/mods/")
                && !internalName.startsWith("net/minecraftforge/")
                && !internalName.startsWith("org/spongepowered/")
                && !internalName.startsWith("org/apache/")
                && !internalName.startsWith("com/google/")
                && !internalName.startsWith("com/mojang/")
                && !internalName.startsWith("io/netty/")
                && !internalName.startsWith("org/lwjgl/")
                && !internalName.startsWith("org/slf4j/")
                && !internalName.startsWith("joptsimple/")
                && !internalName.startsWith("com/electronwill/")
                && !internalName.startsWith("net/minecrell/")
                && !internalName.startsWith("org/jline/")
                && !internalName.startsWith("org/antlr/")
                && !internalName.startsWith("com/typesafe/")
                && !internalName.startsWith("org/codehaus/")
                && !internalName.startsWith("net/lingala/zip4j/")
                && !internalName.startsWith("transcen/")
                && !internalName.startsWith("com/example/transcenmod/");
    }

    public static byte[] weaveJdkCollection(byte[] bytes) {
        ClassReader reader = new ClassReader(bytes);
        String owner = reader.getClassName();
        if (!JDK_TARGETS.contains(owner)) return null;
        ClassNode node = new ClassNode();
        reader.accept(node, ClassReader.EXPAND_FRAMES);
        String digest = TranscenRewriteAnalysis.inputDigest(bytes);
        boolean changed = false;
        for (int i = 0; i < node.methods.size(); i++) {
            MethodNode method = node.methods.get(i);
            if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
            if (method.name.equals("<clinit>")) continue;
            if (owner.equals("java/util/Arrays") && !method.name.equals("fill")) continue;
            Map<AbstractInsnNode, TranscenRewriteAnalysis.State> states =
                    TranscenRewriteAnalysis.analyze(owner, method, digest);
            changed |= weaveMethod(owner, method, states);
        }
        if (!changed) return null;
        return TranscenReceiverFrames.write(null, reader, node, digest);
    }

    public static boolean weaveMethod(String owner, MethodNode method,
                                      Map<AbstractInsnNode, TranscenRewriteAnalysis.State> states) {
        if (!isArrayGuardScope(owner)) return false;
        if (method.name.equals("<clinit>")) return false;
        boolean changed = false;

        if (FASTUTIL_MAPS.contains(owner)
                && method.name.equals("removeEntry")
                && method.desc.equals("(I)Ljava/lang/Object;")
                && !hasLensCall(method, "transcenDenyFastutilRemove")) {
            InsnList guard = new InsnList();
            LabelNode proceed = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new VarInsnNode(Opcodes.ILOAD, 1));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LENS,
                    "transcenDenyFastutilRemove", "(Ljava/lang/Object;I)Z", false));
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
                && !hasLensCall(method, "transcenArrayEntryProtected")) {
            InsnList guard = new InsnList();
            LabelNode proceed = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 1));
            guard.add(new JumpInsnNode(Opcodes.IFNULL, proceed));
            guard.add(new VarInsnNode(Opcodes.ALOAD, 1));
            guard.add(new FieldInsnNode(Opcodes.GETFIELD, "java/util/LinkedList$Node", "item", "Ljava/lang/Object;"));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LENS,
                    "transcenArrayEntryProtected", "(Ljava/lang/Object;)Z", false));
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
                && !hasLensCall(method, "transcenDenyMapKeyRemove")) {
            InsnList guard = new InsnList();
            LabelNode proceed = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new VarInsnNode(Opcodes.ALOAD, 2));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LENS,
                    "transcenDenyMapKeyRemove", "(Ljava/lang/Object;Ljava/lang/Object;)Z", false));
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
                && !hasLensCall(method, "transcenDenyArrayStore")) {
            InsnList guard = new InsnList();
            LabelNode proceed = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 1));
            guard.add(new VarInsnNode(Opcodes.ILOAD, 2));
            guard.add(new InsnNode(Opcodes.ACONST_NULL));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LENS,
                    "transcenDenyArrayStore", "([Ljava/lang/Object;ILjava/lang/Object;)Z", false));
            guard.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
            guard.add(new InsnNode(Opcodes.RETURN));
            guard.add(proceed);
            method.instructions.insert(guard);
            changed = true;
        }
        if ((owner.equals("java/util/ArrayList") || owner.equals("java/util/concurrent/CopyOnWriteArrayList"))
                && method.name.equals("remove")
                && method.desc.equals("(I)Ljava/lang/Object;")
                && !hasLensCall(method, "transcenDenyListRemoveAt")) {
            InsnList guard = new InsnList();
            LabelNode proceed = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new VarInsnNode(Opcodes.ILOAD, 1));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LENS,
                    "transcenDenyListRemoveAt", "(Ljava/lang/Object;I)Z", false));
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
                && !hasLensCall(method, "transcenDenyClearCollection")) {
            InsnList guard = new InsnList();
            LabelNode proceed = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LENS,
                    "transcenDenyClearCollection", "(Ljava/lang/Object;)Z", false));
            guard.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
            guard.add(new InsnNode(Opcodes.RETURN));
            guard.add(proceed);
            method.instructions.insert(guard);
            changed = true;
        }
        if ((owner.equals("java/util/HashMap") || owner.equals("java/util/concurrent/ConcurrentHashMap"))
                && method.name.equals("clear")
                && method.desc.equals("()V")
                && !hasLensCall(method, "transcenDenyClearMap")) {
            InsnList guard = new InsnList();
            LabelNode proceed = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LENS,
                    "transcenDenyClearMap", "(Ljava/lang/Object;)Z", false));
            guard.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
            guard.add(new InsnNode(Opcodes.RETURN));
            guard.add(proceed);
            method.instructions.insert(guard);
            changed = true;
        }

        if (owner.equals("java/util/concurrent/ConcurrentHashMap")
                && method.name.equals("replaceNode")
                && method.desc.equals("(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;")
                && !hasLensCall(method, "transcenDenyMapKeyRemove")) {
            InsnList guard = new InsnList();
            LabelNode proceed = new LabelNode();
            guard.add(new VarInsnNode(Opcodes.ALOAD, 2));
            guard.add(new JumpInsnNode(Opcodes.IFNONNULL, proceed));
            guard.add(new VarInsnNode(Opcodes.ALOAD, 0));
            guard.add(new VarInsnNode(Opcodes.ALOAD, 1));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LENS,
                    "transcenDenyMapKeyRemove", "(Ljava/lang/Object;Ljava/lang/Object;)Z", false));
            guard.add(new JumpInsnNode(Opcodes.IFEQ, proceed));
            guard.add(new InsnNode(Opcodes.ACONST_NULL));
            guard.add(new InsnNode(Opcodes.ARETURN));
            guard.add(proceed);
            method.instructions.insert(guard);
            changed = true;
        }

        int base = method.maxLocals;
        AbstractInsnNode[] insns = method.instructions.toArray();
        for (AbstractInsnNode insn : insns) {
            TranscenRewriteAnalysis.State state = states.get(insn);
            if (state == null || !state.reachable() || state.uninitializedThis()) continue;

            if (insn.getOpcode() == Opcodes.AASTORE) {
                if (state.uninitializedStackValue(0) || state.uninitializedStackValue(2)) continue;
                method.maxLocals = Math.max(method.maxLocals, base + 3);
                InsnList rep = new InsnList();
                LabelNode done = new LabelNode();

                rep.add(new VarInsnNode(Opcodes.ASTORE, base));
                rep.add(new VarInsnNode(Opcodes.ISTORE, base + 1));
                rep.add(new VarInsnNode(Opcodes.ASTORE, base + 2));
                rep.add(new VarInsnNode(Opcodes.ALOAD, base + 2));
                rep.add(new VarInsnNode(Opcodes.ILOAD, base + 1));
                rep.add(new VarInsnNode(Opcodes.ALOAD, base));
                rep.add(new MethodInsnNode(Opcodes.INVOKESTATIC, LENS,
                        "transcenDenyArrayStore", "([Ljava/lang/Object;ILjava/lang/Object;)Z", false));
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
                    method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, LENS,
                            "transcenGuardedArrayCopy", "(Ljava/lang/Object;ILjava/lang/Object;II)V", false));
                    changed = true;
                } else if (call.owner.equals("java/util/Arrays")
                        && call.name.equals("fill")
                        && !owner.equals("java/util/Arrays")) {
                    if (call.desc.equals("([Ljava/lang/Object;Ljava/lang/Object;)V")) {
                        method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, LENS,
                                "transcenGuardedArraysFillAll", "([Ljava/lang/Object;Ljava/lang/Object;)V", false));
                        changed = true;
                    } else if (call.desc.equals("([Ljava/lang/Object;IILjava/lang/Object;)V")) {
                        method.instructions.set(call, new MethodInsnNode(Opcodes.INVOKESTATIC, LENS,
                                "transcenGuardedArraysFill", "([Ljava/lang/Object;IILjava/lang/Object;)V", false));
                        changed = true;
                    }
                }
            }
        }
        return changed;
    }

    private static boolean hasLensCall(MethodNode method, String name) {
        for (AbstractInsnNode i : method.instructions.toArray()) {
            if (i instanceof MethodInsnNode) {
                MethodInsnNode m = (MethodInsnNode) i;
                if (m.owner.equals(LENS) && m.name.equals(name)) return true;
            }
        }
        return false;
    }
}
