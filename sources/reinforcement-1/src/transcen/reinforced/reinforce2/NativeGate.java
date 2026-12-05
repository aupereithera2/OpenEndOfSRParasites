package transcen.reinforced.reinforce2;

import java.nio.file.Path;
import java.util.Set;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import transcen.reinforced.ReinforcedLayer;
import transcen.reinforced.TranscenOrigins;

public final class NativeGate {
    private static final Set<Path> REJECTED = ConcurrentHashMap.newKeySet();
    private static final Set<Path> CAPABILITY_RESTRICTED = ConcurrentHashMap.newKeySet();
    private static final Set<Class<?>> BOUND = ConcurrentHashMap.newKeySet();
    private static final Set<Module> MODULES=ConcurrentHashMap.newKeySet();
    private static final Set<Class<?>> DISABLED_TYPES=ConcurrentHashMap.newKeySet();
    private static final Set<String> LOGGED_SKIP_SITES=ConcurrentHashMap.newKeySet();
    private static final Map<String,Set<Path>> FAILED_INITIALIZERS=new ConcurrentHashMap<>();
    private static final StackWalker WALKER=StackWalker.getInstance(EnumSet.of(StackWalker.Option.RETAIN_CLASS_REFERENCE,StackWalker.Option.SHOW_REFLECT_FRAMES,StackWalker.Option.SHOW_HIDDEN_FRAMES));
    private static final class Denied extends UnsatisfiedLinkError {
        final Set<Path> sources;
        Denied(Set<Path> sources){super("Native capability denied by verified Transcen image policy");this.sources=Collections.unmodifiableSet(new HashSet<>(sources));}
    }

    private static final StackWalker POLICY_WALKER=StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final Set<List<StackTraceElement>> INITIALIZER_DENIAL_TRACES=ConcurrentHashMap.newKeySet();
    private static <T extends Throwable> T rememberInitializerDenial(T denial){
        if(WALKER.walk(frames->frames.anyMatch(frame->frame.getMethodName().equals("<clinit>"))))
            rememberInitializerTrace(denial);
        return denial;
    }
    private static void rememberInitializerTrace(Throwable denial){
        StackTraceElement[] trace=denial.getStackTrace();
        if(trace.length!=0&&INITIALIZER_DENIAL_TRACES.size()<1024)
            INITIALIZER_DENIAL_TRACES.add(Collections.unmodifiableList(Arrays.asList(trace.clone())));
    }
    private static void rememberObservedInitializerTrace(Throwable denial){
        for(StackTraceElement frame:denial.getStackTrace())if(frame.getMethodName().equals("<clinit>")){
            rememberInitializerTrace(denial);return;
        }
    }
    private static boolean initializerDenial(Throwable failure){
        if(failure.getClass()!=ExceptionInInitializerError.class)return false;
        if(INITIALIZER_DENIAL_TRACES.contains(Arrays.asList(failure.getStackTrace())))return true;
        Set<Throwable> seen=Collections.newSetFromMap(new IdentityHashMap<Throwable,Boolean>());
        for(Throwable cause=failure.getCause();cause!=null&&seen.add(cause)&&seen.size()<64;cause=cause.getCause()){
            if((cause instanceof OperationDenied||cause instanceof ExitAborted||cause instanceof Denied)
                    &&INITIALIZER_DENIAL_TRACES.contains(Arrays.asList(cause.getStackTrace()))){
                rememberInitializerTrace(failure);return true;
            }
        }return false;
    }
    private static final class OperationDenied extends SecurityException {
        OperationDenied(String message){super(message);}
    }

