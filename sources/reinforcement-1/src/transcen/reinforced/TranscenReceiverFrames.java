package transcen.reinforced;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

public final class TranscenReceiverFrames extends ClassWriter {
    private static final java.util.concurrent.ConcurrentMap<String,ClassReader> JDK_METADATA=
            new java.util.concurrent.ConcurrentHashMap<String,ClassReader>();
    private static final Map<ClassLoader,java.util.concurrent.ConcurrentMap<String,java.lang.ref.SoftReference<ClassReader>>> LOADER_METADATA=
            Collections.synchronizedMap(new WeakHashMap<ClassLoader,java.util.concurrent.ConcurrentMap<String,java.lang.ref.SoftReference<ClassReader>>>());
    private final ClassLoader loader;
    private final Map<String,ClassReader> metadata=new HashMap<String,ClassReader>();

    private TranscenReceiverFrames(ClassLoader loader,ClassReader source){
        super(source,COMPUTE_FRAMES);
        this.loader=loader;
        metadata.put(source.getClassName(),source);
    }

    public static byte[] write(ClassLoader loader,ClassReader source,final ClassNode owner,final String inputDigest){
        final Map<String,MethodNode> methods=new HashMap<String,MethodNode>();
        for(MethodNode method:owner.methods){
            methods.put(method.name+method.desc,method);
            for(org.objectweb.asm.tree.AbstractInsnNode instruction:method.instructions.toArray())
                if(instruction instanceof org.objectweb.asm.tree.FrameNode)method.instructions.remove(instruction);
        }
        final TranscenReceiverFrames writer=new TranscenReceiverFrames(loader,source);
        owner.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int access,final String name,final String descriptor,String signature,String[] exceptions){
                return new MethodVisitor(Opcodes.ASM9,super.visitMethod(access,name,descriptor,signature,exceptions)){
                    @Override public void visitMaxs(int stack,int locals){
                        try{super.visitMaxs(stack,locals);}
                        catch(RuntimeException invalid){
                            throw TranscenRewriteAnalysis.failure(owner.name,methods.get(name+descriptor),null,
                                    "final-metadata-compute-frames",inputDigest,invalid);
                        }
                    }
                };
            }
        });
        try{return writer.toByteArray();}
        catch(RuntimeException invalid){throw new IllegalStateException("Rewrite failure: owner="+owner.name
                +" method=<classfile-serialization> instructionIndex=-1 opcode=-1 phase=final-classfile-write inputSha256="+inputDigest,invalid);}
    }

    public static void rebuild(ClassLoader loader,ClassReader source,ClassNode owner,Set<String> methods){
        TranscenReceiverFrames writer=new TranscenReceiverFrames(loader,source);
        writer.visit(owner.version,owner.access,owner.name,owner.signature,owner.superName,
                owner.interfaces.toArray(new String[0]));
        for(MethodNode method:owner.methods)
            if(methods.contains(method.name+method.desc))method.accept(writer);
        writer.visitEnd();

        ClassNode rebuilt=new ClassNode();
        new ClassReader(writer.toByteArray()).accept(rebuilt,ClassReader.EXPAND_FRAMES);
        Map<String,MethodNode> replacements=new HashMap<String,MethodNode>();
        for(MethodNode method:rebuilt.methods)replacements.put(method.name+method.desc,method);
        for(int index=0;index<owner.methods.size();index++){
            MethodNode method=owner.methods.get(index);
            MethodNode replacement=replacements.get(method.name+method.desc);
            if(replacement!=null)owner.methods.set(index,replacement);
        }
    }

    protected String getCommonSuperClass(String first,String second){
        if(isAssignable(first,second))return first;
        if(isAssignable(second,first))return second;
        if(first.startsWith("[")&&second.startsWith("[")){
            String a=first.substring(1),b=second.substring(1);
            if(reference(a)&&reference(b))return "["+descriptor(getCommonSuperClass(internal(a),internal(b)));
        }
        if(first.startsWith("[")||second.startsWith("["))return "java/lang/Object";
        ClassReader firstReader=read(first);
        if(firstReader==null||(firstReader.getAccess()&Opcodes.ACC_INTERFACE)!=0)
            return "java/lang/Object";
        for(String parent=firstReader.getSuperName();parent!=null;){
            if(isAssignable(parent,second))return parent;
            ClassReader parentReader=read(parent);
            parent=parentReader==null?null:parentReader.getSuperName();
        }
        return "java/lang/Object";
    }

    private boolean isAssignable(String target,String actual){
        if(target.equals(actual)||target.equals("java/lang/Object"))return true;
        if(actual.startsWith("[")){
            if(target.equals("java/lang/Cloneable")||target.equals("java/io/Serializable"))return true;
            if(!target.startsWith("["))return false;
            String a=target.substring(1),b=actual.substring(1);
            return reference(a)&&reference(b)&&isAssignable(internal(a),internal(b));
        }
        if(target.startsWith("["))return false;
        Deque<String> pending=new ArrayDeque<String>();
        Set<String> seen=new HashSet<String>();
        pending.add(actual);
        while(!pending.isEmpty()){
            String name=pending.removeFirst();
            if(target.equals(name))return true;
            if(!seen.add(name))continue;
            ClassReader reader=read(name);
            if(reader==null)continue;
            if(reader.getSuperName()!=null)pending.add(reader.getSuperName());
            Collections.addAll(pending,reader.getInterfaces());
        }
        return false;
    }

    private ClassReader read(String name){
        if(metadata.containsKey(name))return metadata.get(name);
        boolean isJdk=name.startsWith("java/")||name.startsWith("javax/")||name.startsWith("jdk/")||name.startsWith("sun/");
        if(isJdk){
            ClassReader found=JDK_METADATA.get(name);
            if(found!=null){metadata.put(name,found);return found;}
        }
        java.util.concurrent.ConcurrentMap<String,java.lang.ref.SoftReference<ClassReader>> shared=null;
        if(!isJdk&&loader!=null){
            synchronized(LOADER_METADATA){
                shared=LOADER_METADATA.get(loader);
                if(shared==null){
                    shared=new java.util.concurrent.ConcurrentHashMap<String,java.lang.ref.SoftReference<ClassReader>>();
                    LOADER_METADATA.put(loader,shared);
                }
            }
            java.lang.ref.SoftReference<ClassReader> ref=shared.get(name);
            if(ref!=null){
                ClassReader found=ref.get();
                if(found!=null){metadata.put(name,found);return found;}
            }
        }
        byte[] image;
        try{image=TranscenOrigins.transcenMetadata(loader,name);}
        catch(IOException unavailable){metadata.put(name,null);return null;}
        if(image==null){metadata.put(name,null);return null;}
        ClassReader found;
        try{found=new ClassReader(image);}
        catch(RuntimeException invalid){metadata.put(name,null);return null;}
        if(!found.getClassName().equals(name)){metadata.put(name,null);return null;}
        if(isJdk)JDK_METADATA.putIfAbsent(name,found);
        else if(shared!=null)shared.put(name,new java.lang.ref.SoftReference<ClassReader>(found));
        metadata.put(name,found);
        return found;
    }

    private static boolean reference(String descriptor){return descriptor.startsWith("[")||descriptor.startsWith("L");}
    private static String descriptor(String name){return name.startsWith("[")?name:"L"+name+";";}
    private static String internal(String descriptor){
        return descriptor.startsWith("[")?descriptor:descriptor.substring(1,descriptor.length()-1);
    }
}
