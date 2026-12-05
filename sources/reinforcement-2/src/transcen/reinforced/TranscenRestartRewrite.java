package transcen.reinforced;

import java.lang.module.ModuleDescriptor;
import java.lang.module.ResolvedModule;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class TranscenRestartRewrite {
    private static final String PROVIDER = "net.minecraftforge.fml.loading.ImmediateWindowProvider";

    static boolean hasOtherProviders(Class<?> ownProvider) {
        Module ownModule = ownProvider.getModule();
        for (ResolvedModule module : ownModule.getLayer().configuration().modules()) {
            if (ownModule.getName().equals(module.name())) continue;
            for (ModuleDescriptor.Provides service : module.reference().descriptor().provides()) {
                if (PROVIDER.equals(service.service())) return true;
            }
        }
        return false;
    }

    static byte[] transform(byte[] bytes) {
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_FRAMES);
        boolean[] linked = {false};
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String name, String desc,
                    String signature, String[] exceptions) {
                MethodVisitor method = super.visitMethod(access, name, desc, signature, exceptions);
                if (!"start".equals(name) || !"()Ljava/lang/Process;".equals(desc)) return method;
                return new MethodVisitor(Opcodes.ASM9, method) {
                    @Override public void visitCode() {
                        super.visitCode();
                        Label ordinaryStart = new Label();
                        super.visitVarInsn(Opcodes.ALOAD, 0);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, "transcen/reinforced/TranscenRestartBridge",
                                "intercept", "(Ljava/lang/ProcessBuilder;)Ljava/lang/Process;", false);
                        super.visitInsn(Opcodes.DUP);
                        super.visitJumpInsn(Opcodes.IFNULL, ordinaryStart);
                        super.visitInsn(Opcodes.ARETURN);
                        super.visitLabel(ordinaryStart);
                        super.visitInsn(Opcodes.POP);
                        linked[0] = true;
                    }
                };
            }
        }, ClassReader.SKIP_FRAMES);
        if (!linked[0]) throw new IllegalStateException("JDK ProcessBuilder.start was not found");
        System.err.println("[transcen-restart] JDK process handoff linked");
        return writer.toByteArray();
    }
}
