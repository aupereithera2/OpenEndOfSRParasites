package transcen.reinforced.reinforce2;

import org.objectweb.asm.*;
import transcen.reinforced.TranscenOrigins;

public final class UnsafeEntryPolicy {
    private static final Callers CALLERS = new Callers();
    private static final StackWalker WALKER=StackWalker.getInstance(java.util.EnumSet.of(
            StackWalker.Option.RETAIN_CLASS_REFERENCE,StackWalker.Option.SHOW_REFLECT_FRAMES));
    private static final ThreadLocal<Boolean> CHECKING = new ThreadLocal<>();
    private static final java.util.concurrent.atomic.AtomicInteger DENIALS = new java.util.concurrent.atomic.AtomicInteger();
    private static final ClassValue<Boolean> JDK = new ClassValue<Boolean>() {
        @Override protected Boolean computeValue(Class<?> type) {return TranscenOrigins.transcenJdk(type);}
    };
    private static final ClassValue<Boolean> BRIDGE = new ClassValue<Boolean>() {
        @Override protected Boolean computeValue(Class<?> type) { return unsafeBridge(type); }
    };
    private static volatile ClassValue<Boolean> TRUSTED = trustCache();
    private static ClassValue<Boolean> trustCache() { return new ClassValue<Boolean>() {
        @Override protected Boolean computeValue(Class<?> type) {
            return TranscenOrigins.transcenJdk(type)||TranscenOrigins.transcenTrustedService(type);
        }
    }; }
    public static void originsChanged() { TRUSTED=trustCache(); }
    private static final class Callers extends SecurityManager {
        Class<?>[] frames() { return getClassContext(); }
    }

    private UnsafeEntryPolicy() {}
    public static StackWalker callerWalker(){return WALKER;}
    public static void requireActualCaller(Class<?> caller) {
        if(Boolean.TRUE.equals(CHECKING.get()))return;
        if(caller==null||caller==Callers.class||caller==UnsafeEntryPolicy.class
                ||caller==transcen.reinforced.TranscenLens.class||BRIDGE.get(caller)){
            requireAuthorizedAccess();return;
        }
        boolean trusted;CHECKING.set(Boolean.TRUE);
        try{trusted=TRUSTED.get(caller);}finally{CHECKING.set(Boolean.FALSE);}
        if(!trusted)throw new SecurityException("Unsafe access denied for unverified origin: "+caller.getName());
    }

    public static java.lang.invoke.CallSite linkSite(java.lang.invoke.MethodHandles.Lookup lookup,
            String name,java.lang.invoke.MethodType type)throws ReflectiveOperationException {
        if(!type.equals(java.lang.invoke.MethodType.methodType(void.class)))throw new SecurityException("Invalid Unsafe site type");
        Class<?> owner=lookup.lookupClass();
        java.lang.invoke.MethodHandle check;
        if(TranscenOrigins.transcenJdk(owner)) {
            check=java.lang.invoke.MethodHandles.lookup().findStatic(UnsafeEntryPolicy.class,"requireAuthorizedAccess",type);
        }else {
            Class<?> actual=null;
            for(Class<?> frame:CALLERS.frames()) {
                if(frame==Callers.class||frame==UnsafeEntryPolicy.class||TranscenOrigins.transcenJdk(frame))continue;
                actual=frame;break;
            }
            if(actual!=owner)throw new SecurityException("Unsafe bootstrap caller/lookup mismatch");
            check=java.lang.invoke.MethodHandles.lookup().findStatic(UnsafeEntryPolicy.class,"requireSite",
                    java.lang.invoke.MethodType.methodType(void.class,Class.class));
            check=java.lang.invoke.MethodHandles.insertArguments(check,0,owner);
        }
        return new java.lang.invoke.ConstantCallSite(check);
    }
    private static void requireSite(Class<?> owner) {

        if(!TRUSTED.get(owner))throw new SecurityException("Unsafe site denied for unverified origin: "+owner.getName());
    }

    public static void requireAuthorizedCaller(Class<?> caller) {
        if(Boolean.TRUE.equals(CHECKING.get()))return;
        boolean jdk;
        CHECKING.set(Boolean.TRUE);
        try{jdk=caller!=null&&JDK.get(caller);}
        finally{CHECKING.set(Boolean.FALSE);}
        if(!jdk)requireAuthorizedAccess();
    }

    public static void requireAuthorizedAccess() {
        if (Boolean.TRUE.equals(CHECKING.get())) return;
        CHECKING.set(Boolean.TRUE);
        try {
            Class<?> caller = null;
            for(Class<?> type:CALLERS.frames()) {
                if(type==Callers.class||type==UnsafeEntryPolicy.class
                        ||type==transcen.reinforced.TranscenLens.class||BRIDGE.get(type))continue;
                caller=type;break;
            }
            if (caller != null && !TRUSTED.get(caller)) {
                if(DENIALS.getAndIncrement()<32)System.err.println("[reinforce2] Unsafe origin denied: "+caller.getName());
                throw new SecurityException("Unsafe access denied for unverified origin: " + caller.getName());
            }
        } finally {
            CHECKING.set(Boolean.FALSE);
        }
    }

    private static boolean unsafeBridge(Class<?> type) {
        String name=type.getName();
        return TranscenOrigins.transcenJdk(type)&&(name.equals("sun.misc.Unsafe")
                ||name.equals("jdk.internal.misc.Unsafe")||name.equals("java.lang.invoke.MethodHandle")
                ||name.startsWith("jdk.internal.reflect.")||name.equals("java.lang.reflect.Method"));
    }

    public static void warm() {
        requireAuthorizedAccess();
    }

    public static byte[] weave(byte[] original) {
        ClassReader reader = new ClassReader(original);
        String name = reader.getClassName();
        if (!name.equals("sun/misc/Unsafe") && !name.equals("jdk/internal/misc/Unsafe")) {
            throw new IllegalArgumentException("Expected JDK Unsafe");
        }
        boolean internal=name.equals("jdk/internal/misc/Unsafe");
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                MethodVisitor next = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (name.startsWith("<") || (access & (Opcodes.ACC_NATIVE | Opcodes.ACC_ABSTRACT)) != 0) return next;
                return new MethodVisitor(Opcodes.ASM9, next) {
                    boolean callerSensitive;
                    @Override public AnnotationVisitor visitAnnotation(String descriptor,boolean visible) {
                        if(descriptor.equals("Ljdk/internal/reflect/CallerSensitive;"))callerSensitive=true;
                        return super.visitAnnotation(descriptor,visible);
                    }
                    @Override public void visitCode() {
                        if(internal&&!callerSensitive)
                            super.visitAnnotation("Ljdk/internal/reflect/CallerSensitive;",true).visitEnd();
                        super.visitCode();
                        if(internal)super.visitMethodInsn(Opcodes.INVOKESTATIC,"jdk/internal/reflect/Reflection",
                                "getCallerClass","()Ljava/lang/Class;",false);
                        else {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/UnsafeEntryPolicy",
                                    "callerWalker","()Ljava/lang/StackWalker;",false);
                            super.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"java/lang/StackWalker","getCallerClass","()Ljava/lang/Class;",false);
                        }
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                "transcen/reinforced/reinforce2/UnsafeEntryPolicy",
                                internal?"requireAuthorizedCaller":"requireActualCaller",
                                "(Ljava/lang/Class;)V", false);
                    }
                };
            }
        }, 0);
        return writer.toByteArray();
    }
}
