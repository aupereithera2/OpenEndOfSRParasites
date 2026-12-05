package transcen.reinforced.reinforce2;

import java.nio.file.Path;
import java.util.*;
import org.objectweb.asm.*;
import transcen.reinforced.TranscenOrigins;

public final class NativeReferencePolicy {
    public static final String HOLDERS="net/minecraftforge/registries/ObjectHolderRegistry";
    public static final String REFERENCE="net/minecraftforge/registries/RegistryObject$1";
    private static final Map<Object,Path> SOURCES=Collections.synchronizedMap(new WeakHashMap<Object,Path>());
    private static final StackWalker WALKER=StackWalker.getInstance(EnumSet.of(StackWalker.Option.RETAIN_CLASS_REFERENCE,StackWalker.Option.SHOW_REFLECT_FRAMES));
    private NativeReferencePolicy(){}
    public static void record(Class<?> framework,Object holder){
        if(!framework.getName().replace('.','/').equals(HOLDERS))throw new SecurityException("Unexpected object holder framework");
        if(!TranscenOrigins.transcenTrustedService(framework))throw new SecurityException("Unattested object holder framework");
        if(holder==null)return;
        Class<?> type=holder.getClass();
        if(!type.getName().replace('.','/').equals(REFERENCE))return;
        if(!TranscenOrigins.transcenTrustedService(type))throw new SecurityException("Unattested registry reference");
        Path source=WALKER.walk(frames->frames.map(StackWalker.StackFrame::getDeclaringClass)
                .filter(TranscenOrigins::transcenForeign).map(TranscenOrigins::transcenSourceArchive)
                .filter(Objects::nonNull).filter(path->!TranscenOrigins.transcenProtectedArchive(path.toString()))
                .findFirst().orElse(null));
        if(source!=null)SOURCES.put(holder,source);
    }
    public static boolean leaveMissing(Object holder,Object registry){
        if(holder==null)return false;
        Class<?> type=holder.getClass();
        if(!type.getName().replace('.','/').equals(REFERENCE))throw new SecurityException("Unexpected registry reference");
        if(!TranscenOrigins.transcenTrustedService(type))throw new SecurityException("Unattested registry reference");
        Path source=SOURCES.get(holder);if(source==null)return false;
        if(!NativeGate.rejectedSource(source))return false;
        if(TranscenOrigins.transcenProtectedArchive(source.toString()))throw new SecurityException("Protected registry source cannot be deferred");
        System.err.println("[reinforce2] Native-denial missing registry reference left unavailable: source="+source+" registry="+registry+"; original ModMain was allowed; no registry or replacement content created");
        return true;
    }
    public static byte[] weave(byte[] bytes){
        ClassReader reader=new ClassReader(bytes);String owner=reader.getClassName();
        boolean holders=owner.equals(HOLDERS),reference=owner.equals(REFERENCE);if(!holders&&!reference)return null;
        ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);int[] sites={0};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int access,String name,String desc,String sig,String[] errors){
                MethodVisitor next=super.visitMethod(access,name,desc,sig,errors);
                if(holders&&name.equals("addHandler")&&desc.equals("(Ljava/util/function/Consumer;)V")){
                    sites[0]++;return new MethodVisitor(Opcodes.ASM9,next){@Override public void visitCode(){super.visitCode();super.visitLdcInsn(Type.getObjectType(HOLDERS));super.visitVarInsn(Opcodes.ALOAD,0);super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/NativeReferencePolicy","record","(Ljava/lang/Class;Ljava/lang/Object;)V",false);}};
                }
                if(reference&&name.equals("accept")&&desc.equals("(Ljava/util/function/Predicate;)V")){
                    return new MethodVisitor(Opcodes.ASM9,next){@Override public void visitTypeInsn(int opcode,String type){
                        if(opcode==Opcodes.NEW&&type.equals("java/lang/IllegalStateException")){
                            sites[0]++;Label ordinary=new Label();
                            super.visitVarInsn(Opcodes.ALOAD,0);super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitFieldInsn(Opcodes.GETFIELD,REFERENCE,"val$registryName","Lnet/minecraft/resources/ResourceLocation;");
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/NativeReferencePolicy","leaveMissing","(Ljava/lang/Object;Ljava/lang/Object;)Z",false);
                            super.visitJumpInsn(Opcodes.IFEQ,ordinary);super.visitInsn(Opcodes.RETURN);
                            super.visitLabel(ordinary);super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                        }super.visitTypeInsn(opcode,type);
                    }};
                }return next;
            }
        },0);
        if(sites[0]!=1)throw new IllegalStateException("Registry reference compatibility boundary changed: "+owner+" sites="+sites[0]);
        return writer.toByteArray();
    }
}
