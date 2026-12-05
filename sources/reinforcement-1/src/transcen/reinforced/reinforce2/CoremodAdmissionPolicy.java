package transcen.reinforced.reinforce2;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import transcen.reinforced.ReinforcedLayer;
import transcen.reinforced.TranscenOrigins;

public final class CoremodAdmissionPolicy {
    public static final String ENGINE="net/minecraftforge/coremod/transformer/CoreModBaseTransformer";
    public static final String CORE_MOD="net/minecraftforge/coremod/CoreMod";
    private static final String TRACKER="net/minecraftforge/coremod/CoreModTracker";
    private static final StackWalker CALLER_WALKER=StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final ThreadLocal<Deque<Boolean>> OWN_COREMOD_STACK=ThreadLocal.withInitial(ArrayDeque::new);
    private static final Set<String> LOGGED=ConcurrentHashMap.newKeySet();
    private CoremodAdmissionPolicy(){}
    private static Class<?> engine(Object value){
        if(value==null)return null;
        for(Class<?> c=value.getClass();c!=null;c=c.getSuperclass())if(c.getName().replace('.','/').equals(ENGINE)){
            if(!TranscenOrigins.transcenTrustedService(c))throw new SecurityException("Unattested coremod transformer engine");return c;
        }return null;
    }
    private static Path coreModSource(Object core)throws ReflectiveOperationException {
        if(core==null||!TranscenOrigins.transcenTrustedService(core.getClass()))throw new SecurityException("Unattested coremod container");
        Object file=ReinforcedLayer.reinforce2Read(core,core.getClass().getDeclaredField("file"));
        if(file==null||!TranscenOrigins.transcenTrustedService(file.getClass()))throw new SecurityException("Unattested script file wrapper");
        Class<?> contract=Class.forName("net.minecraftforge.forgespi.coremod.ICoreModFile",false,core.getClass().getClassLoader());
        Object path=contract.getMethod("getPath").invoke(file);
        if(!(path instanceof Path))throw new SecurityException("Coremod script path missing");
        return ArchiveSource.physical((Path)path);
    }
    private static Path source(Object transformer,Class<?> host)throws ReflectiveOperationException {
        Field field=host.getDeclaredField("coreMod");Object core=ReinforcedLayer.reinforce2Read(transformer,field);
        return coreModSource(core);
    }
    private static Class<?> directExternalCaller(){
        return CALLER_WALKER.walk(frames->frames.map(StackWalker.StackFrame::getDeclaringClass)
                .filter(type->type!=CoremodAdmissionPolicy.class
                        &&!(type.getClassLoader()==null&&type.getName().startsWith("transcen.reinforced.strings.")))
                .findFirst().orElse(null));
    }
    private static void verifyCaller(Class<?> caller,String expectedDotName){
        if(caller==null||!expectedDotName.equals(caller.getName())||!TranscenOrigins.transcenTrustedService(caller))
            throw new SecurityException("Unauthorized coremod scope caller: "+caller);
    }
    public static void enterCoreModInit(Object coreMod){
        verifyCaller(directExternalCaller(),"net.minecraftforge.coremod.CoreMod");
        boolean own=false;
        try{
            Path src=coreModSource(coreMod);
            own=src!=null&&TranscenOrigins.transcenProtectedArchive(src.toString());
        }catch(ReflectiveOperationException ignored){own=false;}
        OWN_COREMOD_STACK.get().push(Boolean.valueOf(own));
    }
    public static void exitCoreModInit(){
        verifyCaller(directExternalCaller(),"net.minecraftforge.coremod.CoreMod");
        Deque<Boolean> stack=OWN_COREMOD_STACK.get();
        if(!stack.isEmpty())stack.pop();
    }
    public static void enterCoreModTransform(Object transformer){
        verifyCaller(directExternalCaller(),"net.minecraftforge.coremod.transformer.CoreModBaseTransformer");
        boolean own=false;
        try{
            Class<?> host=engine(transformer);
            if(host!=null){
                Path src=source(transformer,host);
                own=src!=null&&TranscenOrigins.transcenProtectedArchive(src.toString());
            }
        }catch(ReflectiveOperationException ignored){own=false;}
        OWN_COREMOD_STACK.get().push(Boolean.valueOf(own));
    }
    public static void exitCoreModTransform(){
        verifyCaller(directExternalCaller(),"net.minecraftforge.coremod.transformer.CoreModBaseTransformer");
        Deque<Boolean> stack=OWN_COREMOD_STACK.get();
        if(!stack.isEmpty())stack.pop();
    }
    static boolean isOwnCoremodActive(){
        Deque<Boolean> stack=OWN_COREMOD_STACK.get();
        return !stack.isEmpty()&&Boolean.TRUE.equals(stack.peek());
    }
    public static boolean allow(String target,Object transformer){
        Class<?> host=engine(transformer);if(host==null)return true;
        Path source=null;String problem;
        try{source=source(transformer,host);
            if(source!=null&&TranscenOrigins.transcenProtectedArchive(source.toString()))return true;
            problem=MixinAdmissionPolicy.targetProblem(target.replace('.','/'));
            if(source==null)problem="unverifiable-script-archive";
        }catch(ReflectiveOperationException failure){throw new IllegalStateException("Coremod provenance read failed",failure);}
        if(problem==null)return true;
        if(source!=null)NativeGate.recordRestriction(source);
        String key=String.valueOf(source)+"|"+target+"|"+problem;
        if(LOGGED.add(key))System.err.println("[reinforce2] Delegated coremod transform denied source="+source+" target="+target+" reason="+problem);
        return false;
    }
    public static boolean permit(Object transformer,Object context){
        if(context==null||!TranscenOrigins.transcenTrustedService(context.getClass()))throw new SecurityException("Unattested transformer voting context");
        try{
            Class<?> contract=Class.forName("cpw.mods.modlauncher.api.ITransformerVotingContext",false,context.getClass().getClassLoader());
            String target=(String)contract.getMethod("getClassName").invoke(context);return allow(target,transformer);
        }catch(ReflectiveOperationException failure){throw new IllegalStateException("Transformer target unavailable",failure);}
    }
    public static byte[] weave(byte[] bytes){
        ClassReader reader=new ClassReader(bytes);if(!reader.getClassName().equals(ENGINE))return null;
        ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);int[] sites={0};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int access,String name,String desc,String sig,String[] errors){
                MethodVisitor next=super.visitMethod(access,name,desc,sig,errors);
                if(!name.equals("transform")||!desc.equals("(Ljava/lang/Object;Lcpw/mods/modlauncher/api/ITransformerVotingContext;)Ljava/lang/Object;"))return next;
                sites[0]++;return new MethodVisitor(Opcodes.ASM9,next){
                    @Override public void visitCode(){super.visitCode();Label run=new Label();
                        super.visitVarInsn(Opcodes.ALOAD,0);super.visitVarInsn(Opcodes.ALOAD,2);super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/CoremodAdmissionPolicy","permit","(Ljava/lang/Object;Ljava/lang/Object;)Z",false);
                        super.visitJumpInsn(Opcodes.IFNE,run);super.visitVarInsn(Opcodes.ALOAD,1);super.visitInsn(Opcodes.ARETURN);super.visitLabel(run);super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                    }
                    @Override public void visitMethodInsn(int opcode,String owner,String mname,String mdesc,boolean itf){
                        if(opcode==Opcodes.INVOKESTATIC&&TRACKER.equals(owner)&&"clearCoreMod".equals(mname)&&"()V".equals(mdesc)){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/CoremodAdmissionPolicy","exitCoreModTransform","()V",false);
                            super.visitMethodInsn(opcode,owner,mname,mdesc,itf);
                            return;
                        }
                        super.visitMethodInsn(opcode,owner,mname,mdesc,itf);
                        if(opcode==Opcodes.INVOKESTATIC&&TRACKER.equals(owner)&&"setCoreMod".equals(mname)&&"(Lnet/minecraftforge/coremod/CoreMod;)V".equals(mdesc)){
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/CoremodAdmissionPolicy","enterCoreModTransform","(Ljava/lang/Object;)V",false);
                        }
                    }
                };
            }
        },0);if(sites[0]!=1)throw new IllegalStateException("Coremod execution boundary changed: "+sites[0]);return writer.toByteArray();
    }
    public static byte[] weaveCoreMod(byte[] bytes){
        ClassReader reader=new ClassReader(bytes);if(!reader.getClassName().equals(CORE_MOD))return null;
        ClassNode node=new ClassNode();
        reader.accept(node,ClassReader.EXPAND_FRAMES);
        int sites=0;
        for(MethodNode m:node.methods){
            if(!"initialize".equals(m.name)||!"()V".equals(m.desc))continue;
            sites++;
            LabelNode tryStart=new LabelNode();
            LabelNode tryEnd=new LabelNode();
            LabelNode handler=new LabelNode();
            InsnList prefix=new InsnList();
            prefix.add(new VarInsnNode(Opcodes.ALOAD,0));
            prefix.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/CoremodAdmissionPolicy","enterCoreModInit","(Ljava/lang/Object;)V",false));
            prefix.add(tryStart);
            m.instructions.insert(prefix);
            List<AbstractInsnNode> returns=new ArrayList<AbstractInsnNode>();
            for(AbstractInsnNode insn=m.instructions.getFirst();insn!=null;insn=insn.getNext()){
                if(insn.getOpcode()==Opcodes.RETURN)returns.add(insn);
            }
            for(AbstractInsnNode ret:returns){
                m.instructions.insertBefore(ret,new MethodInsnNode(Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/CoremodAdmissionPolicy","exitCoreModInit","()V",false));
            }
            m.instructions.add(tryEnd);
            m.instructions.add(handler);
            m.instructions.add(new FrameNode(Opcodes.F_FULL,1,new Object[]{CORE_MOD},1,new Object[]{"java/lang/Throwable"}));
            m.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/CoremodAdmissionPolicy","exitCoreModInit","()V",false));
            m.instructions.add(new InsnNode(Opcodes.ATHROW));
            m.tryCatchBlocks.add(new TryCatchBlockNode(tryStart,tryEnd,handler,null));
        }
        if(sites!=1)throw new IllegalStateException("CoreMod initialize boundary changed: "+sites);
        ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }
}