    private static final class ExitAborted extends Error {
        ExitAborted(String message){super(message);}
    }
    private NativeGate() {}
    static Error exitAborted(String message){
        Class<?> caller=POLICY_WALKER.walk(frames->frames.map(StackWalker.StackFrame::getDeclaringClass)
                .filter(type->type!=NativeGate.class&&!(type.getClassLoader()==null&&type.getName().startsWith("transcen.reinforced.strings."))).findFirst().orElse(null));
        if(caller!=ExitPolicy.class)throw new SecurityException("Unverified terminal denial producer");
        return rememberInitializerDenial(new ExitAborted(message));
    }
    private static final java.util.concurrent.atomic.AtomicInteger BRIDGE_DENIALS=new java.util.concurrent.atomic.AtomicInteger();
    private static final boolean BRIDGE_DISABLED=RuntimeConfiguration.weakDLL();
    private static final StackWalker BRIDGE_CALLER_WALKER=StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final class BridgeCallers extends SecurityManager {
        Class<?>[] frames(){return getClassContext();}
    }
    private static final BridgeCallers BRIDGE_CALLERS=new BridgeCallers();
    private static volatile ClassValue<Integer> BRIDGE_CALLER_STATE=bridgeCallerStateCache();
    private static ClassValue<Integer> bridgeCallerStateCache(){
        return new ClassValue<Integer>(){
            @Override protected Integer computeValue(Class<?> type){
                if(type==NativeGate.class||type==BridgeCallers.class
                        ||type==transcen.reinforced.TranscenLens.class
                        ||type.getEnclosingClass()==NativeGate.class)return 2;
                String n=type.getName();
                if(n.startsWith("org.lwjgl.")||n.startsWith("java.lang.reflect.")
                        ||n.startsWith("jdk.internal.reflect.")||n.startsWith("java.lang.invoke.")
                        ||(type.getClassLoader()==null&&n.startsWith("transcen.reinforced.strings.")))return 2;
                if(TranscenOrigins.transcenOwn(type)||TranscenOrigins.transcenJdk(type)
                        ||TranscenOrigins.transcenTrustedService(type)
                        ||isTrustedBridgeFrameworkName(n))return 1;
                return 0;
            }
        };
    }
    public static void originsChanged(){BRIDGE_CALLER_STATE=bridgeCallerStateCache();}
    public static StackWalker bridgeCallerWalker(){return BRIDGE_CALLER_WALKER;}
    private static boolean isSafeLwjglSystemHelperClass(String owner){
        return owner.equals("org/lwjgl/system/MemoryStack")
                ||owner.startsWith("org/lwjgl/system/MemoryStack$")
                ||owner.equals("org/lwjgl/system/Struct")
                ||owner.startsWith("org/lwjgl/system/Struct$")
                ||owner.equals("org/lwjgl/system/StructBuffer")
                ||owner.startsWith("org/lwjgl/system/StructBuffer$")
                ||owner.equals("org/lwjgl/system/CustomBuffer")
                ||owner.equals("org/lwjgl/system/NativeResource")
                ||owner.equals("org/lwjgl/system/CheckIntrinsics")
                ||owner.equals("org/lwjgl/system/Checks")
                ||owner.equals("org/lwjgl/system/MathUtil")
                ||owner.equals("org/lwjgl/system/Configuration")
                ||owner.startsWith("org/lwjgl/system/Configuration$")
                ||owner.equals("org/lwjgl/system/Platform")
                ||owner.startsWith("org/lwjgl/system/Platform$")
                ||owner.equals("org/lwjgl/system/Pointer")
                ||owner.startsWith("org/lwjgl/system/Pointer$");
    }
    private static boolean isSafeMemoryUtilMember(String member){
        if(member==null)return false;
        return member.startsWith("memAlloc")||member.startsWith("memCalloc")
                ||member.equals("memRealloc")||member.equals("memFree")
                ||member.equals("memAlignedAlloc")||member.equals("memAlignedFree")
                ||member.startsWith("nmemAlloc")||member.startsWith("nmemCalloc")
                ||member.startsWith("nmemRealloc")||member.equals("nmemFree")
                ||member.startsWith("nmemAlignedAlloc")||member.equals("nmemAlignedFree")
                ||member.equals("memAddress")||member.equals("memAddressSafe")||member.equals("memAddress0")
                ||member.equals("memSlice")||member.equals("memDuplicate")
                ||member.equals("memLengthASCII")||member.equals("memLengthUTF8")
                ||member.equals("memLengthUTF16")||member.equals("memReport");
    }
    private static boolean isSafeApiUtilMember(String member){
        if(member==null)return false;
        return member.equals("apiGetBytes")||member.equals("apiCheckAllocation")
                ||member.equals("apiStack")||member.equals("apiParseVersion")
                ||member.equals("apiArray")||member.equals("apiArrayi")||member.equals("apiArrayp")
                ||member.equals("apiArrayFree")||member.equals("apiLog")
                ||member.equals("apiUnknownToken")||member.equals("apiFilterExtensions");
    }
    public static boolean isGuardedBridgeTargetClass(String owner){
        if(owner==null)return false;
        if(owner.startsWith("org/lwjgl/system/"))return !isSafeLwjglSystemHelperClass(owner);
        return false;
    }
    public static boolean isRestrictedBridge(String owner,String member){
        if(owner==null)return false;

        if(owner.startsWith("java/lang/foreign/")||owner.startsWith("com/sun/jna/")
                ||owner.startsWith("jdk/internal/misc/"))return true;
        if(owner.startsWith("org/lwjgl/system/")){
            if(isSafeLwjglSystemHelperClass(owner))return false;
            if(owner.equals("org/lwjgl/system/MemoryUtil"))return !isSafeMemoryUtilMember(member);
            if(owner.equals("org/lwjgl/system/APIUtil"))return !isSafeApiUtilMember(member);
            if(owner.equals("org/lwjgl/system/Library"))
                return !"initialize".equals(member)&&!"getBundledPath".equals(member);
            return true;
        }
        return false;
    }
    private static boolean isTrustedBridgeFrameworkName(String name){
        return name.startsWith("org.lwjgl.")
                ||name.startsWith("net.minecraft.")
                ||name.startsWith("com.mojang.")
                ||name.startsWith("net.minecraftforge.")
                ||name.startsWith("cpw.mods.")
                ||name.startsWith("org.spongepowered.");
    }
    public static void requireAuthorizedBridgeCaller(Class<?> caller,String targetOwner,String targetMember){
        if(BRIDGE_DISABLED)return;
        if(caller==null){requireAuthorizedBridgeEntry(targetOwner,targetMember);return;}
        int state=BRIDGE_CALLER_STATE.get(caller);
        if(state==1)return;
        if(state==2){requireAuthorizedBridgeEntry(targetOwner,targetMember);return;}
        requireAuthorizedBridge(caller,targetOwner,targetMember);
    }
    public static void requireAuthorizedBridgeEntry(String targetOwner,String targetMember){
        if(BRIDGE_DISABLED)return;
        Class<?> caller=null;
        ClassValue<Integer> cache=BRIDGE_CALLER_STATE;
        for(Class<?> type:BRIDGE_CALLERS.frames()){
            if(cache.get(type)==2)continue;
            caller=type;break;
        }
        if(caller==null||cache.get(caller)==1)return;
        requireAuthorizedBridge(caller,targetOwner,targetMember);
    }
    public static void requireAuthorizedBridge(Class<?> caller,String targetOwner,String targetMember){
        if(RuntimeConfiguration.weakDLL())return;
        if(caller==null||TranscenOrigins.transcenOwn(caller)||TranscenOrigins.transcenJdk(caller)
                ||TranscenOrigins.transcenTrustedService(caller))return;
        Path direct=TranscenOrigins.transcenSourceArchive(caller);
        if(direct!=null&&!CAPABILITY_RESTRICTED.contains(direct))recordRestrictionPathUnchecked(direct);
        if(BRIDGE_DENIALS.getAndIncrement()<32)
            System.err.println("[reinforce2] Native bridge call denied: "+caller.getName()+" -> "+targetOwner+"."+targetMember);
        throw rememberInitializerDenial(new OperationDenied("Native bridge access denied for unverified origin: "+caller.getName()+" -> "+targetOwner+"."+targetMember));
    }
    static SecurityException policyDenied(String message){
        Class<?> caller=POLICY_WALKER.walk(frames->frames.map(StackWalker.StackFrame::getDeclaringClass)
                .filter(type->type!=NativeGate.class&&!(type.getClassLoader()==null&&type.getName().startsWith("transcen.reinforced.strings."))).findFirst().orElse(null));
        if(caller!=ThreadStartPolicy.class&&caller!=UnsafeEntryPolicy.class&&caller!=ExitPolicy.class)
            throw new SecurityException("Unverified policy denial producer");
        return rememberInitializerDenial(new OperationDenied(message));
    }
    public static void warm() {}
    public static boolean rejectedSource(Path source){return source!=null&&REJECTED.contains(source);}
    public static boolean isRestrictedOrRejected(Path source){
        return source!=null&&(REJECTED.contains(source)||CAPABILITY_RESTRICTED.contains(source));
    }
    public static boolean hasAnyRestrictedArchive(){
        return !REJECTED.isEmpty()||!CAPABILITY_RESTRICTED.isEmpty();
    }
    public static void resetThreadJvmtiDenial(){
        try{ReinforcedLayer.reinforce2ResetDeniedJvmti();}
        catch(UnsatisfiedLinkError ignored){}
    }
    private static boolean consumeThreadJvmtiDenial(){
        try{return ReinforcedLayer.reinforce2ConsumeDeniedJvmti();}
        catch(UnsatisfiedLinkError ignored){return false;}
    }
    private static boolean consumeThreadLoadDenial(){
        try{return ReinforcedLayer.reinforce2ConsumeDeniedLoad();}
        catch(UnsatisfiedLinkError ignored){return false;}
    }
    private static void requireRestrictionProducer(){
        Class<?> caller=POLICY_WALKER.walk(frames->frames.map(StackWalker.StackFrame::getDeclaringClass)
                .filter(type->type!=NativeGate.class&&!(type.getClassLoader()==null&&type.getName().startsWith("transcen.reinforced.strings."))).findFirst().orElse(null));
        if(caller!=ServiceTransformPolicy.class
                &&caller!=UnsafeEntryPolicy.class
                &&caller!=ThreadStartPolicy.class
                &&caller!=InstrumentationTransformPolicy.class
                &&caller!=MixinAdmissionPolicy.class
                &&caller!=CoremodAdmissionPolicy.class
                &&caller!=ProcessStartPolicy.class
                &&caller!=ExitPolicy.class)
            throw new SecurityException("Unverified capability-restriction producer");
    }
    private static void recordRestrictionPathUnchecked(Path source){
        if(source==null)return;
        if(TranscenOrigins.transcenProtectedArchive(source.toString()))return;
        if(CAPABILITY_RESTRICTED.add(source))
            System.err.println("[reinforce2] Archive recorded as capability-restricted after verified policy denial: "+source);
    }
    private static void recordRestrictionStackUnchecked(boolean recordNearest){
        List<StackWalker.StackFrame> frames=WALKER.walk(stream->stream.collect(java.util.stream.Collectors.toList()));
        boolean recordedNearest=false;
        for(StackWalker.StackFrame frame:frames){
            Class<?> decl=frame.getDeclaringClass();
            if(decl==NativeGate.class||TranscenOrigins.transcenOwn(decl)||TranscenOrigins.transcenJdk(decl))continue;
            if(!TranscenOrigins.transcenForeign(decl))continue;
            Path source=TranscenOrigins.transcenSourceArchive(decl);
            if(source==null||TranscenOrigins.transcenProtectedArchive(source.toString()))continue;
            String mname=frame.getMethodName();
            if("<clinit>".equals(mname)||"<init>".equals(mname)){
                recordRestrictionPathUnchecked(source);
                if(recordNearest)recordedNearest=true;
            }else if(recordNearest&&!recordedNearest){
                recordRestrictionPathUnchecked(source);
                recordedNearest=true;
            }
        }
    }
    public static void recordRestriction(Path source){
        requireRestrictionProducer();
        if(source!=null&&!CAPABILITY_RESTRICTED.contains(source))recordRestrictionPathUnchecked(source);
    }
    public static void recordRestriction(Class<?> type){
        requireRestrictionProducer();
        if(type==null||TranscenOrigins.transcenOwn(type)||TranscenOrigins.transcenJdk(type))return;
        Path direct=TranscenOrigins.transcenSourceArchive(type);
        if(direct!=null){
            if(CAPABILITY_RESTRICTED.contains(direct))return;
            recordRestrictionPathUnchecked(direct);
        }
        recordRestrictionStackUnchecked(direct==null);
    }
    public static void recordRestrictionFromStack(){
        requireRestrictionProducer();
        recordRestrictionStackUnchecked(true);
    }
    public static boolean skipVerifiedStep(Class<?> owner,String site){
        Path source=TranscenOrigins.transcenSourceArchive(owner);if(source==null)return false;
        if(!REJECTED.contains(source))return false;
        if(TranscenOrigins.transcenProtectedArchive(source.toString()))return false;
        boolean present=WALKER.walk(frames->frames.anyMatch(frame->frame.getDeclaringClass()==owner));
        if(!present)throw new SecurityException("Native startup step owner absent from actual stack");
        if(LOGGED_SKIP_SITES.size()<512&&LOGGED_SKIP_SITES.add(source+"|"+site))
            System.err.println("[reinforce2] Native-dependent startup capability step suppressed after verified image denial: source="+source+" owner="+owner.getName()+" call="+site+"; original next statement executes");
        return true;
    }
    public static boolean continueStartup(Class<?> owner){
        Path source=TranscenOrigins.transcenSourceArchive(owner);if(source==null)return false;
        if(TranscenOrigins.transcenProtectedArchive(source.toString()))return false;
        if(consumeThreadJvmtiDenial()||consumeThreadLoadDenial())recordRestrictionPathUnchecked(source);
        if(!REJECTED.contains(source)&&!CAPABILITY_RESTRICTED.contains(source))return false;
        boolean executing=WALKER.walk(frames->frames.anyMatch(frame->frame.getDeclaringClass()==owner));
        if(!executing)throw new SecurityException("Native startup owner is not executing on the actual stack");
        System.err.println("[reinforce2] Denied-capability abort return continued: source="+source+" class="+owner.getName()+"; original following statements execute");
        return true;
    }
    public static boolean verifiedDenial(Throwable failure){
        Set<Throwable> seen=Collections.newSetFromMap(new IdentityHashMap<Throwable,Boolean>());
        Deque<Throwable> pending=new ArrayDeque<>();if(failure!=null)pending.add(failure);
        while(!pending.isEmpty()&&seen.size()<128){
            Throwable current=pending.removeFirst();if(!seen.add(current))continue;
            if(current instanceof OperationDenied||current instanceof ExitAborted){rememberObservedInitializerTrace(current);return true;}
            if(initializerDenial(current))return true;
            if(current instanceof Denied)for(Path source:((Denied)current).sources)if(REJECTED.contains(source)){rememberObservedInitializerTrace(current);return true;}
            if(current.getCause()!=null)pending.addLast(current.getCause());
            Collections.addAll(pending,current.getSuppressed());
        }return false;
    }
    public static Throwable recoverStep(Class<?> owner,Throwable failure,String site){
        Path source=TranscenOrigins.transcenSourceArchive(owner);
        if(source==null||TranscenOrigins.transcenProtectedArchive(source.toString()))return failure;
        if(consumeThreadJvmtiDenial()||consumeThreadLoadDenial())recordRestrictionPathUnchecked(source);

        boolean policyFailure=verifiedDenial(failure);
        boolean restricted=CAPABILITY_RESTRICTED.contains(source);
        if(!REJECTED.contains(source)&&!restricted&&!policyFailure)return failure;
        Set<Throwable> seen=Collections.newSetFromMap(new IdentityHashMap<Throwable,Boolean>());
        Deque<Throwable> pending=new ArrayDeque<>();pending.add(failure);
        while(!pending.isEmpty()&&seen.size()<128){
            Throwable current=pending.removeFirst();if(!seen.add(current))continue;
            if(current instanceof VirtualMachineError||current instanceof ThreadDeath)return failure;
            if(!verifiedDenial(current))for(StackTraceElement frame:current.getStackTrace()){
                String cls=frame.getClassName();
                if(cls.equals("transcen.reinforced.reinforce2.TransformLookupGate")
                        ||cls.equals("transcen.reinforced.reinforce2.ForgeFailurePolicy"))continue;
                if(cls.startsWith("transcen.reinforced.")||cls.startsWith("transcen.boot.")||TranscenOrigins.transcenOwnName(cls))return failure;
            }
            if(current.getCause()!=null)pending.addLast(current.getCause());
            Collections.addAll(pending,current.getSuppressed());
        }
        boolean present=WALKER.walk(frames->frames.anyMatch(frame->frame.getDeclaringClass()==owner));
        if(!present)throw new SecurityException("Native step recovery owner absent from the actual stack");

        if(policyFailure&&!REJECTED.contains(source))disable(owner);
        System.err.println("[reinforce2] Denied-capability original startup statement failed; continuing original next statement: source="+source+" owner="+owner.getName()+" call="+site+" failure="+failure);
        failure.printStackTrace(System.err);return null;
    }

