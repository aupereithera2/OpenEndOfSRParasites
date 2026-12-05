package transcen.reinforced;

import java.util.*;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import org.objectweb.asm.*;

final class TranscenDeferred {
    private static final Object BOOT=new Object();
    private static final Map<Object,Set<String>> DEFINING=new TranscenIdentityMap<Object,Set<String>>();
    private static final Queue<Class<?>> READY=new ConcurrentLinkedQueue<Class<?>>();
    private static final AtomicBoolean DRAINING=new AtomicBoolean();
    static byte[] transform(ClassLoader loader,byte[] bytes){
        ClassReader reader=new ClassReader(bytes);
        if(TranscenOwnRepair.transcenReflectionDefinition(loader,reader,bytes))return null;
        String name=reader.getClassName();
        byte[] guarded=TranscenReturn.transcenMinimal(bytes);
        synchronized(DEFINING){
            Object key=loader==null?BOOT:loader;
            Set<String> names=DEFINING.get(key);
            if(names==null){names=new HashSet<String>();DEFINING.put(key,names);}
            names.add(name);
        }
        System.err.println("[transcen-main] Reentrant definition guarded before first use class="+name);
        return guarded;
    }
    static void prepared(Class<?> type){
        Object key=type.getClassLoader()==null?BOOT:type.getClassLoader();
        synchronized(DEFINING){
            Set<String> names=DEFINING.get(key);
            if(names==null||!names.remove(type.getName().replace('.','/')))return;
            if(names.isEmpty())DEFINING.remove(key);
        }
        if(!type.isHidden())READY.offer(type);
    }
    static void drain(){
        if(READY.isEmpty()||!DRAINING.compareAndSet(false,true))return;
        try{
            List<Class<?>> types=new ArrayList<Class<?>>();
            for(Class<?> type;(type=READY.poll())!=null;)types.add(type);
            ReinforcedLayer.transcenUpgradeDeferred(types);
        }finally{DRAINING.set(false);}
    }
    static void warm(){
        ClassWriter writer=new ClassWriter(0);
        writer.visit(Opcodes.V1_8,Opcodes.ACC_PUBLIC,"transcen/reinforced/DeferredWarmup",null,"java/lang/Object",null);
        MethodVisitor method=writer.visitMethod(Opcodes.ACC_PUBLIC|Opcodes.ACC_STATIC,"value","()I",null,null);
        method.visitCode();method.visitInsn(Opcodes.ICONST_0);method.visitInsn(Opcodes.IRETURN);method.visitMaxs(1,0);method.visitEnd();writer.visitEnd();
        TranscenReturn.transcenMinimal(writer.toByteArray());
        DEFINING.put(BOOT,new HashSet<String>());DEFINING.remove(BOOT);
        READY.isEmpty();DRAINING.get();
    }
}
