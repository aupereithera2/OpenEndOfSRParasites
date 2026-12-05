package transcen.reinforced.reinforce2;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import transcen.reinforced.TranscenOrigins;

public final class ThreadStartPolicy {
    private static final StackWalker WALKER = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final java.util.concurrent.atomic.AtomicInteger DENIALS = new java.util.concurrent.atomic.AtomicInteger();

    private ThreadStartPolicy() {}

    public static boolean allowAuthorizedStart() {
        return allowAuthorizedStart(null);
    }

    public static boolean allowAuthorizedStart(Thread thread) {
        if (RuntimeConfiguration.allowThreads()) return true;
        if (thread != null) {
            Class<?> threadType = thread.getClass();
            if (threadType.getClassLoader() == null && threadType != Thread.class) {
                String tn = threadType.getName();
                if (tn.startsWith("java.awt.") || tn.startsWith("sun.awt.")
                        || tn.startsWith("sun.java2d.") || tn.startsWith("javax.swing.")) {
                    return true;
                }
            }
        }
        Class<?> directCaller = WALKER.walk(frames -> frames.map(StackWalker.StackFrame::getDeclaringClass)
                .filter(type -> type != ThreadStartPolicy.class
                        && type != Thread.class
                        && !(type.getClassLoader() == null && type.getName().startsWith("transcen.reinforced.strings.")))
                .findFirst().orElse(null));
        if (directCaller != null && directCaller.getClassLoader() == null) {
            String dn = directCaller.getName();
            if (dn.equals("java.awt.EventQueue") || dn.startsWith("sun.awt.")
                    || dn.equals("javax.swing.TimerQueue")) {
                return true;
            }
        }
        Class<?> initiator = WALKER.walk(frames -> frames.map(StackWalker.StackFrame::getDeclaringClass)
                .filter(type -> type != ThreadStartPolicy.class
                        && !(type.getClassLoader() == null && type.getName().startsWith("transcen.reinforced.strings."))
                        && !TranscenOrigins.transcenJdk(type))
                .findFirst().orElse(null));
        if (initiator != null && !TranscenOrigins.transcenTrustedService(initiator)) {
            NativeGate.recordRestriction(initiator);
            boolean executorWorker = directCaller != null && directCaller.getClassLoader() == null
                    && (directCaller == java.util.concurrent.ThreadPoolExecutor.class
                    || directCaller.getName().startsWith("java.util.concurrent.ThreadPoolExecutor")
                    || directCaller == java.util.concurrent.ForkJoinPool.class
                    || directCaller.getName().startsWith("java.util.concurrent.ForkJoinPool")
                    || directCaller.getName().startsWith("java.util.concurrent.ScheduledThreadPoolExecutor"));
            if (DENIALS.getAndIncrement() < 32) {
                System.err.println("[reinforce2] Java thread origin denied ("
                        + (executorWorker ? "rejected-executor" : "neutralized") + "): "
                        + initiator.getName() + " source=" + initiator.getProtectionDomain().getCodeSource()
                        + " loader=" + initiator.getClassLoader());
            }
            if (executorWorker) {
                throw NativeGate.policyDenied("Executor worker thread start denied for unverified origin: " + initiator.getName());
            }
            return false;
        }
        return true;
    }

    public static void requireAuthorizedStart() {
        if (!allowAuthorizedStart()) {
            throw NativeGate.policyDenied("Thread start denied for unverified origin");
        }
    }

    public static void warm() {
        WALKER.walk(frames -> frames.count());

        for (String jdkSingleton : new String[] {
                "sun.java2d.Disposer",
                "jdk.internal.ref.CleanerFactory",
                "java.util.concurrent.ForkJoinPool"
        }) {
            try {
                Class.forName(jdkSingleton, true, null);
            } catch (Throwable ignored) {}
        }
    }

    public static byte[] weave(byte[] original) {
        if (RuntimeConfiguration.allowThreads()) return original;
        ClassReader reader = new ClassReader(original);
        if (!reader.getClassName().equals("java/lang/Thread")) {
            throw new IllegalArgumentException("Expected java.lang.Thread");
        }
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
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
                        Label allowed = new Label();
                        super.visitVarInsn(Opcodes.ALOAD, 0);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                "transcen/reinforced/reinforce2/ThreadStartPolicy",
                                "allowAuthorizedStart", "(Ljava/lang/Thread;)Z", false);
                        super.visitJumpInsn(Opcodes.IFNE, allowed);
                        super.visitInsn(Opcodes.RETURN);
                        super.visitLabel(allowed);
                        super.visitFrame(Opcodes.F_NEW, 1, new Object[] {"java/lang/Thread"}, 0, new Object[0]);
                    }
                };
            }
        }, ClassReader.EXPAND_FRAMES);
        if (!installed[0]) throw new IllegalStateException("JDK Thread.start boundary not found");
        return writer.toByteArray();
    }
}
