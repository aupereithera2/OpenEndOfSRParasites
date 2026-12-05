package transcen.reinforced.reinforce2;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import transcen.reinforced.TranscenOrigins;

public final class ServiceTransformPolicy {
    public static final String STORE = "cpw.mods.modlauncher.TransformStore";
    public static final String PLUGINS = "cpw.mods.modlauncher.LaunchPluginHandler";
    public static final String MODULES = "cpw.mods.modlauncher.ModuleLayerHandler";
    public static final String INPUT = "cpw.mods.modlauncher.ClassTransformer";
    public static final String MIXIN_CONFIG = "org.spongepowered.asm.mixin.transformer.MixinConfig";
    private static final String REGISTER =
            "(Lcpw/mods/modlauncher/TransformTargetLabel;Lcpw/mods/modlauncher/api/ITransformer;"
            + "Lcpw/mods/modlauncher/api/ITransformationService;)V";
    private static final AtomicInteger REPORTED = new AtomicInteger();
    private static final AtomicInteger PLUGINS_REPORTED = new AtomicInteger();
    private static final String DISPATCH =
            "(Lcpw/mods/modlauncher/serviceapi/ILaunchPluginService$Phase;Ljava/util/List;"
            + "Lorg/objectweb/asm/tree/ClassNode;Lorg/objectweb/asm/Type;"
            + "Lcpw/mods/modlauncher/TransformerAuditTrail;Ljava/lang/String;)I";

    private ServiceTransformPolicy() {}

    public static boolean allow(String target, Object transformer, Object service) {
        if (service != null && transformer != null
                && TranscenOrigins.transcenTrustedService(service.getClass())
                && TranscenOrigins.transcenTrustedService(transformer.getClass())) return true;
        if (REPORTED.getAndIncrement() < 32) {
            String origin = service == null ? "<unknown>" : service.getClass().getName();
            System.err.println("[reinforce2] Denied untrusted service transform: " + origin + " -> " + target);
        }
        return false;
    }

    public static List<?> authorizedPlugins(String target, List<?> plugins) {
        List<Object> allowed = new ArrayList<>(plugins.size());
        for (Object plugin : plugins) {
            if (TranscenOrigins.transcenTrustedService(plugin.getClass())) {
                allowed.add(plugin);
            } else if (PLUGINS_REPORTED.getAndIncrement() < 32) {
                System.err.println("[reinforce2] Denied untrusted launch plugin: "
                        + plugin.getClass().getName() + " -> " + target);
            }
        }
        return allowed.size() == plugins.size() ? plugins : allowed;
    }

