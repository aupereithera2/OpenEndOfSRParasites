package transcen.reinforced;
import java.io.*;
import java.lang.invoke.MethodHandles;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;

final class TranscenOwnRepair {
    private static volatile Map<String,byte[]> TRANSCEN_BASELINES;
    private static final Set<String> TRANSCEN_INFRASTRUCTURE=new HashSet<String>(Arrays.asList(
            "net/minecraft/world/level/entity/LevelEntityGetterAdapter",
            "net/minecraft/network/syncher/SynchedEntityData",
            "net/minecraft/world/level/entity/EntityLookup",
            "net/minecraft/server/level/PlayerMap",
            "net/minecraft/server/level/ChunkMap",
            "net/minecraft/server/level/ServerLevel",
            "net/minecraft/client/multiplayer/ClientLevel",
            "net/minecraft/world/level/EntityGetter",
            "net/minecraft/world/level/Level",
            "net/minecraft/world/level/entity/EntityTickList",
            "net/minecraft/client/gui/screens/Screen"));

    private static synchronized void installBaseline(byte[] archive) throws IOException {
        if (TRANSCEN_BASELINES != null) throw new IllegalStateException("Own code baseline already installed");
        Map<String,byte[]> classes = new HashMap<String,byte[]>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            byte[] buffer = new byte[8192];
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null;) {
                if (entry.isDirectory() || !entry.getName().endsWith(".class")) continue;
                ByteArrayOutputStream output = new ByteArrayOutputStream();
                for (int count; (count = zip.read(buffer)) != -1;) output.write(buffer, 0, count);
                if (classes.put(entry.getName(), output.toByteArray()) != null)
                    throw new IOException("Duplicate own baseline class " + entry.getName());
            }
        }
        if (!classes.containsKey("com/example/transcenmod/entity/TranscenZombie.class")
                || !classes.containsKey("transcen/nativeagent/AllReturnTransformer.class"))
            throw new IOException("Own code baseline is incomplete");
        TRANSCEN_BASELINES = Collections.unmodifiableMap(classes);
        System.err.println("[transcen-main] Own code baseline ready, classes=" + classes.size());
    }
    private static final Map<Object,TranscenDefinition> TRANSCEN_DEFINITIONS=new TranscenIdentityMap<Object,TranscenDefinition>();
    private static final Map<Object,Set<String>> TRANSCEN_ATTESTED=new TranscenIdentityMap<Object,Set<String>>();
    private static final Map<Object,Set<String>> TRANSCEN_OWN_WRAPPERS=new TranscenIdentityMap<Object,Set<String>>();
    private static final Map<Object,Map<String,java.lang.ref.WeakReference<java.security.ProtectionDomain>>> TRANSCEN_SOURCE_DEFINITIONS=
            new TranscenIdentityMap<Object,Map<String,java.lang.ref.WeakReference<java.security.ProtectionDomain>>>();
    private static final Object TRANSCEN_BOOTSTRAP=new Object();
    private static final Map<Object,Map<String,byte[]>> TRANSCEN_FRAMEWORK=new TranscenIdentityMap<Object,Map<String,byte[]>>();
    private static final Set<Class<?>> TRANSCEN_GENERATORS=transcenGenerators();
    private static volatile ClassValue<Set<String>> transcenDelegates=transcenDelegateCache();
    private static final Class<?> TRANSCEN_LAMBDA_FACTORY=transcenVmClass("java.lang.invoke.InnerClassLambdaMetafactory");
    private static final Class<?> TRANSCEN_REFLECTION_LOADER=transcenVmClass("jdk.internal.reflect.DelegatingClassLoader");
    private static final Class<?> TRANSCEN_REFLECTION_GENERATOR=transcenVmClass("jdk.internal.reflect.MethodAccessorGenerator");

    static void transcenRestoreRuntime(){
        Class<?>[] types={MethodHandles.Lookup.class,transcenVmClass("java.lang.System$2"),
                transcenVmClass("jdk.internal.loader.NativeLibraries$NativeLibraryImpl"),
                transcenVmClass("sun.misc.Unsafe"),transcenVmClass("jdk.internal.misc.Unsafe")};
        byte[][] images=new byte[types.length][];
        for(int index=0;index<types.length;index++){
            Class<?> type=types[index];
            if(type==null||type.getClassLoader()!=null||!TranscenOrigins.transcenJdk(type))
                throw new IllegalStateException("Bootstrap linkage class unavailable");
            images[index]=TranscenOrigins.transcenBaseline(type);
            if(images[index]==null)throw new IllegalStateException("JDK baseline unavailable: "+type.getName());
            if(type.getName().equals("sun.misc.Unsafe")||type.getName().equals("jdk.internal.misc.Unsafe"))
                images[index]=transcen.reinforced.reinforce2.UnsafeEntryPolicy.weave(images[index]);
        }
        if(!ReinforcedLayer.transcenNativeRestoreRuntime(types,images))
            throw new IllegalStateException("Could not restore bootstrap linkage");
    }
    private static Class<?> transcenVmClass(String name){
        try{return Class.forName(name,false,null);}
        catch(ClassNotFoundException unavailable){return null;}
    }
    private static Set<Class<?>> transcenGenerators(){Set<Class<?>> types=Collections.newSetFromMap(new IdentityHashMap<Class<?>,Boolean>());for(String name:new String[]{"java.lang.invoke.InvokerBytecodeGenerator","jdk.internal.reflect.MethodAccessorGenerator","java.lang.reflect.Proxy$ProxyBuilder"})try{types.add(Class.forName(name,false,null));}catch(ClassNotFoundException unused){}return types;}
    private static boolean transcenVm(Class<?>[] stack){for(Class<?> type:stack)if(TRANSCEN_GENERATORS.contains(type))return true;return false;}
    static boolean transcenLambdaGenerated(){
        return transcenLambdaGenerated(TranscenOrigins.transcenDefinitionStack());
    }
    private static boolean transcenLambdaGenerated(Class<?>[] stack){
        for(Class<?> frame:stack)
            if(frame==TRANSCEN_LAMBDA_FACTORY)return true;
        return false;
    }
    static boolean transcenGeneratedRuntime(Class<?> host){
        if(host==null)return false;
        Class<?>[] stack=TranscenOrigins.transcenDefinitionStack();
        if(transcenVm(stack))return true;
        if(TranscenOrigins.transcenJdk(host))
            for(Class<?> frame:stack)if(frame==TRANSCEN_LAMBDA_FACTORY)return true;
        if(host.getClassLoader()!=null||!ReinforcedLayer.transcenNativeOwn(host))return false;
        for(Class<?> frame:stack)if(frame==host&&frame!=TranscenOwnRepair.class)return true;
        return false;
    }

    static byte[] transcenKeepLambdaDelegate(byte[] original,byte[] transformed){
        ClassReader before=new ClassReader(original);
        ClassReader after=new ClassReader(transformed);
        int poolStart=10;
        if(after.header<before.header||after.getItemCount()<before.getItemCount())
            throw new IllegalStateException("Lambda constant pool no longer retains its input indices");
        for(int index=poolStart;index<before.header;index++)
            if(original[index]!=transformed[index])
                throw new IllegalStateException("Lambda constant pool no longer retains its input indices");

        List<Integer> memberRefs=new ArrayList<Integer>();
        for(int entry=1;entry<before.getItemCount();entry++){
            int item=before.getItem(entry);
            if(item==0)continue;
            int tag=original[item-1]&255;
            if(tag==10||tag==11)memberRefs.add(item-1);
        }
        if(memberRefs.isEmpty())return transformed;
        int count=after.getItemCount()+memberRefs.size();
        if(count>65535)throw new IllegalStateException("Lambda member references exceed the constant pool limit");

        byte[] result=new byte[transformed.length+5*memberRefs.size()];
        System.arraycopy(transformed,0,result,0,after.header);
        result[8]=(byte)(count>>>8);
        result[9]=(byte)count;
        int offset=after.header;
        for(int entry:memberRefs){
            System.arraycopy(original,entry,result,offset,5);
            offset+=5;
        }
        System.arraycopy(transformed,after.header,result,offset,transformed.length-after.header);
        return result;
    }
    static boolean transcenDefinition(ClassLoader loader,byte[] bytes){
        ClassReader reader=new ClassReader(bytes);
        String name=reader.getClassName();
        String parent=reader.getSuperName();
        if(transcenReflectionDefinition(loader,reader,bytes))return true;
        if(transcenEventBusWrapperDefinition(loader,reader,bytes))return false;
        if("java/lang/reflect/Proxy".equals(parent)&&transcenVm(TranscenOrigins.transcenDefinitionStack()))
            transcenRecordFramework(loader,name,bytes);
        if(loader==null)return false;
        Map<String,byte[]> baselines=TRANSCEN_BASELINES;
        if(baselines==null)return false;
        byte[] baseline=baselines.get(name+".class");
        if(baseline==null||!Arrays.equals(bytes,baseline))return false;
        synchronized(TRANSCEN_ATTESTED){
            Set<String> names=TRANSCEN_ATTESTED.get(loader);
            if(names==null){names=new HashSet<String>();TRANSCEN_ATTESTED.put(loader,names);}
            names.add(name.replace('/','.'));
        }
        return false;
    }
    static boolean transcenKnownOwnImage(ClassLoader loader,byte[] bytes){
        if(TRANSCEN_BASELINES==null)return false;
        String name=new ClassReader(bytes).getClassName();
        byte[] baseline=TRANSCEN_BASELINES.get(name+".class");
        if(baseline==null)return false;
        if(Arrays.equals(bytes,baseline))return true;
        synchronized(TRANSCEN_SOURCE_DEFINITIONS){
            Map<String,java.lang.ref.WeakReference<java.security.ProtectionDomain>> definitions=
                    TRANSCEN_SOURCE_DEFINITIONS.get(loader);
            java.lang.ref.WeakReference<java.security.ProtectionDomain> source=definitions==null?null:
                    definitions.get(name+".class");
            if(source!=null&&source.get()!=null)return true;
        }
        synchronized(TRANSCEN_ATTESTED){
            Set<String> names=TRANSCEN_ATTESTED.get(loader);
            return names!=null&&names.contains(name.replace('/','.'));
        }
    }
    static boolean transcenReflectionDefinition(ClassLoader loader,ClassReader reader,byte[] bytes){
        if(!transcenReflectionLoader(loader)||!isReflectionAccessor(reader.getSuperName()))return false;
        for(Class<?> frame:TranscenOrigins.transcenDefinitionStack()){
            if(frame==TRANSCEN_REFLECTION_GENERATOR){
                transcenRecordFramework(loader,reader.getClassName(),bytes);

                return true;
            }
        }
        return false;
    }
    private static boolean transcenReflectionLoader(ClassLoader loader){
        return loader!=null&&loader.getClass()==TRANSCEN_REFLECTION_LOADER;
    }
    private static boolean isReflectionAccessor(String parent){
        return "jdk/internal/reflect/MethodAccessorImpl".equals(parent)
                ||"jdk/internal/reflect/ConstructorAccessorImpl".equals(parent)
                ||"jdk/internal/reflect/SerializationConstructorAccessorImpl".equals(parent);
    }
    private static boolean transcenEventBusWrapperDefinition(ClassLoader loader,ClassReader reader,byte[] bytes){
        if(loader==null||!"java/lang/Object".equals(reader.getSuperName()))return false;
        String name=reader.getClassName();
        int slash=name.lastIndexOf('/');
        String simple=slash>=0?name.substring(slash+1):name;
        if(!simple.startsWith("__"))return false;
        boolean listenerIface=false;
        for(String iface:reader.getInterfaces()){
            if("net/minecraftforge/eventbus/api/IEventListener".equals(iface)){listenerIface=true;break;}
        }
        if(!listenerIface)return false;
        boolean fromTrustedBus=false;
        for(Class<?> frame:TranscenOrigins.transcenDefinitionStack()){
            String fn=frame.getName();
            if(("net.minecraftforge.eventbus.ASMEventHandler".equals(fn)
                    ||"net.minecraftforge.eventbus.ClassLoaderFactory".equals(fn))
                    &&TranscenOrigins.transcenTrustedService(frame)){
                fromTrustedBus=true;
                break;
            }
        }
        if(!fromTrustedBus)return false;
        final String[] target={null};
        final boolean[] ambiguous={false};
        reader.accept(new ClassVisitor(Opcodes.ASM9){
            @Override public MethodVisitor visitMethod(int access,String mname,String desc,String sig,String[] ex){
                if(!"invoke".equals(mname)||!"(Lnet/minecraftforge/eventbus/api/Event;)V".equals(desc))return null;
                return new MethodVisitor(Opcodes.ASM9){
                    @Override public void visitMethodInsn(int opcode,String owner,String m,String d,boolean itf){
                        if(owner==null||owner.equals(name)||owner.startsWith("java/")
                                ||owner.startsWith("net/minecraftforge/eventbus/"))return;
                        if(target[0]==null)target[0]=owner;
                        else if(!target[0].equals(owner))ambiguous[0]=true;
                    }
                };
            }
        },ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        if(ambiguous[0]||target[0]==null)return false;
        String owner=target[0];
        Map<String,byte[]> baselines=TRANSCEN_BASELINES;
        boolean ownTarget=(baselines!=null&&baselines.containsKey(owner+".class"))
                ||TranscenOrigins.transcenOwnName(loader,owner);
        boolean forgeTarget=!ownTarget&&(owner.startsWith("net/minecraftforge/")||owner.startsWith("net/minecraft/"));
        if(!ownTarget&&!forgeTarget)return false;
        transcenRecordFramework(loader,name,bytes);
        if(ownTarget){
            synchronized(TRANSCEN_OWN_WRAPPERS){
                Set<String> names=TRANSCEN_OWN_WRAPPERS.get(loader);
                if(names==null){names=new HashSet<String>();TRANSCEN_OWN_WRAPPERS.put(loader,names);}
                names.add(name.replace('/','.'));
            }
        }
        return true;
    }
    static boolean transcenOwnWrapper(Class<?> type){
        if(type==null||type.getClassLoader()==null)return false;
        synchronized(TRANSCEN_OWN_WRAPPERS){
            Set<String> names=TRANSCEN_OWN_WRAPPERS.get(type.getClassLoader());
            return names!=null&&names.contains(type.getName());
        }
    }
    private static void transcenRecordFramework(ClassLoader loader,String name,byte[] bytes){
        Object key=loader==null?TRANSCEN_BOOTSTRAP:loader;
        synchronized(TRANSCEN_FRAMEWORK){
            Map<String,byte[]> images=TRANSCEN_FRAMEWORK.get(key);
            if(images==null){images=new HashMap<String,byte[]>();TRANSCEN_FRAMEWORK.put(key,images);}
            images.put(name.replace('/','.'),bytes.clone());
        }
    }
    static byte[] transcenReflectionBaseline(Class<?> type){
        if(!transcenReflectionLoader(type.getClassLoader()))return null;
        byte[] image=transcenFrameworkBytes(type);
        return image==null?null:image.clone();
    }
    static byte[] transcenFrameworkBytes(Class<?> type){synchronized(TRANSCEN_FRAMEWORK){Map<String,byte[]> images=TRANSCEN_FRAMEWORK.get(type.getClassLoader()==null?TRANSCEN_BOOTSTRAP:type.getClassLoader());return images==null?null:images.get(type.getName());}}
    static boolean transcenFramework(Class<?> type){return transcenFrameworkBytes(type)!=null;}
    static boolean transcenAttested(Class<?> type){synchronized(TRANSCEN_ATTESTED){Set<String> names=TRANSCEN_ATTESTED.get(type.getClassLoader());return names!=null&&names.contains(type.getName());}}
    static byte[] transcenAgentDefinition(ClassLoader loader,byte[] bytes){if(!TranscenOrigins.transcenAgentLoader(loader))return bytes;byte[] baseline=TRANSCEN_BASELINES.get(new ClassReader(bytes).getClassName()+".class");return baseline==null?bytes:baseline;}
    private static final class TranscenDefinition{final Class<?> host;final byte[] bytes;final Class<?>[] stack;TranscenDefinition(Class<?> host,byte[] bytes,Class<?>[] stack){this.host=host;this.bytes=bytes.clone();this.stack=stack;}}
    static void transcenCaptureHidden(Class<?> type,Class<?> host,byte[] bytes){

        if(!ReinforcedLayer.transcenNativeCapturing())return;
        Class<?>[] stack=TranscenOrigins.transcenDefinitionStack();
        if(!transcenVm(stack)&&(!type.isSynthetic()||!transcenLambdaGenerated(stack)))return;
        TRANSCEN_DEFINITIONS.put(type,new TranscenDefinition(host,bytes,stack));TranscenOrigins.transcenRefresh(type);
    }
    static boolean transcenOwnedHidden(Class<?> type){TranscenDefinition definition=TRANSCEN_DEFINITIONS.get(type);return definition!=null&&TRANSCEN_BASELINES.containsKey(definition.host.getName().replace('.','/')+".class")&&TranscenOrigins.transcenOwn(definition.host)&&TranscenOrigins.transcenDefinitionOwner(definition.stack)&&transcenLambda(definition);}
    static boolean transcenTrustedHidden(Class<?> type){TranscenDefinition definition=TRANSCEN_DEFINITIONS.get(type);return definition!=null&&(transcenVm(definition.stack)||TranscenOrigins.transcenDefinitionHost(definition.stack,definition.host)&&transcenLambda(definition));}

    private static final ClassValue<Boolean> TRANSCEN_NATIVE_LAMBDAS=new ClassValue<Boolean>(){
        protected Boolean computeValue(Class<?> type){
            if(!type.isHidden()||!type.isSynthetic()||type.getSuperclass()!=Object.class)return false;
            Class<?> host=type.getNestHost();
            if(host==type||host.isHidden()||host.getModule()!=type.getModule()
                    ||host.getClassLoader()!=type.getClassLoader()
                    ||!TranscenOrigins.transcenTrustedService(host))return false;
            byte[] baseline=TranscenOrigins.transcenNativeOperationBaseline(host);
            if(baseline==null)return false;
            byte[] image=ReinforcedLayer.transcenNativeInspectClass(type);
            if(image==null)throw new IllegalStateException("Live lambda inspection unavailable: "+type.getName());
            boolean valid=transcenLambda(new TranscenDefinition(host,image,new Class<?>[0]),true);
            System.err.println("[reinforce2] Live native-context lambda verified="+valid+" class="+type.getName()+" host="+host.getName());
            return valid;
        }
    };
    static boolean transcenNativeOperationLambda(Class<?> type){return TRANSCEN_NATIVE_LAMBDAS.get(type);}
    static void transcenResetDelegates(){transcenDelegates=transcenDelegateCache();}
    private static ClassValue<Set<String>> transcenDelegateCache(){
        return new ClassValue<Set<String>>(){
            protected Set<String> computeValue(Class<?> type){
                byte[] host=TRANSCEN_BASELINES.get(type.getName().replace('.','/')+".class");
                if(host==null)host=TranscenOrigins.transcenNativeOperationBaseline(type);
                if(host==null)return Collections.emptySet();
                final Set<String> delegates=new HashSet<String>();
                new ClassReader(host).accept(new ClassVisitor(Opcodes.ASM9){
                    public MethodVisitor visitMethod(int a,String n,String d,String s,String[] e){
                        return new MethodVisitor(Opcodes.ASM9){
                            public void visitInvokeDynamicInsn(String n,String d,Handle factory,Object... args){
                                for(Object arg:args)if(arg instanceof Handle){
                                    Handle handle=(Handle)arg;
                                    delegates.add(handle.getOwner()+'.'+handle.getName()+handle.getDesc());
                                }
                            }
                        };
                    }
                },ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
                return Collections.unmodifiableSet(delegates);
            }
        };
    }
    private static boolean transcenLambda(TranscenDefinition definition){
        return transcenLambda(definition,false);
    }
    private static boolean transcenLambda(TranscenDefinition definition,final boolean diagnostic){
        final Set<String> delegates=transcenDelegates.get(definition.host);
        final boolean forgeList=definition.host.getName().equals(TranscenCommandViews.FORGE_LIST);
        if(delegates.isEmpty())return false;final boolean[] valid={true};final int[] functions={0};
        if(diagnostic)System.err.println("[reinforce2] Lambda inspection delegates="+delegates);
        new ClassReader(definition.bytes).accept(new ClassVisitor(Opcodes.ASM9){String owner;
            public void visit(int v,int a,String n,String s,String p,String[] i){owner=n;if(diagnostic)System.err.println("[reinforce2] Lambda inspection owner="+n+" access="+a);if(!"java/lang/Object".equals(p)||(a&Opcodes.ACC_SYNTHETIC)==0)valid[0]=false;}
            public FieldVisitor visitField(int a,String n,String d,String s,Object v){if((a&Opcodes.ACC_FINAL)==0||(a&Opcodes.ACC_STATIC)!=0)valid[0]=false;return null;}
            public MethodVisitor visitMethod(int a,String n,String d,String s,String[] e){final boolean constructor=n.equals("<init>");if(n.equals("<clinit>")||(a&(Opcodes.ACC_NATIVE|Opcodes.ACC_ABSTRACT))!=0)valid[0]=false;if(!constructor)functions[0]++;
                return new MethodVisitor(Opcodes.ASM9){int calls;boolean forgeCount,unboxed;
                    public void visitFieldInsn(int opcode,String target,String name,String desc){if(!target.equals(owner)||opcode!=Opcodes.GETFIELD&&!(constructor&&opcode==Opcodes.PUTFIELD)){valid[0]=false;if(diagnostic)System.err.println("[reinforce2] Lambda inspection rejected field="+target+'.'+name+" opcode="+opcode);}}
                    public void visitMethodInsn(int opcode,String target,String name,String desc,boolean itf){if(constructor&&opcode==Opcodes.INVOKESPECIAL&&target.equals("java/lang/Object")&&name.equals("<init>"))return;
                        if(delegates.contains(target+'.'+name+desc)){
                            calls++;
                            forgeCount=forgeList&&n.equals("applyAsInt")&&d.equals("(Ljava/lang/Object;)I")
                                    &&opcode==Opcodes.INVOKEVIRTUAL&&target.equals("org/apache/commons/lang3/tuple/Pair")
                                    &&name.equals("getRight")&&desc.equals("()Ljava/lang/Object;");
                            return;
                        }
                        if(forgeCount&&!unboxed&&target.equals("java/lang/Number")&&opcode==Opcodes.INVOKEVIRTUAL
                                &&name.equals("intValue")&&desc.equals("()I")&&calls==1){
                            unboxed=true;
                            return;
                        }
                        boolean box=Arrays.asList("java/lang/Boolean","java/lang/Byte","java/lang/Character","java/lang/Short","java/lang/Integer","java/lang/Long","java/lang/Float","java/lang/Double").contains(target)&&(name.equals("valueOf")||name.endsWith("Value"));if(!box){valid[0]=false;if(diagnostic)System.err.println("[reinforce2] Lambda inspection rejected method="+target+'.'+name+desc);}
                    }
                    public void visitInsn(int opcode){if(opcode!=Opcodes.NOP&&opcode!=Opcodes.DUP&&opcode!=Opcodes.RETURN&&opcode!=Opcodes.ARETURN&&opcode!=Opcodes.IRETURN&&opcode!=Opcodes.FRETURN&&opcode!=Opcodes.LRETURN&&opcode!=Opcodes.DRETURN&&(opcode<Opcodes.I2L||opcode>Opcodes.I2S))valid[0]=false;}
                    public void visitTypeInsn(int opcode,String target){if(opcode==Opcodes.CHECKCAST)return;if(opcode==Opcodes.NEW)for(String delegate:delegates)if(delegate.startsWith(target+".<init>"))return;valid[0]=false;}
                    public void visitJumpInsn(int o,Label l){valid[0]=false;}public void visitTableSwitchInsn(int a,int b,Label d,Label... l){valid[0]=false;}public void visitLookupSwitchInsn(Label d,int[] k,Label[] l){valid[0]=false;}public void visitInvokeDynamicInsn(String n,String d,Handle h,Object... a){valid[0]=false;}public void visitMultiANewArrayInsn(String d,int n){valid[0]=false;}
                    public void visitLdcInsn(Object value){valid[0]=false;}public void visitIntInsn(int opcode,int operand){valid[0]=false;}public void visitIincInsn(int index,int amount){valid[0]=false;}public void visitVarInsn(int opcode,int index){if(opcode<Opcodes.ILOAD||opcode>Opcodes.ALOAD)valid[0]=false;}
                    public void visitEnd(){if(!constructor&&calls!=1)valid[0]=false;if(diagnostic)System.err.println("[reinforce2] Lambda inspection method="+n+d+" delegates="+calls+" valid="+valid[0]);}
                };}
        },ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);return valid[0]&&functions[0]>0;
    }
    static byte[] transcenRepair(Class<?> type,byte[] current){
        if(type==null)return current;byte[] framework=transcenFrameworkBytes(type);if(framework!=null)return framework.clone();if(!TranscenOrigins.transcenOwn(type))return current;Map<String,byte[]> baselines=TRANSCEN_BASELINES;if(baselines==null)return current;byte[] baseline=baselines.get(type.getName().replace('.','/')+".class");if(baseline==null)return current;
        if(type.getName().equals("com.example.transcenmod.TranscenMod"))System.err.println("[transcen-main] Own entrypoint methods restored on retransformation");
        return transcenRepairBody(baseline,current,false);
    }
    static byte[] transcenFirstDefinition(ClassLoader loader,byte[] current,java.security.ProtectionDomain domain){
        if(loader==null)return current;
        Map<String,byte[]> baselines=TRANSCEN_BASELINES;
        if(baselines==null)return current;
        String name=new ClassReader(current).getClassName()+".class";
        byte[] baseline=baselines.get(name);
        if(baseline==null)baseline=TranscenOrigins.transcenDefinitionBody(domain,name);
        if(baseline==null)return current;
        byte[] archived=TranscenOrigins.transcenDefinitionSource(domain,name);
        if(!Arrays.equals(baseline,archived))return current;
        byte[] repaired=transcenRepairBody(baseline,current,true);
        synchronized(TRANSCEN_SOURCE_DEFINITIONS){
            Map<String,java.lang.ref.WeakReference<java.security.ProtectionDomain>> definitions=TRANSCEN_SOURCE_DEFINITIONS.get(loader);
            if(definitions==null){
                definitions=new HashMap<String,java.lang.ref.WeakReference<java.security.ProtectionDomain>>();
                TRANSCEN_SOURCE_DEFINITIONS.put(loader,definitions);
            }
            definitions.put(name,new java.lang.ref.WeakReference<java.security.ProtectionDomain>(domain));
        }
        return repaired;
    }
    static byte[] transcenInfrastructureDefinition(byte[] current,java.security.ProtectionDomain domain){
        String owner=new ClassReader(current).getClassName();
        if(!TRANSCEN_INFRASTRUCTURE.contains(owner))return current;
        String name=owner+".class";
        byte[] platform=TranscenOrigins.transcenDefinitionSource(domain,name,true);
        if(platform==null)throw new IllegalStateException("Verified infrastructure baseline unavailable for "+name);
        Set<String> methods=null;
        if(owner.equals("net/minecraft/world/level/entity/EntityLookup"))
            methods=new HashSet<String>(Arrays.asList("m_156811_()Ljava/lang/Iterable;","m_156812_(I)Lnet/minecraft/world/level/entity/EntityAccess;",
                    "m_156819_(Ljava/util/UUID;)Lnet/minecraft/world/level/entity/EntityAccess;","m_156821_()I"));
        if(owner.equals("net/minecraft/server/level/ServerLevel")||owner.equals("net/minecraft/client/multiplayer/ClientLevel")
                ||owner.equals("net/minecraft/world/level/Level")){
            final Set<String> queries=new HashSet<String>();
            new ClassReader(platform).accept(new ClassVisitor(Opcodes.ASM9){
                public MethodVisitor visitMethod(int access,String method,String desc,String signature,String[] exceptions){
                    String result=Type.getReturnType(desc).getDescriptor();
                    if(result.equals("Ljava/util/List;")||result.equals("Ljava/lang/Iterable;")
                            ||result.equals("Lnet/minecraft/world/level/entity/LevelEntityGetter;"))queries.add(method+desc);
                    return null;
                }
            },ClassReader.SKIP_CODE|ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
            methods=queries;
        }
        if(owner.equals("net/minecraft/world/level/entity/EntityTickList"))
            methods=Collections.singleton("m_156910_(Ljava/util/function/Consumer;)V");
        if(owner.equals("net/minecraft/server/level/ChunkMap"))
            methods=Collections.singleton("m_201907_()Z");
        return transcenRepairBody(platform,current,true,methods);
    }
    static boolean transcenInfrastructureClass(String name){return TRANSCEN_INFRASTRUCTURE.contains(name.replace('.','/'));}
    static boolean transcenSourceAttested(Class<?> type){
        synchronized(TRANSCEN_SOURCE_DEFINITIONS){
            Map<String,java.lang.ref.WeakReference<java.security.ProtectionDomain>> definitions=TRANSCEN_SOURCE_DEFINITIONS.get(type.getClassLoader());
            java.lang.ref.WeakReference<java.security.ProtectionDomain> domain=definitions==null?null:
                    definitions.get(type.getName().replace('.','/')+".class");
            return domain!=null&&domain.get()!=null&&domain.get()==type.getProtectionDomain();
        }
    }
    private static byte[] transcenRepairBody(byte[] baseline,byte[] current,final boolean initial){
        return transcenRepairBody(baseline,current,initial,null);
    }
    private static byte[] transcenRepairBody(byte[] baseline,byte[] current,final boolean initial,final Set<String> methods){
        final ClassReader source=new ClassReader(baseline);final Set<String> bodies=new HashSet<String>();source.accept(new ClassVisitor(Opcodes.ASM9){public MethodVisitor visitMethod(int a,String n,String d,String s,String[] e){if((initial||!n.equals("<clinit>"))&&(methods==null||methods.contains(n+d))&&(a&(Opcodes.ACC_NATIVE|Opcodes.ACC_ABSTRACT))==0)bodies.add(n+d);return null;}},ClassReader.SKIP_CODE|ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        ClassReader reader=new ClassReader(current);ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){public MethodVisitor visitMethod(int a,final String n,final String d,String s,String[] e){final MethodVisitor target=super.visitMethod(a,n,d,s,e);if(!bodies.contains(n+d)||(a&(Opcodes.ACC_NATIVE|Opcodes.ACC_ABSTRACT))!=0)return target;
            return new MethodVisitor(Opcodes.ASM9){
                public void visitParameter(String x,int f){target.visitParameter(x,f);}
                public AnnotationVisitor visitAnnotationDefault(){return target.visitAnnotationDefault();}
                public AnnotationVisitor visitAnnotation(String x,boolean v){return x.equals("Ltranscen/reinforced/TranscenReturnBoundary;")?null:target.visitAnnotation(x,v);}
                public AnnotationVisitor visitTypeAnnotation(int r,TypePath p,String x,boolean v){return target.visitTypeAnnotation(r,p,x,v);}
                public void visitAnnotableParameterCount(int c,boolean v){target.visitAnnotableParameterCount(c,v);}
                public AnnotationVisitor visitParameterAnnotation(int p,String x,boolean v){return target.visitParameterAnnotation(p,x,v);}
                public void visitAttribute(Attribute x){if(!x.isCodeAttribute())target.visitAttribute(x);}
                public void visitCode(){source.accept(new ClassVisitor(Opcodes.ASM9){public MethodVisitor visitMethod(int a,String name,String desc,String sig,String[] ex){if(!name.equals(n)||!desc.equals(d))return null;return new MethodVisitor(Opcodes.ASM9,target){
                    public void visitParameter(String x,int f){}public AnnotationVisitor visitAnnotation(String x,boolean v){return null;}public AnnotationVisitor visitAnnotationDefault(){return null;}public AnnotationVisitor visitTypeAnnotation(int r,TypePath p,String x,boolean v){return null;}public void visitAnnotableParameterCount(int c,boolean v){}public AnnotationVisitor visitParameterAnnotation(int p,String x,boolean v){return null;}public void visitAttribute(Attribute x){if(x.isCodeAttribute())super.visitAttribute(x);}public void visitEnd(){}
                };}},ClassReader.EXPAND_FRAMES);}
                public void visitEnd(){target.visitEnd();}
            };}},ClassReader.EXPAND_FRAMES);return writer.toByteArray();
    }
}
