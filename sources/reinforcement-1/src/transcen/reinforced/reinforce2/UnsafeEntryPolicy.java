package transcen.reinforced.reinforce2;

import org.objectweb.asm.*;
import transcen.reinforced.TranscenOrigins;

public final class UnsafeEntryPolicy {

    private static final boolean UNSAFE_DISABLED=RuntimeConfiguration.noUnsafe();
    private static final boolean LIMITED=RuntimeConfiguration.limitedUnsafe();
    private static final Callers CALLERS = new Callers();
    private static final StackWalker WALKER=StackWalker.getInstance(java.util.EnumSet.of(
            StackWalker.Option.RETAIN_CLASS_REFERENCE,StackWalker.Option.SHOW_REFLECT_FRAMES));
    private static final ThreadLocal<Boolean> CHECKING = new ThreadLocal<>();
    private static final java.util.concurrent.atomic.AtomicInteger DENIALS = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger INTERNAL_UNSAFE_DENIALS = new java.util.concurrent.atomic.AtomicInteger();
    private static final Class<?> INTERNAL_UNSAFE_CLASS = resolveInternalUnsafeClass();
    private static Class<?> resolveInternalUnsafeClass() {
        try { return Class.forName("jdk.internal.misc.Unsafe", false, null); }
        catch (Throwable ignored) { return null; }
    }
    private static final ClassValue<Boolean> JDK = new ClassValue<Boolean>() {
        @Override protected Boolean computeValue(Class<?> type) {return TranscenOrigins.transcenJdk(type);}
    };
    private static final ClassValue<Boolean> JVM_ONLY = new ClassValue<Boolean>() {
        @Override protected Boolean computeValue(Class<?> type) {
            if (TranscenOrigins.transcenOwn(type) || JDK.get(type)) return Boolean.TRUE;
            if (type.isHidden() && type.getClassLoader() == null) {
                Class<?> host = type.getNestHost();
                if (host != null && host != type && (JDK.get(host) || TranscenOrigins.transcenOwn(host))) return Boolean.TRUE;
            }
            return Boolean.FALSE;
        }
    };
    private static final ClassValue<Boolean> BRIDGE = new ClassValue<Boolean>() {
        @Override protected Boolean computeValue(Class<?> type) { return unsafeBridge(type); }
    };
    private static volatile ClassValue<Boolean> TRUSTED = trustCache();
    private static ClassValue<Boolean> trustCache() { return new ClassValue<Boolean>() {
        @Override protected Boolean computeValue(Class<?> type) {
            if(TranscenOrigins.transcenJdk(type))return Boolean.TRUE;
            if(TranscenOrigins.transcenTrustedService(type))return Boolean.TRUE;
            if(type.isHidden()){
                Class<?> host=type.getNestHost();
                if(host!=null&&host!=type&&(TranscenOrigins.transcenJdk(host)||TranscenOrigins.transcenTrustedService(host)))
                    return Boolean.TRUE;
                String name=type.getName();
                int idx=name.indexOf("$$");
                if(idx>0){
                    try{
                        Class<?> defHost=Class.forName(name.substring(0,idx),false,type.getClassLoader());
                        if(defHost!=type
                                &&defHost.getClassLoader()==type.getClassLoader()
                                &&defHost.getModule()==type.getModule()
                                &&defHost.getProtectionDomain()==type.getProtectionDomain()
                                &&(TranscenOrigins.transcenJdk(defHost)||TranscenOrigins.transcenTrustedService(defHost))){
                            return Boolean.TRUE;
                        }
                    }catch(Throwable ignored){}
                }
            }
            return Boolean.FALSE;
        }
    }; }
    public static void originsChanged() { TRUSTED=trustCache(); }
    private static final class Callers extends SecurityManager {
        Class<?>[] frames() { return getClassContext(); }
    }