    public static byte[] weave(byte[] original) {
        ClassReader reader = new ClassReader(original);
        String type = reader.getClassName().replace('/', '.');
        boolean dispatch = PLUGINS.equals(type);
        if(MODULES.equals(type))return weaveResolution(original);
        if(INPUT.equals(type))return weaveInput(original);
        if(MIXIN_CONFIG.equals(type))return weaveMixinAdmission(original);
        if (!dispatch && !STORE.equals(type)) throw new IllegalArgumentException("Unexpected ModLauncher class");
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        boolean[] installed = {false};
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override
            public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                MethodVisitor next = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (dispatch) {
                    if (!name.equals("offerClassNodeToPlugins") || !descriptor.equals(DISPATCH)) return next;
                    installed[0] = true;
                    return new MethodVisitor(Opcodes.ASM9, next) {
                        @Override
                        public void visitCode() {
                            super.visitCode();
                            super.visitVarInsn(Opcodes.ALOAD, 4);
                            super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "org/objectweb/asm/Type",
                                    "getInternalName", "()Ljava/lang/String;", false);
                            super.visitVarInsn(Opcodes.ALOAD, 2);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, "transcen/reinforced/reinforce2/ServiceTransformPolicy",
                                    "authorizedPlugins", "(Ljava/lang/String;Ljava/util/List;)Ljava/util/List;", false);
                            super.visitVarInsn(Opcodes.ASTORE, 2);
                        }
                    };
                }
                if (!name.equals("addTransformer") || !descriptor.equals(REGISTER)) return next;
                installed[0] = true;
                return new MethodVisitor(Opcodes.ASM9, next) {
                    @Override
                    public void visitCode() {
                        super.visitCode();
                        Label allowed = new Label();
                        super.visitVarInsn(Opcodes.ALOAD, 1);
                        super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "cpw/mods/modlauncher/TransformTargetLabel",
                                "getClassName", "()Lorg/objectweb/asm/Type;", false);
                        super.visitMethodInsn(Opcodes.INVOKEVIRTUAL, "org/objectweb/asm/Type",
                                "getInternalName", "()Ljava/lang/String;", false);
                        super.visitVarInsn(Opcodes.ALOAD, 2);
                        super.visitVarInsn(Opcodes.ALOAD, 3);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, "transcen/reinforced/reinforce2/ServiceTransformPolicy",
                                "allow", "(Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Object;)Z", false);
                        super.visitJumpInsn(Opcodes.IFNE, allowed);
                        super.visitInsn(Opcodes.RETURN);
                        super.visitLabel(allowed);
                        super.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
                    }
                };
            }
        }, 0);
        if (!installed[0]) throw new IllegalStateException("ModLauncher policy boundary changed: " + type);
        return writer.toByteArray();
    }

    private static byte[] weaveResolution(byte[] original){
        ClassReader reader=new ClassReader(original);
        ClassWriter writer=new ClassWriter(reader,0);
        boolean[] installed={false};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int access,String name,String descriptor,
                    String signature,String[] exceptions){
                MethodVisitor next=super.visitMethod(access,name,descriptor,signature,exceptions);
                return new MethodVisitor(Opcodes.ASM9,next){
                    @Override public void visitMethodInsn(int opcode,String owner,String name,String desc,boolean itf){
                        boolean define=opcode==Opcodes.INVOKESTATIC&&owner.equals("java/lang/ModuleLayer")
                                &&name.equals("defineModules")
                                &&desc.equals("(Ljava/lang/module/Configuration;Ljava/util/List;Ljava/util/function/Function;)Ljava/lang/ModuleLayer$Controller;");
                        if(opcode==Opcodes.INVOKESTATIC&&owner.equals("java/lang/module/Configuration")
                                &&name.equals("resolveAndBind")
                                &&desc.equals("(Ljava/lang/module/ModuleFinder;Ljava/util/List;Ljava/lang/module/ModuleFinder;Ljava/util/Collection;)Ljava/lang/module/Configuration;")){
                            installed[0]=true;
                            owner="transcen/reinforced/reinforce2/ModuleResolutionPolicy";
                        }
                        super.visitMethodInsn(opcode,owner,name,desc,itf);
                        if(define)super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                "transcen/reinforced/reinforce2/ModuleResolutionPolicy","linkReadability",
                                "(Ljava/lang/ModuleLayer$Controller;)Ljava/lang/ModuleLayer$Controller;",false);
                    }
                };
            }
        },0);
        if(!installed[0])throw new IllegalStateException("ModLauncher module resolution boundary changed");
        return writer.toByteArray();
    }
    private static byte[] weaveInput(byte[] original){
        ClassReader reader=new ClassReader(original);
        ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
        boolean[] installed={false};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int access,String name,String descriptor,String signature,String[] exceptions){
                MethodVisitor next=super.visitMethod(access,name,descriptor,signature,exceptions);
                if(!name.equals("transform")||!descriptor.equals("([BLjava/lang/String;Ljava/lang/String;)[B"))return next;
                installed[0]=true;
                return new MethodVisitor(Opcodes.ASM9,next){
                    @Override public void visitCode(){
                        super.visitCode();
                        super.visitVarInsn(Opcodes.ALOAD,2);
                        super.visitVarInsn(Opcodes.ALOAD,1);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/TranscenOrigins",
                                "transcenPlatformInput","(Ljava/lang/String;[B)[B",false);
                        super.visitVarInsn(Opcodes.ASTORE,1);
                    }
                };
            }
        },0);
        if(!installed[0])throw new IllegalStateException("ModLauncher input boundary changed");
        return writer.toByteArray();
    }
    private static byte[] weaveMixinAdmission(byte[] original){
        ClassReader reader=new ClassReader(original);
        ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
        boolean[] installed={false};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int access,String name,String descriptor,String signature,String[] exceptions){
                MethodVisitor next=super.visitMethod(access,name,descriptor,signature,exceptions);
                if(!name.equals("prepareMixins")||!descriptor.equals("(Ljava/lang/String;Ljava/util/List;ZLorg/spongepowered/asm/mixin/transformer/ext/Extensions;)V"))return next;
                installed[0]=true;
                return new MethodVisitor(Opcodes.ASM9,next){
                    @Override public void visitCode(){
                        super.visitCode();
                        super.visitVarInsn(Opcodes.ALOAD,0);
                        super.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"org/spongepowered/asm/mixin/transformer/MixinConfig",
                                "getName","()Ljava/lang/String;",false);
                        super.visitVarInsn(Opcodes.ALOAD,2);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,"org/spongepowered/asm/service/MixinService",
                                "getService","()Lorg/spongepowered/asm/service/IMixinService;",false);
                        super.visitVarInsn(Opcodes.ALOAD,0);
                        super.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"org/spongepowered/asm/mixin/transformer/MixinConfig","getName","()Ljava/lang/String;",false);
                        super.visitMethodInsn(Opcodes.INVOKEINTERFACE,"org/spongepowered/asm/service/IMixinService","getResourceAsStream","(Ljava/lang/String;)Ljava/io/InputStream;",true);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/MixinAdmissionPolicy",
                                "authorizedMixins","(Ljava/lang/String;Ljava/util/List;Ljava/io/InputStream;)Ljava/util/List;",false);
                        super.visitVarInsn(Opcodes.ASTORE,2);
                    }
                };
            }
        },0);
        if(!installed[0])throw new IllegalStateException("Mixin configuration preparation boundary changed");
        return writer.toByteArray();
    }
}
