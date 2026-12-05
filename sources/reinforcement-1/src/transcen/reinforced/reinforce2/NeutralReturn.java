package transcen.reinforced.reinforce2;

import java.io.IOException;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import transcen.reinforced.TranscenOrigins;

public final class NeutralReturn {
    private NeutralReturn() {}

    public static void emitArray(MethodVisitor mv, Type arrayType) {
        mv.visitInsn(Opcodes.ICONST_0);
        Type elem = Type.getType(arrayType.getDescriptor().substring(1));
        if (elem.getSort() == Type.OBJECT || elem.getSort() == Type.ARRAY) {
            mv.visitTypeInsn(Opcodes.ANEWARRAY, elem.getInternalName());
        } else {
            int[] prim = new int[] {
                    0, Opcodes.T_BOOLEAN, Opcodes.T_CHAR, Opcodes.T_BYTE, Opcodes.T_SHORT,
                    Opcodes.T_INT, Opcodes.T_FLOAT, Opcodes.T_LONG, Opcodes.T_DOUBLE
            };
            mv.visitIntInsn(Opcodes.NEWARRAY, prim[elem.getSort()]);
        }
    }

    public static boolean emitObject(MethodVisitor mv, Type retType) {
        String name = retType.getInternalName();
        switch (name) {
            case "java/lang/String":
                mv.visitLdcInsn("");
                return true;
            case "java/util/Optional":
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Optional", "empty", "()Ljava/util/Optional;", false);
                return true;
            case "java/util/List":
            case "java/util/Collection":
            case "java/lang/Iterable":
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Collections", "emptyList", "()Ljava/util/List;", false);
                return true;
            case "java/util/Iterator":
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Collections", "emptyIterator", "()Ljava/util/Iterator;", false);
                return true;
            case "java/util/Set":
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Collections", "emptySet", "()Ljava/util/Set;", false);
                return true;
            case "java/util/Map":
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "java/util/Collections", "emptyMap", "()Ljava/util/Map;", false);
                return true;
            case "com/google/common/collect/Multimap":
            case "com/google/common/collect/ImmutableMultimap":
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "com/google/common/collect/ImmutableMultimap",
                        "of", "()Lcom/google/common/collect/ImmutableMultimap;", false);
                return true;
            case "com/google/common/collect/ImmutableListMultimap":
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "com/google/common/collect/ImmutableListMultimap",
                        "of", "()Lcom/google/common/collect/ImmutableListMultimap;", false);
                return true;
            case "com/google/common/collect/ImmutableSetMultimap":
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "com/google/common/collect/ImmutableSetMultimap",
                        "of", "()Lcom/google/common/collect/ImmutableSetMultimap;", false);
                return true;
            case "net/minecraft/network/chat/Component":
            case "net/minecraft/network/chat/MutableComponent":
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "net/minecraft/network/chat/Component",
                        "m_237119_", "()Lnet/minecraft/network/chat/MutableComponent;", true);
                return true;
            case "net/minecraft/util/profiling/ProfilerFiller":
                mv.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/util/profiling/InactiveProfiler",
                        "f_18554_", "Lnet/minecraft/util/profiling/InactiveProfiler;");
                return true;
            case "net/minecraft/nbt/Tag":
            case "net/minecraft/nbt/CompoundTag":
                mv.visitTypeInsn(Opcodes.NEW, "net/minecraft/nbt/CompoundTag");
                mv.visitInsn(Opcodes.DUP);
                mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "net/minecraft/nbt/CompoundTag", "<init>", "()V", false);
                return true;
            case "net/minecraft/nbt/ListTag":
                mv.visitTypeInsn(Opcodes.NEW, "net/minecraft/nbt/ListTag");
                mv.visitInsn(Opcodes.DUP);
                mv.visitMethodInsn(Opcodes.INVOKESPECIAL, "net/minecraft/nbt/ListTag", "<init>", "()V", false);
                return true;
            case "net/minecraftforge/common/util/LazyOptional":
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "net/minecraftforge/common/util/LazyOptional",
                        "empty", "()Lnet/minecraftforge/common/util/LazyOptional;", false);
                return true;
            case "net/minecraft/world/InteractionResult":
                mv.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/world/InteractionResult",
                        "PASS", "Lnet/minecraft/world/InteractionResult;");
                return true;
            case "net/minecraft/world/InteractionResultHolder":
                mv.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/world/item/ItemStack",
                        "f_41583_", "Lnet/minecraft/world/item/ItemStack;");
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "net/minecraft/world/InteractionResultHolder",
                        "m_19098_", "(Ljava/lang/Object;)Lnet/minecraft/world/InteractionResultHolder;", false);
                return true;
            case "net/minecraft/world/item/ItemStack":
                mv.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/world/item/ItemStack",
                        "f_41583_", "Lnet/minecraft/world/item/ItemStack;");
                return true;
            case "net/minecraft/world/item/UseAnim":
                mv.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/world/item/UseAnim",
                        "NONE", "Lnet/minecraft/world/item/UseAnim;");
                return true;
            case "net/minecraft/world/phys/Vec3":
                mv.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/world/phys/Vec3",
                        "f_82478_", "Lnet/minecraft/world/phys/Vec3;");
                return true;
            case "net/minecraft/core/BlockPos":
                mv.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/core/BlockPos",
                        "f_121853_", "Lnet/minecraft/core/BlockPos;");
                return true;
            case "it/unimi/dsi/fastutil/objects/ObjectCollection":
            case "it/unimi/dsi/fastutil/objects/ObjectList":
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "it/unimi/dsi/fastutil/objects/ObjectLists",
                        "emptyList", "()Lit/unimi/dsi/fastutil/objects/ObjectList;", false);
                return true;
            case "it/unimi/dsi/fastutil/objects/ObjectSet":
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "it/unimi/dsi/fastutil/objects/ObjectSets",
                        "emptySet", "()Lit/unimi/dsi/fastutil/objects/ObjectSet;", false);
                return true;
            case "it/unimi/dsi/fastutil/ints/IntCollection":
            case "it/unimi/dsi/fastutil/ints/IntSet":
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "it/unimi/dsi/fastutil/ints/IntSets",
                        "emptySet", "()Lit/unimi/dsi/fastutil/ints/IntSet;", false);
                return true;
            case "it/unimi/dsi/fastutil/ints/Int2ObjectMap":
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "it/unimi/dsi/fastutil/ints/Int2ObjectMaps",
                        "emptyMap", "()Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;", false);
                return true;
            case "it/unimi/dsi/fastutil/longs/LongCollection":
            case "it/unimi/dsi/fastutil/longs/LongSet":
                mv.visitMethodInsn(Opcodes.INVOKESTATIC, "it/unimi/dsi/fastutil/longs/LongSets",
                        "emptySet", "()Lit/unimi/dsi/fastutil/longs/LongSet;", false);
                return true;
            case "net/minecraft/client/renderer/block/model/ItemOverrides":
                mv.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/client/renderer/block/model/ItemOverrides",
                        "f_111734_", "Lnet/minecraft/client/renderer/block/model/ItemOverrides;");
                return true;
            case "net/minecraft/client/renderer/block/model/ItemTransforms":
                mv.visitFieldInsn(Opcodes.GETSTATIC, "net/minecraft/client/renderer/block/model/ItemTransforms",
                        "f_111786_", "Lnet/minecraft/client/renderer/block/model/ItemTransforms;");
                return true;
            default:
                return false;
        }
    }

    public static void emitReturn(MethodVisitor mv, Type retType) {
        switch (retType.getSort()) {
            case Type.VOID:
                mv.visitInsn(Opcodes.RETURN);
                return;
            case Type.BOOLEAN:
            case Type.BYTE:
            case Type.CHAR:
            case Type.SHORT:
            case Type.INT:
                mv.visitInsn(Opcodes.ICONST_0);
                mv.visitInsn(Opcodes.IRETURN);
                return;
            case Type.LONG:
                mv.visitInsn(Opcodes.LCONST_0);
                mv.visitInsn(Opcodes.LRETURN);
                return;
            case Type.FLOAT:
                mv.visitInsn(Opcodes.FCONST_0);
                mv.visitInsn(Opcodes.FRETURN);
                return;
            case Type.DOUBLE:
                mv.visitInsn(Opcodes.DCONST_0);
                mv.visitInsn(Opcodes.DRETURN);
                return;
            case Type.ARRAY:
                emitArray(mv, retType);
                mv.visitInsn(Opcodes.ARETURN);
                return;
            default:
                if (!emitObject(mv, retType)) {
                    mv.visitInsn(Opcodes.ACONST_NULL);
                }
                mv.visitInsn(Opcodes.ARETURN);
        }
    }

    private static final class SuperSummary {
        final String superName;
        final String[] interfaces;
        final int access;
        final Map<String, Integer> methods;
        SuperSummary(String superName, String[] interfaces, int access, Map<String, Integer> methods) {
            this.superName = superName;
            this.interfaces = interfaces == null ? new String[0] : interfaces;
            this.access = access;
            this.methods = methods;
        }
    }

    private static SuperSummary inspectAncestor(ClassLoader loader, String internalName,
            Map<String, SuperSummary> localCache) {
        if (internalName == null) return null;
        if (localCache.containsKey(internalName)) return localCache.get(internalName);
        SuperSummary summary = null;
        try {
            byte[] metadata = TranscenOrigins.transcenMetadata(loader, internalName);
            if (metadata != null) {
                final String[] next = {null};
                final String[][] itfs = {null};
                final int[] acc = {0};
                final Map<String, Integer> declared = new HashMap<String, Integer>();
                new ClassReader(metadata).accept(new ClassVisitor(Opcodes.ASM9) {
                    @Override public void visit(int v, int a, String n, String s, String p, String[] i) {
                        next[0] = p;
                        itfs[0] = i;
                        acc[0] = a;
                    }
                    @Override public MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                        if (!n.startsWith("<")) declared.put(n + d, Integer.valueOf(a));
                        return null;
                    }
                }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                summary = new SuperSummary(next[0], itfs[0], acc[0], declared);
            }
        } catch (IOException | RuntimeException ignored) {
            summary = null;
        }
        localCache.put(internalName, summary);
        return summary;
    }

    private static boolean hasTrustedInterfaceDefault(ClassLoader loader, String startInterface,
            String key, Map<String, SuperSummary> localCache) {
        if (startInterface == null || !TargetedModCountermeasure.isTrustedNamespace(startInterface)) return false;
        Deque<String> queue = new ArrayDeque<String>();
        Set<String> visited = new HashSet<String>(8);
        queue.add(startInterface);
        visited.add(startInterface);
        while (!queue.isEmpty()) {
            String cur = queue.removeFirst();
            SuperSummary summary = inspectAncestor(loader, cur, localCache);
            if (summary == null || (summary.access & Opcodes.ACC_INTERFACE) == 0) continue;
            Integer access = summary.methods.get(key);
            if (access != null) {
                int a = access.intValue();
                if ((a & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0) {
                    if ((a & Opcodes.ACC_ABSTRACT) == 0 && (a & Opcodes.ACC_PUBLIC) != 0) return true;
                    continue;
                }
            }
            for (String superItf : summary.interfaces) {
                if (TargetedModCountermeasure.isTrustedNamespace(superItf) && visited.add(superItf)) {
                    queue.addLast(superItf);
                }
            }
        }
        return false;
    }

    private static String findTrustedDefaultInterface(ClassLoader loader, List<String> directInterfaces,
            String name, String desc, Map<String, SuperSummary> localCache) {
        if (directInterfaces == null || directInterfaces.isEmpty()) return null;
        String key = name + desc;
        String match = null;
        for (String itf : directInterfaces) {
            if (hasTrustedInterfaceDefault(loader, itf, key, localCache)) {
                if (match != null) return null;
                match = itf;
            }
        }
        return match;
    }

    private static boolean hasTrustedSuperMethod(ClassLoader loader, String directSuper,
            String name, String desc, Map<String, SuperSummary> localCache) {
        if (directSuper == null) return false;
        String key = name + desc;
        String cur = directSuper;
        Set<String> visited = null;
        List<String> trustedChain = null;
        boolean cleanChain = true;
        int depth = 0;
        while (cur != null) {
            if (depth > 0) {
                if (visited == null) visited = new HashSet<String>(8);
                if (!visited.add(cur)) break;
            }
            SuperSummary summary = inspectAncestor(loader, cur, localCache);
            if (summary == null) return false;
            Integer access = summary.methods.get(key);
            if (access != null) {
                int a = access.intValue();
                boolean callable = (a & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE | Opcodes.ACC_ABSTRACT)) == 0
                        && (a & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) != 0;
                return callable && TargetedModCountermeasure.isTrustedNamespace(cur);
            }
            if (summary.interfaces.length > 0) {
                if (TargetedModCountermeasure.isTrustedNamespace(cur)) {
                    if (trustedChain == null) trustedChain = new ArrayList<String>(4);
                    trustedChain.add(cur);
                } else {
                    cleanChain = false;
                }
            }
            cur = summary.superName;
            depth++;
        }
        if (cleanChain && trustedChain != null) {
            String matched = null;
            for (String cls : trustedChain) {
                SuperSummary summary = inspectAncestor(loader, cls, localCache);
                if (summary == null) continue;
                for (String itf : summary.interfaces) {
                    if (hasTrustedInterfaceDefault(loader, itf, key, localCache)) {
                        if (matched != null && !matched.equals(itf)) return false;
                        matched = itf;
                    }
                }
            }
            return matched != null;
        }
        return false;
    }

    public static byte[] neutralizeClass(byte[] bytes) {
        return neutralizeClass(null, bytes);
    }

    public static byte[] neutralizeClass(ClassLoader loader, byte[] bytes) {
        ClassReader reader = new ClassReader(bytes);
        ClassNode node = new ClassNode();
        reader.accept(node, 0);
        if ((node.access & (Opcodes.ACC_INTERFACE | Opcodes.ACC_ANNOTATION)) != 0) {
            return null;
        }
        String superName = node.superName == null ? "java/lang/Object" : node.superName;
        Map<String, SuperSummary> localCache = new HashMap<String, SuperSummary>();
        for (int i = 0; i < node.methods.size(); i++) {
            MethodNode m = node.methods.get(i);
            if ((m.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
            if (m.name.equals("<init>")) {
                if (!"java/lang/Object".equals(superName)) continue;
                m.instructions.clear();
                m.tryCatchBlocks.clear();
                m.localVariables = null;
                m.instructions.add(new VarInsnNode(Opcodes.ALOAD, 0));
                m.instructions.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false));
                m.instructions.add(new InsnNode(Opcodes.RETURN));
                m.maxStack = 1;
                m.maxLocals = Math.max(1, Type.getArgumentsAndReturnSizes(m.desc) >> 2);
                continue;
            }
            m.instructions.clear();
            m.tryCatchBlocks.clear();
            m.localVariables = null;
            InsnList replacement = new InsnList();
            Type retType = Type.getReturnType(m.desc);
            boolean canFallback = !m.name.equals("<clinit>")
                    && (m.access & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0
                    && (retType.getSort() == Type.OBJECT || retType.getSort() == Type.ARRAY);
            boolean fallbackToSuper = canFallback
                    && hasTrustedSuperMethod(loader, superName, m.name, m.desc, localCache);
            String fallbackItf = (!fallbackToSuper && canFallback && (node.version & 0xFFFF) >= Opcodes.V1_8)
                    ? findTrustedDefaultInterface(loader, node.interfaces, m.name, m.desc, localCache)
                    : null;
            if (fallbackToSuper || fallbackItf != null) {
                replacement.add(new VarInsnNode(Opcodes.ALOAD, 0));
                int slot = 1;
                for (Type arg : Type.getArgumentTypes(m.desc)) {
                    replacement.add(new VarInsnNode(arg.getOpcode(Opcodes.ILOAD), slot));
                    slot += arg.getSize();
                }
                if (fallbackToSuper) {
                    replacement.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, superName, m.name, m.desc, false));
                } else {
                    replacement.add(new MethodInsnNode(Opcodes.INVOKESPECIAL, fallbackItf, m.name, m.desc, true));
                }
                replacement.add(new InsnNode(Opcodes.ARETURN));
            } else {
                MethodVisitor emitter = new MethodVisitor(Opcodes.ASM9) {
                    @Override public void visitInsn(int opcode) { replacement.add(new InsnNode(opcode)); }
                    @Override public void visitIntInsn(int opcode, int operand) { replacement.add(new IntInsnNode(opcode, operand)); }
                    @Override public void visitTypeInsn(int opcode, String type) { replacement.add(new TypeInsnNode(opcode, type)); }
                    @Override public void visitLdcInsn(Object value) { replacement.add(new LdcInsnNode(value)); }
                    @Override public void visitFieldInsn(int opcode, String owner, String name, String desc) {
                        replacement.add(new FieldInsnNode(opcode, owner, name, desc));
                    }
                    @Override public void visitMethodInsn(int opcode, String owner, String name, String desc, boolean itf) {
                        replacement.add(new MethodInsnNode(opcode, owner, name, desc, itf));
                    }
                };
                emitReturn(emitter, retType);
            }
            m.instructions.add(replacement);
            m.maxStack = 0;
            m.maxLocals = Math.max(1, Type.getArgumentsAndReturnSizes(m.desc) >> 2);
        }
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }
}