    private UnsafeEntryPolicy() {}
    public static StackWalker callerWalker(){return WALKER;}
    private static boolean isInternalUnsafeSkip(Class<?> type) {
        if (type == Callers.class || type == UnsafeEntryPolicy.class
                || type == transcen.reinforced.TranscenLens.class
                || type == TransformLookupGate.class || BRIDGE.get(type)) return true;
        String n = type.getName();
        return n.startsWith("java.lang.reflect.") || n.startsWith("jdk.internal.reflect.")
                || n.startsWith("java.lang.invoke.") || n.startsWith("sun.reflect.")
                || n.equals("java.lang.Class") || n.equals("java.lang.ClassLoader");
    }
    public static void requireJvmInternalUnsafeCaller(Class<?> caller) {
        if (Boolean.TRUE.equals(CHECKING.get())) return;
        if (caller == null || isInternalUnsafeSkip(caller)) {
            requireJvmInternalUnsafeAccess();
            return;
        }
        boolean allowed;
        CHECKING.set(Boolean.TRUE);
        try {
            allowed = JVM_ONLY.get(caller);
            if (!allowed) NativeGate.recordRestriction(caller);
        } finally {
            CHECKING.set(Boolean.FALSE);
        }
        if (!allowed) {
            if (INTERNAL_UNSAFE_DENIALS.getAndIncrement() < 32)
                System.err.println("[reinforce2] Non-JVM jdk.internal.misc.Unsafe acquisition denied: " + caller.getName());
            throw NativeGate.policyDenied("Non-JVM acquisition of jdk.internal.misc.Unsafe denied: " + caller.getName());
        }
    }
    public static void requireJvmInternalUnsafeAccess() {
        if (Boolean.TRUE.equals(CHECKING.get())) return;
        CHECKING.set(Boolean.TRUE);
        try {
            Class<?> caller = null;
            for (Class<?> type : CALLERS.frames()) {
                if (isInternalUnsafeSkip(type)) continue;
                caller = type;
                break;
            }
            if (caller != null && !JVM_ONLY.get(caller)) {
                NativeGate.recordRestriction(caller);
                if (INTERNAL_UNSAFE_DENIALS.getAndIncrement() < 32)
                    System.err.println("[reinforce2] Non-JVM jdk.internal.misc.Unsafe acquisition denied: " + caller.getName());
                throw NativeGate.policyDenied("Non-JVM acquisition of jdk.internal.misc.Unsafe denied: " + caller.getName());
            }
        } finally {
            CHECKING.set(Boolean.FALSE);
        }
    }
    public static void requireAllocateClass(Class<?> targetClass) {
        if (targetClass != null && (targetClass == INTERNAL_UNSAFE_CLASS
                || "jdk.internal.misc.Unsafe".equals(targetClass.getName()))) {
            requireJvmInternalUnsafeAccess();
        }
    }
    public static void requireFieldTargetNotInternalUnsafe(Object target) {
        if (target == null) return;
        if (target instanceof Class) {
            Class<?> cls = (Class<?>) target;
            if (cls == INTERNAL_UNSAFE_CLASS || "jdk.internal.misc.Unsafe".equals(cls.getName())) {
                requireJvmInternalUnsafeAccess();
            }
            return;
        }
        if (target instanceof java.lang.reflect.Field) {
            java.lang.reflect.Field f = (java.lang.reflect.Field) target;
            Class<?> decl = f.getDeclaringClass();
            Class<?> ftype = f.getType();
            if (decl == INTERNAL_UNSAFE_CLASS || ftype == INTERNAL_UNSAFE_CLASS
                    || "jdk.internal.misc.Unsafe".equals(decl.getName())
                    || "jdk.internal.misc.Unsafe".equals(ftype.getName())
                    || ("sun.misc.Unsafe".equals(decl.getName()) && "theInternalUnsafe".equals(f.getName()))) {
                requireJvmInternalUnsafeAccess();
            }
        }
    }
    public static void requireClassNameNotInternalUnsafe(String name) {
        if ("jdk.internal.misc.Unsafe".equals(name)) {
            requireJvmInternalUnsafeAccess();
        }
    }
    public static void requireResultNotInternalUnsafe(Object result) {
        if (result != null && result.getClass() == INTERNAL_UNSAFE_CLASS) {
            requireJvmInternalUnsafeAccess();
        }
    }
    public static void requireActualCaller(Class<?> caller) {
        if(UNSAFE_DISABLED)return;
        if(Boolean.TRUE.equals(CHECKING.get()))return;
        if(caller==null||caller==Callers.class||caller==UnsafeEntryPolicy.class
                ||caller==transcen.reinforced.TranscenLens.class||BRIDGE.get(caller)){
            requireAuthorizedAccess();return;
        }
        boolean trusted;CHECKING.set(Boolean.TRUE);
        try{
            trusted=TRUSTED.get(caller);
            if(!trusted)NativeGate.recordRestriction(caller);
        }finally{CHECKING.set(Boolean.FALSE);}
        if(!trusted)throw NativeGate.policyDenied("Unsafe access denied for unverified origin: "+caller.getName());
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
                if(frame==Callers.class||frame==UnsafeEntryPolicy.class
                        ||BRIDGE.get(frame)||TranscenOrigins.transcenJdk(frame))continue;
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
        if(UNSAFE_DISABLED)return;

        if(!TRUSTED.get(owner)){
            Boolean prev=CHECKING.get();
            CHECKING.set(Boolean.TRUE);
            try{NativeGate.recordRestriction(owner);}finally{CHECKING.set(prev);}
            throw NativeGate.policyDenied("Unsafe site denied for unverified origin: "+owner.getName());
        }
    }

