package transcen.reinforced.reinforce2;

import java.security.ProtectionDomain;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import transcen.reinforced.TranscenOrigins;

public final class StartupCapabilityPolicy {
    private static final Map<String,Set<String>> BLOCKED = new ConcurrentHashMap<>();
    private static final Map<String,Map<String,Set<String>>> STARTUP_HELPERS = new ConcurrentHashMap<>();
    private static final Map<String,Map<String,Set<String>>> REGISTRY_SUPPLIERS = new ConcurrentHashMap<>();
    private static final Map<String,Map<String,Set<String>>> IPC_WAITERS = new ConcurrentHashMap<>();
    private static final Map<String,Set<String>> DYNAMIC_HELPERS = new ConcurrentHashMap<>();
    private static final Set<String> HAS_DENIED_ROOT = ConcurrentHashMap.newKeySet();
    private static final String MOD = "Lnet/minecraftforge/fml/common/Mod;";
    private static final String EVENT_BUS = "Lnet/minecraftforge/eventbus/api/IEventBus;";
    private static final String MOD_CONTEXT = "Lnet/minecraftforge/fml/javafmlmod/FMLJavaModLoadingContext;";
    private static final String DEFERRED_REGISTER = "net/minecraftforge/registries/DeferredRegister";
    private static final String REGISTER_EVENT = "net/minecraftforge/registries/RegisterEvent";
    private static final String SUPPLIER_DESC = "Ljava/util/function/Supplier;";
    private static final String SUPPLIER_IFACE = "java/util/function/Supplier";
    static final String EARLY_SERVICE = "cpw/mods/modlauncher/api/ITransformationService";
    private StartupCapabilityPolicy() {}

