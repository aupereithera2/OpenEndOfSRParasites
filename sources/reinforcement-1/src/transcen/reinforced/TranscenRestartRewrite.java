package transcen.reinforced;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.module.ModuleDescriptor;
import java.lang.module.ResolvedModule;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Collections;
import java.util.Deque;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.Set;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class TranscenRestartRewrite {
    private static final String PROVIDER = "net.minecraftforge.fml.loading.ImmediateWindowProvider";

    static boolean hasOtherProviders(Class<?> ownProvider) {
        if (ownProvider == null) return false;
        Module ownModule = ownProvider.getModule();
        ModuleLayer rootLayer = ownModule == null ? null : ownModule.getLayer();
        if (rootLayer != null) {
            Set<ModuleLayer> visited = Collections.newSetFromMap(new IdentityHashMap<ModuleLayer, Boolean>());
            Deque<ModuleLayer> pending = new ArrayDeque<ModuleLayer>();
            pending.add(rootLayer);
            while (!pending.isEmpty()) {
                ModuleLayer layer = pending.removeFirst();
                if (!visited.add(layer)) continue;
                for (ResolvedModule module : layer.configuration().modules()) {
                    if (ownModule.getName() != null && ownModule.getName().equals(module.name())) continue;
                    for (ModuleDescriptor.Provides service : module.reference().descriptor().provides()) {
                        if (PROVIDER.equals(service.service())) return true;
                    }
                }
                pending.addAll(layer.parents());
            }
        }
        ClassLoader[] loaders = new ClassLoader[] {
            ownProvider.getClassLoader(),
            ClassLoader.getSystemClassLoader()
        };
        for (int i = 0; i < loaders.length; i++) {
            ClassLoader loader = loaders[i];
            if (loader == null || (i > 0 && loader == loaders[0])) continue;
            try {
                Enumeration<URL> resources = loader.getResources("META-INF/services/" + PROVIDER);
                while (resources.hasMoreElements()) {
                    URL url = resources.nextElement();
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(url.openStream(), StandardCharsets.UTF_8))) {
                        for (String raw; (raw = reader.readLine()) != null;) {
                            int hash = raw.indexOf('#');
                            String name = (hash >= 0 ? raw.substring(0, hash) : raw).trim();
                            if (!name.isEmpty() && !ownProvider.getName().equals(name)) return true;
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return false;
    }

    static byte[] transform(byte[] bytes) {
        ClassReader reader = new ClassReader(bytes);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_FRAMES);
        boolean[] linked = {false};
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String name, String desc,
                    String signature, String[] exceptions) {
                MethodVisitor method = super.visitMethod(access, name, desc, signature, exceptions);
                if (!"start".equals(name) || !"()Ljava/lang/Process;".equals(desc)) return method;
                return new MethodVisitor(Opcodes.ASM9, method) {
                    @Override public void visitCode() {
                        super.visitCode();
                        Label ordinaryStart = new Label();
                        super.visitVarInsn(Opcodes.ALOAD, 0);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC, "transcen/reinforced/TranscenRestartBridge",
                                "intercept", "(Ljava/lang/ProcessBuilder;)Ljava/lang/Process;", false);
                        super.visitInsn(Opcodes.DUP);
                        super.visitJumpInsn(Opcodes.IFNULL, ordinaryStart);
                        super.visitInsn(Opcodes.ARETURN);
                        super.visitLabel(ordinaryStart);
                        super.visitInsn(Opcodes.POP);
                        linked[0] = true;
                    }
                };
            }
        }, ClassReader.SKIP_FRAMES);
        if (!linked[0]) throw new IllegalStateException("JDK ProcessBuilder.start was not found");
        System.err.println("[transcen-restart] JDK process handoff linked");
        return writer.toByteArray();
    }
}
