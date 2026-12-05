package transcen.reinforced.reinforce2;

import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import transcen.reinforced.TranscenReceiverFrames;

final class NativeStartupContinuation {
    private NativeStartupContinuation() {}

    static byte[] weave(byte[] bytes, Set<String> denied) {
        return weave(bytes, denied, true, null, null);
    }

    static byte[] weave(byte[] bytes, Set<String> denied, boolean entry, Set<String> supplierMethods, ClassLoader loader) {
        ClassReader reader = new ClassReader(bytes);
        ClassNode type = new ClassNode();
        reader.accept(type, loader != null ? ClassReader.EXPAND_FRAMES : 0);
        Set<String> changed = new HashSet<>();
        for (MethodNode method : type.methods) {
            if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
            int returnSort = Type.getReturnType(method.desc).getSort();
            boolean voidEntry = entry && returnSort == Type.VOID;
            boolean refSupplier = supplierMethods != null
                    && returnSort == Type.OBJECT
                    && supplierMethods.contains(method.name + method.desc);
            if (!voidEntry && !refSupplier) continue;
            Frame<SourceValue>[] frames;
            try {
                frames = new Analyzer<SourceValue>(new SourceInterpreter()).analyze(type.name, method);
            } catch (AnalyzerException invalid) {
                throw new IllegalStateException("Native startup return analysis failed: " + type.name + "." + method.name, invalid);
            }
            AbstractInsnNode[] instructions = method.instructions.toArray();
            Map<AbstractInsnNode, LabelNode> guarded = new LinkedHashMap<>();
            for (int index = 0; index < instructions.length; index++) {
                AbstractInsnNode instruction = instructions[index];
                Frame<SourceValue> frame = frames[index];
                if (frame == null || frame.getStackSize() == 0) continue;
                if (!dependent(frame.getStack(frame.getStackSize() - 1), frames, method, denied,
                        Collections.newSetFromMap(new IdentityHashMap<AbstractInsnNode, Boolean>()), 0)) continue;
                if (instruction instanceof JumpInsnNode
                        && (instruction.getOpcode() == Opcodes.IFEQ || instruction.getOpcode() == Opcodes.IFNE)) {

                    JumpInsnNode branch = (JumpInsnNode) instruction;
                    if (method.instructions.indexOf(branch.label) > index) {
                        if (voidEntry) collectReturns(instruction.getNext(), branch.label, guarded);
                        else collectNullReturns(instruction.getNext(), branch.label, frames, method, guarded);
                    }
                    continue;
                }
                List<LabelNode> branches = new ArrayList<>();
                if (instruction instanceof LookupSwitchInsnNode) {
                    LookupSwitchInsnNode branch = (LookupSwitchInsnNode) instruction;
                    branches.add(branch.dflt); branches.addAll(branch.labels);
                } else if (instruction instanceof TableSwitchInsnNode) {
                    TableSwitchInsnNode branch = (TableSwitchInsnNode) instruction;
                    branches.add(branch.dflt); branches.addAll(branch.labels);
                } else continue;
                Set<LabelNode> unique = Collections.newSetFromMap(new IdentityHashMap<LabelNode, Boolean>());
                unique.addAll(branches);
                if (unique.size() != 2) continue;
                branches = new ArrayList<>(unique);
                branches.sort(Comparator.comparingInt(method.instructions::indexOf));
                LabelNode first = branches.get(0), next = branches.get(1);
                if (method.instructions.indexOf(first) > index) {
                    if (voidEntry) collectReturns(first, next, guarded);
                    else collectNullReturns(first, next, frames, method, guarded);
                }
            }
            for (Map.Entry<AbstractInsnNode, LabelNode> exit : guarded.entrySet()) {
                InsnList guard = new InsnList();
                guard.add(new LdcInsnNode(Type.getObjectType(type.name)));
                guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC,
                        "transcen/reinforced/reinforce2/NativeGate", "continueStartup", "(Ljava/lang/Class;)Z", false));
                guard.add(new JumpInsnNode(Opcodes.IFNE, exit.getValue()));
                method.instructions.insertBefore(exit.getKey(), guard);
                changed.add(method.name + method.desc);
                System.err.println("[reinforce2] Native-dependent early return guarded: " + type.name + "." + method.name
                        + method.desc + "; entry and original subsequent statements retained");
            }
        }
        if (changed.isEmpty()) return bytes;
        if (loader != null) TranscenReceiverFrames.rebuild(loader, reader, type, changed);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        type.accept(writer);
        return writer.toByteArray();
    }

    private static void collectReturns(AbstractInsnNode first, LabelNode next,
                                       Map<AbstractInsnNode, LabelNode> guarded) {
        for (AbstractInsnNode current = first; current != next && current != null; current = current.getNext())
            if (current.getOpcode() == Opcodes.RETURN) guarded.putIfAbsent(current, next);
    }

    private static void collectNullReturns(AbstractInsnNode first, LabelNode next,
                                           Frame<SourceValue>[] frames, MethodNode method,
                                           Map<AbstractInsnNode, LabelNode> guarded) {
        AbstractInsnNode nextOp = nextOpcode(next);
        if (nextOp == null || nextOp.getOpcode() == Opcodes.ACONST_NULL) return;
        int nextIndex = method.instructions.indexOf(nextOp);
        if (nextIndex < 0 || frames[nextIndex] == null || frames[nextIndex].getStackSize() != 0) return;
        for (AbstractInsnNode current = first; current != next && current != null; current = current.getNext()) {
            if (current.getOpcode() != Opcodes.ARETURN) continue;
            AbstractInsnNode prev = previousOpcode(current);
            if (prev == null || prev.getOpcode() != Opcodes.ACONST_NULL) continue;
            int prevIndex = method.instructions.indexOf(prev);
            if (prevIndex < 0 || frames[prevIndex] == null || frames[prevIndex].getStackSize() != 0) continue;
            guarded.putIfAbsent(prev, next);
        }
    }

    private static AbstractInsnNode previousOpcode(AbstractInsnNode instruction) {
        for (instruction = instruction.getPrevious(); instruction != null && instruction.getOpcode() < 0;
             instruction = instruction.getPrevious()) { }
        return instruction;
    }

    private static AbstractInsnNode nextOpcode(AbstractInsnNode instruction) {
        for (; instruction != null && instruction.getOpcode() < 0; instruction = instruction.getNext()) { }
        return instruction;
    }

    private static boolean dependent(SourceValue value, Frame<SourceValue>[] frames, MethodNode method,
                                     Set<String> denied, Set<AbstractInsnNode> seen, int depth) {
        if (value == null || depth > 32) return false;
        for (AbstractInsnNode instruction : value.insns) {
            if (!seen.add(instruction)) continue;
            int index = method.instructions.indexOf(instruction);
            if (index < 0) continue;
            Frame<SourceValue> frame = frames[index];
            if (frame == null) continue;
            int operands = 0;
            if (instruction instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode) instruction;
                if (denied.contains(call.owner + "." + call.name + call.desc)) return true;
                operands = Type.getArgumentTypes(call.desc).length + (call.getOpcode() == Opcodes.INVOKESTATIC ? 0 : 1);
            } else if (instruction instanceof InvokeDynamicInsnNode) {
                operands = Type.getArgumentTypes(((InvokeDynamicInsnNode) instruction).desc).length;
            } else if (instruction instanceof VarInsnNode) {
                VarInsnNode variable = (VarInsnNode) instruction;
                int opcode = variable.getOpcode();
                if (opcode >= Opcodes.ILOAD && opcode <= Opcodes.ALOAD) {
                    if (dependent(frame.getLocal(variable.var), frames, method, denied, seen, depth + 1)) return true;
                } else if (opcode >= Opcodes.ISTORE && opcode <= Opcodes.ASTORE) operands = 1;
            } else {
                int opcode = instruction.getOpcode();
                if (opcode == Opcodes.GETFIELD || opcode == Opcodes.CHECKCAST || opcode == Opcodes.DUP
                        || opcode == Opcodes.INEG || opcode == Opcodes.I2B || opcode == Opcodes.I2S || opcode == Opcodes.I2C) operands = 1;
                else if (opcode == Opcodes.IAND || opcode == Opcodes.IOR || opcode == Opcodes.IXOR
                        || opcode == Opcodes.ISUB || opcode == Opcodes.IADD) operands = 2;
            }
            for (int slot = 0; slot < operands && slot < frame.getStackSize(); slot++)
                if (dependent(frame.getStack(frame.getStackSize() - 1 - slot), frames, method, denied, seen, depth + 1)) return true;
        }
        return false;
    }
}
