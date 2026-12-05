package transcen.reinforced.reinforce2;

import java.lang.reflect.Field;

public final class UnsafeSelection {
    private UnsafeSelection(){}
    public static boolean offset(String name,String descriptor){
        return (name.equals("objectFieldOffset")||name.equals("staticFieldOffset"))
                &&(descriptor.equals("(Ljava/lang/reflect/Field;)J")
                   ||name.equals("objectFieldOffset")&&descriptor.equals("(Ljava/lang/Class;Ljava/lang/String;)J"));
    }
    public static boolean selected(String name,String descriptor){
        if(offset(name,descriptor))return true;
        switch(name){
            case "defineClass":return descriptor.equals("(Ljava/lang/String;[BIILjava/lang/ClassLoader;Ljava/security/ProtectionDomain;)Ljava/lang/Class;");
            case "allocateInstance":return descriptor.equals("(Ljava/lang/Class;)Ljava/lang/Object;");
            case "copyMemory":return descriptor.equals("(Ljava/lang/Object;JLjava/lang/Object;JJ)V");
            case "invokeCleaner":return descriptor.equals("(Ljava/nio/ByteBuffer;)V");
            case "getAddress":case "getLong":return descriptor.equals("(J)J");
            case "putAddress":case "putLong":return descriptor.equals("(JJ)V");
            case "throwException":return descriptor.equals("(Ljava/lang/Throwable;)V");
            case "ensureClassInitialized":return descriptor.equals("(Ljava/lang/Class;)V");
            default:return false;
        }
    }
    public static boolean sensitiveTarget(Object target){
        Class<?> owner=target instanceof Field?((Field)target).getDeclaringClass():target instanceof Class?(Class<?>)target:null;
        if(owner==null)return false;
        String name=owner.getName();return name.startsWith("java.lang.")||name.startsWith("jdk.internal.")||name.equals("sun.misc.Unsafe");
    }
}