    public static Object recoverNativeDefineClass(Class<?> owner, Object[] args) {
        if (owner == null || args == null) return null;
        boolean present = WALKER.walk(frames -> frames.anyMatch(frame -> frame.getDeclaringClass() == owner));
        if (!present) throw new SecurityException("Native class-definition recovery owner absent from stack");
        return ReinforcedLayer.transcenRecoverNativeDefineClass(owner, args);
    }

    public static void beforeLoad() {
        ReinforcedLayer.reinforce2ResetDeniedLoad();
    }

    public static boolean rejected(Class<?> owner, UnsatisfiedLinkError failure) {
        if(!ReinforcedLayer.reinforce2ConsumeDeniedLoad())return false;
        return !disable(owner).isEmpty();
    }

    private static Set<Path> disable(Class<?> owner){
        List<StackWalker.StackFrame> frames=WALKER.walk(stream->stream.collect(java.util.stream.Collectors.toList()));
        boolean present=false;Set<Path> sources=new HashSet<>();Set<Class<?>> callers=new HashSet<>();
        for(StackWalker.StackFrame frame:frames){Class<?> type=frame.getDeclaringClass();if(type==owner)present=true;
            if(!TranscenOrigins.transcenForeign(type))continue;
            Path source=TranscenOrigins.transcenSourceArchive(type);
            if(source==null)continue;

            if(TranscenOrigins.transcenProtectedArchive(source.toString()))continue;
            callers.add(type);sources.add(source);
        }
        if(!present)throw new SecurityException("Native denial owner is not on the actual class stack");
        boolean changed=false;
        for(Path source:sources)if(REJECTED.add(source)){changed=true;System.err.println("[reinforce2] Native capability disabled for rejected archive: "+source);}
        for(Class<?> type:callers){
            changed|=DISABLED_TYPES.add(type);
            ClassLoader loader=type.getClassLoader();
            if(loader!=null&&loader!=ClassLoader.getPlatformClassLoader()&&type.getModule().isNamed())changed|=MODULES.add(type.getModule());
            prepared(type);
        }
        for(StackWalker.StackFrame frame:frames)if(frame.getMethodName().equals("<clinit>")&&callers.contains(frame.getDeclaringClass()))
            FAILED_INITIALIZERS.computeIfAbsent(frame.getClassName(),k->ConcurrentHashMap.newKeySet()).addAll(sources);
        if(changed)for(Class<?> type:ReinforcedLayer.reinforce2Classes())prepared(type);
        return sources;
    }

