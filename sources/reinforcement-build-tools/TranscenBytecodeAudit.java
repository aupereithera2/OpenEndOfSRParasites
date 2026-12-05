import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;
import org.objectweb.asm.util.CheckClassAdapter;

public final class TranscenBytecodeAudit {
    public static void main(String[] args)throws Exception{
        long started=System.nanoTime();int inputs=0,changed=0,methods=0,records=0,receiverFrames=0;
        int minimalMethods=0;
        java.lang.reflect.Method minimal=Class.forName("transcen.reinforced.TranscenReturn")
                .getDeclaredMethod("transcenMinimal",byte[].class);
        minimal.setAccessible(true);
        final Map<String,byte[]> resources=new HashMap<String,byte[]>();
        for(String name:args){ZipInputStream input=new ZipInputStream(Files.newInputStream(Paths.get(name)));try{for(ZipEntry entry;(entry=input.getNextEntry())!=null;)if(entry.getName().endsWith(".class"))resources.put(entry.getName(),TranscenPackage.all(input));}finally{input.close();}}

        ClassLoader loader=new ClassLoader(TranscenBytecodeAudit.class.getClassLoader()){
            public InputStream getResourceAsStream(String name){byte[] bytes=resources.get(name);return bytes==null?super.getResourceAsStream(name):new ByteArrayInputStream(bytes);}
        };
        for(String name:args){ZipInputStream zip=new ZipInputStream(Files.newInputStream(Paths.get(name)));try{for(ZipEntry entry;(entry=zip.getNextEntry())!=null;){if(!entry.getName().endsWith(".class"))continue;byte[] original=TranscenPackage.all(zip);ClassReader initial=new ClassReader(original);if(initial.getClassName().equals("module-info"))continue;inputs++;
            try{
                byte[] normalized=transcen.reinforced.TranscenRecords.transcenNormalize(loader,original);
                byte[] provisional=(byte[])minimal.invoke(null,(Object)normalized);
                ClassNode provisionalNode=new ClassNode();
                new ClassReader(provisional).accept(new CheckClassAdapter(new ClassWriter(0),false),ClassReader.EXPAND_FRAMES);
                new ClassReader(provisional).accept(provisionalNode,ClassReader.EXPAND_FRAMES);
                for(MethodNode method:provisionalNode.methods)if((method.access&(Opcodes.ACC_ABSTRACT|Opcodes.ACC_NATIVE))==0){
                    new Analyzer<BasicValue>(new BasicVerifier()).analyze(provisionalNode.name,method);
                    minimalMethods++;
                }
                byte[] output=transcen.reinforced.ReinforcedLayer.transform(loader,normalized);if(output==null)continue;changed++;
                ClassReader reader=new ClassReader(output);reader.accept(new CheckClassAdapter(new ClassWriter(0),false),ClassReader.EXPAND_FRAMES);ClassNode node=new ClassNode();reader.accept(node,ClassReader.EXPAND_FRAMES);ClassNode before=new ClassNode();initial.accept(before,ClassReader.SKIP_CODE|ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
                if(node.recordComponents!=null){records++;if(before.recordComponents==null||node.recordComponents.size()!=before.recordComponents.size())throw new IllegalStateException("Record shape changed");for(int i=0;i<node.recordComponents.size();i++){RecordComponentNode a=node.recordComponents.get(i),b=before.recordComponents.get(i);if(!a.name.equals(b.name)||!a.descriptor.equals(b.descriptor)||!Objects.equals(a.signature,b.signature))throw new IllegalStateException("Record metadata changed");}}
                for(MethodNode method:node.methods)if((method.access&(Opcodes.ACC_ABSTRACT|Opcodes.ACC_NATIVE))==0){
                    if((node.version&0xffff)>=Opcodes.V1_7&&hasReceiverHook(method)){
                        CheckClassAdapter frames=new CheckClassAdapter(new ClassWriter(0),true);
                        frames.visit(node.version,node.access,node.name,node.signature,node.superName,
                                node.interfaces.toArray(new String[0]));
                        method.accept(frames);
                        frames.visitEnd();
                        receiverFrames++;
                    }else new Analyzer<BasicValue>(new BasicVerifier()).analyze(node.name,method);
                    methods++;
                }
            }catch(Throwable failure){throw new IllegalStateException("Bytecode structure rejected: "+name+"!"+entry.getName(),failure);}
        }}finally{zip.close();}}
        System.out.println("BYTECODE_AUDIT inputs="+inputs+" transformed="+changed+" methods="+methods
                +" records="+records+" receiverFrames="+receiverFrames+" minimalMethods="+minimalMethods+" elapsedMs="+(System.nanoTime()-started)/1000000L);
    }
    private static boolean hasReceiverHook(MethodNode method){
        if(!method.name.equals("<init>")&&!method.name.equals("onAddedToWorld"))return false;
        for(AbstractInsnNode instruction:method.instructions){
            if(!(instruction instanceof MethodInsnNode))continue;
            MethodInsnNode call=(MethodInsnNode)instruction;
            if(call.owner.equals("transcen/reinforced/TranscenCensus")&&call.name.equals("transcenConstructed")
                    ||call.owner.equals("transcen/reinforced/ReinforcedLayer")&&call.name.equals("observe"))
                return true;
        }
        return false;
    }
}
