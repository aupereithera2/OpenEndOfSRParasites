package transcen.reinforced.reinforce2;

import java.security.ProtectionDomain;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import transcen.reinforced.TranscenOrigins;

public final class StartupCapabilityPolicy {
    private static final Map<String,Set<String>> BLOCKED = new ConcurrentHashMap<>();
    private static final String MOD = "Lnet/minecraftforge/fml/common/Mod;";
    private StartupCapabilityPolicy() {}

    static final class Graph {
        private final Map<String,Set<String>> callers = new HashMap<>();
        private final Set<String> denied = new HashSet<>();
        private static String key(String owner,String method,String descriptor) {
            return owner+"."+method+descriptor;
        }
        private void edge(String caller,String target) {
            callers.computeIfAbsent(target, ignored -> new HashSet<>()).add(caller);
        }
        void inspect(ClassNode type) {
            for(MethodNode method:type.methods) {
                String caller=key(type.name,method.name,method.desc);
                if((method.access&Opcodes.ACC_NATIVE)!=0)denied.add(caller);
                for(AbstractInsnNode instruction:method.instructions) {
                    if(instruction instanceof MethodInsnNode) {
                        MethodInsnNode call=(MethodInsnNode)instruction;
                        String owner=call.owner;
                        if(owner.equals("sun/misc/Unsafe")||owner.equals("jdk/internal/misc/Unsafe")
                                ||owner.startsWith("com/sun/jna/")
                                ||owner.equals("java/lang/Thread")&&call.name.equals("start")
                                ||(owner.equals("java/lang/System")||owner.equals("java/lang/Runtime"))
                                    &&(call.name.equals("load")||call.name.equals("loadLibrary")))
                            denied.add(caller);
                        edge(caller,key(owner,call.name,call.desc));
                        if(call.getOpcode()==Opcodes.INVOKESTATIC)
                            edge(caller,key(owner,"<clinit>","()V"));
                    } else if(instruction instanceof FieldInsnNode) {
                        FieldInsnNode field=(FieldInsnNode)instruction;
                        if(field.getOpcode()==Opcodes.GETSTATIC||field.getOpcode()==Opcodes.PUTSTATIC)
                            edge(caller,key(field.owner,"<clinit>","()V"));
                    } else if(instruction instanceof TypeInsnNode&&instruction.getOpcode()==Opcodes.NEW) {
                        edge(caller,key(((TypeInsnNode)instruction).desc,"<clinit>","()V"));
                    }
                }
            }
        }
        Set<String> finish() {
            Deque<String> pending=new ArrayDeque<>(denied);
            while(!pending.isEmpty()) {
                Set<String> dependents=callers.get(pending.removeFirst());
                if(dependents==null)continue;
                for(String dependent:dependents)if(denied.add(dependent))pending.addLast(dependent);
            }
            return Collections.unmodifiableSet(new HashSet<>(denied));
        }
    }

    static void register(String source,Graph graph) {

        BLOCKED.putIfAbsent(source,graph.finish());
    }

    public static byte[] weave(byte[] original,ProtectionDomain domain) {
        ClassReader reader=new ClassReader(original);
        boolean[] entry={false}, subscriber={false};
        reader.accept(new ClassVisitor(Opcodes.ASM9) {
            @Override public AnnotationVisitor visitAnnotation(String descriptor,boolean visible) {
                if(MOD.equals(descriptor))entry[0]=true;
                if("Lnet/minecraftforge/fml/common/Mod$EventBusSubscriber;".equals(descriptor))subscriber[0]=true;
                return null;
            }
        },ClassReader.SKIP_CODE|ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        if(!entry[0]&&!subscriber[0])return original;
        java.nio.file.Path archive=TranscenOrigins.transcenDomainArchive(domain);
        if(archive==null)return original;
        Set<String> denied=BLOCKED.get(archive.toString());
        if(denied==null||denied.isEmpty())return original;
        ClassWriter writer=new ClassWriter(reader,0);
        boolean[] changed={false};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer) {
            @Override public MethodVisitor visitMethod(int access,String name,String descriptor,String signature,String[] exceptions) {
                MethodVisitor next=super.visitMethod(access,name,descriptor,signature,exceptions);
                if(name.equals("<clinit>"))return next;
                return new MethodVisitor(Opcodes.ASM9,next) {
                    private boolean eligible=entry[0];
                    @Override public AnnotationVisitor visitAnnotation(String descriptor,boolean visible) {
                        if("Lnet/minecraftforge/eventbus/api/SubscribeEvent;".equals(descriptor))eligible=true;
                        return super.visitAnnotation(descriptor,visible);
                    }
                    @Override public void visitMethodInsn(int opcode,String owner,String method,String descriptor,boolean itf) {
                        if(!eligible||opcode!=Opcodes.INVOKESTATIC||(!denied.contains(Graph.key(owner,method,descriptor))
                                &&!denied.contains(Graph.key(owner,"<clinit>","()V")))) {
                            super.visitMethodInsn(opcode,owner,method,descriptor,itf);
                            return;
                        }
                        changed[0]=true;
                        Type[] arguments=Type.getArgumentTypes(descriptor);
                        for(int index=arguments.length-1;index>=0;index--)
                            super.visitInsn(arguments[index].getSize()==2?Opcodes.POP2:Opcodes.POP);

                        super.visitInsn(Opcodes.NOP);
                        switch(Type.getReturnType(descriptor).getSort()) {
                            case Type.VOID:break;
                            case Type.LONG:super.visitInsn(Opcodes.LCONST_0);break;
                            case Type.DOUBLE:super.visitInsn(Opcodes.DCONST_0);break;
                            case Type.FLOAT:super.visitInsn(Opcodes.FCONST_0);break;
                            case Type.OBJECT:case Type.ARRAY:super.visitInsn(Opcodes.ACONST_NULL);break;
                            default:super.visitInsn(Opcodes.ICONST_0);
                        }
                        System.err.println("[reinforce2] Startup capability call blocked: "+reader.getClassName()
                                +" -> "+owner+"."+method+descriptor);
                    }
                };
            }
        },0);
        return changed[0]?writer.toByteArray():original;
    }
}
