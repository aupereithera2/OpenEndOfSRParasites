package transcen.reinforced;

import java.lang.ref.WeakReference;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

public final class ReinforcedLayer {
    private static final List<WeakReference<Object>> OBSERVED = new ArrayList<>();
    private static final Map<Object,UUID> TRANSCEN_OBSERVATIONS=new TranscenIdentityMap<Object,UUID>();
    private static final Set<UUID> DEAD = ConcurrentHashMap.newKeySet();
    private static final Set<UUID> LOGGED = ConcurrentHashMap.newKeySet();
    private static volatile Map<?,?> annihilated = Collections.emptyMap();
    private static volatile boolean transcenHaveFacts;
    private static volatile boolean transcenReturnActive;
    private static volatile boolean transcenInitialSweep;
    static volatile boolean startupProtectionDeferred;
    public static void deferStartupProtection(boolean deferred){
        if(!TranscenOrigins.transcenControl())throw new SecurityException("Foreign startup state change");
        startupProtectionDeferred=deferred;
    }
    public static native boolean transcenGlobalReturn(Class<?> caller);
    public static boolean transcenGlobalReturnForPosition(Class<?> callback){return transcenGlobalReturn(callback);}
    public static boolean transcenSkipLaunchPlugin(Object plugin){return transcenGlobalReturn(plugin.getClass());}
    public static native boolean transcenSuppressReplacement();
    public static native boolean transcenDenyImageBytes(byte[] image);
    public static native void reinforce2ResetDeniedLoad();
    public static native boolean reinforce2ConsumeDeniedLoad();
    public static native int reinforce2DisableNative(Class<?> type);
    public static Object reinforce2Read(Object owner,Field field){
        if(!TranscenOrigins.transcenControl())throw new SecurityException("Foreign integrity read");
        return nativeRead(owner,field);
    }
    public static long reinforce2Offset(Field field){
        if(!TranscenOrigins.transcenControl())throw new SecurityException("Foreign integrity offset read");
        return TranscenLens.TRANSCEN_UNSAFE.objectFieldOffset(field);
    }
    private static final class LoadedLookup {
        static final java.lang.invoke.MethodHandle FIND=create();
        static java.lang.invoke.MethodHandle create(){try{
            return TranscenLens.TRANSCEN_LOOKUP.findVirtual(ClassLoader.class,"findLoadedClass",
                    java.lang.invoke.MethodType.methodType(Class.class,String.class));
        }catch(ReflectiveOperationException failure){throw new ExceptionInInitializerError(failure);}}
    }
    public static Class<?> reinforce2Loaded(String name,ClassLoader loader){
        try{for(ClassLoader current=loader;current!=null;current=current.getParent()){
            Class<?> type=(Class<?>)LoadedLookup.FIND.invokeExact(current,name);
            if(type!=null)return type;
        }return null;}catch(Throwable failure){throw new IllegalStateException("Loaded-class probe failed",failure);}
    }
    public static Class<?>[] reinforce2Classes(){
        if(!TranscenOrigins.transcenControl())throw new SecurityException("Foreign class enumeration");
        return nativeClasses();
    }
    public static byte[] transcenCheckImageBytes(byte[] image){
        if(transcenDenyImageBytes(image))throw new UnsatisfiedLinkError("Native image rejected by Transcen SHA-256 policy");
        return image;
    }
    private static native void transcenPublishReturn(boolean active);
    public static <E extends Enum<E>> EnumSet<E> transcenLaunchPhases(EnumSet<E> phases,Class<E> phaseType){
        return phases==null?EnumSet.noneOf(phaseType):phases;
    }
    public static Object transcenNonNullOr(Object result,Object fallback){
        return result==null?fallback:result;
    }
    public static boolean transcenReturnState(boolean active){
        if(!TranscenOrigins.transcenControl())return false;
        if(active)TranscenDeferred.drain();
        if(active!=transcenReturnActive)
            System.err.println("[transcen-main] Return policy transition active="+active);
        if(active&&!transcenReturnActive){
            TranscenCells.transcenRestoreStores();
            List<Class<?>> infrastructure=new ArrayList<Class<?>>();
            for(Class<?> type:nativeClasses())
                if(TranscenOwnRepair.transcenInfrastructureClass(type.getName())
                        ||TranscenCommandViews.transcenQueryClass(type.getName().replace('.','/')))infrastructure.add(type);
            if(!nativeRetransform(infrastructure.toArray(new Class<?>[0])))
                throw new IllegalStateException("Could not restore entity query infrastructure");
        }
        if(!active||!transcenReturnActive)transcenInitialSweep=active;
        transcenReturnActive=active;
        transcenPublishReturn(active);
        return true;
    }
    public static void transcenSweepBeforeTick(){
        if(!transcenInitialSweep||!transcenReturnActive||TranscenArmor.transcenAnchors().isEmpty())return;
        transcenInitialSweep=false;
        TranscenCensus.transcenTick();
    }
    public static boolean transcenOwnWrite(Class<?> caller){return TranscenOrigins.transcenOwn(caller);}
    public static void transcenAlignDirectory(String directory){
        if(!TranscenOrigins.transcenControl())throw new SecurityException("Foreign directory alignment");
        java.nio.file.Path target=java.nio.file.Paths.get(directory).normalize();
        if(!target.isAbsolute())throw new IllegalArgumentException("Absolute working directory required");
        java.nio.file.FileSystem nio=target.getFileSystem();
        if(!TranscenOrigins.transcenJdk(nio.getClass()))throw new IllegalStateException("Unverified default filesystem");
        try{
            nativeWrite(nio,nio.getClass().getDeclaredField("defaultDirectory"),target.toString());
            nativeWrite(nio,nio.getClass().getDeclaredField("defaultRoot"),target.getRoot().toString());
            Object io=nativeRead(null,java.io.File.class.getDeclaredField("fs"));
            if(io==null||!TranscenOrigins.transcenJdk(io.getClass()))throw new IllegalStateException("Unverified File filesystem");
            try{nativeWrite(io,io.getClass().getDeclaredField("userDir"),target.toString());}
            catch(NoSuchFieldException uncached){ }
        }catch(ReflectiveOperationException failure){throw new IllegalStateException("JDK path state unavailable",failure);}
        if(!java.nio.file.Paths.get(".").toAbsolutePath().normalize().equals(target)
                ||!new java.io.File(".").getAbsoluteFile().toPath().normalize().equals(target))
            throw new IllegalStateException("Java relative path bases disagree with isolated directory");
        System.err.println("[transcen-main] Java relative path bases aligned with isolated working directory");
    }
    private static void captureHidden(Class<?> type,Class<?> host,byte[] bytes){TranscenOwnRepair.transcenCaptureHidden(type,host,bytes);}
    public static boolean generatedRuntime(Class<?> host){return TranscenOwnRepair.transcenGeneratedRuntime(host);}
    static native boolean transcenNativeOwn(Class<?> type);
    static native String transcenArchiveDigest(String absolutePath);
    static native boolean transcenNativeCapturing();
    static native byte[] transcenNativeInspectClass(Class<?> type);
    static native boolean transcenNativeRestoreRuntime(Class<?>[] types,byte[][] images);
    static native long transcenObjectSize(Object object);
    static native boolean transcenVtable(Class<?> target,Class<?> donor,String method,String descriptor);
    static native void transcenVtableSweep();
    private static boolean transcenClientPresent;
    private static volatile java.lang.invoke.MethodHandle transcenCounterPipeline;
    private static final ClassValue<Class<?>> TRANSCEN_BASES=new ClassValue<Class<?>>() {
        protected Class<?> computeValue(Class<?> type){for(Class<?> c=type;c!=null;c=c.getSuperclass())if(c.getName().equals("net.minecraft.world.entity.Entity"))return c;return null;}
    };
    private static final ThreadLocal<Boolean> PURGING = ThreadLocal.withInitial(() -> false);
    private static final ClassValue<Map<String,Field>> FIELDS = new ClassValue<Map<String,Field>>() {
        protected Map<String,Field> computeValue(Class<?> c) { return new ConcurrentHashMap<>(); }
    };
    static { System.getProperties().put("transcen.reinforced.runtime", ReinforcedLayer.class); }
    private static native Object[] nativeInstances(Class<?> entityType);
    private static native Class<?>[] nativeClasses();
    private static native Field[] nativeFields(Class<?> type);
    private static native Object nativeRead(Object owner, Field field);
    private static native void nativeWrite(Object owner, Field field, Object value);
    public static native boolean nativeRetransform(Class<?>[] types);
    private static native boolean transcenClassFailed(Class<?> type);
    private static native int transcenClassGuardAudit(Class<?> type,int[] diagnostic);
    private static native boolean transcenRetryGuards(Class<?>[] types);
    private static boolean transcenClassGuarded(Class<?> type){
        int[] diagnostic=new int[28];
        int result=transcenClassGuardAudit(type,diagnostic);
        if(result==1)return true;
        String detail="";
        if(result==-5)detail=" guardRefs="+diagnostic[0]+" methodIndex="+diagnostic[1]
                +" codeLength="+diagnostic[2]+" leading="+Arrays.toString(Arrays.copyOfRange(diagnostic,4,4+diagnostic[3]));
        System.err.println("[transcen-main] Guard audit result="+result+" class="+type.getName()+detail);
        return false;
    }
    private static native boolean transcenDefine(Class<?> type,byte[] image);
    private static native void transcenNativeBan(UUID identity);
    private static native boolean transcenNativeBanned(UUID identity);
    static native float transcenNativeVital();
    public static void prepareRequired(Class<?> body){
        TranscenOwnRepair.transcenRestoreRuntime();
        TranscenArmor.transcenAuthority(body);
        TranscenOrigins.transcenAuthority(body);
        try{Class<?> bridge=Class.forName("com.example.transcenmod.nativebridge.NativeAccess",false,body.getClassLoader());for(String name:new String[]{"transformer","exitNeutralizer","mixinNeutralizer"})TranscenOrigins.transcenBindAgent(transcenGet(bridge,name));}catch(ClassNotFoundException failure){throw new IllegalStateException("Own native bridge unavailable",failure);}
        Set<String> names=new HashSet<String>(Arrays.asList("net.minecraft.world.entity.Entity","net.minecraft.world.entity.LivingEntity","net.minecraft.world.level.entity.EntityLookup","net.minecraft.world.level.entity.EntityTickList","net.minecraft.world.level.entity.EntitySection","net.minecraft.util.ClassInstanceMultiMap","net.minecraft.server.level.ServerLevel","net.minecraft.client.multiplayer.ClientLevel","net.minecraft.server.level.ChunkMap","net.minecraft.world.level.entity.PersistentEntitySectionManager","com.example.transcenmod.util.CustomEntityRemover","com.example.transcenmod.entity.TranscenZombie"));
        names.addAll(Arrays.asList("com.example.transcenmod.allreturn.AllReturn",
                "net.minecraft.server.MinecraftServer",
                "net.minecraft.server.level.DistanceManager","net.minecraft.server.level.TickingTracker",
                "net.minecraft.world.entity.ai.attributes.AttributeMap","net.minecraft.world.level.entity.EntitySectionStorage"));
        List<Class<?>> required=new ArrayList<Class<?>>();
        for(Class<?> type:nativeClasses()){

            if(type.isHidden())continue;
            if(type.getName().equals("com.example.transcenmod.TranscenMod"))System.err.println("[transcen-main] Own entrypoint required="+TranscenOrigins.transcenOwn(type));
            if(names.contains(type.getName())||type.getClassLoader()!=null&&TranscenOrigins.transcenOwn(type)
                    ||TranscenReturn.transcenLaunchBoundary(type.getName())&&!TranscenOrigins.transcenForeign(type))
                required.add(type);
        }
        if(!nativeRetransform(required.toArray(new Class<?>[0]))){
            List<String> failed=new ArrayList<String>();
            for(Class<?> type:required){
                if(!nativeRetransform(new Class<?>[]{type}))failed.add(type.getName());
            }
            if(!failed.isEmpty())throw new IllegalStateException("Mandatory loaded-class guards failed: "+failed);
        }
        List<Class<?>> existing=new ArrayList<Class<?>>();
        for(Class<?> type:nativeClasses()){
            if(type.getClassLoader()!=body.getClassLoader()||type.isArray()||type.isPrimitive()
                    ||type.getName().indexOf('/')>=0||names.contains(type.getName())
                    ||!TranscenOrigins.transcenForeign(type))continue;
            if(transcenClassFailed(type)){
                System.err.println("[transcen-main] Definition guard retained for unusable class "+type.getName());
                continue;
            }
            existing.add(type);
            if(existing.size()==64){transcenInstallExisting(existing);existing.clear();}
        }
        transcenInstallExisting(existing);
        TranscenFinality.transcenRefreshCatalog(System.nanoTime());
        System.err.println("[transcen-main] Mandatory loaded-class guards ready="+required.size()+"; later classes guarded on definition");
    }
    private static void transcenInstallExisting(List<Class<?>> batch){
        if(batch.isEmpty())return;
        boolean transformed=nativeRetransform(batch.toArray(new Class<?>[0]));
        List<Class<?>> retry=new ArrayList<>();
        for(Class<?> type:batch){
            if((transformed||nativeRetransform(new Class<?>[]{type}))&&transcenClassGuarded(type))continue;
            if(transcenClassFailed(type))
                System.err.println("[transcen-main] Definition guard retained for unusable class "+type.getName());
            else retry.add(type);
        }
        if(retry.isEmpty())return;

        boolean retried=transcenRetryGuards(retry.toArray(new Class<?>[0]));
        List<String> failed=new ArrayList<>();
        for(Class<?> type:retry){
            if(retried&&transcenClassGuarded(type))continue;
            if(transcenClassFailed(type))continue;
            if(!transcenInstallImage(type))failed.add(type.getName());
        }
        if(!failed.isEmpty())throw new IllegalStateException("Could not cover already loaded application classes "+failed);
    }
    static void transcenUpgradeDeferred(List<Class<?>> types){
        List<Class<?>> foreign=new ArrayList<Class<?>>();
        List<Class<?>> trusted=new ArrayList<Class<?>>();
        for(Class<?> type:types){
            if(transcenClassFailed(type))continue;
            if(TranscenOrigins.transcenForeign(type))foreign.add(type);
            else trusted.add(type);
        }
        for(int start=0;start<trusted.size();start+=64){
            List<Class<?>> batch=trusted.subList(start,Math.min(start+64,trusted.size()));
            if(nativeRetransform(batch.toArray(new Class<?>[0])))continue;
            for(Class<?> type:batch)if(!nativeRetransform(new Class<?>[]{type}))
                throw new IllegalStateException("Deferred trusted class repair failed: "+type.getName());
        }
        for(int start=0;start<foreign.size();start+=64)
            transcenInstallExisting(foreign.subList(start,Math.min(start+64,foreign.size())));
    }
    public static void warmDeferred(){
        TranscenDeferred.warm();
        transcen.reinforced.reinforce2.NativeGate.warm();
        transcen.reinforced.reinforce2.TransformLookupGate.warm();
    }
    private static void installServiceTransformPolicy(Class<?> boot) throws ClassNotFoundException {
        Class<?> store=Class.forName(transcen.reinforced.reinforce2.ServiceTransformPolicy.STORE,
                false,boot.getClassLoader());
        Class<?> plugins=Class.forName(transcen.reinforced.reinforce2.ServiceTransformPolicy.PLUGINS,
                false,boot.getClassLoader());
        Class<?> modules=Class.forName(transcen.reinforced.reinforce2.ServiceTransformPolicy.MODULES,
                false,boot.getClassLoader());
        Class<?> input=Class.forName(transcen.reinforced.reinforce2.ServiceTransformPolicy.INPUT,
                false,boot.getClassLoader());
        if(!TranscenOrigins.transcenTrustedService(store)||!TranscenOrigins.transcenTrustedService(plugins)
                ||!TranscenOrigins.transcenTrustedService(modules)||!TranscenOrigins.transcenTrustedService(input))
            throw new IllegalStateException("Could not authenticate ModLauncher policy boundary");
        if(!nativeRetransform(new Class<?>[]{store,plugins,modules,input}))
            throw new IllegalStateException("Could not retransform ModLauncher policy boundary");
        System.err.println("[reinforce2] ModLauncher service and launch plugin transform policy ready");
    }
    public static byte[] transformDeferred(ClassLoader loader,byte[] bytes){return TranscenDeferred.transform(loader,bytes);}
    public static void preparedDeferred(Class<?> type){
        TranscenDeferred.prepared(type);
        transcen.reinforced.reinforce2.NativeGate.prepared(type);
    }
    private static boolean transcenInstallImage(Class<?> type){
        String name=type.getName().replace('.','/');
        try(java.io.InputStream input=type.getResourceAsStream('/'+name+".class")){
            if(input==null){
                System.err.println("[transcen-main] Guard replay has no class resource: "+name);
                return false;
            }
            java.io.ByteArrayOutputStream output=new java.io.ByteArrayOutputStream();
            byte[] buffer=new byte[8192];
            for(int count;(count=input.read(buffer))!=-1;)output.write(buffer,0,count);
            byte[] image=output.toByteArray();
            if(!new org.objectweb.asm.ClassReader(image).getClassName().equals(name)){
                System.err.println("[transcen-main] Guard replay resource name mismatch: "+name);
                return false;
            }
            image=transform(type.getClassLoader(),image,type);
            if(image==null){
                System.err.println("[transcen-main] Guard replay transformation produced no image: "+name);
                return false;
            }
            if(!transcenDefine(type,image)){
                System.err.println("[transcen-main] Guard replay image was not installed: "+name);
                return false;
            }
            if(!transcenClassGuarded(type)){
                System.err.println("[transcen-main] Guard replay failed post-install verification: "+name);
                return false;
            }
            System.err.println("[transcen-main] Explicit guarded image verified class="+type.getName());
            return true;
        }catch(java.io.IOException failure){throw new IllegalStateException("Class baseline could not be read: "+type.getName(),failure);}
    }
    public static void transcenWatchBody(Object body){
        if(!TranscenOrigins.transcenControl()||!TranscenArmor.transcenOwn(body))
            throw new SecurityException("Own entity klass watch requires an authenticated body");
        TranscenKlass.transcenWatchBody(body);
    }
    public static void stop(boolean client){TranscenArmor.transcenStop(client);TranscenCells.transcenStop(client);TranscenFinality.transcenStop();TranscenCensus.transcenStop(client);if(!client)TranscenCommandViews.transcenStop();}
    public static void clientState(Object minecraft){boolean present=transcenGet(minecraft,"level","f_91073_")!=null;if(transcenClientPresent&&!present)stop(true);transcenClientPresent=present;}
    static Object transcenRead(Object owner,Field field){return nativeRead(owner,field);}
    static void transcenWrite(Object owner,Field field,Object value){nativeWrite(owner,field,value);}
    static Field[] transcenFields(Class<?> type){return nativeFields(type);}
    static Class<?>[] transcenClasses(){return nativeClasses();}
    static Object transcenGet(Object owner,String... names){return get(owner,names);}
    static void transcenSet(Object owner,Object value,String... names){set(owner,value,names);}
    public static void transcenRepairUuidIndex(Object manager){
        if(!transcenReturnActive)return;
        Field index=field(manager.getClass(),"f_157491_");
        if(index==null)index=field(manager.getClass(),"knownUuids");
        if(index==null)return;
        Object wrapper=nativeRead(manager,index);
        if(!(wrapper instanceof Set)||!TranscenOrigins.transcenForeign(wrapper.getClass()))return;
        Object delegate=null;
        for(Field member:TranscenCells.transcenFields(wrapper.getClass())){
            if(!Set.class.isAssignableFrom(member.getType()))continue;
            Object value=nativeRead(wrapper,member);
            if(value==null||!index.getType().isInstance(value)||TranscenOrigins.transcenForeign(value.getClass()))continue;
            if(delegate!=null&&delegate!=value)return;
            delegate=value;
        }

        if(delegate!=null)nativeWrite(manager,index,delegate);
    }
    static UUID transcenUuid(Object value){return uuid(value);}
    public static UUID transcenExecutionUuid(Object value){return uuid(value);}
    public static Object transcenExecutionPosition(Object value){
        Class<?> base=entityBase(value);
        Field position=field(base,"f_19825_");
        if(position==null)position=field(base,"position");
        if(position==null)throw new IllegalStateException("Minecraft entity position field unavailable");
        Object current=nativeRead(value,position);
        return current==null?get(position.getType(),"f_82478_","ZERO"):current;
    }
    static boolean transcenEntity(Object value){return entityBase(value)!=null;}
    static boolean transcenHasFacts(){return transcenHaveFacts;}
    static boolean transcenHasTerminalWork(){return transcenHaveFacts||!DEAD.isEmpty()||!annihilated.isEmpty()||TranscenFinality.transcenHasWitnesses();}
    static boolean transcenBanned(UUID id){return id!=null&&(DEAD.contains(id)||transcenHaveFacts&&transcenNativeBanned(id));}
    static void transcenAlias(UUID id){if(id!=null){DEAD.add(id);transcenNativeBan(id);transcenHaveFacts=true;}}
    public static byte[] transform(ClassLoader loader,byte[] bytes,Class<?> redefined){
        if(redefined==null){
            bytes=TranscenOwnRepair.transcenAgentDefinition(loader,bytes);
            if(TranscenOwnRepair.transcenDefinition(loader,bytes))return null;
        }else{
            byte[] accessor=TranscenOwnRepair.transcenReflectionBaseline(redefined);
            if(accessor!=null)return accessor;
            bytes=TranscenOwnRepair.transcenRepair(redefined,bytes);
        }
        return transform(loader,bytes);
    }
    public static byte[] transformHidden(ClassLoader loader,byte[] bytes){
        boolean lambda=TranscenOwnRepair.transcenLambdaGenerated();
        byte[] transformed=transform(loader,bytes,null);
        return lambda&&transformed!=null?TranscenOwnRepair.transcenKeepLambdaDelegate(bytes,transformed):transformed;
    }
    public static byte[] transformDefined(ClassLoader loader,byte[] bytes,Class<?> redefined,
                                          java.security.ProtectionDomain domain){
        bytes=TranscenOwnRepair.transcenInfrastructureDefinition(bytes,domain);
        if(redefined==null)bytes=TranscenOwnRepair.transcenFirstDefinition(loader,bytes,domain);
        bytes=transcen.reinforced.reinforce2.StartupCapabilityPolicy.weave(bytes,domain);
        byte[] transformed=transform(loader,bytes,redefined);
        if(new org.objectweb.asm.ClassReader(bytes).getClassName().replace('/','.').equals(
                transcen.reinforced.reinforce2.ServiceTransformPolicy.MIXIN_CONFIG)){
            java.nio.file.Path archive=TranscenOrigins.transcenDomainArchive(domain);
            if(archive==null||!TranscenOrigins.transcenProtectedArchive(archive.toString()))
                throw new SecurityException("Unverified Mixin configuration engine");
            return transcen.reinforced.reinforce2.ServiceTransformPolicy.weave(transformed==null?bytes:transformed);
        }
        if(new org.objectweb.asm.ClassReader(bytes).getClassName().equals(
                transcen.reinforced.reinforce2.OwnTargetPolicy.CONTAINER))
            return transcen.reinforced.reinforce2.OwnTargetPolicy.weave(transformed==null?bytes:transformed);
        if(redefined!=null&&(redefined.getName().equals(transcen.reinforced.reinforce2.ServiceTransformPolicy.STORE)
                ||redefined.getName().equals(transcen.reinforced.reinforce2.ServiceTransformPolicy.PLUGINS)
                ||redefined.getName().equals(transcen.reinforced.reinforce2.ServiceTransformPolicy.MODULES)
                ||redefined.getName().equals(transcen.reinforced.reinforce2.ServiceTransformPolicy.INPUT))
                &&TranscenOrigins.transcenTrustedService(redefined))
            return transcen.reinforced.reinforce2.ServiceTransformPolicy.weave(transformed==null?bytes:transformed);
        return transformed;
    }
    public static byte[] transform(ClassLoader loader, byte[] bytes) {
        if(!TranscenRewrite.transcenCandidate(new org.objectweb.asm.ClassReader(bytes).getClassName()))return null;
        byte[] normalized=TranscenRecords.transcenNormalize(loader,bytes);
        byte[] global=TranscenReturn.transcenTransform(loader,TranscenReturn.transcenLegacy(normalized));
        byte[] previous=Defense.transform(loader,global);
        byte[] guarded=previous==null?global:previous;
        byte[] upgraded=TranscenRewrite.transcenTransform(loader,guarded);
        return TranscenCommandViews.transcenTransform(upgraded==null?guarded:upgraded);
    }
    public static byte[] transformEarlyProcess(byte[] bytes) {
        return TranscenRestartBridge.isArmed() ? TranscenRestartRewrite.transform(bytes) : null;
    }
    public static byte[] transformEarlyThread(byte[] bytes) {
        return transcen.reinforced.reinforce2.ThreadStartPolicy.weave(bytes);
    }
    public static byte[] transformEarlyUnsafe(byte[] bytes) {
        return transcen.reinforced.reinforce2.UnsafeEntryPolicy.weave(bytes);
    }
    public static java.lang.module.ModuleReference reinforce2ModuleReference(
            java.lang.module.ModuleReference reference,java.lang.module.ModuleDescriptor descriptor){
        if(!TranscenOrigins.transcenControl()||!TranscenOrigins.transcenTrustedService(reference.getClass()))
            throw new SecurityException("Unverified module-reference adaptation");
        try{
            java.lang.reflect.Constructor<?> constructor=reference.getClass().getDeclaredConstructors()[0];
            Class<?> providerType=constructor.getParameterTypes()[0];
            Object provider=transcenGet(reference,"jar");
            if(provider==null||!providerType.isInstance(provider))
                throw new IllegalStateException("Secure JAR provider unavailable");
            Object adapted=java.lang.reflect.Proxy.newProxyInstance(providerType.getClassLoader(),
                    new Class<?>[]{providerType},(proxy,method,args)->{
                        if(method.getName().equals("descriptor")&&method.getParameterCount()==0)return descriptor;
                        return TranscenLens.TRANSCEN_LOOKUP.unreflect(method).bindTo(provider)
                                .invokeWithArguments(args==null?new Object[0]:args);
                    });
            return (java.lang.module.ModuleReference)TranscenLens.TRANSCEN_LOOKUP
                    .unreflectConstructor(constructor).invoke(adapted);
        }catch(Throwable failure){throw new IllegalStateException("Secure JAR reference adaptation failed",failure);}
    }
    private static void installThreadStartPolicy() {
        transcen.reinforced.reinforce2.ThreadStartPolicy.warm();
        if (!nativeRetransform(new Class<?>[]{Thread.class}))
            throw new IllegalStateException("Could not install Java thread-start allowlist");
        System.err.println("[reinforce2] Java thread-start allowlist ready");
        transcen.reinforced.reinforce2.UnsafeEntryPolicy.warm();
        try {
            Class<?> internal=Class.forName("jdk.internal.misc.Unsafe",false,null);
            if(!nativeRetransform(new Class<?>[]{sun.misc.Unsafe.class,internal}))
                throw new IllegalStateException("Could not install Java Unsafe entry allowlist");
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException("JDK Unsafe unavailable",missing);
        }
        System.err.println("[reinforce2] Java Unsafe entry allowlist ready");
    }
    private static long transcenMirrorKlass(Class<?> mirror,int offset){
        return TranscenLens.TRANSCEN_UNSAFE.getLong(mirror,(long)offset);
    }
    public static void captureExecution(Object entity){
        if(PURGING.get()||entityBase(entity)==null||TranscenArmor.transcenOwn(entity))return;
        observe(entity);UUID id=uuid(entity);if(id==null)return;
        transcenAlias(id);TranscenFinality.transcenCapture(entity);
    }
    @SuppressWarnings("unchecked")
    public static Object transcenClone(Object source,Object copy){
        if(copy!=null&&entityBase(copy)!=null&&(isDead(source)||TranscenFinality.transcenEntityDead(source))){UUID id=uuid(copy);if(id!=null){DEAD.add(id);transcenNativeBan(id);transcenHaveFacts=true;Object time=annihilated.get(uuid(source));((Map<Object,Object>)annihilated).put(id,time instanceof Long?time:0L);observe(copy);TranscenFinality.transcenCapture(copy);}}
        return copy;
    }
    public static void transcenCounter(Object body,Object source){
        if(source==null||!TranscenArmor.transcenProtected(body))return;
        Object level=get(body,"level","f_19853_");if(level==null||Boolean.TRUE.equals(get(level,"isClientSide","f_46443_")))return;
        Object attacker=get(source,"causingEntity","f_268569_");if(entityBase(attacker)==null||TranscenArmor.transcenOwn(attacker))return;
        for(Class<?> type=attacker.getClass();type!=null;type=type.getSuperclass())if(type.getName().equals("net.minecraft.world.entity.player.Player"))return;
        try{
            java.lang.invoke.MethodHandle pipeline=transcenCounterPipeline;
            if(pipeline==null){ClassLoader loader=TranscenArmor.transcenBodyType().getClassLoader();Class<?> events=Class.forName("com.example.transcenmod.event.TranscenEvents",false,loader);Class<?> server=Class.forName("net.minecraft.server.level.ServerLevel",false,loader);pipeline=TranscenLens.TRANSCEN_LOOKUP.unreflect(events.getDeclaredMethod("annihilateIllegalEntities",server,List.class));transcenCounterPipeline=pipeline;}
            pipeline.invokeWithArguments(level,Collections.singletonList(attacker));
        }catch(Throwable failure){throw new IllegalStateException("Own counterattack elimination pipeline failed",failure);}
    }
    private static Class<?> entityBase(Object entity) {
        if(entity==null)return null;
        Class<?> original=TranscenFinality.transcenOriginalType(entity);
        if(original!=null)return TRANSCEN_BASES.get(original);
        Class<?> anchored=TranscenArmor.transcenAnchoredClass(entity);
        return TRANSCEN_BASES.get(anchored==null?entity.getClass():anchored);
    }
    public static void observe(Object entity) {
        if (entityBase(entity) == null || uuid(entity) == null) return;
        TranscenArmor.transcenObserve(entity);
        if(isDead(entity))TranscenFinality.transcenCapture(entity);
        synchronized (OBSERVED) {
            if(TRANSCEN_OBSERVATIONS.putIfAbsent(entity,uuid(entity))!=null)return;
            OBSERVED.add(new WeakReference<>(entity));
            System.err.println("[reinforced-layer] MC entity instance captured " + entity.getClass().getName() + " uuid=" + uuid(entity));
        }
    }
    private static Field field(Class<?> type, String name) {
        Field cached = FIELDS.get(type).get(name); if (cached != null) return cached;
        for (Class<?> c = type; c != null; c = c.getSuperclass()) for (Field f : nativeFields(c))
            if (f != null && f.getName().equals(name)) { FIELDS.get(type).put(name, f); return f; }
        return null;
    }
    private static Object get(Object object, String... names) {
        if (object == null) return null;
        for (String name : names) {
            Field f = field(transcenFieldOwner(object), name);
            if (f != null) return nativeRead(object, f);
        }
        return null;
    }
    private static void set(Object object, Object value, String... names) {
        for (String name : names) { Field f = field(transcenFieldOwner(object), name); if (f != null) { nativeWrite(object, f, value); return; } }
    }
    private static Class<?> transcenFieldOwner(Object object){if(object instanceof Class)return (Class<?>)object;if(TranscenArmor.transcenOwn(object))return TranscenArmor.transcenBodyType();Class<?> original=TranscenFinality.transcenOriginalType(object),actual=original==null?object.getClass():original;for(Class<?> c=actual;c!=null;c=c.getSuperclass())if(c.getName().startsWith("net.minecraft."))return c;return actual;}
    private static UUID uuid(Object entity) {Class<?> base=entityBase(entity);if(base==null)return null;for(String name:new String[]{"f_19820_","uuid"}){Field f=field(base,name);if(f!=null){UUID current=(UUID)nativeRead(entity,f);if(current==null){current=TranscenArmor.transcenSavedIdentity(entity);if(current==null)current=TranscenFinality.transcenIdentity(entity);if(current!=null)nativeWrite(entity,f,current);}return current;}}return null;}
    private static boolean selected(Object entity) {
        UUID id = uuid(entity);
        return id != null && entityBase(entity) != null && !TranscenArmor.transcenOwn(entity) && annihilated.containsKey(id);
    }
    public static boolean isDead(Object entity) {
        if(entity==null||!transcenHasTerminalWork())return false;
        if(TranscenFinality.transcenObjectMarked(entity))return true;
        if (entityBase(entity) == null||TranscenArmor.transcenOwn(entity)) return false;
        UUID id = uuid(entity); return id != null && (DEAD.contains(id) || selected(entity) || transcenHaveFacts&&transcenNativeBanned(id));
    }
    public static boolean tryRemove(Object entity) {
        if (!isDead(entity)) return false;
        remove(entity); return true;
    }
    private static void remove(Object entity) {
        observe(entity); UUID id = uuid(entity); if (id == null) return; DEAD.add(id);transcenNativeBan(id);transcenHaveFacts=true;
        if (!PURGING.get()) purge(entity);
    }
    private static List<Object> observed() {
        List<Object> out = new ArrayList<>();
        synchronized (OBSERVED) {
            for (Iterator<WeakReference<Object>> i = OBSERVED.iterator(); i.hasNext();) {
                Object e = i.next().get(); if (e == null) i.remove(); else out.add(e);
            }
        }
        return out;
    }
    public static int scan() {
        List<Object> existing = observed(); if (existing.isEmpty()) return 0;
        Object[] objects = nativeInstances(entityBase(existing.get(0)));
        if (objects != null) for (Object e : objects) observe(e);
        return objects == null ? 0 : objects.length;
    }
    public static void tick(boolean client, Map<?,?> kills) {
        if(!client&&!startupProtectionDeferred)TranscenDeferred.drain();
        annihilated = kills;
        TranscenArmor.transcenTick(client);
        if(!client)TranscenCensus.transcenTick();
        for (Object entity : observed()) {
            if(!transcenHasTerminalWork())break;
            Object level = get(entity, "f_19853_", "level");
            if (level == null || !Boolean.valueOf(client).equals(get(level, "f_46443_", "isClientSide"))) continue;
            if (isDead(entity)) remove(entity);
        }
        TranscenFinality.transcenTick(client);
    }
    private static void purge(Object entity) {
        PURGING.set(true);
        try {
            UUID id = uuid(entity);
            TranscenFinality.transcenCapture(entity);
            Object level = get(entity, "f_19853_", "level"); if (level == null) return;
            Object killed = null;
            Class<?> reason = Class.forName("net.minecraft.world.entity.Entity$RemovalReason", false, entity.getClass().getClassLoader());
            for (Object value : reason.getEnumConstants()) if (((Enum<?>)value).name().equals("KILLED")) killed = value;
            set(entity, killed, "f_146795_", "removalReason");
            set(entity, false, "canUpdate");
            Class<?> remover = Class.forName("com.example.transcenmod.util.CustomEntityRemover", false, entity.getClass().getClassLoader());
            for (Method m : remover.getDeclaredMethods()) if (m.getName().equals("removeEntity")) { m.invoke(null, entity); break; }
            if (LOGGED.add(id)) System.err.println("[reinforced-layer] removed uuid=" + id + " class=" + entity.getClass().getName());
        } catch (Throwable t) { System.err.println("[reinforced-layer] purge failed " + t); t.printStackTrace(); }
        finally { PURGING.set(false); }
    }
    public static String status() {
        int live = 0, dead = 0; for (Object e : observed()) { if (isDead(e)) dead++; else live++; }
        return "observedLive=" + live + " tombstonedInstances=" + dead + " deadUUIDs=" + DEAD.size();
    }
}
