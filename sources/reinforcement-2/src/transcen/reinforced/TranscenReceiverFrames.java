package transcen.reinforced;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

final class TranscenReceiverFrames extends ClassWriter {
    private final ClassLoader loader;
    private final Map<String,ClassReader> metadata=new HashMap<String,ClassReader>();

    private TranscenReceiverFrames(ClassLoader loader,ClassReader source){
        super(source,COMPUTE_FRAMES);
        this.loader=loader;
        metadata.put(source.getClassName(),source);
    }

    static void rebuild(ClassLoader loader,ClassReader source,ClassNode owner,Set<String> methods){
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
        if(first.startsWith("[")||second.startsWith("[")||(read(first).getAccess()&Opcodes.ACC_INTERFACE)!=0)
            return "java/lang/Object";
        for(String parent=read(first).getSuperName();parent!=null;parent=read(parent).getSuperName())
            if(isAssignable(parent,second))return parent;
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
            if(reader.getSuperName()!=null)pending.add(reader.getSuperName());
            Collections.addAll(pending,reader.getInterfaces());
        }
        return false;
    }

    private ClassReader read(String name){
        ClassReader found=metadata.get(name);
        if(found!=null)return found;
        String resource=name+".class";
        try(InputStream input=loader==null?ClassLoader.getSystemResourceAsStream(resource):loader.getResourceAsStream(resource)){
            if(input==null)throw new IOException("Class resource unavailable");
            found=new ClassReader(input);
            metadata.put(name,found);
            return found;
        }catch(IOException failure){
            throw new IllegalStateException("Cannot compute receiver frames without hierarchy for "+name,failure);
        }
    }

    private static boolean reference(String descriptor){return descriptor.startsWith("[")||descriptor.startsWith("L");}
    private static String descriptor(String name){return name.startsWith("[")?name:"L"+name+";";}
    private static String internal(String descriptor){
        return descriptor.startsWith("[")?descriptor:descriptor.substring(1,descriptor.length()-1);
    }
}
