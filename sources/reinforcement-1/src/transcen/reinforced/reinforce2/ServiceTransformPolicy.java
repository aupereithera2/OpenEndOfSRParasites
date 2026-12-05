package transcen.reinforced.reinforce2;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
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
import org.objectweb.asm.tree.TryCatchBlockNode;
import org.objectweb.asm.tree.VarInsnNode;
import transcen.reinforced.TranscenOrigins;

public final class ServiceTransformPolicy {
    public static final String STORE = "cpw.mods.modlauncher.TransformStore";
    public static final String PLUGINS = "cpw.mods.modlauncher.LaunchPluginHandler";
    public static final String MODULES = "cpw.mods.modlauncher.ModuleLayerHandler";
    public static final String INPUT = "cpw.mods.modlauncher.ClassTransformer";
    public static final String DECORATOR = "cpw.mods.modlauncher.TransformationServiceDecorator";
    public static final String MIXIN_CONFIG = "org.spongepowered.asm.mixin.transformer.MixinConfig";
    public static final String PLUGIN_HANDLE = "org.spongepowered.asm.mixin.transformer.PluginHandle";
    public static final String MIXIN_PROCESSOR = "org.spongepowered.asm.mixin.transformer.MixinProcessor";
    public static final String WINDOW_HANDLER = "net.minecraftforge.fml.loading.ImmediateWindowHandler";
    public static final String MOD_DISCOVERER = "net.minecraftforge.fml.loading.moddiscovery.ModDiscoverer";
    public static final String SERVICES_HANDLER = "cpw.mods.modlauncher.TransformationServicesHandler";
    private static final String DECORATOR_INTERNAL = "cpw/mods/modlauncher/TransformationServiceDecorator";
    private static final String PLUGIN_HANDLE_INTERNAL = "org/spongepowered/asm/mixin/transformer/PluginHandle";
    private static final String REGISTER =
            "(Lcpw/mods/modlauncher/TransformTargetLabel;Lcpw/mods/modlauncher/api/ITransformer;"
            + "Lcpw/mods/modlauncher/api/ITransformationService;)V";
    private static final AtomicInteger REPORTED = new AtomicInteger();
    private static final AtomicInteger PLUGINS_REPORTED = new AtomicInteger();
    private static final AtomicInteger PROVIDERS_REPORTED = new AtomicInteger();
    private static final AtomicInteger LOCATORS_REPORTED = new AtomicInteger();
    private static final String DISPATCH =
            "(Lcpw/mods/modlauncher/serviceapi/ILaunchPluginService$Phase;Ljava/util/List;"
            + "Lorg/objectweb/asm/tree/ClassNode;Lorg/objectweb/asm/Type;"
            + "Lcpw/mods/modlauncher/TransformerAuditTrail;Ljava/lang/String;)I";

    private ServiceTransformPolicy() {}

