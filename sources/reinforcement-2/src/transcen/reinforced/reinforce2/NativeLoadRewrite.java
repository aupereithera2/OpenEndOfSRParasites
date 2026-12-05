package transcen.reinforced.reinforce2;

import java.util.HashSet;
import java.util.Set;
import org.objectweb.asm.*;

public final class NativeLoadRewrite {
    private static final String GATE = "transcen/reinforced/reinforce2/NativeGate";
    private static final String DESCRIPTOR = "(Ljava/lang/String;)V";
    private static final String PREFIX = "$transcen$native$";

    private NativeLoadRewrite() {}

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
                    @Override public void visitMethodInsn(int opcode, String target, String member,
                            String desc, boolean itf) {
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
                        } else super.visitMethodInsn(opcode, target, member, desc, itf);
                    }
                };
            }

            @Override public void visitEnd() {
                for (String operation : needed) {
                    if (existing.contains(PREFIX + operation + DESCRIPTOR)) continue;
                    int access = Opcodes.ACC_STATIC | Opcodes.ACC_SYNTHETIC
                            | (isInterface ? Opcodes.ACC_PUBLIC : Opcodes.ACC_PRIVATE);
                    MethodVisitor method = writer.visitMethod(access, PREFIX + operation, DESCRIPTOR, null, null);
                    Label begin = new Label(), end = new Label(), handler = new Label(), rethrow = new Label();
                    method.visitCode();
                    method.visitMethodInsn(Opcodes.INVOKESTATIC, GATE, "beforeLoad", "()V", false);
                    method.visitTryCatchBlock(begin, end, handler, "java/lang/UnsatisfiedLinkError");
                    method.visitLabel(begin);
                    method.visitVarInsn(Opcodes.ALOAD, 0);
                    method.visitMethodInsn(Opcodes.INVOKESTATIC, "java/lang/System", operation, DESCRIPTOR, false);
                    method.visitLabel(end);
                    method.visitInsn(Opcodes.RETURN);
                    method.visitLabel(handler);
                    method.visitFrame(Opcodes.F_FULL, 1, new Object[]{"java/lang/String"}, 1,
                            new Object[]{"java/lang/UnsatisfiedLinkError"});
                    method.visitVarInsn(Opcodes.ASTORE, 1);
                    method.visitLdcInsn(Type.getObjectType(owner));
                    method.visitVarInsn(Opcodes.ALOAD, 1);
                    method.visitMethodInsn(Opcodes.INVOKESTATIC, GATE, "rejected",
                            "(Ljava/lang/Class;Ljava/lang/UnsatisfiedLinkError;)Z", false);
                    method.visitJumpInsn(Opcodes.IFEQ, rethrow);
                    method.visitInsn(Opcodes.RETURN);
                    method.visitLabel(rethrow);
                    method.visitFrame(Opcodes.F_FULL, 2,
                            new Object[]{"java/lang/String", "java/lang/UnsatisfiedLinkError"}, 0, null);
                    method.visitVarInsn(Opcodes.ALOAD, 1);
                    method.visitInsn(Opcodes.ATHROW);
                    method.visitMaxs(2, 2);
                    method.visitEnd();
                }
                super.visitEnd();
            }
        }, 0);
        return needed.isEmpty()&&!lookupChanged[0] ? image : writer.toByteArray();
    }
}
