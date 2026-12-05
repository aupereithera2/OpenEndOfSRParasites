package transcen.nativeagent;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.MethodNode;

public final class MixinKiller implements ClassFileTransformer
{
    private static final String MIXIN_DESC = "Lorg/spongepowered/asm/mixin/Mixin;";

    private static final String[] PLATFORM_PREFIXES =
    {
            "java/", "javax/", "jdk/", "sun/", "com/sun/", "org/spongepowered/",
            "net/minecraft/", "net/minecraftforge/", "com/mojang/", "cpw/",
            "org/lwjgl/", "org/apache/", "com/google/", "io/netty/",
            "org/slf4j/", "oshi/", "com/electronwill/", "org/jline/",
            "com/example/transcenmod/", "transcen/",
    };

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> beingRedefined,
            ProtectionDomain protectionDomain, byte[] bytes)
    {
        if (className == null || bytes == null || isPlatform(className))
        {
            return null;
        }
        try
        {
            ClassReader reader = new ClassReader(bytes);
            ClassNode node = new ClassNode();
            reader.accept(node, 0);
            if (!hasMixinAnnotation(node))
            {
                return null;
            }
            System.err.println("[mixin-killer] hit " + className);
            boolean changed = false;
            for (MethodNode method : node.methods)
            {
                if ("<init>".equals(method.name) || "<clinit>".equals(method.name)
                        || (method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0)
                {
                    continue;
                }
                int sort = Type.getReturnType(method.desc).getSort();
                method.instructions.clear();
                if (method.tryCatchBlocks != null)
                {
                    method.tryCatchBlocks.clear();
                }
                if (method.localVariables != null)
                {
                    method.localVariables.clear();
                }
                switch (sort)
                {
                    case Type.VOID:
                        method.instructions.add(new InsnNode(Opcodes.RETURN));
                        break;
                    case Type.BOOLEAN:
                    case Type.CHAR:
                    case Type.BYTE:
                    case Type.SHORT:
                    case Type.INT:
                        method.instructions.add(new InsnNode(Opcodes.ICONST_0));
                        method.instructions.add(new InsnNode(Opcodes.IRETURN));
                        break;
                    case Type.FLOAT:
                        method.instructions.add(new InsnNode(Opcodes.FCONST_0));
                        method.instructions.add(new InsnNode(Opcodes.FRETURN));
                        break;
                    case Type.LONG:
                        method.instructions.add(new InsnNode(Opcodes.LCONST_0));
                        method.instructions.add(new InsnNode(Opcodes.LRETURN));
                        break;
                    case Type.DOUBLE:
                        method.instructions.add(new InsnNode(Opcodes.DCONST_0));
                        method.instructions.add(new InsnNode(Opcodes.DRETURN));
                        break;
                    default:
                        method.instructions.add(new InsnNode(Opcodes.ACONST_NULL));
                        method.instructions.add(new InsnNode(Opcodes.ARETURN));
                        break;
                }
                changed = true;
            }
            if (!changed)
            {
                return null;
            }
            ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            return writer.toByteArray();
        }
        catch (Throwable ignored)
        {
            return null;
        }
    }

    private static boolean hasMixinAnnotation(ClassNode node)
    {
        for (MethodNode method : node.methods)
        {
            if (method.visibleAnnotations != null)
            {
                for (AnnotationNode annotation : method.visibleAnnotations)
                {
                    if (annotation.desc.startsWith("Lorg/spongepowered/asm/mixin/"))
                    {
                        return true;
                    }
                }
            }
            if (method.invisibleAnnotations != null)
            {
                for (AnnotationNode annotation : method.invisibleAnnotations)
                {
                    if (annotation.desc.startsWith("Lorg/spongepowered/asm/mixin/"))
                    {
                        return true;
                    }
                }
            }
        }
        if (node.visibleAnnotations != null)
        {
            for (AnnotationNode annotation : node.visibleAnnotations)
            {
                if (MIXIN_DESC.equals(annotation.desc))
                {
                    return true;
                }
            }
        }
        if (node.invisibleAnnotations != null)
        {
            for (AnnotationNode annotation : node.invisibleAnnotations)
            {
                if (MIXIN_DESC.equals(annotation.desc))
                {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isPlatform(String className)
    {
        for (String prefix : PLATFORM_PREFIXES)
        {
            if (className.startsWith(prefix))
            {
                return true;
            }
        }
        return false;
    }
}