    static final class Graph {
        private final Map<String,Set<String>> callers = new HashMap<>();
        private final Set<String> denied = new HashSet<>();
        private final Set<String> nativeDenied = new HashSet<>();
        private final Set<String> archiveClasses = new HashSet<>();
        private final Set<String> modClasses = new HashSet<>();
        private final Set<String> modEntries = new HashSet<>();
        private final Map<String,Set<String>> busCallees = new HashMap<>();
        private final Set<String> busRegisterMethods = new HashSet<>();
        private final Set<String> staticPollMethods = new HashSet<>();
        private final Set<String> registryMethods = new HashSet<>();
        private final Set<String> supplierClasses = new HashSet<>();
        private final Map<String,Set<String>> supplierGetMethods = new HashMap<>();
        private final Map<String,Set<String>> supplierHandles = new HashMap<>();
        private final Map<String,Set<String>> supplierProducers = new HashMap<>();
        private final Map<String,Set<String>> newTypes = new HashMap<>();
        private boolean hasDeniedRoot;
        private static String key(String owner,String method,String descriptor) {
            return owner+"."+method+descriptor;
        }
        private void edge(String caller,String target) {
            callers.computeIfAbsent(target, ignored -> new HashSet<>()).add(caller);
        }
        private static boolean hasModAnnotation(List<AnnotationNode> annotations) {
            if(annotations==null)return false;
            for(AnnotationNode annotation:annotations)if(MOD.equals(annotation.desc))return true;
            return false;
        }
        private static boolean isRegistrySupplierCall(MethodInsnNode call) {
            if(!"register".equals(call.name)||!call.desc.contains(SUPPLIER_DESC))return false;
            return DEFERRED_REGISTER.equals(call.owner)||REGISTER_EVENT.equals(call.owner);
        }
        void inspect(ClassNode type) {
            archiveClasses.add(type.name);
            boolean isMod=hasModAnnotation(type.visibleAnnotations)||hasModAnnotation(type.invisibleAnnotations);
            if(isMod)modClasses.add(type.name);
            boolean isSupplier=type.interfaces!=null&&type.interfaces.contains(SUPPLIER_IFACE);
            if(isSupplier)supplierClasses.add(type.name);
            for(MethodNode method:type.methods) {
                String caller=key(type.name,method.name,method.desc);
                if(isMod&&("<init>".equals(method.name)||"<clinit>".equals(method.name)))modEntries.add(caller);
                if(isSupplier&&"get".equals(method.name)&&method.desc.startsWith("()L"))
                    supplierGetMethods.computeIfAbsent(type.name,ignored->new HashSet<>()).add(method.name+method.desc);
                if((method.access&Opcodes.ACC_NATIVE)!=0){denied.add(caller);nativeDenied.add(caller);hasDeniedRoot=true;}
                if(hasStaticPollLoop(method))staticPollMethods.add(caller);
                for(AbstractInsnNode instruction:method.instructions) {
                    if(instruction instanceof MethodInsnNode) {
                        MethodInsnNode call=(MethodInsnNode)instruction;
                        String owner=call.owner;
                        boolean nonThreadRoot=owner.equals("sun/misc/Unsafe")||owner.equals("jdk/internal/misc/Unsafe")
                                ||owner.startsWith("jdk/internal/")
                                ||owner.startsWith("com/sun/jna/")
                                ||NativeGate.isRestrictedBridge(owner,call.name)
                                ||owner.equals("sun/instrument/InstrumentationImpl")
                                ||owner.equals("com/sun/tools/attach/VirtualMachine")
                                ||(owner.equals("java/lang/System")||owner.equals("java/lang/Runtime"))
                                    &&(call.name.equals("load")||call.name.equals("loadLibrary"));
                        boolean threadStart=owner.equals("java/lang/Thread")&&call.name.equals("start");
                        if(nonThreadRoot||threadStart){
                            denied.add(caller);
                            hasDeniedRoot=true;
                            if(nonThreadRoot)nativeDenied.add(caller);
                        }
                        String target=key(owner,call.name,call.desc);
                        edge(caller,target);
                        if(call.desc.contains(EVENT_BUS)||call.desc.contains(MOD_CONTEXT))
                            busCallees.computeIfAbsent(caller,ignored->new HashSet<>()).add(target);
                        if(!isMod&&DEFERRED_REGISTER.equals(owner)&&"register".equals(call.name)
                                &&("(Lnet/minecraftforge/eventbus/api/IEventBus;)V".equals(call.desc)))
                            busRegisterMethods.add(caller);
                        if(isRegistrySupplierCall(call))registryMethods.add(caller);
                        if(call.desc.endsWith(")"+SUPPLIER_DESC))
                            supplierProducers.computeIfAbsent(caller,ignored->new HashSet<>()).add(target);
                    } else if(instruction instanceof InvokeDynamicInsnNode) {
                        InvokeDynamicInsnNode indy=(InvokeDynamicInsnNode)instruction;
                        if(indy.desc!=null&&indy.desc.endsWith(")"+SUPPLIER_DESC)&&indy.bsmArgs!=null) {
                            for(Object arg:indy.bsmArgs) {
                                if(arg instanceof Handle) {
                                    Handle handle=(Handle)arg;
                                    int tag=handle.getTag();
                                    if(tag==Opcodes.H_INVOKESTATIC||tag==Opcodes.H_INVOKEVIRTUAL
                                            ||tag==Opcodes.H_INVOKESPECIAL||tag==Opcodes.H_INVOKEINTERFACE)
                                        supplierHandles.computeIfAbsent(caller,ignored->new HashSet<>())
                                                .add(key(handle.getOwner(),handle.getName(),handle.getDesc()));
                                }
                            }
                        }
                    } else if(instruction instanceof TypeInsnNode&&instruction.getOpcode()==Opcodes.NEW) {
                        newTypes.computeIfAbsent(caller,ignored->new HashSet<>()).add(((TypeInsnNode)instruction).desc);
                    }
                }
            }
        }
        private static boolean hasStaticPollLoop(MethodNode method) {
            if(method.instructions==null||method.instructions.size()==0)return false;
            Map<LabelNode,Integer> labelPos=new HashMap<>();
            int idx=0;
            for(AbstractInsnNode n=method.instructions.getFirst();n!=null;n=n.getNext(),idx++) {
                if(n instanceof LabelNode)labelPos.put((LabelNode)n,Integer.valueOf(idx));
            }
            List<Integer> getStaticPos=new ArrayList<>();
            idx=0;
            for(AbstractInsnNode n=method.instructions.getFirst();n!=null;n=n.getNext(),idx++) {
                if(n.getOpcode()==Opcodes.GETSTATIC)getStaticPos.add(Integer.valueOf(idx));
                else if(n instanceof JumpInsnNode) {
                    Integer target=labelPos.get(((JumpInsnNode)n).label);
                    if(target!=null&&target.intValue()<idx) {
                        for(int p:getStaticPos)if(p>=target.intValue()&&p<idx)return true;
                    }
                }
            }
            return false;
        }
        boolean hasDeniedRoot() {
            return hasDeniedRoot;
        }
        Map<String,Set<String>> finishIpcWaiters() {
            if(staticPollMethods.isEmpty()||nativeDenied.isEmpty())return Collections.emptyMap();
            Set<String> propagatedNative=new HashSet<>(nativeDenied);
            Deque<String> pending=new ArrayDeque<>(propagatedNative);
            while(!pending.isEmpty()) {
                Set<String> dependents=callers.get(pending.removeFirst());
                if(dependents==null)continue;
                for(String dependent:dependents) {
                    if(busRegisterMethods.contains(dependent)||modEntries.contains(dependent))continue;
                    if(propagatedNative.add(dependent))pending.addLast(dependent);
                }
            }
            propagatedNative.removeAll(busRegisterMethods);
            propagatedNative.removeAll(modEntries);
            Map<String,Set<String>> waiters=new HashMap<>();
            for(String m:staticPollMethods) {
                if(!propagatedNative.contains(m))continue;
                int dot=m.indexOf('.');
                if(dot<=0)continue;
                String owner=m.substring(0,dot);
                if(archiveClasses.contains(owner))
                    waiters.computeIfAbsent(owner,ignored->new HashSet<>()).add(m.substring(dot+1));
            }
            if(waiters.isEmpty())return Collections.emptyMap();
            Map<String,Set<String>> frozen=new HashMap<>();
            for(Map.Entry<String,Set<String>> e:waiters.entrySet())
                frozen.put(e.getKey(),Collections.unmodifiableSet(e.getValue()));
            return Collections.unmodifiableMap(frozen);
        }
        Set<String> finish() {
            Deque<String> pending=new ArrayDeque<>(denied);
            while(!pending.isEmpty()) {
                Set<String> dependents=callers.get(pending.removeFirst());
                if(dependents==null)continue;
                for(String dependent:dependents) {
                    if(busRegisterMethods.contains(dependent)||modEntries.contains(dependent))continue;
                    if(denied.add(dependent))pending.addLast(dependent);
                }
            }
            denied.removeAll(busRegisterMethods);
            denied.removeAll(modEntries);
            return Collections.unmodifiableSet(new HashSet<>(denied));
        }
        Map<String,Set<String>> finishStartupHelpers() {
            if((modEntries.isEmpty()||busCallees.isEmpty())&&busRegisterMethods.isEmpty())return Collections.emptyMap();
            Map<String,Set<String>> helpers=new HashMap<>();
            for(String methodKey:busRegisterMethods) {
                int dot=methodKey.indexOf('.');
                if(dot<=0)continue;
                String owner=methodKey.substring(0,dot);
                if(archiveClasses.contains(owner)&&!modClasses.contains(owner))
                    helpers.computeIfAbsent(owner,ignored->new HashSet<>()).add(methodKey.substring(dot+1));
            }
            Set<String> visited=new HashSet<>(modEntries);
            Deque<Object[]> queue=new ArrayDeque<>();
            for(String root:modEntries)queue.addLast(new Object[]{root,Integer.valueOf(0)});
            while(!queue.isEmpty()) {
                Object[] item=queue.removeFirst();
                String current=(String)item[0];
                int depth=((Integer)item[1]).intValue();
                if(depth>=6)continue;
                Set<String> nexts=busCallees.get(current);
                if(nexts==null)continue;
                for(String callee:nexts) {
                    int dot=callee.indexOf('.');
                    if(dot<=0)continue;
                    String owner=callee.substring(0,dot);
                    if(!archiveClasses.contains(owner))continue;
                    if(!modClasses.contains(owner))
                        helpers.computeIfAbsent(owner,ignored->new HashSet<>()).add(callee.substring(dot+1));
                    if(visited.add(callee))queue.addLast(new Object[]{callee,Integer.valueOf(depth+1)});
                }
            }
            if(helpers.isEmpty())return Collections.emptyMap();
            Map<String,Set<String>> frozen=new HashMap<>();
            for(Map.Entry<String,Set<String>> entry:helpers.entrySet()) {
                Set<String> methods=new HashSet<>(entry.getValue());
                methods.add("<clinit>()V");
                frozen.put(entry.getKey(),Collections.unmodifiableSet(methods));
            }
            return Collections.unmodifiableMap(frozen);
        }
        Map<String,Set<String>> finishRegistrySuppliers() {
            if(registryMethods.isEmpty())return Collections.emptyMap();
            Map<String,Set<String>> suppliers=new HashMap<>();
            Set<String> visited=new HashSet<>(registryMethods);
            Deque<Object[]> queue=new ArrayDeque<>();
            for(String root:registryMethods)queue.addLast(new Object[]{root,Integer.valueOf(0)});
            while(!queue.isEmpty()) {
                Object[] item=queue.removeFirst();
                String current=(String)item[0];
                int depth=((Integer)item[1]).intValue();
                Set<String> handles=supplierHandles.get(current);
                if(handles!=null) {
                    for(String handle:handles) {
                        int dot=handle.indexOf('.');
                        if(dot<=0)continue;
                        String owner=handle.substring(0,dot);
                        if(!archiveClasses.contains(owner))continue;
                        suppliers.computeIfAbsent(owner,ignored->new HashSet<>()).add(handle.substring(dot+1));
                    }
                }
                Set<String> allocs=newTypes.get(current);
                if(allocs!=null) {
                    for(String cls:allocs) {
                        if(!supplierClasses.contains(cls))continue;
                        Set<String> gets=supplierGetMethods.get(cls);
                        if(gets!=null)suppliers.computeIfAbsent(cls,ignored->new HashSet<>()).addAll(gets);
                    }
                }
                if(depth>=4)continue;
                Set<String> nexts=supplierProducers.get(current);
                if(nexts==null)continue;
                for(String callee:nexts) {
                    int dot=callee.indexOf('.');
                    if(dot<=0)continue;
                    String owner=callee.substring(0,dot);
                    if(!archiveClasses.contains(owner))continue;
                    if(visited.add(callee))queue.addLast(new Object[]{callee,Integer.valueOf(depth+1)});
                }
            }
            if(suppliers.isEmpty())return Collections.emptyMap();
            Map<String,Set<String>> frozen=new HashMap<>();
            for(Map.Entry<String,Set<String>> entry:suppliers.entrySet())
                frozen.put(entry.getKey(),Collections.unmodifiableSet(entry.getValue()));
            return Collections.unmodifiableMap(frozen);
        }
    }

