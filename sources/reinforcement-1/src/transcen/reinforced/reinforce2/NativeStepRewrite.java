package transcen.reinforced.reinforce2;

import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import transcen.reinforced.TranscenReceiverFrames;

final class NativeStepRewrite {
    private static final String GATE = "transcen/reinforced/reinforce2/NativeGate";
    private static final int NOT_INDEPENDENT = -2;
    private static final int VOID_STEP = -1;
    private NativeStepRewrite() {}

    static byte[] weave(byte[] original, Set<String> denied, boolean entry, ClassLoader loader) {
        return weave(original, denied, entry, null, loader);
    }

    static byte[] weave(byte[] original, Set<String> denied, boolean entry, Set<String> delegatedMethods, ClassLoader loader) {
        ClassReader reader = new ClassReader(original);
        ClassNode type = new ClassNode();
        reader.accept(type, ClassReader.EXPAND_FRAMES);
        Set<String> changed = new HashSet<>();
        for (MethodNode method : type.methods) {
            if ((method.access & (Opcodes.ACC_NATIVE | Opcodes.ACC_ABSTRACT)) != 0) continue;

            boolean eligible = entry || method.name.equals("<init>")
                    && type.interfaces.contains(StartupCapabilityPolicy.EARLY_SERVICE)
                    || delegatedMethods != null && delegatedMethods.contains(method.name + method.desc);
            if (method.visibleAnnotations != null)
                for (AnnotationNode annotation : method.visibleAnnotations)
                    if (annotation.desc.equals("Lnet/minecraftforge/eventbus/api/SubscribeEvent;")) eligible = true;
            if (!eligible) continue;
            Frame<SourceValue>[] frames;
            try {
                frames = new Analyzer<SourceValue>(new SourceInterpreter()).analyze(type.name, method);
            } catch (AnalyzerException invalid) {
                throw new IllegalStateException("Startup statement analysis failed: " + type.name + "." + method.name, invalid);
            }
            AbstractInsnNode[] instructions = method.instructions.toArray();
            List<int[]> statements = new ArrayList<>();
            int start = -1;
            boolean initialized = !method.name.equals("<init>");
            boolean isStatic = (method.access & Opcodes.ACC_STATIC) != 0;
            for (int index = 0; index < instructions.length; index++) {
                AbstractInsnNode instruction = instructions[index];
                if (instruction.getOpcode() < 0 || frames[index] == null) continue;
                if (frames[index].getStackSize() == 0) {
                    if (start >= 0 && initialized) {
                        int storeVar = independentStore(method.instructions, instructions, start, index, isStatic);
                        if (storeVar != NOT_INDEPENDENT)
                            statements.add(new int[] {start, index, storeVar});
                    }
                    start = index;
                }
                if (!initialized && instruction instanceof MethodInsnNode) {
                    MethodInsnNode call = (MethodInsnNode) instruction;
                    int receiver = frames[index].getStackSize() - Type.getArgumentTypes(call.desc).length - 1;
                    if (call.name.equals("<init>") && receiver >= 0)
                        for (AbstractInsnNode source : frames[index].getStack(receiver).insns)
                            if (source instanceof VarInsnNode && source.getOpcode() == Opcodes.ALOAD
                                    && ((VarInsnNode) source).var == 0) {
                                initialized = true;

                                start = -1;
                            }
                }
            }
            for (int[] statement : statements) {
                int first = statement[0], after = statement[1], storeVar = statement[2];
                AbstractInsnNode last = instructions[after].getPrevious();
                while (last != null && last.getOpcode() < 0) last = last.getPrevious();
                MethodInsnNode terminal = storeVar == VOID_STEP ? terminal(last) : null;
                MethodInsnNode bridgeCall = null;
                for (int i = first; i < after; i++) {
                    if (instructions[i] instanceof MethodInsnNode) {
                        MethodInsnNode candidate = (MethodInsnNode) instructions[i];
                        if (candidate.getOpcode() == Opcodes.INVOKESTATIC
                                && "(Ljava/lang/String;[Ljava/lang/Object;)Ljava/lang/Object;".equals(candidate.desc)) {
                            bridgeCall = candidate;
                        }
                    }
                }
                int bridgeArgsVar = bridgeCall != null ? method.maxLocals++ : -1;
                String storeArrayDesc = storeVar >= 0 ? storedArrayDescriptor(last) : null;
                LabelNode begin = new LabelNode(), end = new LabelNode(), handler = new LabelNode();
                LabelNode rethrow = new LabelNode(), done = new LabelNode();
                String site = type.name + "." + method.name + method.desc + " statement@" + first;
                InsnList prefix = new InsnList();
                if (terminal != null && denied.contains(terminal.owner + "." + terminal.name + terminal.desc)) {
                    prefix.add(new LdcInsnNode(Type.getObjectType(type.name)));
                    prefix.add(new LdcInsnNode(terminal.owner + "." + terminal.name + terminal.desc));
                    prefix.add(new MethodInsnNode(Opcodes.INVOKESTATIC, GATE, "skipVerifiedStep",
                            "(Ljava/lang/Class;Ljava/lang/String;)Z", false));
                    prefix.add(new JumpInsnNode(Opcodes.IFNE, done));
                }
                if (bridgeArgsVar >= 0) {
                    prefix.add(new InsnNode(Opcodes.ACONST_NULL));
                    prefix.add(new VarInsnNode(Opcodes.ASTORE, bridgeArgsVar));
                }
                prefix.add(begin);
                method.instructions.insertBefore(instructions[first], prefix);
                if (bridgeCall != null) {
                    InsnList save = new InsnList();
                    save.add(new InsnNode(Opcodes.DUP));
                    save.add(new VarInsnNode(Opcodes.ASTORE, bridgeArgsVar));
                    method.instructions.insertBefore(bridgeCall, save);
                }
                InsnList suffix = new InsnList();
                suffix.add(end); suffix.add(done);
                method.instructions.insert(last, suffix);

                TryCatchBlockNode stepCatch = new TryCatchBlockNode(begin, end, handler, "java/lang/Throwable");
                int insertAt = method.tryCatchBlocks.size();
                for (int tcIdx = 0; tcIdx < method.tryCatchBlocks.size(); tcIdx++) {
                    TryCatchBlockNode existing = method.tryCatchBlocks.get(tcIdx);
                    int exStart = method.instructions.indexOf(existing.start);
                    int exEnd = method.instructions.indexOf(existing.end);
                    int bIdx = method.instructions.indexOf(begin);
                    int eIdx = method.instructions.indexOf(end);
                    if (exStart <= bIdx && exEnd >= eIdx && (exStart < bIdx || exEnd > eIdx)) {
                        insertAt = tcIdx;
                        break;
                    }
                }
                method.tryCatchBlocks.add(insertAt, stepCatch);
                method.instructions.add(handler);
                method.instructions.add(new LdcInsnNode(Type.getObjectType(type.name)));
                method.instructions.add(new InsnNode(Opcodes.SWAP));
                method.instructions.add(new LdcInsnNode(site));
                method.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, GATE, "recoverStep",
                        "(Ljava/lang/Class;Ljava/lang/Throwable;Ljava/lang/String;)Ljava/lang/Throwable;", false));
                method.instructions.add(new InsnNode(Opcodes.DUP));
                method.instructions.add(new JumpInsnNode(Opcodes.IFNONNULL, rethrow));
                method.instructions.add(new InsnNode(Opcodes.POP));
                if (bridgeArgsVar >= 0) {
                    method.instructions.add(new LdcInsnNode(Type.getObjectType(type.name)));
                    method.instructions.add(new VarInsnNode(Opcodes.ALOAD, bridgeArgsVar));
                    method.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, GATE, "recoverNativeDefineClass",
                            "(Ljava/lang/Class;[Ljava/lang/Object;)Ljava/lang/Object;", false));
                    if (storeVar >= 0 && storeArrayDesc != null) {
                        method.instructions.add(new InsnNode(Opcodes.POP));
                        emitEmptyArray(method.instructions, storeArrayDesc);
                        method.instructions.add(new VarInsnNode(Opcodes.ASTORE, storeVar));
                    } else if (storeVar >= 0) {
                        method.instructions.add(new VarInsnNode(Opcodes.ASTORE, storeVar));
                    } else {
                        method.instructions.add(new InsnNode(Opcodes.POP));
                    }
                } else if (storeVar >= 0) {
                    if (storeArrayDesc != null) {
                        emitEmptyArray(method.instructions, storeArrayDesc);
                    } else {
                        method.instructions.add(new InsnNode(Opcodes.ACONST_NULL));
                    }
                    method.instructions.add(new VarInsnNode(Opcodes.ASTORE, storeVar));
                }
                method.instructions.add(new JumpInsnNode(Opcodes.GOTO, done));
                method.instructions.add(rethrow);
                method.instructions.add(new InsnNode(Opcodes.ATHROW));
                changed.add(method.name + method.desc);
                System.err.println("[reinforce2] Original startup statement isolated: " + site);
            }
        }
        if (changed.isEmpty()) return original;
        TranscenReceiverFrames.rebuild(loader, reader, type, changed);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        type.accept(writer);
        return writer.toByteArray();
    }

    private static int independentStore(InsnList list, AbstractInsnNode[] instructions, int first, int after, boolean isStatic) {
        int lastReal = after - 1;
        while (lastReal >= first && instructions[lastReal].getOpcode() < 0) lastReal--;
        if (lastReal < first) return NOT_INDEPENDENT;
        int storeVar = VOID_STEP;
        int scanEnd = after;
        if (instructions[lastReal].getOpcode() == Opcodes.ASTORE && instructions[lastReal] instanceof VarInsnNode) {
            int var = ((VarInsnNode) instructions[lastReal]).var;
            if (!isStatic && var == 0) return NOT_INDEPENDENT;
            storeVar = var;
            scanEnd = lastReal;
        }
        boolean invokes = false;
        for (int index = first; index < scanEnd; index++) {
            AbstractInsnNode instruction = instructions[index];
            int opcode = instruction.getOpcode();
            if (instruction instanceof JumpInsnNode) {
                int target = list.indexOf(((JumpInsnNode) instruction).label);
                if (target <= index || target >= scanEnd) return NOT_INDEPENDENT;
                continue;
            }
            if (instruction instanceof LookupSwitchInsnNode
                    || instruction instanceof TableSwitchInsnNode || opcode == Opcodes.ATHROW
                    || opcode >= Opcodes.IRETURN && opcode <= Opcodes.RETURN
                    || opcode >= Opcodes.ISTORE && opcode <= Opcodes.ASTORE
                    || opcode == Opcodes.IINC || opcode == Opcodes.MONITORENTER || opcode == Opcodes.MONITOREXIT)
                return NOT_INDEPENDENT;
            if (instruction instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) instruction;
                if (call.owner.startsWith("transcen/")) return NOT_INDEPENDENT;
                invokes = true;
            } else if (instruction instanceof InvokeDynamicInsnNode) invokes = true;
        }
        return invokes ? storeVar : NOT_INDEPENDENT;
    }

    private static MethodInsnNode terminal(AbstractInsnNode last) {
        if (!(last instanceof MethodInsnNode)) return null;
        MethodInsnNode call = (MethodInsnNode) last;
        if (Type.getReturnType(call.desc).getSort() != Type.VOID || call.name.equals("<init>")) return null;
        AbstractInsnNode next = opcodeAfter(last);
        if (!(next instanceof LdcInsnNode)) return null;
        next = opcodeAfter(next);
        if (!(next instanceof MethodInsnNode)) return null;
        MethodInsnNode marker = (MethodInsnNode) next;
        return marker.owner.equals(GATE) && marker.name.equals("continueStartup") ? call : null;
    }

    private static String storedArrayDescriptor(AbstractInsnNode last) {
        if (last == null || last.getOpcode() != Opcodes.ASTORE) return null;
        AbstractInsnNode prev = last.getPrevious();
        while (prev != null && prev.getOpcode() < 0) prev = prev.getPrevious();
        if (prev instanceof TypeInsnNode && prev.getOpcode() == Opcodes.CHECKCAST) {
            String desc = ((TypeInsnNode) prev).desc;
            return desc != null && desc.startsWith("[") ? desc : null;
        }
        if (prev instanceof MethodInsnNode) {
            String ret = Type.getReturnType(((MethodInsnNode) prev).desc).getDescriptor();
            return ret != null && ret.startsWith("[") ? ret : null;
        }
        return null;
    }

    private static void emitEmptyArray(InsnList out, String arrayDesc) {
        Type type = Type.getType(arrayDesc);
        int dims = type.getDimensions();
        if (dims > 1) {
            for (int i = 0; i < dims; i++) out.add(new InsnNode(Opcodes.ICONST_0));
            out.add(new MultiANewArrayInsnNode(type.getDescriptor(), dims));
            return;
        }
        out.add(new InsnNode(Opcodes.ICONST_0));
        Type elem = type.getElementType();
        switch (elem.getSort()) {
            case Type.BOOLEAN: out.add(new IntInsnNode(Opcodes.NEWARRAY, Opcodes.T_BOOLEAN)); return;
            case Type.CHAR: out.add(new IntInsnNode(Opcodes.NEWARRAY, Opcodes.T_CHAR)); return;
            case Type.FLOAT: out.add(new IntInsnNode(Opcodes.NEWARRAY, Opcodes.T_FLOAT)); return;
            case Type.DOUBLE: out.add(new IntInsnNode(Opcodes.NEWARRAY, Opcodes.T_DOUBLE)); return;
            case Type.BYTE: out.add(new IntInsnNode(Opcodes.NEWARRAY, Opcodes.T_BYTE)); return;
            case Type.SHORT: out.add(new IntInsnNode(Opcodes.NEWARRAY, Opcodes.T_SHORT)); return;
            case Type.INT: out.add(new IntInsnNode(Opcodes.NEWARRAY, Opcodes.T_INT)); return;
            case Type.LONG: out.add(new IntInsnNode(Opcodes.NEWARRAY, Opcodes.T_LONG)); return;
            default: out.add(new TypeInsnNode(Opcodes.ANEWARRAY, elem.getInternalName()));
        }
    }

    private static AbstractInsnNode opcodeAfter(AbstractInsnNode instruction) {
        for (instruction = instruction.getNext(); instruction != null && instruction.getOpcode() < 0;
             instruction = instruction.getNext()) { }
        return instruction;
    }
}
