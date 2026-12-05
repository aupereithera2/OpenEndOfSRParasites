package transcen.reinforced.reinforce2;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import transcen.reinforced.TranscenOrigins;

public final class ThreadStartPolicy {
    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final java.util.concurrent.atomic.AtomicInteger DENIALS = new java.util.concurrent.atomic.AtomicInteger();

    private ThreadStartPolicy() {}

    public static void requireAuthorizedStart() {
        Class<?> initiator = WALKER.walk(frames -> frames.map(StackWalker.StackFrame::getDeclaringClass)
                .filter(type -> type != ThreadStartPolicy.class && !TranscenOrigins.transcenJdk(type))
                .findFirst().orElse(null));
        if (initiator != null && !TranscenOrigins.transcenTrustedService(initiator)) {
            if(DENIALS.getAndIncrement()<32)System.err.println("[reinforce2] Java thread origin denied: "
                    +initiator.getName()+" source="+initiator.getProtectionDomain().getCodeSource()
                    +" loader="+initiator.getClassLoader());
            throw new SecurityException("Thread start denied for unverified origin: " + initiator.getName());
        }
    }

    public static void warm() {
        WALKER.walk(frames -> frames.count());

        final java.util.concurrent.atomic.AtomicBoolean ran=new java.util.concurrent.atomic.AtomicBoolean();
        Thread check=new Thread(()->ran.set(true),"Transcen-runtime-thread-check");
        try {
            check.start();check.join(5000);
            if(!ran.get())throw new IllegalStateException("Trusted JVM thread did not run within 5000ms");
        }catch(InterruptedException failure){Thread.currentThread().interrupt();throw new IllegalStateException("JVM thread integrity check interrupted",failure);}
        catch(OutOfMemoryError failure){throw new IllegalStateException("Trusted JVM native thread start failed; inspect native thread rejection module/SHA256. java="+System.getProperty("java.runtime.version"),failure);}
    }

    public static byte[] weave(byte[] original) {
        ClassReader reader = new ClassReader(original);
        if (!reader.getClassName().equals("java/lang/Thread")) {
            throw new IllegalArgumentException("Expected java.lang.Thread");
        }
        ClassWriter writer = new ClassWriter(reader, 0);
        boolean[] installed = {false};
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                MethodVisitor next = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (!name.equals("start") || !descriptor.equals("()V")) return next;
                installed[0] = true;
                return new MethodVisitor(Opcodes.ASM9, next) {
                    @Override public void visitCode() {
                        super.visitCode();
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                "transcen/reinforced/reinforce2/ThreadStartPolicy",
                                "requireAuthorizedStart", "()V", false);
                    }
                };
            }
        }, 0);
        if (!installed[0]) throw new IllegalStateException("JDK Thread.start boundary not found");
        return writer.toByteArray();
    }
}