    public static boolean allow(String target, Object transformer, Object service) {
        if (service != null && transformer != null
                && TranscenOrigins.transcenTrustedService(service.getClass())
                && TranscenOrigins.transcenTrustedService(transformer.getClass()))
            return CoremodAdmissionPolicy.allow(target,transformer);
        if (service != null) NativeGate.recordRestriction(service.getClass());
        if (transformer != null) NativeGate.recordRestriction(transformer.getClass());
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
            } else {
                NativeGate.recordRestriction(plugin.getClass());
                if (PLUGINS_REPORTED.getAndIncrement() < 32) {
                    System.err.println("[reinforce2] Denied untrusted launch plugin: "
                            + plugin.getClass().getName() + " -> " + target);
                }
            }
        }
        return allowed.size() == plugins.size() ? plugins : allowed;
    }

    public static Iterator<?> authorizedWindowProviders(ServiceLoader<?> loader) {
        List<ServiceLoader.Provider<?>> own = new ArrayList<>();
        List<ServiceLoader.Provider<?>> trusted = new ArrayList<>();
        Iterator<? extends ServiceLoader.Provider<?>> sit = loader.stream().iterator();
        while (sit.hasNext()) {
            ServiceLoader.Provider<?> provider = sit.next();
            Class<?> type = provider.type();
            if (TranscenOrigins.transcenOwnAuthority(type) || TranscenOrigins.transcenOwn(type)) {
                own.add(provider);
            } else if (TranscenOrigins.transcenEarlyTrustedProvider(type)) {
                trusted.add(provider);
            } else {
                NativeGate.recordRestriction(type);
                if (PROVIDERS_REPORTED.getAndIncrement() < 32) {
                    System.err.println("[reinforce2] Denied untrusted immediate window provider: " + type.getName());
                }
            }
        }
        List<ServiceLoader.Provider<?>> ordered = new ArrayList<>(own.size() + trusted.size());
        ordered.addAll(own);
        ordered.addAll(trusted);
        Iterator<ServiceLoader.Provider<?>> it = ordered.iterator();
        return new Iterator<Object>() {
            @Override public boolean hasNext() { return it.hasNext(); }
            @Override public Object next() { return it.next().get(); }
        };
    }

    public static <T> Stream<T> authorizedServiceLoader(Supplier<ServiceLoader<T>> supplier,
            Consumer<ServiceConfigurationError> errorHandler) {
        List<T> allowed = new ArrayList<>();
        java.util.Map<java.nio.file.Path, java.nio.file.Path> shellSubstitutions = new java.util.HashMap<>();
        ServiceLoader<T> loader = supplier.get();
        Iterator<ServiceLoader.Provider<T>> it = loader.stream().iterator();
        while (true) {
            try {
                if (!it.hasNext()) break;
                ServiceLoader.Provider<T> provider = it.next();
                Class<? extends T> type = provider.type();
                if (TranscenOrigins.transcenOwnAuthority(type)
                        || TranscenOrigins.transcenOwn(type)
                        || TranscenOrigins.transcenEarlyTrustedProvider(type)
                        || TranscenOrigins.transcenTrustedService(type)) {
                    allowed.add(provider.get());
                } else {
                    NativeGate.recordRestriction(type);
                    if (LOCATORS_REPORTED.getAndIncrement() < 32) {
                        System.err.println("[reinforce2] Denied untrusted service/locator before instantiation: " + type.getName());
                    }
                    java.nio.file.Path deniedArchive = TranscenOrigins.transcenSourceArchive(type);
                    if (deniedArchive != null) {
                        java.nio.file.Path norm = canonicalPath(deniedArchive);
                        if (!shellSubstitutions.containsKey(norm)) {
                            java.nio.file.Path inner = extractSameModIdJarInJar(norm);
                            if (inner != null) shellSubstitutions.put(norm, inner);
                        }
                    }
                }
            } catch (ServiceConfigurationError error) {
                if (errorHandler != null) errorHandler.accept(error);
            }
        }
        Object creator = null;
        for (T loc : allowed) {
            if (loc != null && loc.getClass().getName().contains("ModsFolderLocator")) {
                creator = loc;
                break;
            }
        }
        for (int i = 0; i < allowed.size(); i++) {
            T loc = allowed.get(i);
            boolean wrapAll = !shellSubstitutions.isEmpty();
            boolean isModsFolder = loc != null && loc.getClass().getName().contains("ModsFolderLocator");
            if (loc != null && isModLocator(loc) && (wrapAll || isModsFolder)) {
                @SuppressWarnings("unchecked")
                T wrapped = (T) wrapModsFolderLocator(loc, creator != null ? creator : loc, shellSubstitutions);
                allowed.set(i, wrapped);
            }
        }
        if (!shellSubstitutions.isEmpty()) {
            System.err.println("[reinforce2] Trusted IModLocators wrapped for shell Jar-in-Jar recovery count=" + allowed.size());
        }
        return allowed.stream();
    }

    private static boolean isModLocator(Object obj) {
        try {
            Class<?> iModLocator = Class.forName("net.minecraftforge.forgespi.locating.IModLocator", false, obj.getClass().getClassLoader());
            return iModLocator.isInstance(obj);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static java.nio.file.Path canonicalPath(java.nio.file.Path p) {
        if (p == null) return null;
        try { return p.toRealPath(); } catch (Throwable ignored) { return p.toAbsolutePath().normalize(); }
    }

    private static String parseFirstModId(java.io.InputStream in) throws java.io.IOException {
        java.io.BufferedReader br = new java.io.BufferedReader(
                new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8));
        String line;
        while ((line = br.readLine()) != null) {
            String t = line.trim();
            if (t.startsWith("modId")) {
                int eq = t.indexOf('=');
                if (eq > 0) {
                    String val = t.substring(eq + 1).trim();
                    int q1 = val.indexOf('"');
                    int q2 = q1 >= 0 ? val.indexOf('"', q1 + 1) : -1;
                    if (q1 >= 0 && q2 > q1) return val.substring(q1 + 1, q2).trim();
                }
            }
        }
        return null;
    }

    private static java.nio.file.Path extractSameModIdJarInJar(java.nio.file.Path shellArchive) {
        if (!java.nio.file.Files.isRegularFile(shellArchive)) return null;
        try (java.util.jar.JarFile outer = new java.util.jar.JarFile(shellArchive.toFile())) {
            java.util.jar.JarEntry outerToml = outer.getJarEntry("META-INF/mods.toml");
            if (outerToml == null) return null;
            String outerModId;
            try (java.io.InputStream is = outer.getInputStream(outerToml)) {
                outerModId = parseFirstModId(is);
            }
            if (outerModId == null || outerModId.isEmpty()) return null;
            java.util.Enumeration<java.util.jar.JarEntry> entries = outer.entries();
            while (entries.hasMoreElements()) {
                java.util.jar.JarEntry e = entries.nextElement();
                String name = e.getName();
                if (!name.startsWith("META-INF/jarjar/") || !name.endsWith(".jar") || e.isDirectory()) continue;
                java.nio.file.Path tmp = java.nio.file.Files.createTempFile("transcen-jij-", ".jar");
                tmp.toFile().deleteOnExit();
                try (java.io.InputStream in = outer.getInputStream(e)) {
                    java.nio.file.Files.copy(in, tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
                boolean matches = false;
                try (java.util.jar.JarFile inner = new java.util.jar.JarFile(tmp.toFile())) {
                    java.util.jar.JarEntry innerToml = inner.getJarEntry("META-INF/mods.toml");
                    if (innerToml != null) {
                        try (java.io.InputStream is = inner.getInputStream(innerToml)) {
                            matches = outerModId.equals(parseFirstModId(is));
                        }
                    }
                } catch (Throwable ignored) {}
                if (matches) {
                    System.err.println("[reinforce2] Extracted embedded same-modId Jar-in-Jar for shell archive: "
                            + shellArchive.getFileName() + " modId=" + outerModId + " entry=" + name);
                    return tmp;
                }
                try { java.nio.file.Files.deleteIfExists(tmp); } catch (Throwable ignored) {}
            }
        } catch (Throwable ignored) {}
        return null;
    }

    private static Object wrapModsFolderLocator(Object delegate, Object modCreator,
            java.util.Map<java.nio.file.Path, java.nio.file.Path> substitutions) {
        try {
            ClassLoader cl = delegate.getClass().getClassLoader();
            Class<?> iModLocator = Class.forName("net.minecraftforge.forgespi.locating.IModLocator", false, cl);
            return java.lang.reflect.Proxy.newProxyInstance(cl, new Class<?>[]{iModLocator},
                    (proxy, method, args) -> {
                        Object res;
                        try {
                            res = method.invoke(delegate, args);
                        } catch (java.lang.reflect.InvocationTargetException ite) {
                            throw ite.getTargetException();
                        }
                        if (!"scanMods".equals(method.getName()) || !(res instanceof List)) return res;
                        @SuppressWarnings("unchecked")
                        List<Object> orig = (List<Object>) res;
                        List<Object> out = new ArrayList<>(orig.size());
                        for (Object item : orig) {
                            Object replaced = item;
                            boolean skipItem = false;
                            try {
                                Object modFile = item.getClass().getMethod("file").invoke(item);
                                if (modFile != null) {
                                    java.nio.file.Path p = (java.nio.file.Path) modFile.getClass().getMethod("getFilePath").invoke(modFile);
                                    if (p != null && p.getFileName() != null) {
                                        String fn = p.getFileName().toString();
                                        if (fn.startsWith("transcenzombie-generated-") && fn.endsWith(".jar")
                                                && !TranscenOrigins.transcenProtectedArchive(p.toUri().toString())) {
                                            System.err.println("[reinforce2] Filtered stale generated archive before mod discovery: " + fn);
                                            skipItem = true;
                                        }
                                    }
                                    if (!skipItem) {
                                        java.nio.file.Path inner = p == null ? null : substitutions.get(canonicalPath(p));
                                        if (inner != null) {
                                            Object created = transcen.reinforced.ReinforcedLayer.transcenCreateMod(modCreator, inner);
                                            if (created != null) {
                                                replaced = created;
                                                System.err.println("[reinforce2] Substituted shell archive with embedded Jar-in-Jar mod: "
                                                        + p.getFileName() + " -> " + inner.getFileName());
                                            }
                                        }
                                    }
                                }
                            } catch (Throwable failure) {
                                System.err.println("[reinforce2] Shell Jar-in-Jar substitution failed: " + failure);
                            }
                            if (!skipItem) {
                                out.add(replaced);
                            }
                        }
                        return out;
                    });
        } catch (Throwable failure) {
            System.err.println("[reinforce2] Failed to wrap ModsFolderLocator: " + failure);
            return delegate;
        }
    }

    public static Throwable serviceLifecycleFailed(Object service, Throwable failure, String stage) {
        if (failure == null) return null;
        if (service == null || !TranscenOrigins.transcenForeign(service.getClass())) return failure;
        return ForgeFailurePolicy.failed(failure, service, "modlauncher-service-" + stage);
    }

    public static Throwable mixinPluginFailed(Object plugin, Throwable failure, String stage) {
        if (failure == null) return null;
        if (plugin == null || !TranscenOrigins.transcenForeign(plugin.getClass())) return failure;
        return ForgeFailurePolicy.failed(failure, plugin, "mixin-plugin-" + stage);
    }

    public static void safeAcceptTargets(Object plugin, java.util.Set<?> myTargets, java.util.Set<?> otherTargets) throws Throwable {
        if (plugin == null) return;
        java.lang.reflect.Method target = null;
        for (Class<?> c = plugin.getClass(); c != null && target == null; c = c.getSuperclass()) {
            for (Class<?> iface : c.getInterfaces()) {
                if ("org.spongepowered.asm.mixin.extensibility.IMixinConfigPlugin".equals(iface.getName())) {
                    target = iface.getMethod("acceptTargets", java.util.Set.class, java.util.Set.class);
                    break;
                }
            }
        }
        if (target == null) target = plugin.getClass().getMethod("acceptTargets", java.util.Set.class, java.util.Set.class);
        try {
            target.invoke(plugin, myTargets, otherTargets);
        } catch (java.lang.reflect.InvocationTargetException invoked) {
            Throwable cause = invoked.getCause() != null ? invoked.getCause() : invoked;
            Throwable propagated = mixinPluginFailed(plugin, cause, "acceptTargets");
            if (propagated != null) throw propagated;
        } catch (Throwable failure) {
            Throwable propagated = mixinPluginFailed(plugin, failure, "acceptTargets");
            if (propagated != null) throw propagated;
        }
    }

    public static byte[] weave(byte[] original) {
        ClassReader reader = new ClassReader(original);
        String type = reader.getClassName().replace('/', '.');
        boolean dispatch = PLUGINS.equals(type);
        if(MODULES.equals(type))return weaveResolution(original);
        if(INPUT.equals(type))return weaveInput(original);
        if(DECORATOR.equals(type))return weaveDecorator(original);
        if(MIXIN_CONFIG.equals(type))return weaveMixinAdmission(original);
        if(PLUGIN_HANDLE.equals(type))return weavePluginHandle(original);
        if(MIXIN_PROCESSOR.equals(type))return weaveMixinProcessor(original);
        if(WINDOW_HANDLER.equals(type))return weaveWindowHandler(original);
        if(MOD_DISCOVERER.equals(type))return weaveModDiscoverer(original);
        if(SERVICES_HANDLER.equals(type))return weaveServicesHandler(original);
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
    private static byte[] weaveDecorator(byte[] original) {
        ClassReader reader = new ClassReader(original);
        ClassNode type = new ClassNode();
        reader.accept(type, ClassReader.EXPAND_FRAMES);
        for (MethodNode method : type.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode) {
                    MethodInsnNode call = (MethodInsnNode) insn;
                    if (call.owner.equals("transcen/reinforced/reinforce2/ServiceTransformPolicy")
                            && call.name.equals("serviceLifecycleFailed")) return original;
                }
            }
        }
        boolean hasService = false, hasValid = false;
        for (FieldNode field : type.fields) {
            if ("service".equals(field.name) && "Lcpw/mods/modlauncher/api/ITransformationService;".equals(field.desc)) hasService = true;
            if ("isValid".equals(field.name) && "Z".equals(field.desc)) hasValid = true;
        }
        if (!hasService || !hasValid) throw new IllegalStateException("ModLauncher service decorator field ABI changed");
        int wrapped = 0;
        for (MethodNode method : type.methods) {
            if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
            boolean isOnLoad = "onLoad".equals(method.name)
                    && "(Lcpw/mods/modlauncher/api/IEnvironment;Ljava/util/Set;)V".equals(method.desc);
            boolean isVoidStage = isOnLoad
                    || ("onInitialize".equals(method.name)
                        && "(Lcpw/mods/modlauncher/api/IEnvironment;)V".equals(method.desc))
                    || ("gatherTransformers".equals(method.name)
                        && "(Lcpw/mods/modlauncher/TransformStore;)V".equals(method.desc));
            boolean isListStage = ("runScan".equals(method.name)
                        && "(Lcpw/mods/modlauncher/Environment;)Ljava/util/List;".equals(method.desc))
                    || ("onCompleteScan".equals(method.name)
                        && "(Lcpw/mods/modlauncher/api/IModuleLayerManager;)Ljava/util/List;".equals(method.desc));
            if (!isVoidStage && !isListStage) continue;
            LabelNode begin = new LabelNode(), end = new LabelNode(), handler = new LabelNode(), rethrow = new LabelNode();
            method.instructions.insert(begin);
            InsnList after = new InsnList();
            after.add(end);
            after.add(handler);
            after.add(new FrameNode(Opcodes.F_NEW, 1, new Object[]{DECORATOR_INTERNAL}, 1, new Object[]{"java/lang/Throwable"}));
            after.add(new VarInsnNode(Opcodes.ALOAD, 0));
            after.add(new FieldInsnNode(Opcodes.GETFIELD, DECORATOR_INTERNAL, "service", "Lcpw/mods/modlauncher/api/ITransformationService;"));
            after.add(new InsnNode(Opcodes.SWAP));
            after.add(new LdcInsnNode(method.name));
            after.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "transcen/reinforced/reinforce2/ServiceTransformPolicy",
                    "serviceLifecycleFailed", "(Ljava/lang/Object;Ljava/lang/Throwable;Ljava/lang/String;)Ljava/lang/Throwable;", false));
            after.add(new InsnNode(Opcodes.DUP));
            after.add(new JumpInsnNode(Opcodes.IFNONNULL, rethrow));
            after.add(new InsnNode(Opcodes.POP));
            if (isOnLoad) {

                after.add(new VarInsnNode(Opcodes.ALOAD, 0));
                after.add(new InsnNode(Opcodes.ICONST_1));
                after.add(new FieldInsnNode(Opcodes.PUTFIELD, DECORATOR_INTERNAL, "isValid", "Z"));
            }
            if (isListStage) {
                after.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/util/Collections", "emptyList", "()Ljava/util/List;", false));
                after.add(new InsnNode(Opcodes.ARETURN));
            } else {
                after.add(new InsnNode(Opcodes.RETURN));
            }
            after.add(rethrow);
            after.add(new FrameNode(Opcodes.F_NEW, 1, new Object[]{DECORATOR_INTERNAL}, 1, new Object[]{"java/lang/Throwable"}));
            after.add(new InsnNode(Opcodes.ATHROW));
            method.instructions.add(after);
            method.tryCatchBlocks.add(new TryCatchBlockNode(begin, end, handler, "java/lang/Throwable"));
            wrapped++;
        }
        if (wrapped != 5) throw new IllegalStateException("ModLauncher service decorator lifecycle ABI changed: wrapped=" + wrapped);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        type.accept(writer);
        System.err.println("[reinforce2] ModLauncher foreign service lifecycle isolation ready");
        return writer.toByteArray();
    }

    private static byte[] weavePluginHandle(byte[] original) {
        ClassReader reader = new ClassReader(original);
        ClassNode type = new ClassNode();
        reader.accept(type, ClassReader.EXPAND_FRAMES);
        for (MethodNode method : type.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode) {
                    MethodInsnNode call = (MethodInsnNode) insn;
                    if (call.owner.equals("transcen/reinforced/reinforce2/ServiceTransformPolicy")
                            && call.name.equals("mixinPluginFailed")) return original;
                }
            }
        }
        boolean hasPlugin = false;
        for (FieldNode field : type.fields) {
            if ("plugin".equals(field.name) && "Lorg/spongepowered/asm/mixin/extensibility/IMixinConfigPlugin;".equals(field.desc)) {
                hasPlugin = true;
            }
        }
        if (!hasPlugin) throw new IllegalStateException("Mixin PluginHandle field ABI changed");
        int wrapped = 0;
        for (MethodNode method : type.methods) {
            if ((method.access & (Opcodes.ACC_STATIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_NATIVE)) != 0) continue;
            int mode = 0;
            if ("onLoad".equals(method.name) && "(Ljava/lang/String;)V".equals(method.desc)) mode = 1;
            else if ("preApply".equals(method.name) && "(Ljava/lang/String;Lorg/objectweb/asm/tree/ClassNode;Ljava/lang/String;Lorg/spongepowered/asm/mixin/transformer/MixinInfo;)V".equals(method.desc)) mode = 1;
            else if ("postApply".equals(method.name) && "(Ljava/lang/String;Lorg/objectweb/asm/tree/ClassNode;Ljava/lang/String;Lorg/spongepowered/asm/mixin/transformer/MixinInfo;)V".equals(method.desc)) mode = 1;
            else if ("getRefMapperConfig".equals(method.name) && "()Ljava/lang/String;".equals(method.desc)) mode = 2;
            else if ("getMixins".equals(method.name) && "()Ljava/util/List;".equals(method.desc)) mode = 2;
            else if ("shouldApplyMixin".equals(method.name) && "(Ljava/lang/String;Ljava/lang/String;)Z".equals(method.desc)) mode = 3;
            if (mode == 0) continue;
            LabelNode begin = new LabelNode(), end = new LabelNode(), handler = new LabelNode(), rethrow = new LabelNode();
            method.instructions.insert(begin);
            InsnList after = new InsnList();
            after.add(end);
            after.add(handler);
            after.add(new FrameNode(Opcodes.F_NEW, 1, new Object[]{PLUGIN_HANDLE_INTERNAL}, 1, new Object[]{"java/lang/Throwable"}));
            after.add(new VarInsnNode(Opcodes.ALOAD, 0));
            after.add(new FieldInsnNode(Opcodes.GETFIELD, PLUGIN_HANDLE_INTERNAL, "plugin", "Lorg/spongepowered/asm/mixin/extensibility/IMixinConfigPlugin;"));
            after.add(new InsnNode(Opcodes.SWAP));
            after.add(new LdcInsnNode(method.name));
            after.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "transcen/reinforced/reinforce2/ServiceTransformPolicy",
                    "mixinPluginFailed", "(Ljava/lang/Object;Ljava/lang/Throwable;Ljava/lang/String;)Ljava/lang/Throwable;", false));
            after.add(new InsnNode(Opcodes.DUP));
            after.add(new JumpInsnNode(Opcodes.IFNONNULL, rethrow));
            after.add(new InsnNode(Opcodes.POP));
            if (mode == 1) {
                after.add(new InsnNode(Opcodes.RETURN));
            } else if (mode == 2) {
                after.add(new InsnNode(Opcodes.ACONST_NULL));
                after.add(new InsnNode(Opcodes.ARETURN));
            } else {
                after.add(new InsnNode(Opcodes.ICONST_1));
                after.add(new InsnNode(Opcodes.IRETURN));
            }
            after.add(rethrow);
            after.add(new FrameNode(Opcodes.F_NEW, 1, new Object[]{PLUGIN_HANDLE_INTERNAL}, 1, new Object[]{"java/lang/Throwable"}));
            after.add(new InsnNode(Opcodes.ATHROW));
            method.instructions.add(after);
            method.tryCatchBlocks.add(new TryCatchBlockNode(begin, end, handler, "java/lang/Throwable"));
            wrapped++;
        }
        if (wrapped != 6) throw new IllegalStateException("Mixin PluginHandle callback ABI changed: wrapped=" + wrapped);
        ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
        type.accept(writer);
        System.err.println("[reinforce2] Mixin foreign companion plugin isolation ready");
        return writer.toByteArray();
    }

    private static byte[] weaveMixinProcessor(byte[] original) {
        ClassReader reader = new ClassReader(original);
        ClassWriter writer = new ClassWriter(reader, 0);
        boolean[] installed = {false};
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                MethodVisitor next = super.visitMethod(access, name, descriptor, signature, exceptions);
                return new MethodVisitor(Opcodes.ASM9, next) {
                    @Override public void visitMethodInsn(int opcode, String owner, String mname, String desc, boolean itf) {
                        if (opcode == Opcodes.INVOKEINTERFACE
                                && "org/spongepowered/asm/mixin/extensibility/IMixinConfigPlugin".equals(owner)
                                && "acceptTargets".equals(mname)
                                && "(Ljava/util/Set;Ljava/util/Set;)V".equals(desc)) {
                            installed[0] = true;
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                    "transcen/reinforced/reinforce2/ServiceTransformPolicy",
                                    "safeAcceptTargets",
                                    "(Ljava/lang/Object;Ljava/util/Set;Ljava/util/Set;)V", false);
                            return;
                        }
                        super.visitMethodInsn(opcode, owner, mname, desc, itf);
                    }
                };
            }
        }, 0);
        if (!installed[0]) throw new IllegalStateException("MixinProcessor acceptTargets boundary changed");
        return writer.toByteArray();
    }

    private static byte[] weaveMixinAdmission(byte[] original){
        ClassReader reader=new ClassReader(original);
        ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
        boolean[] installed={false,false};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int access,String name,String descriptor,String signature,String[] exceptions){
                MethodVisitor next=super.visitMethod(access,name,descriptor,signature,exceptions);
                if(name.equals("onSelect")&&descriptor.equals("()V")){
                    installed[1]=true;
                    return new MethodVisitor(Opcodes.ASM9,next){
                        @Override public void visitCode(){
                            super.visitCode();
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"org/spongepowered/asm/mixin/transformer/MixinConfig",
                                    "getName","()Ljava/lang/String;",false);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"org/spongepowered/asm/service/MixinService",
                                    "getService","()Lorg/spongepowered/asm/service/IMixinService;",false);
                            super.visitVarInsn(Opcodes.ALOAD,0);
                            super.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"org/spongepowered/asm/mixin/transformer/MixinConfig",
                                    "getName","()Ljava/lang/String;",false);
                            super.visitMethodInsn(Opcodes.INVOKEINTERFACE,"org/spongepowered/asm/service/IMixinService",
                                    "getResourceAsStream","(Ljava/lang/String;)Ljava/io/InputStream;",true);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/MixinAdmissionPolicy",
                                    "onConfigSelect","(Ljava/lang/Object;Ljava/lang/String;Ljava/io/InputStream;)V",false);
                        }
                    };
                }
                if(!name.equals("prepareMixins")||!descriptor.equals("(Ljava/lang/String;Ljava/util/List;ZLorg/spongepowered/asm/mixin/transformer/ext/Extensions;)V"))return next;
                installed[0]=true;
                return new MethodVisitor(Opcodes.ASM9,next){
                    @Override public void visitCode(){
                        super.visitCode();
                        super.visitVarInsn(Opcodes.ALOAD,0);
                        super.visitVarInsn(Opcodes.ALOAD,0);
                        super.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"org/spongepowered/asm/mixin/transformer/MixinConfig",
                                "getName","()Ljava/lang/String;",false);
                        super.visitVarInsn(Opcodes.ALOAD,0);
                        super.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"org/spongepowered/asm/mixin/transformer/MixinConfig",
                                "getMixinPackage","()Ljava/lang/String;",false);
                        super.visitVarInsn(Opcodes.ALOAD,2);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,"org/spongepowered/asm/service/MixinService",
                                "getService","()Lorg/spongepowered/asm/service/IMixinService;",false);
                        super.visitVarInsn(Opcodes.ALOAD,0);
                        super.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"org/spongepowered/asm/mixin/transformer/MixinConfig","getName","()Ljava/lang/String;",false);
                        super.visitMethodInsn(Opcodes.INVOKEINTERFACE,"org/spongepowered/asm/service/IMixinService","getResourceAsStream","(Ljava/lang/String;)Ljava/io/InputStream;",true);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/MixinAdmissionPolicy",
                                "authorizedMixins","(Ljava/lang/Object;Ljava/lang/String;Ljava/lang/String;Ljava/util/List;Ljava/io/InputStream;)Ljava/util/List;",false);
                        super.visitVarInsn(Opcodes.ASTORE,2);
                    }
                };
            }
        },0);
        if(!installed[0]||!installed[1])throw new IllegalStateException("Mixin configuration preparation boundary changed");
        return writer.toByteArray();
    }

    private static byte[] weaveWindowHandler(byte[] original) {
        ClassReader reader = new ClassReader(original);
        ClassWriter writer = new ClassWriter(reader, 0);
        boolean[] installed = {false};
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                MethodVisitor next = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (!"load".equals(name)) return next;
                return new MethodVisitor(Opcodes.ASM9, next) {
                    @Override public void visitMethodInsn(int opcode, String owner, String mname, String desc, boolean itf) {
                        if (opcode == Opcodes.INVOKEVIRTUAL && "java/util/ServiceLoader".equals(owner)
                                && "iterator".equals(mname) && "()Ljava/util/Iterator;".equals(desc)) {
                            installed[0] = true;
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                    "transcen/reinforced/reinforce2/ServiceTransformPolicy",
                                    "authorizedWindowProviders",
                                    "(Ljava/util/ServiceLoader;)Ljava/util/Iterator;", false);
                            return;
                        }
                        super.visitMethodInsn(opcode, owner, mname, desc, itf);
                    }
                };
            }
        }, 0);
        if (!installed[0]) throw new IllegalStateException("ImmediateWindowHandler discovery boundary changed");
        System.err.println("[reinforce2] ImmediateWindowHandler origin-filtered before provider instantiation");
        return writer.toByteArray();
    }

    private static byte[] weaveModDiscoverer(byte[] original) {
        ClassReader reader = new ClassReader(original);
        ClassWriter writer = new ClassWriter(reader, 0);
        boolean[] installed = {false};
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                MethodVisitor next = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (!"<init>".equals(name)) return next;
                return new MethodVisitor(Opcodes.ASM9, next) {
                    @Override public void visitMethodInsn(int opcode, String owner, String mname, String desc, boolean itf) {
                        if (opcode == Opcodes.INVOKESTATIC
                                && "cpw/mods/modlauncher/util/ServiceLoaderUtils".equals(owner)
                                && "streamServiceLoader".equals(mname)
                                && "(Ljava/util/function/Supplier;Ljava/util/function/Consumer;)Ljava/util/stream/Stream;".equals(desc)) {
                            installed[0] = true;
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                    "transcen/reinforced/reinforce2/ServiceTransformPolicy",
                                    "authorizedServiceLoader",
                                    "(Ljava/util/function/Supplier;Ljava/util/function/Consumer;)Ljava/util/stream/Stream;", false);
                            return;
                        }
                        super.visitMethodInsn(opcode, owner, mname, desc, itf);
                    }
                };
            }
        }, 0);
        if (!installed[0]) throw new IllegalStateException("ModDiscoverer locator boundary changed");
        System.err.println("[reinforce2] ModDiscoverer locator list origin-filtered before locator instantiation");
        return writer.toByteArray();
    }

    private static byte[] weaveServicesHandler(byte[] original) {
        ClassReader reader = new ClassReader(original);
        ClassWriter writer = new ClassWriter(reader, 0);
        boolean[] installed = {false};
        reader.accept(new ClassVisitor(Opcodes.ASM9, writer) {
            @Override public MethodVisitor visitMethod(int access, String name, String descriptor,
                    String signature, String[] exceptions) {
                MethodVisitor next = super.visitMethod(access, name, descriptor, signature, exceptions);
                if (!"discoverServices".equals(name)) return next;
                return new MethodVisitor(Opcodes.ASM9, next) {
                    @Override public void visitMethodInsn(int opcode, String owner, String mname, String desc, boolean itf) {
                        if (opcode == Opcodes.INVOKESTATIC
                                && "cpw/mods/modlauncher/util/ServiceLoaderUtils".equals(owner)
                                && "streamServiceLoader".equals(mname)
                                && "(Ljava/util/function/Supplier;Ljava/util/function/Consumer;)Ljava/util/stream/Stream;".equals(desc)) {
                            installed[0] = true;
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                    "transcen/reinforced/reinforce2/ServiceTransformPolicy",
                                    "authorizedServiceLoader",
                                    "(Ljava/util/function/Supplier;Ljava/util/function/Consumer;)Ljava/util/stream/Stream;", false);
                            return;
                        }
                        super.visitMethodInsn(opcode, owner, mname, desc, itf);
                    }
                };
            }
        }, 0);
        if (!installed[0]) throw new IllegalStateException("TransformationServicesHandler discovery boundary changed");
        System.err.println("[reinforce2] TransformationServicesHandler origin-filtered before service instantiation");
        return writer.toByteArray();
    }
}