    public static void registerDynamicHelper(java.nio.file.Path source, String internalName) {
        if (source == null || internalName == null || internalName.isEmpty()) return;
        DYNAMIC_HELPERS.computeIfAbsent(source.toString(), ignored -> ConcurrentHashMap.newKeySet()).add(internalName);
    }

    static void register(String source,Graph graph) {

        if(graph.hasDeniedRoot())HAS_DENIED_ROOT.add(source);
        BLOCKED.putIfAbsent(source,graph.finish());
        Map<String,Set<String>> helpers=graph.finishStartupHelpers();
        if(!helpers.isEmpty())STARTUP_HELPERS.putIfAbsent(source,helpers);
        Map<String,Set<String>> suppliers=graph.finishRegistrySuppliers();
        if(!suppliers.isEmpty())REGISTRY_SUPPLIERS.putIfAbsent(source,suppliers);
        Map<String,Set<String>> waiters=graph.finishIpcWaiters();
        if(!waiters.isEmpty())IPC_WAITERS.putIfAbsent(source,waiters);
    }

    private static byte[] guardIpcWaiters(byte[] original,Set<String> methods,ClassLoader loader) {
        ClassReader reader=new ClassReader(original);
        String owner=reader.getClassName();
        ClassNode node=new ClassNode();
        reader.accept(node,ClassReader.EXPAND_FRAMES);
        Set<String> changed=new HashSet<>();
        for(MethodNode m:node.methods) {
            String key=m.name+m.desc;
            if(!methods.contains(key)||(m.access&(Opcodes.ACC_NATIVE|Opcodes.ACC_ABSTRACT))!=0||m.instructions.size()==0)continue;
            InsnList prefix=new InsnList();
            LabelNode resume=new LabelNode();
            prefix.add(new LdcInsnNode(Type.getObjectType(owner)));
            prefix.add(new LdcInsnNode(owner+"."+key));
            prefix.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/NativeGate","skipVerifiedStep","(Ljava/lang/Class;Ljava/lang/String;)Z",false));
            prefix.add(new JumpInsnNode(Opcodes.IFEQ,resume));
            Type ret=Type.getReturnType(m.desc);
            switch(ret.getSort()) {
                case Type.VOID: prefix.add(new InsnNode(Opcodes.RETURN)); break;
                case Type.LONG: prefix.add(new InsnNode(Opcodes.LCONST_0)); prefix.add(new InsnNode(Opcodes.LRETURN)); break;
                case Type.FLOAT: prefix.add(new InsnNode(Opcodes.FCONST_0)); prefix.add(new InsnNode(Opcodes.FRETURN)); break;
                case Type.DOUBLE: prefix.add(new InsnNode(Opcodes.DCONST_0)); prefix.add(new InsnNode(Opcodes.DRETURN)); break;
                case Type.OBJECT:
                case Type.ARRAY: prefix.add(new InsnNode(Opcodes.ACONST_NULL)); prefix.add(new InsnNode(Opcodes.ARETURN)); break;
                default: prefix.add(new InsnNode(Opcodes.ICONST_0)); prefix.add(new InsnNode(Opcodes.IRETURN)); break;
            }
            prefix.add(resume);
            m.instructions.insert(prefix);
            changed.add(key);
        }
        if(changed.isEmpty())return original;
        transcen.reinforced.TranscenReceiverFrames.rebuild(loader,reader,node,changed);
        ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }

