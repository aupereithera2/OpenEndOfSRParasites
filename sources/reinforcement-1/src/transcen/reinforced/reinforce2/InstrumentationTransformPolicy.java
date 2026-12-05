package transcen.reinforced.reinforce2;

import java.io.*;
import java.net.URL;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import transcen.reinforced.TranscenOrigins;
import transcen.reinforced.TranscenReceiverFrames;

public final class InstrumentationTransformPolicy {
    public static final String TARGET="sun/instrument/TransformerManager";
    private static final String API="transcen/reinforced/reinforce2/InstrumentationTransformPolicy";
    private static final String CALLBACK="(Ljava/lang/Module;Ljava/lang/ClassLoader;Ljava/lang/String;Ljava/lang/Class;Ljava/security/ProtectionDomain;[B)[B";
    private static final Map<Class<?>,Boolean> PREPARED=Collections.synchronizedMap(new WeakHashMap<Class<?>,Boolean>());
    private static final AtomicInteger REPORTED=new AtomicInteger();
    private static volatile byte[] guardedBaseline;
    private InstrumentationTransformPolicy(){}

    public static void prepare(Object transformer){
        if(transformer==null)return;
        Class<?> type=transformer.getClass();
        boolean trusted=TranscenOrigins.transcenTrustedService(type);
        PREPARED.put(type,Boolean.valueOf(trusted));
        if(!trusted)NativeGate.recordRestriction(type);
    }
    public static boolean allow(Object transformer,String target){
        if(transformer!=null&&Boolean.TRUE.equals(PREPARED.get(transformer.getClass())))return true;
        if(transformer!=null)NativeGate.recordRestriction(transformer.getClass());
        if(REPORTED.getAndIncrement()<32)
            System.err.println("[reinforce2] Untrusted instrumentation callback blocked: source="
                    +(transformer==null?"<null>":transformer.getClass().getName())+" target="+target);
        return false;
    }
    public static synchronized void warm(){
        if(guardedBaseline!=null)return;
        try{
            Class<?> type=Class.forName(TARGET.replace('/','.'),false,null);
            URL resource=type.getResource("/"+TARGET+".class");
            if(resource==null||!"jrt".equals(resource.getProtocol()))throw new IllegalStateException("JRT instrumentation baseline unavailable");
            byte[] original;
            try(InputStream in=resource.openStream();ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                byte[] buffer=new byte[8192];for(int read;(read=in.read(buffer))!=-1;)bytes.write(buffer,0,read);original=bytes.toByteArray();
            }
            guardedBaseline=weaveBaseline(original);
        }catch(IOException|ClassNotFoundException failure){throw new IllegalStateException("Cannot prepare instrumentation dispatch guard",failure);}
    }
    public static byte[] weave(byte[] incoming){
        if(!TARGET.equals(new ClassReader(incoming).getClassName()))throw new IllegalArgumentException("Expected JDK transformer manager");
        byte[] image=guardedBaseline;
        if(image==null)throw new IllegalStateException("Instrumentation dispatch guard was not prepared");
        return image.clone();
    }
    private static byte[] weaveBaseline(byte[] original){
        ClassReader reader=new ClassReader(original);ClassNode node=new ClassNode();reader.accept(node,ClassReader.EXPAND_FRAMES);
        if(!TARGET.equals(node.name))throw new IllegalStateException("Instrumentation JRT identity mismatch");
        int registrations=0,callbacks=0;
        for(MethodNode method:node.methods){
            if(method.name.equals("addTransformer")&&method.desc.equals("(Ljava/lang/instrument/ClassFileTransformer;)V")){
                InsnList before=new InsnList();before.add(new VarInsnNode(Opcodes.ALOAD,1));
                before.add(new MethodInsnNode(Opcodes.INVOKESTATIC,API,"prepare","(Ljava/lang/Object;)V",false));
                method.instructions.insert(before);registrations++;
            }
            if(!method.name.equals("transform")||!method.desc.equals(CALLBACK))continue;
            for(AbstractInsnNode instruction:method.instructions.toArray()){
                if(!(instruction instanceof MethodInsnNode))continue;
                MethodInsnNode call=(MethodInsnNode)instruction;
                if(call.getOpcode()!=Opcodes.INVOKEINTERFACE||!call.owner.equals("java/lang/instrument/ClassFileTransformer")
                        ||!call.name.equals("transform")||!call.desc.equals(CALLBACK))continue;
                int receiver=method.maxLocals;int[] arguments=new int[6];int next=receiver+1;
                for(int index=0;index<arguments.length;index++)arguments[index]=next++;
                method.maxLocals=next;
                InsnList guard=new InsnList();
                for(int index=arguments.length-1;index>=0;index--)guard.add(new VarInsnNode(Opcodes.ASTORE,arguments[index]));
                guard.add(new VarInsnNode(Opcodes.ASTORE,receiver));
                guard.add(new VarInsnNode(Opcodes.ALOAD,receiver));guard.add(new VarInsnNode(Opcodes.ALOAD,arguments[2]));
                guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC,API,"allow","(Ljava/lang/Object;Ljava/lang/String;)Z",false));
                LabelNode invoke=new LabelNode(),after=new LabelNode();guard.add(new JumpInsnNode(Opcodes.IFNE,invoke));
                guard.add(new InsnNode(Opcodes.ACONST_NULL));guard.add(new JumpInsnNode(Opcodes.GOTO,after));guard.add(invoke);
                guard.add(new VarInsnNode(Opcodes.ALOAD,receiver));for(int argument:arguments)guard.add(new VarInsnNode(Opcodes.ALOAD,argument));
                guard.add(new MethodInsnNode(call.getOpcode(),call.owner,call.name,call.desc,call.itf));guard.add(after);
                method.instructions.insertBefore(call,guard);method.instructions.remove(call);callbacks++;
            }
        }
        if(registrations!=1||callbacks!=1)throw new IllegalStateException("Instrumentation dispatch fingerprint mismatch: registration="+registrations+" callback="+callbacks);
        return TranscenReceiverFrames.write(null,reader,node,"jrt-instrumentation-dispatch");
    }
}