    public static UnsatisfiedLinkError imageRejected(Class<?> producer){
        if(!ReinforcedLayer.reinforce2ConsumeDeniedLoad())return new UnsatisfiedLinkError("Unverified native denial marker");
        return rememberInitializerDenial(new Denied(disable(producer)));
    }
    public static Throwable propagate(Class<?> owner,Throwable failure){
        if(failure instanceof VirtualMachineError)return failure;
        if(failure instanceof ThreadDeath)return failure;
        if(!TranscenOrigins.transcenForeign(owner))return failure;
        Path ownerSource=TranscenOrigins.transcenSourceArchive(owner);
        if(ownerSource==null||TranscenOrigins.transcenProtectedArchive(ownerSource.toString()))return failure;
        if(!ReinforcedLayer.reinforce2ConsumeDeniedLoad())return failure;
        Set<Path> sources=disable(owner);
        if(sources.isEmpty())return failure;
        Denied denied=rememberInitializerDenial(new Denied(sources));denied.initCause(failure);return denied;
    }

    public static boolean affected(Class<?> type){
        Path source=TranscenOrigins.transcenSourceArchive(type);
        if(source!=null&&TranscenOrigins.transcenProtectedArchive(source.toString()))return false;
        if(DISABLED_TYPES.contains(type))return true;
        if(source!=null&&REJECTED.contains(source))return true;
        return MODULES.contains(type.getModule());
    }

