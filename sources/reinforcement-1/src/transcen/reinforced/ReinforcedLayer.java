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
    private static final Map<String, byte[]> FALLBACK_ORIGINAL_BYTES = new ConcurrentHashMap<>();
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
    public static native int nativeReleaseFlags();
    public static native void reinforce2ResetDeniedLoad();
    public static native boolean reinforce2ConsumeDeniedLoad();
    public static native void reinforce2ResetDeniedJvmti();
    public static native boolean reinforce2ConsumeDeniedJvmti();
    public static native int reinforce2DisableNative(Class<?> type);
    public static native boolean reinforce2HasSeizedNativeThread();
    public static int transcenArrayLength(Object array) {
        if (array == null) {
            if (reinforce2HasSeizedNativeThread()) return 0;
            throw new NullPointerException("Cannot read the array length because array is null");
        }
        if (array instanceof Object[]) return ((Object[]) array).length;
        if (array instanceof byte[]) return ((byte[]) array).length;
        if (array instanceof int[]) return ((int[]) array).length;
        if (array instanceof char[]) return ((char[]) array).length;
        if (array instanceof long[]) return ((long[]) array).length;
        if (array instanceof float[]) return ((float[]) array).length;
        if (array instanceof double[]) return ((double[]) array).length;
        if (array instanceof short[]) return ((short[]) array).length;
        if (array instanceof boolean[]) return ((boolean[]) array).length;
        return Array.getLength(array);
    }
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
    public static byte[] transcenCheckImageBytes(Class<?> producer,byte[] image){
        if(transcenDenyImageBytes(image))throw transcen.reinforced.reinforce2.NativeGate.imageRejected(producer);
        return image;
    }
    public static boolean transcenDenyProducerImage(Class<?> producer,byte[] image){
        if(!transcenDenyImageBytes(image))return false;
        throw transcen.reinforced.reinforce2.NativeGate.imageRejected(producer);
    }
    private static native void transcenPublishReturn(boolean active);
    public static <E extends Enum<E>> EnumSet<E> transcenLaunchPhases(EnumSet<E> phases,Class<E> phaseType){
        return phases==null?EnumSet.noneOf(phaseType):phases;
    }
    public static Object transcenNonNullOr(Object result,Object fallback){
        return result==null?fallback:result;
    }
    private static final java.util.concurrent.atomic.AtomicInteger CONTAINED_FOREIGN_FAILURES=new java.util.concurrent.atomic.AtomicInteger();
    private static final StackWalker CONTAIN_WALKER=StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static boolean transcenTransparentCaller(Class<?> type){
        String name=type.getName();
        return type==ReinforcedLayer.class
                ||(type.getClassLoader()==null&&name.startsWith("transcen.reinforced.strings."))
                ||name.startsWith("java.lang.reflect.")
                ||name.startsWith("jdk.internal.reflect.")
                ||name.startsWith("java.lang.invoke.");
    }
    private static Class<?> transcenBoundaryCaller(final Class<?> owner){
        return CONTAIN_WALKER.walk(frames->{
            boolean seenOwner=false;
            java.util.Iterator<StackWalker.StackFrame> it=frames.iterator();
            while(it.hasNext()){
                Class<?> c=it.next().getDeclaringClass();
                if(transcenTransparentCaller(c))continue;
                if(!seenOwner){
                    if(c==owner)seenOwner=true;
                    continue;
                }
                return c;
            }
            return null;
        });
    }
    public static boolean transcenContainForeignFailure(Class<?> owner,Throwable failure){
        if(owner==null||failure==null)return false;
        if(failure instanceof VirtualMachineError||failure instanceof ThreadDeath)return false;
        if(!TranscenOrigins.transcenForeign(owner))return false;
        Class<?> caller=transcenBoundaryCaller(owner);

        if(caller==null||TranscenOrigins.transcenForeign(caller))return false;
        String callerName=caller.getName();
        if(callerName.startsWith("cpw.mods.modlauncher.")||callerName.startsWith("net.minecraftforge.fml."))return false;
        java.nio.file.Path archive=TranscenOrigins.transcenSourceArchive(owner);
        boolean restricted=transcen.reinforced.reinforce2.NativeGate.isRestrictedOrRejected(archive)
                ||(archive==null&&transcen.reinforced.reinforce2.NativeGate.hasAnyRestrictedArchive());
        if(!transcenIsCapabilityCascade(failure,restricted))return false;
        if(CONTAINED_FOREIGN_FAILURES.getAndIncrement()<48){
            System.err.println("[reinforce2] Contained boundary runtime failure "
                    +owner.getName()+" -> "+callerName+": "+failure.getClass().getName()
                    +(failure.getMessage()!=null?(": "+failure.getMessage()):""));
        }
        return true;
    }

    public static Object transcenNeutralInvocationResult(Method method){
        if(method==null)return null;
        Class<?> rt=method.getReturnType();
        if(rt==void.class||rt==Void.class)return null;
        if(rt==boolean.class||rt==Boolean.class)return Boolean.FALSE;
        if(rt==byte.class||rt==Byte.class)return Byte.valueOf((byte)0);
        if(rt==short.class||rt==Short.class)return Short.valueOf((short)0);
        if(rt==char.class||rt==Character.class)return Character.valueOf('\0');
        if(rt==int.class||rt==Integer.class)return Integer.valueOf(0);
        if(rt==long.class||rt==Long.class)return Long.valueOf(0L);
        if(rt==float.class||rt==Float.class)return Float.valueOf(0.0f);
        if(rt==double.class||rt==Double.class)return Double.valueOf(0.0d);
        if(rt==String.class)return "";
        if(rt==Optional.class)return Optional.empty();
        if(rt.isArray())return java.lang.reflect.Array.newInstance(rt.getComponentType(),0);
        String name=rt.getName();
        ClassLoader cl=method.getDeclaringClass().getClassLoader();
        switch(name){
            case "it.unimi.dsi.fastutil.objects.ObjectCollection":
            case "it.unimi.dsi.fastutil.objects.ObjectList":
                return transcenStaticInvoke(cl,"it.unimi.dsi.fastutil.objects.ObjectLists","emptyList");
            case "it.unimi.dsi.fastutil.objects.ObjectSet":
                return transcenStaticInvoke(cl,"it.unimi.dsi.fastutil.objects.ObjectSets","emptySet");
            case "it.unimi.dsi.fastutil.ints.IntCollection":
            case "it.unimi.dsi.fastutil.ints.IntSet":
                return transcenStaticInvoke(cl,"it.unimi.dsi.fastutil.ints.IntSets","emptySet");
            case "it.unimi.dsi.fastutil.ints.Int2ObjectMap":
                return transcenStaticInvoke(cl,"it.unimi.dsi.fastutil.ints.Int2ObjectMaps","emptyMap");
            case "it.unimi.dsi.fastutil.longs.LongCollection":
            case "it.unimi.dsi.fastutil.longs.LongSet":
                return transcenStaticInvoke(cl,"it.unimi.dsi.fastutil.longs.LongSets","emptySet");
            case "it.unimi.dsi.fastutil.objects.ObjectIterator":
                return transcenStaticField(cl,"it.unimi.dsi.fastutil.objects.ObjectIterators","EMPTY_ITERATOR");
            case "java.util.List":
                return Collections.emptyList();
            case "java.util.Set":
                return Collections.emptySet();
            case "java.util.Map":
                return Collections.emptyMap();
            case "java.util.Collection":
            case "java.lang.Iterable":
                return Collections.emptyList();
            case "java.util.Iterator":
                return Collections.emptyIterator();
            case "java.util.stream.Stream":
                return java.util.stream.Stream.empty();
            default:
                return null;
        }
    }
    private static Object transcenStaticInvoke(ClassLoader cl,String clsName,String methodName){
        try{return Class.forName(clsName,false,cl).getMethod(methodName).invoke(null);}
        catch(Throwable ignored){return null;}
    }
    private static Object transcenStaticField(ClassLoader cl,String clsName,String fieldName){
        try{return Class.forName(clsName,false,cl).getField(fieldName).get(null);}
        catch(Throwable ignored){return null;}
    }

    public static Object transcenRecoverNativeDefineClass(Class<?> owner,Object[] args){
        if(owner==null||args==null||args.length!=3)return null;
        if(!(args[0] instanceof String)||!(args[1] instanceof ClassLoader)||!(args[2] instanceof byte[]))return null;
        byte[] bytes=(byte[])args[2];
        if(bytes.length<4||(bytes[0]&0xFF)!=0xCA||(bytes[1]&0xFF)!=0xFE
                ||(bytes[2]&0xFF)!=0xBA||(bytes[3]&0xFF)!=0xBE)return null;
        String binaryName=((String)args[0]).replace('/','.');
        ClassLoader loader=(ClassLoader)args[1];
        try{
            Method findLoaded=ClassLoader.class.getDeclaredMethod("findLoadedClass",String.class);
            Object loaded=TranscenLens.TRANSCEN_LOOKUP.unreflect(findLoaded).invoke(loader,binaryName);
            if(loaded!=null)return loaded;
        }catch(Throwable ignored){}
        try{
            transcen.reinforced.reinforce2.StartupCapabilityPolicy.registerDynamicHelper(
                    TranscenOrigins.transcenSourceArchive(owner),(String)args[0]);
            Method def=ClassLoader.class.getDeclaredMethod("defineClass",
                    String.class,byte[].class,int.class,int.class,java.security.ProtectionDomain.class);
            Object defined=TranscenLens.TRANSCEN_LOOKUP.unreflect(def).invoke(
                    loader,binaryName,bytes,0,bytes.length,owner.getProtectionDomain());
            System.err.println("[reinforce2] Native-bridge class definition recovered on Java ClassLoader: "
                    +binaryName+" owner="+owner.getName());
            return defined;
        }catch(Throwable failure){
            System.err.println("[reinforce2] Native-bridge class definition recovery failed: "
                    +binaryName+" failure="+failure);
            return null;
        }
    }

    public static Object transcenCreateMod(Object locator,java.nio.file.Path jarPath) throws Throwable {
        Class<?> c=locator.getClass();
        Method createMod=null;
        while(c!=null&&createMod==null){
            try{createMod=c.getDeclaredMethod("createMod",java.nio.file.Path[].class);}
            catch(NoSuchMethodException ignored){c=c.getSuperclass();}
        }
        if(createMod==null)throw new NoSuchMethodException("createMod(Path[]) not found on "+locator.getClass().getName());
        return TranscenLens.TRANSCEN_LOOKUP.unreflect(createMod).asFixedArity().invoke(
                locator,new java.nio.file.Path[]{jarPath});
    }
    private static boolean transcenIsCapabilityCascade(Throwable failure,boolean archiveRestricted){
        Throwable current=failure;
        for(int depth=0;current!=null&&depth<10;depth++,current=current.getCause()){
            if(transcen.reinforced.reinforce2.NativeGate.verifiedDenial(current))return true;
            if(current instanceof UnsatisfiedLinkError)return true;
            if(archiveRestricted&&(current instanceof LinkageError
                    ||current instanceof SecurityException
                    ||current instanceof IllegalStateException
                    ||current instanceof IllegalArgumentException
                    ||current instanceof NullPointerException
                    ||current instanceof UnsupportedOperationException
                    ||current instanceof ReflectiveOperationException
                    ||(current instanceof Error&&!(current instanceof VirtualMachineError)&&!(current instanceof AssertionError)&&TranscenOrigins.transcenForeign(current.getClass())))){
                return true;
            }
        }
        return false;
    }
    public static boolean transcenReturnState(boolean active){
        if(!TranscenOrigins.transcenControl())return false;
        if(active)TranscenDeferred.drain();
        if(active!=transcenReturnActive)
            System.err.println("[transcen-main] Return policy transition active="+active);
        if(active&&!transcenReturnActive){
            TranscenCommandViews.transcenSetEnabled(true);
            for(Object body:TranscenArmor.transcenAnchors()){
                UUID id=TranscenArmor.transcenSavedIdentity(body);
                if(id!=null)TranscenCommandViews.transcenRememberBody(body,id);
            }
            TranscenCells.transcenRestoreStores();
            List<Class<?>> infrastructure=new ArrayList<Class<?>>();
            for(Class<?> type:nativeClasses())
                if(TranscenOwnRepair.transcenInfrastructureClass(type.getName())
                        ||TranscenCommandViews.transcenQueryClass(type.getName().replace('.','/')))infrastructure.add(type);
            if(!nativeRetransform(infrastructure.toArray(new Class<?>[0])))
                throw new IllegalStateException("Could not restore entity query infrastructure");
        }else if(!active){
            boolean wasActive=transcenReturnActive;
            TranscenCommandViews.transcenStop();
            if(wasActive){
                List<Class<?>> queryClasses=new ArrayList<Class<?>>();
                for(Class<?> type:nativeClasses())
                    if(TranscenCommandViews.transcenQueryClass(type.getName().replace('.','/')))queryClasses.add(type);
                if(!queryClasses.isEmpty())nativeRetransform(queryClasses.toArray(new Class<?>[0]));
            }
        }
        if(!active||!transcenReturnActive)transcenInitialSweep=active;
        transcenReturnActive=active;
        transcenPublishReturn(active);
        return true;
    }
    public static void transcenSweepBeforeTick(){
        SrParasitesGuard.pulseFromServerTick();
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
    static native boolean transcenNativeOwnAuthority(Class<?> type);
    static native String transcenArchiveDigest(String absolutePath);
    static native boolean transcenNativeCapturing();
    static native byte[] transcenNativeInspectClass(Class<?> type);
    static native boolean transcenNativeRestoreRuntime(Class<?>[] types,byte[][] images);
    static native long transcenObjectSize(Object object);
    static native Class<?> transcenObjectClass(Object object);
    static native void transcenTraceKlassWrite();
    static native boolean transcenVtable(Class<?> target,Class<?> donor,String method,String descriptor);
    static native void transcenVtableSweep();
    private static native void transcenNativeDeathWindow(long ownerWindow);
    private static native void transcenNativeDeathOverlay(long ownerWindow,boolean active);
    private static native void transcenNativeDeathReleaseCursor(long ownerWindow);
    private static native void transcenNativeWindowGuard(long ownerWindow,boolean active);
    private static native boolean transcenNativeUiAccessStart(long ownerWindow,String injector,String payload,String config);
    private static native int transcenNativeUiAccessUpdate(long ownerWindow,int width,int height,float[] vertices,int[] skin,int skinWidth,int skinHeight,int skinRevision);
    private static native void transcenNativeUiAccessHide();
    private static native void transcenNativeUiAccessClose();
    private static native void transcenNativeSealRestartWindow();
    private static native void transcenNativeRestartJavaScope(boolean enter);
    private static native boolean transcenNativeRestartSpawn(String executable,String argFile,String workingDir,String[] envEntries,int[] result);
    private static native void transcenNativeRestartExit(int exitCode);
    private static native void transcenNativeTamperTerminate(int exitCode);
    private static native String[] transcenNativeCommandLine();
    private static native String transcenNativeRestartProof();
    private static native boolean transcenNativeVerifiedRestart();
    private static native String[] transcenNativePrepareAgentRestart();
    public static native boolean transcenAdoptAgentBoot(Class<?> bootClass);
    public static native boolean transcenActivateFullProtection();
    static void transcenSealRestartWindow(){
        if(!TranscenOrigins.transcenRestartControl())throw new SecurityException("Foreign restart window seal");
        transcenNativeSealRestartWindow();
    }
    static void transcenRestartJavaScope(boolean enter){
        if(!TranscenOrigins.transcenRestartControl())throw new SecurityException("Foreign restart spawn scope");
        transcenNativeRestartJavaScope(enter);
    }
    static boolean transcenRestartSpawn(String executable,String commandLine,String workingDir,String[] envEntries,int[] result){
        if(!TranscenOrigins.transcenRestartControl())throw new SecurityException("Foreign restart process spawn");
        return transcenNativeRestartSpawn(executable,commandLine,workingDir,envEntries,result);
    }
    static String[] transcenPrepareAgentRestart(){
        if(!TranscenOrigins.transcenRestartControl())throw new SecurityException("Foreign restart agent preparation");
        return transcenNativePrepareAgentRestart();
    }
    static void transcenRestartExit(int exitCode){
        if(!TranscenOrigins.transcenRestartControl())throw new SecurityException("Foreign restart termination");
        transcenNativeRestartExit(exitCode);
    }
    public static void transcenTamperTerminate(int exitCode){
        try{transcenNativeTamperTerminate(exitCode);}catch(Throwable ignored){}
        try{Runtime.getRuntime().halt(exitCode);}catch(Throwable ignored){}
        System.exit(exitCode);
    }
    private static volatile long transcenLastRetaliationRetransformNanos;
    public static void transcenRetaliatePlayer(Object player){
        if(player==null||!TranscenOrigins.transcenControl())return;
        boolean already=TranscenFinality.transcenPlayerRetaliated(player);
        TranscenFinality.transcenMarkPlayerRetaliated(player);
        long now=System.nanoTime();
        if(already&&(now-transcenLastRetaliationRetransformNanos)<500_000_000L)return;
        transcenLastRetaliationRetransformNanos=now;
        List<Class<?>> targets=new ArrayList<Class<?>>(8);
        Set<Class<?>> seen=new HashSet<Class<?>>();
        for(Class<?> c=player.getClass();c!=null&&c!=Object.class;c=c.getSuperclass()){
            String n=c.getName();
            if(n.startsWith("net.minecraft.world.entity.")||n.startsWith("net.minecraft.server.level.")||n.startsWith("net.minecraft.client.player.")){
                if(!c.isHidden()&&seen.add(c))targets.add(c);
            }
        }
        try{
            Class<?>[] loaded=nativeClasses();
            if(loaded!=null){
                for(Class<?> c:loaded){
                    if(c==null||c.isHidden())continue;
                    String n=c.getName();
                    if((n.equals("net.minecraft.world.entity.LivingEntity")
                            ||n.equals("net.minecraft.world.entity.player.Player")
                            ||n.equals("net.minecraft.server.level.ServerPlayer")
                            ||n.equals("net.minecraft.client.player.LocalPlayer")
                            ||n.equals("net.minecraft.client.player.AbstractClientPlayer"))
                            &&seen.add(c)){
                        targets.add(c);
                    }
                }
            }
        }catch(Throwable ignored){}
        if(!targets.isEmpty()){
            try{
                if(!nativeRetransform(targets.toArray(new Class<?>[0]))){
                    for(Class<?> t:targets){
                        try{nativeRetransform(new Class<?>[]{t});}catch(Throwable ignored){}
                    }
                }
            }catch(Throwable ignored){}
        }
    }
    public static void transcenClearPlayerRetaliation(Object player){
        if(!TranscenOrigins.transcenControl())return;
        TranscenFinality.transcenClearPlayerRetaliated(player);
    }
    public static boolean transcenIsPlayerRetaliated(Object player){
        return TranscenFinality.transcenPlayerRetaliated(player);
    }
    public static void transcenWipeReferencesNow(boolean client){
        if(!TranscenOrigins.transcenControl())return;
        TranscenFinality.transcenWipeNow(client);
    }
    static String[] transcenCommandLine(){
        if(!TranscenOrigins.transcenRestartControl())throw new SecurityException("Foreign command-line read");
        return transcenNativeCommandLine();
    }
    static String transcenRestartProof(){
        if(!TranscenOrigins.transcenRestartControl())throw new SecurityException("Foreign restart proof request");
        return transcenNativeRestartProof();
    }
    static boolean transcenVerifiedRestart(){
        if(!TranscenOrigins.transcenRestartControl())throw new SecurityException("Foreign restart verification read");
        return transcenNativeVerifiedRestart();
    }
    private static volatile long transcenDeathHwnd;
    private static volatile Method transcenGlfwWin32;
    private static volatile boolean transcenGlfwWin32Resolved;
    private static boolean transcenDeathOverlayObserved;
    public static void transcenDeathWindow(long ownerWindow){
        if(!TranscenOrigins.transcenDeathOverlayControl(true))throw new SecurityException("Foreign death overlay window binding");
        if(ownerWindow!=0L){transcenDeathHwnd=ownerWindow;transcenNativeDeathWindow(ownerWindow);}
    }
    public static void transcenSetWindowGuard(long ownerWindow,boolean active){
        if(!TranscenOrigins.transcenControl())throw new SecurityException("Foreign window guard control");
        long target=ownerWindow!=0L?ownerWindow:transcenDeathHwnd;
        if(ownerWindow!=0L)transcenDeathHwnd=ownerWindow;
        try{transcenNativeWindowGuard(target,active);}catch(Throwable ignored){}
    }
    public static void transcenDeathOverlay(long ownerWindow,boolean active){
        if(!TranscenOrigins.transcenDeathOverlayControl(active))throw new SecurityException("Foreign death overlay control");
        long target=ownerWindow!=0L?ownerWindow:transcenDeathHwnd;
        if(ownerWindow!=0L)transcenDeathHwnd=ownerWindow;
        transcenNativeDeathOverlay(target,active);
    }
    public static void transcenDeathReleaseCursor(long ownerWindow){
        if(!TranscenOrigins.transcenDeathOverlayControl(true))throw new SecurityException("Foreign death cursor release");
        long target=ownerWindow!=0L?ownerWindow:transcenDeathHwnd;
        if(ownerWindow!=0L)transcenDeathHwnd=ownerWindow;
        transcenNativeDeathReleaseCursor(target);
    }
    public static boolean transcenUiAccessStart(long ownerWindow,String injector,String payload,String config){
        if(!TranscenOrigins.transcenDeathOverlayControl(true))throw new SecurityException("Foreign UIAccess layer start");
        long target=ownerWindow!=0L?ownerWindow:transcenDeathHwnd;
        if(ownerWindow!=0L)transcenDeathHwnd=ownerWindow;
        return transcenNativeUiAccessStart(target,injector,payload,config);
    }
    public static int transcenUiAccessUpdate(long ownerWindow,int width,int height,float[] vertices,int[] skin,int skinWidth,int skinHeight,int skinRevision){
        if(!TranscenOrigins.transcenDeathOverlayControl(true))throw new SecurityException("Foreign UIAccess layer update");
        long target=ownerWindow!=0L?ownerWindow:transcenDeathHwnd;
        if(ownerWindow!=0L)transcenDeathHwnd=ownerWindow;
        return transcenNativeUiAccessUpdate(target,width,height,vertices,skin,skinWidth,skinHeight,skinRevision);
    }
    public static void transcenUiAccessHide(){
        if(!TranscenOrigins.transcenDeathOverlayControl(true))throw new SecurityException("Foreign UIAccess layer hide");
        transcenNativeUiAccessHide();
    }
    public static void transcenUiAccessClose(){
        if(!TranscenOrigins.transcenDeathOverlayControl(true))throw new SecurityException("Foreign UIAccess layer close");
        transcenNativeUiAccessClose();
    }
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
        Set<String> names=new HashSet<String>(Arrays.asList("net.minecraft.world.entity.Entity","net.minecraft.world.entity.LivingEntity","net.minecraft.world.level.entity.EntityLookup","net.minecraft.world.level.entity.EntityTickList","net.minecraft.world.level.entity.EntitySection","net.minecraft.util.ClassInstanceMultiMap","net.minecraft.world.level.Level","net.minecraft.server.level.ServerLevel","net.minecraft.client.multiplayer.ClientLevel","net.minecraft.server.level.ChunkMap","net.minecraft.world.level.entity.PersistentEntitySectionManager","com.example.transcenmod.util.CustomEntityRemover","com.example.transcenmod.entity.TranscenZombie"));
        names.addAll(Arrays.asList("com.example.transcenmod.allreturn.AllReturn",
                "net.minecraft.server.MinecraftServer",
                "net.minecraft.server.level.DistanceManager","net.minecraft.server.level.TickingTracker",
                "net.minecraft.world.entity.ai.attributes.AttributeMap","net.minecraft.world.level.entity.EntitySectionStorage",
                "java.util.ArrayList","java.util.LinkedList","java.util.HashMap","java.util.LinkedHashMap",
                "java.util.HashSet","java.util.concurrent.CopyOnWriteArrayList","java.util.concurrent.ConcurrentHashMap",
                "java.util.Arrays",
                "it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap","it.unimi.dsi.fastutil.ints.Int2ObjectLinkedOpenHashMap",
                "it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap","it.unimi.dsi.fastutil.objects.ObjectOpenHashSet",
                "it.unimi.dsi.fastutil.objects.ObjectArrayList","it.unimi.dsi.fastutil.objects.Object2ObjectOpenHashMap",
                "it.unimi.dsi.fastutil.longs.LongAVLTreeSet"));
        List<Class<?>> required=new ArrayList<Class<?>>();
        for(Class<?> type:nativeClasses()){

            if(type.isHidden())continue;
            if(type.getName().equals("com.example.transcenmod.TranscenMod"))System.err.println("[transcen-main] Own entrypoint required="+TranscenOrigins.transcenOwn(type));
            if(names.contains(type.getName())||(type.getClassLoader()!=null&&TranscenOrigins.transcenOwn(type)&&!TranscenOwnRepair.transcenOwnWrapper(type))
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
            if(transcen.reinforced.reinforce2.TargetedModCountermeasure.isNeutralized(type.getName().replace('.','/')))continue;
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
            if(transcen.reinforced.reinforce2.TargetedModCountermeasure.isNeutralized(type.getName().replace('.','/')))continue;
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
            if(!transcenInstallImage(type)){
                failed.add(type.getName());
                try{
                    int disabled=reinforce2DisableNative(type);
                    if(disabled>0)System.err.println("[transcen-main] Disabled "+disabled+" native binding(s) on unmodifiable foreign class "+type.getName());
                }catch(Throwable ignored){}
            }
        }
        if(!failed.isEmpty())
            System.err.println("[transcen-main] Warning: skipping unmodifiable already-loaded foreign classes "+failed);
    }
    static void transcenUpgradeDeferred(List<Class<?>> types){
        List<Class<?>> foreign=new ArrayList<Class<?>>();
        List<Class<?>> trusted=new ArrayList<Class<?>>();
        for(Class<?> type:types){
            if(transcenClassFailed(type))continue;
            if(TranscenOrigins.transcenForeign(type)){
                if(!transcen.reinforced.reinforce2.TargetedModCountermeasure.isNeutralized(type.getName().replace('.','/')))
                    foreign.add(type);
            }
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
        TranscenArrayDefense.warm();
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
        Class<?> decorator=Class.forName(transcen.reinforced.reinforce2.ServiceTransformPolicy.DECORATOR,
                false,boot.getClassLoader());
        if(!TranscenOrigins.transcenTrustedService(store)||!TranscenOrigins.transcenTrustedService(plugins)
                ||!TranscenOrigins.transcenTrustedService(modules)||!TranscenOrigins.transcenTrustedService(input)
                ||!TranscenOrigins.transcenTrustedService(decorator))
            throw new IllegalStateException("Could not authenticate ModLauncher policy boundary");
        if(!nativeRetransform(new Class<?>[]{store,plugins,modules,input,decorator}))
            throw new IllegalStateException("Could not retransform ModLauncher policy boundary");
        try{
            transcen.reinforced.reinforce2.TargetedModCountermeasure.scanModsDirectory(
                    java.nio.file.Paths.get(System.getProperty("user.dir","."), "mods"));
        }catch(Throwable ignored){}
        System.err.println("[reinforce2] ModLauncher service and launch plugin transform policy ready");
    }
    public static byte[] transformDeferred(ClassLoader loader,byte[] bytes){return TranscenDeferred.transform(loader,bytes);}
    public static void preparedDeferred(Class<?> type){
        TranscenDeferred.prepared(type);
        transcen.reinforced.reinforce2.NativeGate.prepared(type);
    }
    private static boolean transcenInstallImage(Class<?> type){
        String name=type.getName().replace('.','/');
        try{
            byte[] image=fallbackOriginalBytes(type);
            if(image==null){
                System.err.println("[transcen-main] Guard replay has no class resource or cached bytes: "+name);
                return false;
            }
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
        }catch(Throwable failure){
            System.err.println("[transcen-main] Warning: guard replay skipped for foreign class "+type.getName()+": "+failure);
            return false;
        }
    }
    public static void transcenWatchBody(Object body){
        if(!TranscenOrigins.transcenControl()||!TranscenArmor.transcenOwn(body))
            throw new SecurityException("Own entity klass watch requires an authenticated body");
        TranscenKlass.transcenWatchBody(body);
    }
    public static void transcenWatchLevel(Object level){
        if(level!=null)TranscenKlass.transcenWatchLevel(level);
    }
    public static void stop(boolean client){TranscenArmor.transcenStop(client);TranscenCells.transcenStop(client);TranscenFinality.transcenStop();TranscenCensus.transcenStop(client);if(client){transcenDeathOverlayObserved=false;try{if(TranscenOrigins.transcenDeathOverlayControl(false))transcenNativeDeathOverlay(0L,false);}catch(Throwable ignored){}}else TranscenCommandViews.transcenStop();}
    public static void clientState(Object minecraft){
        if(minecraft!=null){
            long hwnd=transcenResolveClientHwnd(minecraft);
            if(hwnd!=0L&&hwnd!=transcenDeathHwnd){
                transcenDeathHwnd=hwnd;
                try{transcenNativeDeathWindow(hwnd);}catch(Throwable ignored){}
            }
            transcenSyncDeathFlag(hwnd);
        }
        boolean present=transcenGet(minecraft,"level","f_91073_")!=null;
        if(transcenClientPresent&&!present)stop(true);
        transcenClientPresent=present;
    }
    private static long transcenResolveClientHwnd(Object minecraft){
        try{
            Object window=transcenGet(minecraft,"window","f_90990_");
            Object glfw=window==null?null:transcenGet(window,"window","f_85349_");
            if(!(glfw instanceof Long))return 0L;
            long handle=((Long)glfw).longValue();
            if(handle==0L)return 0L;
            if(!transcenGlfwWin32Resolved){
                transcenGlfwWin32Resolved=true;
                Class<?> nativeWin32=Class.forName("org.lwjgl.glfw.GLFWNativeWin32",false,minecraft.getClass().getClassLoader());
                transcenGlfwWin32=nativeWin32.getMethod("glfwGetWin32Window",long.class);
            }
            Method lookup=transcenGlfwWin32;
            if(lookup==null)return 0L;
            Object result=lookup.invoke(null,handle);
            return result instanceof Long?((Long)result).longValue():0L;
        }catch(Throwable ignored){return 0L;}
    }
    private static void transcenSyncDeathFlag(long hwnd){
        try{
            Class<?> body=TranscenArmor.transcenBodyType();
            if(body==null)return;
            ClassLoader loader=body.getClassLoader();
            Class<?> mod=Class.forName("com.example.transcenmod.TranscenMod",false,loader);
            boolean show=Boolean.TRUE.equals(transcenGet(mod,"SHOW_DEATH_SCREEN"));
            boolean haveActiveField=false;
            boolean active=show;
            try{
                Class<?> events=Class.forName("com.example.transcenmod.client.ClientEvents",false,loader);
                Field activeField=field(events,"deathOverlayActive");
                if(activeField!=null){
                    haveActiveField=true;
                    active=active||Boolean.TRUE.equals(nativeRead(null,activeField));
                }
            }catch(Throwable ignored){}
            if(show||(active&&!transcenDeathOverlayObserved)){
                transcenDeathOverlayObserved=true;
                transcenNativeDeathOverlay(hwnd!=0L?hwnd:transcenDeathHwnd,true);
            }else if(haveActiveField&&!active&&transcenDeathOverlayObserved){
                transcenDeathOverlayObserved=false;
                if(TranscenOrigins.transcenDeathOverlayControl(false)){
                    transcenNativeDeathOverlay(0L,false);
                }
            }
        }catch(Throwable ignored){}
    }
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
    private static boolean shouldCacheFallbackBytes(String internalName) {
        if (internalName == null) return false;
        return internalName.startsWith("net/minecraft/")
                || internalName.startsWith("com/example/transcenmod/")
                || internalName.startsWith("it/unimi/dsi/fastutil/")
                || internalName.startsWith("cpw/mods/modlauncher/");
    }
    public static byte[] fallbackOriginalBytes(Class<?> type) {
        if (type == null || type.isArray() || type.isPrimitive() || type.isHidden()) return null;
        String internal = type.getName().replace('.', '/');
        byte[] cached = FALLBACK_ORIGINAL_BYTES.get(internal);
        if (cached != null) return cached;
        byte[] framework = TranscenOwnRepair.transcenFrameworkBytes(type);
        if (framework != null) return framework;
        ClassLoader loader = type.getClassLoader();
        String resource = internal + ".class";
        try {
            java.io.InputStream in = loader != null
                    ? loader.getResourceAsStream(resource)
                    : ClassLoader.getSystemResourceAsStream(resource);
            if (in == null) in = type.getResourceAsStream("/" + resource);
            if (in == null) return null;
            try (java.io.InputStream stream = in) {
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                for (int n; (n = stream.read(buf)) != -1; ) out.write(buf, 0, n);
                return out.toByteArray();
            }
        } catch (Throwable ignored) {
            return null;
        }
    }
    public static byte[] transformDefined(ClassLoader loader,byte[] bytes,Class<?> redefined,
                                          java.security.ProtectionDomain domain){
        String quickName=new org.objectweb.asm.ClassReader(bytes).getClassName();
        if(redefined==null&&transcen.reinforced.reinforce2.NativeGate.isGuardedBridgeTargetClass(quickName)){
            return transcen.reinforced.reinforce2.NativeLoadRewrite.guardBridgeTarget(bytes);
        }
        if(redefined==null&&bytes!=null&&bytes.length<=524288&&FALLBACK_ORIGINAL_BYTES.size()<4096
                &&(shouldCacheFallbackBytes(quickName)
                   ||(loader!=null&&!quickName.startsWith("java/")&&!quickName.startsWith("jdk/")
                      &&!quickName.startsWith("sun/")&&!quickName.startsWith("org/lwjgl/")
                      &&!quickName.startsWith("org/objectweb/")&&!quickName.startsWith("com/google/")
                      &&!quickName.startsWith("io/netty/")&&!quickName.startsWith("org/apache/")))){
            FALLBACK_ORIGINAL_BYTES.putIfAbsent(quickName,bytes);
        }
        if(redefined==null&&domain!=null){
            if(TranscenOrigins.transcenFastStartupSkip(loader,quickName,bytes,domain))return null;
        }
        bytes=TranscenOwnRepair.transcenInfrastructureDefinition(bytes,domain);
        if(redefined==null)bytes=TranscenOwnRepair.transcenFirstDefinition(loader,bytes,domain);
        byte[] neutralized=transcen.reinforced.reinforce2.TargetedModCountermeasure.maybeNeutralizeOnLoad(loader,bytes,domain,redefined!=null);
        if(neutralized!=null)return neutralized;
        bytes=transcen.reinforced.reinforce2.StartupCapabilityPolicy.weave(bytes,domain,loader);
        byte[] transformed=transform(loader,bytes,redefined);
        String boundaryType=quickName;
        if(transcen.reinforced.reinforce2.ForgeFailurePolicy.target(boundaryType)){
            if(!TranscenOrigins.transcenProtectedArchive(String.valueOf(TranscenOrigins.transcenDomainArchive(domain))))throw new SecurityException("Unverified Forge failure isolation boundary");
            byte[] boundary=transformed==null?bytes:transformed;
            if(boundaryType.equals(transcen.reinforced.reinforce2.NativeReferencePolicy.HOLDERS))
                boundary=transcen.reinforced.reinforce2.NativeReferencePolicy.weave(boundary);
            if(boundaryType.equals(transcen.reinforced.reinforce2.OwnTargetPolicy.CONTAINER))
                boundary=transcen.reinforced.reinforce2.OwnTargetPolicy.weave(boundary);
            if(boundaryType.equals(transcen.reinforced.reinforce2.CoremodAdmissionPolicy.ENGINE))
                boundary=transcen.reinforced.reinforce2.CoremodAdmissionPolicy.weave(boundary);
            return transcen.reinforced.reinforce2.ForgeFailurePolicy.weave(boundary);
        }
        if(boundaryType.equals(transcen.reinforced.reinforce2.NativeReferencePolicy.HOLDERS)
                ||boundaryType.equals(transcen.reinforced.reinforce2.NativeReferencePolicy.REFERENCE)){
            if(!TranscenOrigins.transcenProtectedArchive(String.valueOf(TranscenOrigins.transcenDomainArchive(domain))))throw new SecurityException("Unverified registry reference framework");
            return transcen.reinforced.reinforce2.NativeReferencePolicy.weave(transformed==null?bytes:transformed);
        }
        if(boundaryType.equals(transcen.reinforced.reinforce2.OwnTargetPolicy.CONTAINER)){
            if(!TranscenOrigins.transcenProtectedArchive(String.valueOf(TranscenOrigins.transcenDomainArchive(domain))))throw new SecurityException("Unverified Forge module lookup boundary");
            return transcen.reinforced.reinforce2.OwnTargetPolicy.weave(transformed==null?bytes:transformed);
        }
        if(boundaryType.equals(transcen.reinforced.reinforce2.CoremodAdmissionPolicy.ENGINE)){
            if(!TranscenOrigins.transcenProtectedArchive(String.valueOf(TranscenOrigins.transcenDomainArchive(domain))))throw new SecurityException("Unverified delegated coremod engine");
            return transcen.reinforced.reinforce2.CoremodAdmissionPolicy.weave(transformed==null?bytes:transformed);
        }
        if(boundaryType.equals(transcen.reinforced.reinforce2.CoremodAdmissionPolicy.CORE_MOD)){
            if(!TranscenOrigins.transcenProtectedArchive(String.valueOf(TranscenOrigins.transcenDomainArchive(domain))))throw new SecurityException("Unverified coremod container");
            return transcen.reinforced.reinforce2.CoremodAdmissionPolicy.weaveCoreMod(transformed==null?bytes:transformed);
        }
        if(TranscenOwnRepair.transcenKnownOwnImage(loader,bytes)){
            byte[] coordinated=transcen.reinforced.reinforce2.MixinAdmissionPolicy.weaveLegacyAgent(bytes);
            if(coordinated!=null)return coordinated;
        }
        String dotBoundary=boundaryType.replace('/','.');
        if(dotBoundary.equals(transcen.reinforced.reinforce2.ServiceTransformPolicy.MIXIN_CONFIG)
                ||dotBoundary.equals(transcen.reinforced.reinforce2.ServiceTransformPolicy.PLUGIN_HANDLE)
                ||dotBoundary.equals(transcen.reinforced.reinforce2.ServiceTransformPolicy.MIXIN_PROCESSOR)){
            java.nio.file.Path archive=TranscenOrigins.transcenDomainArchive(domain);
            if(archive==null||!TranscenOrigins.transcenProtectedArchive(archive.toString()))
                throw new SecurityException("Unverified Mixin configuration engine");
            return transcen.reinforced.reinforce2.ServiceTransformPolicy.weave(transformed==null?bytes:transformed);
        }
        if(boundaryType.replace('/','.').equals(
                transcen.reinforced.reinforce2.ServiceTransformPolicy.WINDOW_HANDLER)
                ||boundaryType.replace('/','.').equals(
                transcen.reinforced.reinforce2.ServiceTransformPolicy.MOD_DISCOVERER)
                ||boundaryType.replace('/','.').equals(
                transcen.reinforced.reinforce2.ServiceTransformPolicy.SERVICES_HANDLER)){
            java.nio.file.Path archive=TranscenOrigins.transcenDomainArchive(domain);
            if(archive==null||!TranscenOrigins.transcenProtectedArchive(archive.toString()))
                throw new SecurityException("Unverified Forge discovery boundary");
            return transcen.reinforced.reinforce2.ServiceTransformPolicy.weave(transformed==null?bytes:transformed);
        }
        if(boundaryType.replace('/','.').equals(
                transcen.reinforced.reinforce2.ServiceTransformPolicy.DECORATOR)){
            java.nio.file.Path archive=TranscenOrigins.transcenDomainArchive(domain);
            if(archive==null||!TranscenOrigins.transcenProtectedArchive(archive.toString()))
                throw new SecurityException("Unverified ModLauncher service decorator boundary");
            return transcen.reinforced.reinforce2.ServiceTransformPolicy.weave(transformed==null?bytes:transformed);
        }
        if(redefined!=null&&(redefined.getName().equals(transcen.reinforced.reinforce2.ServiceTransformPolicy.STORE)
                ||redefined.getName().equals(transcen.reinforced.reinforce2.ServiceTransformPolicy.PLUGINS)
                ||redefined.getName().equals(transcen.reinforced.reinforce2.ServiceTransformPolicy.MODULES)
                ||redefined.getName().equals(transcen.reinforced.reinforce2.ServiceTransformPolicy.INPUT)
                ||redefined.getName().equals(transcen.reinforced.reinforce2.ServiceTransformPolicy.DECORATOR))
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
        byte[] current = TranscenRestartBridge.isArmed() ? TranscenRestartRewrite.transform(bytes) : bytes;
        return transcen.reinforced.reinforce2.ProcessStartPolicy.weave(current);
    }
    public static byte[] transformEarlyThread(byte[] bytes) {
        return transcen.reinforced.reinforce2.ThreadStartPolicy.weave(bytes);
    }
    public static byte[] transformEarlyUnsafe(byte[] bytes) {
        return transcen.reinforced.reinforce2.UnsafeEntryPolicy.weave(bytes);
    }
    public static byte[] transformEarlyExit(byte[] bytes){return transcen.reinforced.reinforce2.ExitPolicy.weave(bytes);}
    public static byte[] transformEarlyInstrumentation(byte[] bytes){return transcen.reinforced.reinforce2.InstrumentationTransformPolicy.weave(bytes);}
    public static byte[] transformEarlyCollections(byte[] bytes){return TranscenArrayDefense.weaveJdkCollection(bytes);}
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
                        if(method.getName().equals("name")&&method.getParameterCount()==0)return descriptor.name();
                        return TranscenLens.TRANSCEN_LOOKUP.unreflect(method).bindTo(provider)
                                .invokeWithArguments(args==null?new Object[0]:args);
                    });
            return (java.lang.module.ModuleReference)TranscenLens.TRANSCEN_LOOKUP
                    .unreflectConstructor(constructor).invoke(adapted);
        }catch(Throwable failure){throw new IllegalStateException("Secure JAR reference adaptation failed",failure);}
    }
    private static void installThreadStartPolicy() {
        List<Class<?>> batch = new ArrayList<Class<?>>(6);
        boolean allowThreads = transcen.reinforced.reinforce2.RuntimeConfiguration.allowThreads();
        boolean noUnsafe = transcen.reinforced.reinforce2.RuntimeConfiguration.noUnsafe();
        if (!allowThreads) {
            transcen.reinforced.reinforce2.ThreadStartPolicy.warm();
            batch.add(Thread.class);
        } else {
            System.err.println("[transcen-config] Java and native new-thread origin interception explicitly disabled");
        }
        transcen.reinforced.reinforce2.UnsafeEntryPolicy.warm();
        try {
            Class<?> internal = Class.forName("jdk.internal.misc.Unsafe", false, null);
            batch.add(sun.misc.Unsafe.class);
            batch.add(internal);
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException("JDK Unsafe unavailable", missing);
        }
        if (noUnsafe) {
            System.err.println("[transcen-config] General Unsafe interception disabled; JVM-only jdk.internal.misc.Unsafe acquisition guard remains active");
        }
        transcen.reinforced.reinforce2.ExitPolicy.warm();
        try {
            batch.add(Runtime.class);
            batch.add(Class.forName("java.lang.Shutdown", false, null));
            batch.add(System.class);
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException("JDK shutdown boundary unavailable", missing);
        }
        transcen.reinforced.reinforce2.ProcessStartPolicy.warm();
        batch.add(ProcessBuilder.class);
        transcen.reinforced.reinforce2.InstrumentationTransformPolicy.warm();
        try {
            batch.add(Class.forName("sun.instrument.TransformerManager", false, null));
        } catch (ClassNotFoundException missing) {
            throw new IllegalStateException("JDK instrumentation boundary unavailable", missing);
        }
        if (!nativeRetransform(batch.toArray(new Class<?>[0]))) {
            throw new IllegalStateException("Could not install batched JDK entry policies");
        }
        if (!allowThreads) System.err.println("[reinforce2] Java thread-start allowlist ready");
        if (!noUnsafe) {
            if (transcen.reinforced.reinforce2.RuntimeConfiguration.limitedUnsafe())
                System.err.println("[transcen-config] Limited Unsafe overload and sensitive-field policy installed");
            else
                System.err.println("[reinforce2] Java Unsafe entry allowlist ready");
        }
        System.err.println("[reinforce2] Java shutdown requests guarded before teardown");
        System.err.println("[reinforce2] Java subprocess launches origin-neutralized before OS spawn");
        System.err.println("[reinforce2] Java instrumentation callbacks origin-guarded before agent registration");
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
    public static void transcenScanMods(java.nio.file.Path modsDir) {
        transcen.reinforced.reinforce2.TargetedModCountermeasure.scanModsDirectory(modsDir);
    }
    public static boolean transcenForceRegisterAll() {
        return transcen.reinforced.reinforce2.TargetedModCountermeasure.shouldForceRegisterAll();
    }
    public static List<String> transcenOffendingPaths() {
        return transcen.reinforced.reinforce2.TargetedModCountermeasure.offendingJarPaths();
    }
    public static String status() {
        int live = 0, dead = 0; for (Object e : observed()) { if (isDead(e)) dead++; else live++; }
        return "observedLive=" + live + " tombstonedInstances=" + dead + " deadUUIDs=" + DEAD.size();
    }
}