    public static void requireAuthorizedCaller(Class<?> caller) {
        if(UNSAFE_DISABLED)return;
        if(Boolean.TRUE.equals(CHECKING.get()))return;
        boolean jdk;
        CHECKING.set(Boolean.TRUE);
        try{jdk=caller!=null&&JDK.get(caller);}
        finally{CHECKING.set(Boolean.FALSE);}
        if(!jdk)requireAuthorizedAccess();
    }

    public static void requireAuthorizedAccess() {
        if(UNSAFE_DISABLED)return;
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
                NativeGate.recordRestriction(caller);
                if(DENIALS.getAndIncrement()<32)System.err.println("[reinforce2] Unsafe origin denied: "+caller.getName());
                throw NativeGate.policyDenied("Unsafe access denied for unverified origin: " + caller.getName());
            }
        } finally {
            CHECKING.set(Boolean.FALSE);
        }
    }

    private static boolean unsafeBridge(Class<?> type) {
        String name=type.getName();
        if(type.getClassLoader()==null&&name.startsWith("transcen.reinforced.strings."))return true;
        return TranscenOrigins.transcenJdk(type)&&(name.equals("sun.misc.Unsafe")
                ||name.equals("jdk.internal.misc.Unsafe")||name.equals("java.lang.invoke.MethodHandle")
                ||name.startsWith("jdk.internal.reflect.")||name.equals("java.lang.reflect.Method"));
    }

    public static void requireOffset(Object target){
        if(UNSAFE_DISABLED||Boolean.TRUE.equals(CHECKING.get()))return;
        boolean sensitive;CHECKING.set(Boolean.TRUE);
        try{sensitive=!LIMITED||UnsafeSelection.sensitiveTarget(target);}
        finally{CHECKING.set(Boolean.FALSE);}
        if(sensitive)requireAuthorizedAccess();
    }
    public static boolean bypass(String name,String descriptor,Object[] args){
        if(UNSAFE_DISABLED)return true;
        if(!LIMITED)return false;
        return !UnsafeSelection.selected(name,descriptor)
                ||UnsafeSelection.offset(name,descriptor)&&(args.length==0||!UnsafeSelection.sensitiveTarget(args[0]));
    }
    public static void warm() {
        requireAuthorizedAccess();
    }

    public static byte[] weave(byte[] original) {
        final boolean disabled=UNSAFE_DISABLED;
        final boolean limited=LIMITED;
        ClassReader reader = new ClassReader(original);
        String name = reader.getClassName();
        if (!name.equals("sun/misc/Unsafe") && !name.equals("jdk/internal/misc/Unsafe")) {
            throw new IllegalArgumentException("Expected JDK Unsafe");
        }
        final boolean internal=name.equals("jdk/internal/misc/Unsafe");
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, final String mname, final String descriptor,
                    String signature, String[] exceptions) {
                MethodVisitor next = super.visitMethod(access, mname, descriptor, signature, exceptions);
                if ((access & (Opcodes.ACC_NATIVE | Opcodes.ACC_ABSTRACT)) != 0) return next;

                if (internal && mname.equals("<init>")) {
                    return new MethodVisitor(Opcodes.ASM9, next) {
                        @Override public void visitInsn(int opcode) {
                            if (opcode == Opcodes.RETURN) {
                                super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                        "transcen/reinforced/reinforce2/UnsafeEntryPolicy",
                                        "requireJvmInternalUnsafeAccess", "()V", false);
                            }
                            super.visitInsn(opcode);
                        }
                    };
                }
                if (mname.startsWith("<")) return next;
                final boolean isGetInternalUnsafe = internal && mname.equals("getUnsafe")
                        && descriptor.equals("()Ljdk/internal/misc/Unsafe;");
                final boolean isAllocateInstance = mname.equals("allocateInstance")
                        && descriptor.equals("(Ljava/lang/Class;)Ljava/lang/Object;");
                final boolean isFieldMeta = (mname.equals("staticFieldBase") || mname.equals("staticFieldOffset")
                        || mname.equals("objectFieldOffset"))
                        && (descriptor.equals("(Ljava/lang/reflect/Field;)Ljava/lang/Object;")
                            || descriptor.equals("(Ljava/lang/reflect/Field;)J")
                            || descriptor.equals("(Ljava/lang/Class;Ljava/lang/String;)J"));
                final boolean isObjectRead = descriptor.endsWith(")Ljava/lang/Object;")
                        && (mname.startsWith("getObject") || mname.startsWith("getReference")
                            || mname.equals("getAndSetObject") || mname.equals("getAndSetReference"));
                final boolean generalGuarded = !disabled && (!limited || UnsafeSelection.selected(mname, descriptor));
                if (!isGetInternalUnsafe && !isAllocateInstance && !isFieldMeta && !isObjectRead && !generalGuarded) return next;
                final boolean offset = generalGuarded && limited && UnsafeSelection.offset(mname, descriptor);
                return new MethodVisitor(Opcodes.ASM9, next) {
                    boolean callerSensitive;
                    @Override public AnnotationVisitor visitAnnotation(String adesc,boolean visible) {
                        if(adesc.equals("Ljdk/internal/reflect/CallerSensitive;"))callerSensitive=true;
                        return super.visitAnnotation(adesc,visible);
                    }
                    @Override public void visitCode() {
                        if(internal&&!callerSensitive&&(generalGuarded&&!offset))
                            super.visitAnnotation("Ljdk/internal/reflect/CallerSensitive;",true).visitEnd();
                        super.visitCode();
                        if (isGetInternalUnsafe) {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                    "transcen/reinforced/reinforce2/UnsafeEntryPolicy",
                                    "requireJvmInternalUnsafeAccess",
                                    "()V", false);
                            return;
                        }
                        if (isAllocateInstance) {
                            super.visitVarInsn(Opcodes.ALOAD, 1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                    "transcen/reinforced/reinforce2/UnsafeEntryPolicy",
                                    "requireAllocateClass",
                                    "(Ljava/lang/Class;)V", false);
                        }
                        if (isFieldMeta) {
                            super.visitVarInsn(Opcodes.ALOAD, 1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                    "transcen/reinforced/reinforce2/UnsafeEntryPolicy",
                                    "requireFieldTargetNotInternalUnsafe",
                                    "(Ljava/lang/Object;)V", false);
                        }
                        if (!generalGuarded) return;
                        if(offset){
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/UnsafeEntryPolicy","requireOffset","(Ljava/lang/Object;)V",false);
                            return;
                        }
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
                    @Override public void visitInsn(int opcode) {
                        if (isObjectRead && opcode == Opcodes.ARETURN) {
                            super.visitInsn(Opcodes.DUP);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                    "transcen/reinforced/reinforce2/UnsafeEntryPolicy",
                                    "requireResultNotInternalUnsafe",
                                    "(Ljava/lang/Object;)V", false);
                        }
                        super.visitInsn(opcode);
                    }
                };
            }
        }, 0);
        return writer.toByteArray();
    }
}