    public static boolean attributable(Class<?> type,Throwable failure){
        Path source=TranscenOrigins.transcenSourceArchive(type);if(source==null)return false;
        Set<Throwable> seen=Collections.newSetFromMap(new IdentityHashMap<Throwable,Boolean>());
        boolean cached=false,direct=false;
        for(Throwable current=failure;current!=null&&seen.add(current)&&seen.size()<32;current=current.getCause()){
            if(current instanceof VirtualMachineError||current instanceof ThreadDeath)return false;
            if(current instanceof Denied&&((Denied)current).sources.contains(source))direct=true;
            if(current.getClass()==NoClassDefFoundError.class){String message=current.getMessage();
                if(message!=null&&message.startsWith("Could not initialize class ")){
                    Set<Path> proof=FAILED_INITIALIZERS.get(message.substring("Could not initialize class ".length()));
                    if(proof!=null&&proof.contains(source))cached=true;
                }
            }
        }
        if(direct||cached)return true;
        return affected(type)&&ReinforcedLayer.reinforce2ConsumeDeniedLoad();
    }

    public static void prepared(Class<?> type) {
        if (REJECTED.isEmpty()&&MODULES.isEmpty()&&DISABLED_TYPES.isEmpty())return;
        if(!TranscenOrigins.transcenForeign(type))return;
        Path archive = TranscenOrigins.transcenSourceArchive(type);

        if(archive!=null&&TranscenOrigins.transcenProtectedArchive(archive.toString()))return;
        if(!DISABLED_TYPES.contains(type)&&!MODULES.contains(type.getModule())){if(archive==null||!REJECTED.contains(archive))return;}
        if(!BOUND.add(type))return;
        int count = ReinforcedLayer.reinforce2DisableNative(type);
        if (count == -2) {
            BOUND.remove(type);
            return;
        }
        if (count < 0) {
            BOUND.remove(type);
            throw new IllegalStateException("Could not disable rejected native bindings: " + type.getName());
        }
        if (count != 0) System.err.println("[reinforce2] Native declarations disabled: "
                + type.getName() + " count=" + count+" source="+archive+" module="+type.getModule()
                +" direct="+DISABLED_TYPES.contains(type)+" sourceRejected="+(archive!=null&&REJECTED.contains(archive))
                +" moduleRejected="+MODULES.contains(type.getModule()));
    }
}