    public static byte[] weave(byte[] original,ProtectionDomain domain) {
        return weave(original,domain,Thread.currentThread().getContextClassLoader());
    }

    public static byte[] weave(byte[] original,ProtectionDomain domain,ClassLoader loader) {
        ClassReader reader=new ClassReader(original);boolean[] entry={false},subscriber={false};
        boolean earlyService=Arrays.asList(reader.getInterfaces()).contains(EARLY_SERVICE);
        reader.accept(new ClassVisitor(Opcodes.ASM9){
            @Override public AnnotationVisitor visitAnnotation(String descriptor,boolean visible){
                if(MOD.equals(descriptor))entry[0]=true;
                if("Lnet/minecraftforge/fml/common/Mod$EventBusSubscriber;".equals(descriptor))subscriber[0]=true;
                return null;
            }
        },ClassReader.SKIP_CODE|ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        java.nio.file.Path source=TranscenOrigins.transcenDomainArchive(domain);if(source==null)return original;
        Map<String,Set<String>> waiterMap=IPC_WAITERS.get(source.toString());
        Set<String> waiters=waiterMap!=null?waiterMap.get(reader.getClassName()):null;
        boolean needWaiters=waiters!=null&&!waiters.isEmpty()&&!TranscenOrigins.transcenProtectedArchive(source.toString());
        Set<String> delegated=null;
        Set<String> suppliers=null;
        Map<String,Set<String>> supplierMap=REGISTRY_SUPPLIERS.get(source.toString());
        if(supplierMap!=null)suppliers=supplierMap.get(reader.getClassName());
        boolean dynamicHelper=false;
        if(!entry[0]&&!subscriber[0]&&!earlyService){
            Map<String,Set<String>> helpers=STARTUP_HELPERS.get(source.toString());
            if(helpers!=null)delegated=helpers.get(reader.getClassName());
            Set<String> dyn=DYNAMIC_HELPERS.get(source.toString());
            dynamicHelper=dyn!=null&&dyn.contains(reader.getClassName());
            if(!needWaiters&&!dynamicHelper&&(delegated==null||delegated.isEmpty())&&(suppliers==null||suppliers.isEmpty()))return original;
        }
        boolean stepEligible=(entry[0]||subscriber[0]||earlyService||dynamicHelper||(delegated!=null&&!delegated.isEmpty())||(suppliers!=null&&!suppliers.isEmpty()))
                &&!TranscenOrigins.transcenProtectedArchive(source.toString());
        Set<String> denied=BLOCKED.get(source.toString());
        boolean hasRoot=HAS_DENIED_ROOT.contains(source.toString());
        if(denied==null||denied.isEmpty()){
            if(!needWaiters&&!hasRoot&&!earlyService&&!dynamicHelper&&!NativeGate.isRestrictedOrRejected(source))return original;

            denied=Collections.emptySet();
        }

        try(java.net.URLClassLoader metadata=new java.net.URLClassLoader(new java.net.URL[]{source.toUri().toURL()},loader)){
            byte[] working=needWaiters?guardIpcWaiters(original,waiters,metadata):original;
            if(!stepEligible)return working;
            byte[] continued=(entry[0]||dynamicHelper||(suppliers!=null&&!suppliers.isEmpty()))
                    ?NativeStartupContinuation.weave(working,denied,entry[0]||dynamicHelper,suppliers,metadata)
                    :working;
            if(!entry[0]&&!subscriber[0]&&!earlyService&&!dynamicHelper&&(delegated==null||delegated.isEmpty()))return continued;
            return NativeStepRewrite.weave(continued,denied,entry[0]||dynamicHelper,delegated,metadata);
        }catch(java.io.IOException failure){
            throw new IllegalStateException("Startup frame metadata source unavailable: "+source,failure);
        }
    }
}
