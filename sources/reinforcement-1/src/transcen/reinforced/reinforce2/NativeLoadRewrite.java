package transcen.reinforced.reinforce2;

import java.util.HashSet;
import java.util.Set;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

public final class NativeLoadRewrite {
    private static final String GATE = "transcen/reinforced/reinforce2/NativeGate";
    private static final String DESCRIPTOR = "(Ljava/lang/String;)V";
    private static final String PREFIX = "$transcen$native$";
    private static final class Platform {
        static final Set<String> CLASSES=load();
        static Set<String> load(){Set<String> names=new HashSet<>();for(String chunk:PlatformMixinTargetsData.chunks())for(String name:chunk.split("\n"))if(!name.isEmpty())names.add(name);return names;}
    }

    private NativeLoadRewrite() {}

    public static byte[] guardBridgeTarget(byte[] image) {
        if (RuntimeConfiguration.weakDLL()) return image;
        ClassReader reader = new ClassReader(image);
        final String owner = reader.getClassName();
        if (!NativeGate.isGuardedBridgeTargetClass(owner)) return image;
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        final boolean[] changed = {false};
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, final String name, String descriptor,
                    String signature, String[] exceptions) {
                MethodVisitor next = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (name.startsWith("<") || (access & (Opcodes.ACC_NATIVE | Opcodes.ACC_ABSTRACT)) != 0) return next;
                if (owner.equals("org/lwjgl/system/MemoryUtil") && (access & Opcodes.ACC_PUBLIC) == 0) return next;
                if (!NativeGate.isRestrictedBridge(owner, name)) return next;
                changed[0] = true;
                return new MethodVisitor(Opcodes.ASM9, next) {
                    @Override public void visitCode() {
                        super.visitCode();
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, GATE,
                                "bridgeCallerWalker",
                                "()Ljava/lang/StackWalker;", false);
                        super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "java/lang/StackWalker",
                                "getCallerClass",
                                "()Ljava/lang/Class;", false);
                        super.visitLdcInsn(owner);
                        super.visitLdcInsn(name);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, GATE,
                                "requireAuthorizedBridgeCaller",
                                "(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;)V", false);
                    }
                };
            }
        }, 0);
        return changed[0] ? writer.toByteArray() : image;
    }

    public static byte[] transform(byte[] image) {
        ClassReader reader = new ClassReader(image);
        Set<String> existing = new HashSet<>();
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                existing.add(name + descriptor);
                return null;
            }
        }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        Set<String> needed = new HashSet<>();
        boolean[] lookupChanged = {false};
        String owner = reader.getClassName();
        boolean isInterface = (reader.getAccess() & Opcodes.ACC_INTERFACE) != 0;
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                MethodVisitor method = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (name.startsWith(PREFIX)) return method;
                return new MethodVisitor(Opcodes.ASM9, method) {
                    @Override public void visitFieldInsn(int opcode, String target, String member, String desc) {
                        if (opcode == Opcodes.GETSTATIC
                                && ("jdk/internal/misc/Unsafe".equals(target)
                                    || ("sun/misc/Unsafe".equals(target) && "theInternalUnsafe".equals(member)))) {
                            lookupChanged[0] = true;
                            super.visitLdcInsn(Type.getObjectType(owner));
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                    "transcen/reinforced/reinforce2/UnsafeEntryPolicy",
                                    "requireJvmInternalUnsafeCaller",
                                    "(Ljava/lang/Class;)V", false);
                        }
                        super.visitFieldInsn(opcode, target, member, desc);
                    }
                    @Override public void visitTypeInsn(int opcode, String type) {
                        if (opcode == Opcodes.NEW && "jdk/internal/misc/Unsafe".equals(type)) {
                            lookupChanged[0] = true;
                            super.visitLdcInsn(Type.getObjectType(owner));
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                    "transcen/reinforced/reinforce2/UnsafeEntryPolicy",
                                    "requireJvmInternalUnsafeCaller",
                                    "(Ljava/lang/Class;)V", false);
                        }
                        super.visitTypeInsn(opcode, type);
                    }
                    @Override public void visitMethodInsn(int opcode, String target, String member,
                            String desc, boolean itf) {
                        if (opcode == Opcodes.INVOKESTATIC && target.equals("java/lang/Class") && member.equals("forName")
                                && desc.equals("(Ljava/lang/String;)Ljava/lang/Class;")) {
                            lookupChanged[0] = true;
                            super.visitInsn(Opcodes.DUP);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                    "transcen/reinforced/reinforce2/UnsafeEntryPolicy",
                                    "requireClassNameNotInternalUnsafe",
                                    "(Ljava/lang/String;)V", false);
                            super.visitMethodInsn(opcode, target, member, desc, itf);
                            return;
                        }
                        if (opcode == Opcodes.INVOKEVIRTUAL && target.equals("java/lang/invoke/MethodHandles$Lookup")
                                && member.equals("findClass")
                                && desc.equals("(Ljava/lang/String;)Ljava/lang/Class;")) {
                            lookupChanged[0] = true;
                            super.visitInsn(Opcodes.DUP);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                    "transcen/reinforced/reinforce2/UnsafeEntryPolicy",
                                    "requireClassNameNotInternalUnsafe",
                                    "(Ljava/lang/String;)V", false);
                            super.visitMethodInsn(opcode, target, member, desc, itf);
                            return;
                        }
                        if (opcode == Opcodes.INVOKESTATIC && target.equals("jdk/internal/misc/Unsafe")
                                && member.equals("getUnsafe")) {
                            lookupChanged[0] = true;
                            super.visitLdcInsn(Type.getObjectType(owner));
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                    "transcen/reinforced/reinforce2/UnsafeEntryPolicy",
                                    "requireJvmInternalUnsafeCaller",
                                    "(Ljava/lang/Class;)V", false);
                            super.visitMethodInsn(opcode, target, member, desc, itf);
                            return;
                        }
                        if(opcode==Opcodes.INVOKESTATIC&&target.equals("java/lang/Class")&&member.equals("forName")
                                &&desc.equals("(Ljava/lang/String;ZLjava/lang/ClassLoader;)Ljava/lang/Class;")){
                            lookupChanged[0]=true;
                            super.visitMethodInsn(opcode,"transcen/reinforced/reinforce2/TransformLookupGate",member,desc,false);
                            return;
                        }
                        if (opcode == Opcodes.INVOKESTATIC && target.equals("java/lang/System")
                                && (member.equals("load") || member.equals("loadLibrary"))
                                && desc.equals(DESCRIPTOR)) {
                            needed.add(member);
                            super.visitMethodInsn(opcode, owner, PREFIX + member, desc, isInterface);
                        } else if(opcode==Opcodes.INVOKEVIRTUAL&&target.equals("java/lang/Runtime")
                                &&(member.equals("load")||member.equals("loadLibrary"))&&desc.equals(DESCRIPTOR)){
                            needed.add("runtime$"+member);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,owner,PREFIX+"runtime$"+member,"(Ljava/lang/Runtime;Ljava/lang/String;)V",isInterface);
                        } else {
                            if(!owner.startsWith("org/lwjgl/")&&!owner.startsWith("com/sun/jna/")
                                    &&!Platform.CLASSES.contains(owner)
                                    &&NativeGate.isRestrictedBridge(target,member)){
                                lookupChanged[0]=true;
                                super.visitLdcInsn(Type.getObjectType(owner));
                                super.visitLdcInsn(target);
                                super.visitLdcInsn(member);
                                super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                        GATE,
                                        "requireAuthorizedBridge",
                                        "(Ljava/lang/Class;Ljava/lang/String;Ljava/lang/String;)V",false);
                            }
                            super.visitMethodInsn(opcode, target, member, desc, itf);
                        }
                    }
                };
            }

            @Override public void visitEnd() {
                for (String operation : needed) {
                    boolean runtime=operation.startsWith("runtime$");String call=runtime?operation.substring(8):operation;
                    String wrapperDescriptor=runtime?"(Ljava/lang/Runtime;Ljava/lang/String;)V":DESCRIPTOR;
                    int errorSlot=runtime?2:1;Object[] args=runtime?new Object[]{"java/lang/Runtime","java/lang/String"}:new Object[]{"java/lang/String"};
                    if (existing.contains(PREFIX + operation + wrapperDescriptor)) continue;
                    int access = Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC
                            | (isInterface ? Opcodes.ACC_PUBLIC : Opcodes.ACC_PRIVATE);
                    MethodVisitor method = writer.visitMethod(access, PREFIX + operation, wrapperDescriptor, null, null);
                    Label begin = new Label(), end = new Label(), handler = new Label(), rethrow = new Label();
                    method.visitCode();
                    method.visitMethodInsn(Opcodes.INVOKESTATIC, GATE, "beforeLoad", "()V", false);
                    method.visitTryCatchBlock(begin, end, handler, "java/lang/UnsatisfiedLinkError");
                    method.visitLabel(begin);
                    method.visitVarInsn(Opcodes.ALOAD,0);if(runtime)method.visitVarInsn(Opcodes.ALOAD,1);
                    method.visitMethodInsn(runtime?Opcodes.INVOKEVIRTUAL:Opcodes.INVOKESTATIC,runtime?"java/lang/Runtime":"java/lang/System",call,DESCRIPTOR,false);
                    method.visitLabel(end);
                    method.visitInsn(Opcodes.RETURN);
                    method.visitLabel(handler);
                    method.visitFrame(Opcodes.F_NEW,args.length,args,1,
                            new Object[]{"java/lang/UnsatisfiedLinkError"});
                    method.visitVarInsn(Opcodes.ASTORE,errorSlot);
                    method.visitLdcInsn(Type.getObjectType(owner));
                    method.visitVarInsn(Opcodes.ALOAD,errorSlot);
                    method.visitMethodInsn(Opcodes.INVOKESTATIC, GATE, "rejected",
                            "(Ljava/lang/Class;Ljava/lang/UnsatisfiedLinkError;)Z", false);
                    method.visitJumpInsn(Opcodes.IFEQ, rethrow);
                    method.visitInsn(Opcodes.RETURN);
                    method.visitLabel(rethrow);
                    Object[] caught=java.util.Arrays.copyOf(args,args.length+1);caught[args.length]="java/lang/UnsatisfiedLinkError";
                    method.visitFrame(Opcodes.F_NEW,caught.length,caught,0,null);
                    method.visitVarInsn(Opcodes.ALOAD,errorSlot);
                    method.visitInsn(Opcodes.ATHROW);
                    method.visitMaxs(2, 2);
                    method.visitEnd();
                }
                super.visitEnd();
            }
        }, 0);
        byte[] loaded=needed.isEmpty()&&!lookupChanged[0]?image:writer.toByteArray();

        if(Platform.CLASSES.contains(owner))return loaded;

        ClassReader exceptions=new ClassReader(loaded);ClassNode node=new ClassNode();exceptions.accept(node,ClassReader.EXPAND_FRAMES);
        for(MethodNode m:node.methods){
            if(m.name.equals("<init>")||m.name.startsWith(PREFIX)||(m.access&(Opcodes.ACC_NATIVE|Opcodes.ACC_ABSTRACT))!=0||m.instructions.size()==0)continue;
            LabelNode begin=new LabelNode(),end=new LabelNode(),handler=new LabelNode();m.instructions.insert(begin);m.instructions.add(end);m.instructions.add(handler);
            m.instructions.add(new FrameNode(Opcodes.F_NEW,0,new Object[0],1,new Object[]{"java/lang/Throwable"}));
            m.instructions.add(new LdcInsnNode(Type.getObjectType(node.name)));m.instructions.add(new InsnNode(Opcodes.SWAP));
            m.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC,GATE,"propagate","(Ljava/lang/Class;Ljava/lang/Throwable;)Ljava/lang/Throwable;",false));m.instructions.add(new InsnNode(Opcodes.ATHROW));
            m.tryCatchBlocks.add(new TryCatchBlockNode(begin,end,handler,"java/lang/Throwable"));
        }
        ClassWriter complete=new ClassWriter(exceptions,ClassWriter.COMPUTE_MAXS);node.accept(complete);return complete.toByteArray();
    }
}
