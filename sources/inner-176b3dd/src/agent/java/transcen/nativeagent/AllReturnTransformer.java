package transcen.nativeagent;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.FrameNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.InsnNode;
import org.objectweb.asm.tree.JumpInsnNode;
import org.objectweb.asm.tree.LabelNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class AllReturnTransformer implements ClassFileTransformer
{

    private static final String FLAG_OWNER = "com/example/transcenmod/allreturn/AllReturn";
    private static final String FLAG_NAME = "allReturn";
    private static final String FLAG_DESC = "Z";

    private static final String[] NEVER =
    {
            "getHealth", "m_21223_",
            "getMaxHealth", "m_21233_",
            "isAlive", "m_6084_",
            "isDeadOrDying", "m_21224_",
            "hurt", "m_6469_",
            "setHealth", "m_21153_",
            "heal", "m_5634_",
            "die", "m_6667_",
            "remove", "m_142687_",
            "setRemoved", "m_142467_",
            "isRemoved", "m_213877_",
            "discard", "m_146870_",
            "removeAfterChangingDimensions", "m_6089_",
            "despawn",
            "tick", "m_8119_",
            "baseTick", "m_6153_",
            "tickServer", "m_5705_",
            "renderLevel", "m_109599_",
    };

    private static final String[] PICTURE_PACKAGES =
    {
            "/renderer/", "/model/", "/client/render", "/client/model",
            "/client/gui/", "/client/hud/", "/client/overlay/", "/hud/", "/gui/",
            "/overlay/", "/sky/", "/screen/",
    };

    private static final String[] PICTURE_TYPES =
    {
            "Render", "Model", "Layer", "Hud", "Gui", "Overlay", "Screen", "Sky",
            "HUD", "GUI", "SKY", "Screen", "Overlay",
    };

    private static final String[] OWN_PREFIXES =
    {
            "com/example/transcenmod/", "transcen/nativeagent/", "transcen/boot/",
    };

    private static final String[] ALWAYS_SELF =
    {
            "java/", "javax/", "jdk/", "sun/", "com/sun/", "org/objectweb/asm/",
            "org/spongepowered/", "cpw/mods/", "net/minecraft/", "net/minecraftforge/",
            "com/mojang/", "org/apache/", "com/google/", "it/unimi/", "io/netty/",
            "org/lwjgl/", "org/jline/", "org/slf4j/", "com/typesafe/",
    };

    private static final Map<String, Boolean> JAR_VERDICTS = new ConcurrentHashMap<>();

    private static final java.util.concurrent.atomic.AtomicInteger CALLS =
            new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger REWRITTEN =
            new java.util.concurrent.atomic.AtomicInteger();

    public static int calls()
    {
        return CALLS.get();
    }

    public static int rewritten()
    {
        return REWRITTEN.get();
    }

    @Override
    public byte[] transform(ClassLoader loader, String className, Class<?> beingRedefined,
            ProtectionDomain protectionDomain, byte[] classfileBuffer)
    {

        int call = CALLS.incrementAndGet();
        if (call <= 8 || call % 500 == 0)
        {
            AgentLog.line("transform call #" + call + " for " + className);
        }
        try
        {
            if (className == null || classfileBuffer == null || classfileBuffer.length == 0)
            {
                return null;
            }
            if (isOwn(className))
            {
                return null;
            }
            if (!isForeign(loader, className))
            {
                return null;
            }

            if (loader == null
                    || !loader.getClass().getName().equals(
                            "cpw.mods.modlauncher.TransformingClassLoader"))
            {
                return null;
            }

            ClassReader reader = new ClassReader(classfileBuffer);
            ClassNode node = new ClassNode();

            reader.accept(node, 0);
            if (isPicture(node))
            {
                return null;
            }

            boolean channelHolder = holdsChannel(node);

            boolean changed = false;
            List<MethodNode> methods = new ArrayList<>(node.methods);
            for (MethodNode method : methods)
            {
                if (guard(node, method, channelHolder))
                {
                    changed = true;
                }
            }
            if (!changed)
            {
                return null;
            }

            ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            REWRITTEN.incrementAndGet();
            AgentLog.line("rewrote " + className);
            return writer.toByteArray();
        }
        catch (Throwable failure)
        {

            return null;
        }
    }

    private static boolean isOwn(String internalName)
    {
        for (String prefix : OWN_PREFIXES)
        {
            if (internalName.startsWith(prefix))
            {
                return true;
            }
        }
        return false;
    }

    private static boolean isForeign(ClassLoader loader, String internalName)
    {
        for (String prefix : ALWAYS_SELF)
        {
            if (internalName.startsWith(prefix))
            {
                return false;
            }
        }
        if (loader == null)
        {
            reportOnce("null-loader", "no loader for " + internalName);
            return false;
        }
        try
        {
            java.net.URL resource = loader.getResource(internalName + ".class");
            if (resource == null)
            {
                reportOnce("no-resource:" + loader.getClass().getName(),
                        "resource lookup returned null via " + loader.getClass().getName()
                                + " for " + internalName);
                return false;
            }
            String text = resource.toString().replace('\\', '/').toLowerCase(Locale.ENGLISH);
            Boolean known = JAR_VERDICTS.get(text);
            if (known != null)
            {
                return known.booleanValue();
            }
            boolean foreign = text.contains("/mods/") || text.contains("/coremods/");
            JAR_VERDICTS.put(text, Boolean.valueOf(foreign));

            AgentLog.line("origin " + (foreign ? "FOREIGN" : "SELF") + " for " + internalName
                    + " url=" + resource);
            return foreign;
        }
        catch (Throwable failure)
        {
            reportOnce("throw:" + failure.getClass().getName(),
                    "origin test threw for " + internalName + ": " + failure);
            return false;
        }
    }

    private static final Map<String, Boolean> REPORTED = new ConcurrentHashMap<>();

    private static void reportOnce(String key, String message)
    {
        if (REPORTED.putIfAbsent(key, Boolean.TRUE) == null)
        {
            AgentLog.line(message);
        }
    }

    private static boolean isPicture(ClassNode node)
    {
        if (picture(node.name) || picture(node.superName))
        {
            return true;
        }
        if (node.interfaces != null)
        {
            for (String each : node.interfaces)
            {
                if (picture(each))
                {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean picture(String internalName)
    {
        if (internalName == null)
        {
            return false;
        }
        String lower = internalName.toLowerCase(Locale.ENGLISH);
        for (String part : PICTURE_PACKAGES)
        {
            if (lower.contains(part))
            {
                return true;
            }
        }
        int slash = internalName.lastIndexOf('/');
        String simple = slash < 0 ? internalName : internalName.substring(slash + 1);
        for (String type : PICTURE_TYPES)
        {
            if (simple.startsWith(type) || simple.contains(type))
            {
                return true;
            }
        }
        return simple.endsWith("Renderer");
    }

    private static boolean holdsChannel(ClassNode node)
    {
        if (node.fields != null)
        {
            for (FieldNode field : node.fields)
            {
                if (field.desc != null
                        && field.desc.equals("Lnet/minecraftforge/network/simple/SimpleChannel;"))
                {
                    return true;
                }
            }
        }
        if (node.methods != null)
        {
            for (MethodNode method : node.methods)
            {
                if (method.instructions == null)
                {
                    continue;
                }
                for (AbstractInsnNode cursor = method.instructions.getFirst(); cursor != null;
                        cursor = cursor.getNext())
                {
                    if (!(cursor instanceof MethodInsnNode))
                    {
                        continue;
                    }
                    MethodInsnNode call = (MethodInsnNode) cursor;
                    if (call.owner != null
                            && call.owner.startsWith("net/minecraftforge/network/NetworkRegistry"))
                    {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isChannelVersionMethod(MethodNode method)
    {
        if ("()Ljava/lang/String;".equals(method.desc))
        {
            return returnsVersionString(method);
        }
        if ("(Ljava/lang/String;)Z".equals(method.desc))
        {
            return returnsConstantBoolean(method) || onlyComparesStrings(method);
        }
        return false;
    }

    private static boolean returnsVersionString(MethodNode method)
    {
        if (method.instructions == null)
        {
            return false;
        }
        boolean returned = false;
        for (AbstractInsnNode cursor = method.instructions.getFirst(); cursor != null;
                cursor = cursor.getNext())
        {
            int opcode = cursor.getOpcode();
            if (opcode < 0)
            {
                continue;
            }
            if (opcode == Opcodes.ARETURN)
            {
                returned = true;
                continue;
            }
            if (cursor instanceof LdcInsnNode)
            {
                if (!(((LdcInsnNode) cursor).cst instanceof String))
                {
                    return false;
                }
                continue;
            }
            if (cursor instanceof FieldInsnNode)
            {
                FieldInsnNode field = (FieldInsnNode) cursor;
                if (field.getOpcode() != Opcodes.GETSTATIC && field.getOpcode() != Opcodes.GETFIELD)
                {
                    return false;
                }
                if (field.desc == null || !field.desc.equals("Ljava/lang/String;"))
                {
                    return false;
                }
                continue;
            }
            if (opcode == Opcodes.ALOAD || opcode == Opcodes.CHECKCAST)
            {
                continue;
            }
            return false;
        }
        return returned;
    }

    private static boolean returnsConstantBoolean(MethodNode method)
    {
        if (method.instructions == null)
        {
            return false;
        }
        boolean loaded = false;
        boolean returned = false;
        for (AbstractInsnNode cursor = method.instructions.getFirst(); cursor != null;
                cursor = cursor.getNext())
        {
            int opcode = cursor.getOpcode();
            if (opcode < 0)
            {
                continue;
            }
            if (opcode == Opcodes.ICONST_0 || opcode == Opcodes.ICONST_1)
            {
                loaded = true;
                continue;
            }
            if (opcode == Opcodes.IRETURN)
            {
                returned = true;
                continue;
            }
            if (opcode == Opcodes.ALOAD || opcode == Opcodes.POP)
            {
                continue;
            }
            return false;
        }
        return loaded && returned;
    }

    private static boolean onlyComparesStrings(MethodNode method)
    {
        if (method.instructions == null)
        {
            return false;
        }
        boolean compared = false;
        for (AbstractInsnNode cursor = method.instructions.getFirst(); cursor != null;
                cursor = cursor.getNext())
        {
            int opcode = cursor.getOpcode();
            if (opcode < 0)
            {
                continue;
            }
            if (cursor instanceof MethodInsnNode)
            {
                MethodInsnNode call = (MethodInsnNode) cursor;
                if (!isStringCompareCall(call))
                {
                    return false;
                }
                compared = true;
                continue;
            }
            if (cursor instanceof FieldInsnNode)
            {
                FieldInsnNode field = (FieldInsnNode) cursor;
                if (field.getOpcode() != Opcodes.GETSTATIC
                        || field.desc == null || !field.desc.equals("Ljava/lang/String;"))
                {
                    return false;
                }
                continue;
            }
            if (cursor instanceof LdcInsnNode)
            {
                if (!(((LdcInsnNode) cursor).cst instanceof String))
                {
                    return false;
                }
                continue;
            }
            if (cursor instanceof TypeInsnNode)
            {
                if (cursor.getOpcode() == Opcodes.NEW)
                {
                    return false;
                }
                continue;
            }
            if (cursor instanceof JumpInsnNode
                    || cursor instanceof LabelNode
                    || cursor instanceof InsnNode)
            {
                switch (opcode)
                {
                    case Opcodes.ALOAD:
                    case Opcodes.ILOAD:
                    case Opcodes.IRETURN:
                    case Opcodes.ICONST_0:
                    case Opcodes.ICONST_1:
                    case Opcodes.ICONST_2:
                    case Opcodes.ICONST_3:
                    case Opcodes.ICONST_M1:
                    case Opcodes.IFEQ:
                    case Opcodes.IFNE:
                    case Opcodes.IFLT:
                    case Opcodes.IFGE:
                    case Opcodes.IFGT:
                    case Opcodes.IFLE:
                    case Opcodes.IF_ICMPEQ:
                    case Opcodes.IF_ICMPNE:
                    case Opcodes.IF_ICMPLT:
                    case Opcodes.IF_ICMPGE:
                    case Opcodes.IF_ICMPGT:
                    case Opcodes.IF_ICMPLE:
                    case Opcodes.IFNULL:
                    case Opcodes.IFNONNULL:
                    case Opcodes.GOTO:
                    case Opcodes.CHECKCAST:
                    case Opcodes.POP:
                        continue;
                    default:
                        return false;
                }
            }
            return false;
        }
        return compared;
    }

    private static boolean isStringCompareCall(MethodInsnNode call)
    {
        if (call.owner == null || call.name == null)
        {
            return false;
        }
        if ("java/lang/String".equals(call.owner))
        {
            return call.name.equals("equals")
                    || call.name.equals("equalsIgnoreCase")
                    || call.name.equals("contentEquals")
                    || call.name.equals("startsWith")
                    || call.name.equals("endsWith")
                    || call.name.equals("compareTo")
                    || call.name.equals("compareToIgnoreCase")
                    || call.name.equals("isEmpty")
                    || call.name.equals("contains")
                    || call.name.equals("length");
        }
        if ("java/util/Objects".equals(call.owner) || "java/lang/Object".equals(call.owner))
        {
            return call.name.equals("equals");
        }
        return false;
    }

    private static boolean guard(ClassNode node, MethodNode method, boolean channelHolder)
    {
        if ((method.access & (Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0)
        {
            return false;
        }

        if (channelHolder && isChannelVersionMethod(method))
        {
            return false;
        }

        if (method.name.startsWith("access$"))
        {
            return false;
        }

        if ("<init>".equals(method.name) || "<clinit>".equals(method.name))
        {
            return false;
        }
        for (String never : NEVER)
        {
            if (never.equals(method.name))
            {
                return false;
            }
        }
        if (method.instructions == null || method.instructions.size() == 0)
        {
            return false;
        }

        int sort = Type.getReturnType(method.desc).getSort();
        if (sort == Type.OBJECT || sort == Type.ARRAY || sort == Type.METHOD)
        {
            return false;
        }
        if (alreadyGuarded(method))
        {
            return false;
        }

        InsnList injected = new InsnList();
        injected.add(new LabelNode());
        injected.add(new FieldInsnNode(Opcodes.GETSTATIC, FLAG_OWNER, FLAG_NAME, FLAG_DESC));
        LabelNode join = new LabelNode();
        injected.add(new JumpInsnNode(Opcodes.IFEQ, join));
        switch (sort)
        {
            case Type.VOID:
                injected.add(new InsnNode(Opcodes.RETURN));
                break;
            case Type.BOOLEAN:
            case Type.CHAR:
            case Type.BYTE:
            case Type.SHORT:
            case Type.INT:
                injected.add(new InsnNode(Opcodes.ICONST_0));
                injected.add(new InsnNode(Opcodes.IRETURN));
                break;
            case Type.FLOAT:
                injected.add(new InsnNode(Opcodes.FCONST_0));
                injected.add(new InsnNode(Opcodes.FRETURN));
                break;
            case Type.LONG:
                injected.add(new InsnNode(Opcodes.LCONST_0));
                injected.add(new InsnNode(Opcodes.LRETURN));
                break;
            case Type.DOUBLE:
                injected.add(new InsnNode(Opcodes.DCONST_0));
                injected.add(new InsnNode(Opcodes.DRETURN));
                break;
            default:
                return false;
        }
        injected.add(join);

        if ((node.version & 0xFFFF) >= Opcodes.V1_6)
        {
            injected.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        }
        method.instructions.insert(injected);
        return true;
    }

    private static boolean alreadyGuarded(MethodNode method)
    {
        for (AbstractInsnNode cursor = method.instructions.getFirst(); cursor != null;
                cursor = cursor.getNext())
                {
            if (cursor.getOpcode() < 0)
            {
                continue;
            }
            if (cursor instanceof FieldInsnNode)
            {
                FieldInsnNode field = (FieldInsnNode) cursor;
                if (field.getOpcode() == Opcodes.GETSTATIC && FLAG_OWNER.equals(field.owner)
                        && FLAG_NAME.equals(field.name))
                        {
                    return true;
                }
            }
            return false;
        }
        return false;
    }
}
