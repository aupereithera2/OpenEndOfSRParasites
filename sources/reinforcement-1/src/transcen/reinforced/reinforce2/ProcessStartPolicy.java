package transcen.reinforced.reinforce2;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import transcen.reinforced.TranscenOrigins;

public final class ProcessStartPolicy {
    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final AtomicInteger NEUTRALIZED = new AtomicInteger();

    private static final OutputStream NOOP_OUT = new OutputStream() {
        @Override public void write(int b) {}
        @Override public void write(byte[] b, int off, int len) {}
    };

    private static final Process NEUTRAL_PROCESS = new Process() {
        @Override public OutputStream getOutputStream() { return NOOP_OUT; }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(new byte[0]); }
        @Override public InputStream getErrorStream() { return new ByteArrayInputStream(new byte[0]); }
        @Override public int waitFor() { return 0; }
        @Override public boolean waitFor(long timeout, TimeUnit unit) { return true; }
        @Override public int exitValue() { return 0; }
        @Override public void destroy() {}
        @Override public Process destroyForcibly() { return this; }
        @Override public boolean isAlive() { return false; }
    };

    private ProcessStartPolicy() {}

    public static void warm() {
        WALKER.walk(frames -> frames.count());
        NEUTRAL_PROCESS.isAlive();
    }

    public static Process interceptForeignStart(ProcessBuilder builder) {
        Class<?> initiator = WALKER.walk(frames -> frames.map(StackWalker.StackFrame::getDeclaringClass)
                .filter(type -> type != ProcessStartPolicy.class
                        && !(type.getClassLoader() == null && type.getName().startsWith("transcen.reinforced.strings."))
                        && !TranscenOrigins.transcenJdk(type))
                .findFirst().orElse(null));
        if (initiator != null
                && !TranscenOrigins.transcenOwn(initiator)
                && !TranscenOrigins.transcenTrustedService(initiator)) {
            NativeGate.recordRestriction(initiator);
            if (NEUTRALIZED.getAndIncrement() < 32) {
                List<String> cmd = null;
                try {
                    cmd = builder == null ? null : builder.command();
                } catch (Throwable ignored) {}
                System.err.println("[reinforce2] Java subprocess launch neutralized for unverified origin: "
                        + initiator.getName() + " command=" + cmd);
            }
            return NEUTRAL_PROCESS;
        }
        return null;
    }

    public static byte[] weave(byte[] original) {
        ClassReader reader = new ClassReader(original);
        if (!"java/lang/ProcessBuilder".equals(reader.getClassName())) {
            throw new IllegalArgumentException("Expected java.lang.ProcessBuilder");
        }
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_FRAMES);
        int[] patched = {0};
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                MethodVisitor next = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (!"start".equals(name)) return next;
                if (!"()Ljava/lang/Process;".equals(descriptor)
                        && !"([Ljava/lang/ProcessBuilder$Redirect;)Ljava/lang/Process;".equals(descriptor)) {
                    return next;
                }
                patched[0]++;
                return new MethodVisitor(Opcodes.ASM9, next) {
                    @Override public void visitCode() {
                        super.visitCode();
                        Label ordinaryStart = new Label();
                        super.visitVarInsn(Opcodes.ALOAD, 0);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                "transcen/reinforced/reinforce2/ProcessStartPolicy",
                                "interceptForeignStart",
                                "(Ljava/lang/ProcessBuilder;)Ljava/lang/Process;", false);
                        super.visitInsn(Opcodes.DUP);
                        super.visitJumpInsn(Opcodes.IFNULL, ordinaryStart);
                        super.visitInsn(Opcodes.ARETURN);
                        super.visitLabel(ordinaryStart);
                        super.visitInsn(Opcodes.POP);
                    }
                };
            }
        }, ClassReader.SKIP_FRAMES);
        if (patched[0] == 0) {
            throw new IllegalStateException("JDK ProcessBuilder.start boundary not found");
        }
        return writer.toByteArray();
    }
}
