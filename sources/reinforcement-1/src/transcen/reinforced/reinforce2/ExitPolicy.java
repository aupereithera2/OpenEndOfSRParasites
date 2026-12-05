package transcen.reinforced.reinforce2;
import org.objectweb.asm.*;
import transcen.reinforced.TranscenOrigins;

public final class ExitPolicy {
    private static final StackWalker WALKER=StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final java.util.concurrent.atomic.AtomicInteger DENIALS=new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger SM_DENIALS=new java.util.concurrent.atomic.AtomicInteger();
    private ExitPolicy(){}
    public static void warm(){WALKER.walk(frames->frames.count());}
    public static void requireAuthorizedExit(){
        NativeGate.recordRestrictionFromStack();
        if(DENIALS.getAndIncrement()<32)System.err.println("[reinforce2] Java shutdown request denied before teardown; process must be ended externally");
        throw NativeGate.exitAborted("Process exit disabled by protection policy");
    }
    public static boolean allowSecurityManagerInstall(){
        Class<?> initiator=WALKER.walk(frames->frames.map(StackWalker.StackFrame::getDeclaringClass)
                .filter(type->type!=ExitPolicy.class
                        &&!(type.getClassLoader()==null&&type.getName().startsWith("transcen.reinforced.strings."))
                        &&!TranscenOrigins.transcenJdk(type))
                .findFirst().orElse(null));
        if(initiator!=null&&!TranscenOrigins.transcenTrustedService(initiator)){
            NativeGate.recordRestriction(initiator);
            if(SM_DENIALS.getAndIncrement()<32)System.err.println("[reinforce2] Untrusted SecurityManager installation denied (neutralized): "
                    +initiator.getName()+" source="+initiator.getProtectionDomain().getCodeSource()
                    +" loader="+initiator.getClassLoader());
            return false;
        }
        return true;
    }
    public static byte[] weave(byte[] image){
        ClassReader reader=new ClassReader(image);String owner=reader.getClassName();
        if(owner.equals("java/lang/System")){
            ClassWriter writer=new ClassWriter(ClassWriter.COMPUTE_MAXS);int[] found={0};
            reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
                @Override public MethodVisitor visitMethod(int access,String name,String descriptor,String signature,String[] errors){
                    MethodVisitor next=super.visitMethod(access,name,descriptor,signature,errors);
                    if(!descriptor.equals("(Ljava/lang/SecurityManager;)V")
                            ||(!name.equals("setSecurityManager")&&!name.equals("implSetSecurityManager")&&!name.equals("setSecurityManager0")))
                        return next;
                    found[0]++;return new MethodVisitor(Opcodes.ASM9,next){
                        @Override public void visitCode(){
                            super.visitCode();
                            Label allowed=new Label();
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/ExitPolicy","allowSecurityManagerInstall","()Z",false);
                            super.visitJumpInsn(Opcodes.IFNE,allowed);
                            super.visitInsn(Opcodes.RETURN);
                            super.visitLabel(allowed);
                            super.visitFrame(Opcodes.F_NEW,1,new Object[]{"java/lang/SecurityManager"},0,new Object[0]);
                        }
                    };
                }
            },ClassReader.EXPAND_FRAMES);
            if(found[0]==0)throw new IllegalStateException("JDK SecurityManager boundary not found: "+owner);
            return writer.toByteArray();
        }
        if(!owner.equals("java/lang/Runtime")&&!owner.equals("java/lang/Shutdown"))throw new IllegalArgumentException("Unexpected exit boundary: "+owner);
        ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);int[] found={0};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int access,String name,String descriptor,String signature,String[] errors){
                MethodVisitor next=super.visitMethod(access,name,descriptor,signature,errors);
                if((!name.equals("exit")&&!name.equals("halt"))||!descriptor.equals("(I)V"))return next;
                found[0]++;return new MethodVisitor(Opcodes.ASM9,next){
                    @Override public void visitCode(){super.visitCode();super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/ExitPolicy","requireAuthorizedExit","()V",false);}
                };
            }
        },0);
        if(found[0]!=2)throw new IllegalStateException("Exit boundary changed: "+owner+" methods="+found[0]);
        return writer.toByteArray();
    }
}
