package transcen.reinforced.reinforce2;

import java.util.*;
import java.lang.reflect.Method;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.AnalyzerAdapter;
import org.objectweb.asm.tree.*;
import transcen.reinforced.TranscenOrigins;

public final class ForgeFailurePolicy {
    private static final String SELF="transcen/reinforced/reinforce2/ForgeFailurePolicy";
    private static final String OWN_MOD_ID="transcenmod";
    private static final String BUS="net/minecraftforge/eventbus/EventBus";
    private static final String LISTENER_LIST="net/minecraftforge/eventbus/ListenerList";
    private static final String EVENT_LISTENER="net/minecraftforge/eventbus/api/IEventListener";
    private static final String HOLDERS="net/minecraftforge/registries/ObjectHolderRegistry";
    private static final String REGISTER="net/minecraftforge/registries/RegisterEvent";
    private static final String DEFERRED="net/minecraftforge/registries/DeferredRegister";
    private static final String RENDERERS="net/minecraft/client/renderer/entity/EntityRenderers";
    private static final String RELOAD="net/minecraft/server/packs/resources/ResourceManagerReloadListener";
    private static final String SIMPLE_RELOAD="net/minecraft/server/packs/resources/SimplePreparableReloadListener";
    private static final String RELOAD_INSTANCE="net/minecraft/server/packs/resources/SimpleReloadInstance";
    private static final String BARRIER="net/minecraft/server/packs/resources/PreparableReloadListener$PreparationBarrier";
    private static final String PREPARABLE="net/minecraft/server/packs/resources/PreparableReloadListener";
    private static final String GUI="net/minecraft/client/gui/GuiGraphics";
    private static final String ITEM_RENDERER="net/minecraft/client/renderer/entity/ItemRenderer";
    private static final String FML_CONTAINER="net/minecraftforge/fml/javafmlmod/FMLModContainer";
    private static final String AUTO_SUB="net/minecraftforge/fml/javafmlmod/AutomaticEventSubscriber";
    private static final String MOD_CONTAINER="net/minecraftforge/fml/ModContainer";
    private static final String MOD_LOADER="net/minecraftforge/fml/ModLoader";
    private static final String DEFERRED_WORK="net/minecraftforge/fml/DeferredWorkQueue";
    private static final String COREMOD_BASE="net/minecraftforge/coremod/transformer/CoreModBaseTransformer";
    private static final String POSE="com/mojang/blaze3d/vertex/PoseStack";
    private static final String ITEM_DRAW="(Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/level/Level;Lnet/minecraft/world/item/ItemStack;IIII)V";
    private static final String ITEM_RENDER="(Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/world/item/ItemDisplayContext;ZLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;IILnet/minecraft/client/resources/model/BakedModel;)V";
    private static final ThreadLocal<Deque<Object[]>> ITEM_SCOPES=ThreadLocal.withInitial(ArrayDeque::new);
    private static final Set<String> ITEM_ERRORS=new HashSet<>();
    private static final Set<Object> OWN_LISTENERS=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
    private static final StackWalker CALLER_WALKER=StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final java.util.concurrent.atomic.AtomicInteger UNREGISTER_DENIALS=new java.util.concurrent.atomic.AtomicInteger();
    private static final Method MISSING_METHOD;
    static {
        try{MISSING_METHOD=Object.class.getMethod("toString");}
        catch(NoSuchMethodException impossible){throw new ExceptionInInitializerError(impossible);}
    }
    private static final ClassValue<Method> MOD_ID_METHOD=new ClassValue<Method>(){
        @Override protected Method computeValue(Class<?> type){return findZeroArgMethod(type,"getModId",String.class);}
    };
    private static final ClassValue<Method> MOD_INFO_METHOD=new ClassValue<Method>(){
        @Override protected Method computeValue(Class<?> type){return findZeroArgMethod(type,"getModInfo",Object.class);}
    };
    private static final ClassValue<Method> LOADING_ERRORS_METHOD=new ClassValue<Method>(){
        @Override protected Method computeValue(Class<?> type){return findZeroArgMethod(type,"getErrors",List.class);}
    };
    private static final ClassValue<Method[]> POSE_METHODS=new ClassValue<Method[]>(){
        @Override protected Method[] computeValue(Class<?> type){
            if(!type.getName().equals(POSE.replace('/','.'))||!TranscenOrigins.transcenTrustedService(type))
                throw new SecurityException("Unverified item drawing pose type");
            try{return new Method[]{type.getMethod("m_85850_"),type.getMethod("m_85849_")};}
            catch(ReflectiveOperationException failure){throw new IllegalStateException("Item drawing pose ABI changed",failure);}
        }
    };
    private static final String RESOURCE="Lnet/minecraft/server/packs/resources/ResourceManager;";
    private static final String PROFILER="net/minecraft/util/profiling/ProfilerFiller";
    private static final String PROVIDER="net/minecraft/client/renderer/entity/EntityRendererProvider";
    private static final String BUILDER="com/google/common/collect/ImmutableMap$Builder";
    private static final String CONTEXT="L"+PROVIDER+"$Context;";
    private static final String ENTITY="Lnet/minecraft/world/entity/EntityType;";
    private ForgeFailurePolicy() {}

    public static boolean target(String name) {
        return BUS.equals(name)||LISTENER_LIST.equals(name)||HOLDERS.equals(name)||REGISTER.equals(name)||DEFERRED.equals(name)
                ||RENDERERS.equals(name)||RELOAD.equals(name)||SIMPLE_RELOAD.equals(name)||RELOAD_INSTANCE.equals(name)||GUI.equals(name)||ITEM_RENDERER.equals(name)
                ||FML_CONTAINER.equals(name)||AUTO_SUB.equals(name)||MOD_CONTAINER.equals(name)
                ||MOD_LOADER.equals(name)||DEFERRED_WORK.equals(name)||COREMOD_BASE.equals(name);
    }

    private static boolean isOwnEventTarget(Object target) {
        if (target == null) return false;
        Class<?> cls = target instanceof Class<?> ? (Class<?>) target : target.getClass();
        if (TranscenOrigins.transcenOwn(cls)) return true;
        Class<?> host = cls.getNestHost();
        return host != null && host != cls && TranscenOrigins.transcenOwn(host);
    }

    private static boolean hasForeignEventCaller() {
        return CALLER_WALKER.walk(frames -> {
            for (Iterator<StackWalker.StackFrame> it = frames.iterator(); it.hasNext(); ) {
                Class<?> cls = it.next().getDeclaringClass();
                String name = cls.getName();
                if (cls == ForgeFailurePolicy.class
                        || name.startsWith("net.minecraftforge.eventbus.")
                        || isJdkFrame(name)
                        || (cls.getClassLoader() == null && name.startsWith("transcen.reinforced.strings."))) {
                    continue;
                }
                if (TranscenOrigins.transcenOwn(cls)) return false;
                if (TranscenOrigins.transcenForeign(cls)) return true;
            }
            return false;
        });
    }

    public static void recordOwnListener(Object target, Object listener) {
        if (listener == null || !isOwnEventTarget(target)) return;
        synchronized (OWN_LISTENERS) {
            OWN_LISTENERS.add(listener);
        }
    }

    public static boolean blockForeignUnregisterTarget(Object target) {
        if (!isOwnEventTarget(target) || !hasForeignEventCaller()) return false;
        if (UNREGISTER_DENIALS.getAndIncrement() < 32) {
            String desc = target instanceof Class<?> ? ((Class<?>) target).getName() : target.getClass().getName();
            System.err.println("[reinforce2] Blocked foreign EventBus.unregister of own listener target: " + desc);
        }
        return true;
    }

    public static boolean blockForeignUnregisterListener(Object listener) {
        if (listener == null) return false;
        boolean own;
        synchronized (OWN_LISTENERS) {
            own = OWN_LISTENERS.contains(listener);
        }
        if (!own) own = isOwnEventTarget(listener);
        if (!own || !hasForeignEventCaller()) return false;
        if (UNREGISTER_DENIALS.getAndIncrement() < 32) {
            System.err.println("[reinforce2] Blocked foreign ListenerList.unregister of own listener: " + listener.getClass().getName());
        }
        return true;
    }

    private static Method findZeroArgMethod(Class<?> type,String name,Class<?> returnType){
        try{
            Method m=type.getMethod(name);
            if(returnType.isAssignableFrom(m.getReturnType()))return m;
        }catch(Throwable ignored){}
        return MISSING_METHOD;
    }

    private static String extractModId(Object value){
        if(value==null)return null;
        if(value instanceof String)return (String)value;
        if(value instanceof Map.Entry<?,?>){
            Object key=((Map.Entry<?,?>)value).getKey();
            return key instanceof String?(String)key:null;
        }
        try{
            Method idMethod=MOD_ID_METHOD.get(value.getClass());
            if(idMethod!=MISSING_METHOD){
                Object id=idMethod.invoke(value);
                if(id instanceof String)return (String)id;
            }
            Method infoMethod=MOD_INFO_METHOD.get(value.getClass());
            if(infoMethod!=MISSING_METHOD){
                Object info=infoMethod.invoke(value);
                if(info!=null&&info!=value)return extractModId(info);
            }
        }catch(Throwable ignored){}
        return null;
    }

    private static boolean isOwnContext(Object context){
        if(context==null)return false;
        if(context instanceof Class<?>)return TranscenOrigins.transcenOwn((Class<?>)context);
        if(OWN_MOD_ID.equals(extractModId(context)))return true;
        return TranscenOrigins.transcenOwn(context.getClass());
    }

    private static boolean isJdkFrame(String cls){
        return cls.startsWith("java.")||cls.startsWith("javax.")||cls.startsWith("jdk.")||cls.startsWith("sun.");
    }

    private static boolean isTransparentBridgeFrame(StackTraceElement frame){
        String cls=frame.getClassName();
        if(cls.equals("transcen.reinforced.reinforce2.TransformLookupGate")
                ||cls.equals("transcen.reinforced.reinforce2.ForgeFailurePolicy")
                ||cls.equals("transcen.reinforced.reinforce2.NativeGate")
                ||cls.equals("transcen.reinforced.reinforce2.ThreadStartPolicy")
                ||cls.equals("transcen.reinforced.reinforce2.UnsafeEntryPolicy")
                ||cls.equals("transcen.reinforced.reinforce2.ExitPolicy")
                ||cls.equals("transcen.reinforced.reinforce2.InstrumentationTransformPolicy")
                ||cls.equals("transcen.reinforced.reinforce2.ModuleResolutionPolicy")
                ||cls.equals("transcen.reinforced.reinforce2.CoremodAdmissionPolicy")
                ||cls.equals("transcen.reinforced.reinforce2.MixinAdmissionPolicy")
                ||cls.equals("transcen.reinforced.reinforce2.ServiceTransformPolicy"))return true;
        if(cls.startsWith("transcen.reinforced.strings."))return true;
        if(cls.equals("transcen.reinforced.reinforce2.OwnTargetPolicy")
                &&"loadMain".equals(frame.getMethodName()))return true;
        return false;
    }

    public static java.util.concurrent.CompletableFuture<?> guardReloadFuture(
            java.util.concurrent.CompletableFuture<?> future,Object listener,String boundary){
        if(future==null)return java.util.concurrent.CompletableFuture.completedFuture(null);
        return future.exceptionally(err->{
            Throwable root=err instanceof java.util.concurrent.CompletionException&&err.getCause()!=null?err.getCause():err;
            Throwable result=failed(root,listener,boundary);
            if(result!=null)throw new java.util.concurrent.CompletionException(result);
            return null;
        });
    }

    public static Throwable failed(Throwable failure,Object context,String boundary) {
        return failureResult(failure,context,boundary,true);
    }

    public static List<?> filterModLoadingExceptions(List<?> exceptions,String boundary){
        if(exceptions==null||exceptions.isEmpty())return exceptions;
        List<Object> kept=null;
        try{
            for(Iterator<?> it=exceptions.iterator();it.hasNext();){
                Object entry=it.next();
                if(entry instanceof Throwable){
                    if(failureResult((Throwable)entry,entry,boundary,true)==null)it.remove();
                }
            }
            return exceptions;
        }catch(UnsupportedOperationException immutable){
            kept=new ArrayList<Object>(exceptions.size());
            for(Object entry:exceptions){
                if(!(entry instanceof Throwable)||failureResult((Throwable)entry,entry,boundary,true)!=null)
                    kept.add(entry);
            }
            return kept;
        }
    }

    private static Throwable failureResult(Throwable failure,Object context,String boundary,boolean log) {
        Objects.requireNonNull(failure,"failure");
        Class<?> contextType=context instanceof Class<?>?(Class<?>)context:context==null?null:context.getClass();
        String contextModId=extractModId(context);
        String boundaryClass=null,boundaryMethod=null;
        if(boundary!=null){
            int colon=boundary.indexOf(':');
            if(colon>=0){
                String sig=boundary.substring(colon+1);
                int dot=sig.indexOf('.');
                int paren=dot>0?sig.indexOf('(',dot+1):-1;
                if(dot>0&&paren>dot+1){
                    boundaryClass=sig.substring(0,dot).replace('/','.');
                    boundaryMethod=sig.substring(dot+1,paren);
                }
            }
        }
        boolean fatal=isOwnContext(context);
        Set<Throwable> seen=Collections.newSetFromMap(new IdentityHashMap<Throwable,Boolean>());
        Deque<Throwable> pending=new ArrayDeque<>();pending.add(failure);
        while(!pending.isEmpty()) {
            Throwable current=pending.removeFirst();if(!seen.add(current))continue;
            if(seen.size()>256){fatal=true;break;}
            if(current instanceof VirtualMachineError||current instanceof ThreadDeath)fatal=true;
            if(OWN_MOD_ID.equals(extractModId(current)))fatal=true;

            if(!NativeGate.verifiedDenial(current)) {
                if(TranscenOrigins.transcenOwn(current.getClass()))fatal=true;
                StackTraceElement[] trace=current.getStackTrace();
                boolean checkedOrigin=false;
                for(StackTraceElement frame:trace){
                    String cls=frame.getClassName();
                    if(boundaryClass!=null&&cls.equals(boundaryClass)&&boundaryMethod.equals(frame.getMethodName()))break;
                    if(cls.startsWith("com.example.transcenmod.")){fatal=true;break;}
                    if(!checkedOrigin&&!isJdkFrame(cls)){
                        checkedOrigin=true;
                        if(cls.startsWith("transcen.")&&!isTransparentBridgeFrame(frame)){fatal=true;break;}
                    }
                }
            }
            Throwable cause=current.getCause();if(cause!=null)pending.addLast(cause);
            for(Throwable suppressed:current.getSuppressed())if(suppressed!=null)pending.addLast(suppressed);
            try{
                Method errorsMethod=LOADING_ERRORS_METHOD.get(current.getClass());
                if(errorsMethod!=MISSING_METHOD){
                    Object errors=errorsMethod.invoke(current);
                    if(errors instanceof List<?>){
                        for(Object nested:(List<?>)errors)
                            if(nested instanceof Throwable)pending.addLast((Throwable)nested);
                    }
                }
            }catch(Throwable ignored){}
        }
        if(log)synchronized(System.err) {
            System.err.println("[reinforce2] Forge original attempt failed: boundary="+boundary
                    +" context="+(contextModId!=null?contextModId:(contextType==null?"<null>":contextType.getName()))
                    +" disposition="+(fatal?"propagate-protection-or-fatal":"leave-failed-and-continue")
                    +"; no retry, replacement, or registration synthesized");
            failure.printStackTrace(System.err);
        }
        return fatal?failure:null;
    }

    public static void beginItemRender(Object pose){
        if(pose==null){ITEM_SCOPES.get().addLast(new Object[]{null,null,null});return;}
        Method[] methods=POSE_METHODS.get(pose.getClass());
        try{ITEM_SCOPES.get().addLast(new Object[]{pose,methods[0].invoke(pose),methods});}
        catch(ReflectiveOperationException failure){throw new IllegalStateException("Could not capture item drawing pose",failure);}
    }
    private static Object[] takeItemScope(){
        Deque<Object[]> scopes=ITEM_SCOPES.get();Object[] scope=scopes.pollLast();
        if(scopes.isEmpty())ITEM_SCOPES.remove();
        if(scope==null)throw new IllegalStateException("Item drawing boundary lost its pose checkpoint");
        return scope;
    }
    private static void restoreItemPose(Object[] scope){
        Object pose=scope[0],marker=scope[1];if(pose==null)return;
        Method[] methods=(Method[])scope[2];
        try{
            int popped=0;
            while(methods[0].invoke(pose)!=marker){
                if(++popped>4096)throw new IllegalStateException("Item drawing pose checkpoint was destroyed");
                methods[1].invoke(pose);
            }
        }catch(ReflectiveOperationException failure){throw new IllegalStateException("Could not unwind failed item drawing pose",failure);}
    }
    public static void endItemRender(){restoreItemPose(takeItemScope());}
    public static Throwable itemRenderFailed(Throwable failure,String boundary){
        Object[] scope=takeItemScope();
        Throwable result=failureResult(failure,null,boundary,false);
        restoreItemPose(scope);
        if(result!=null)return failureResult(failure,null,boundary,true);

        StackTraceElement[] trace=failure.getStackTrace();
        String key=failure.getClass().getName()+":"+(trace.length==0?"":trace[0].toString());
        boolean log;
        synchronized(ITEM_ERRORS){log=ITEM_ERRORS.size()<32&&ITEM_ERRORS.add(key);}
        if(log)synchronized(System.err){
            System.err.println("[reinforce2] Item drawing attempt failed; skipping this draw and continuing the next slot; pose restored; no item replacement or registration");
            failure.printStackTrace(System.err);
        }
        return null;
    }

    public static byte[] weave(byte[] original) {
        ClassReader reader=new ClassReader(original);String owner=reader.getClassName();
        if(!target(owner))return null;
        ClassNode type=new ClassNode();reader.accept(type,ClassReader.EXPAND_FRAMES);

        for(MethodNode method:type.methods)for(AbstractInsnNode instruction:method.instructions)
            if(instruction instanceof MethodInsnNode&&((MethodInsnNode)instruction).owner.equals(SELF)
                    &&(((MethodInsnNode)instruction).name.equals("failed")
                        ||((MethodInsnNode)instruction).name.equals("beginItemRender")
                        ||((MethodInsnNode)instruction).name.equals("filterModLoadingExceptions")
                        ||((MethodInsnNode)instruction).name.equals("blockForeignUnregisterListener")))return original;
        int dispatches=0,holders=0,updates=0,registrations=0,rendererFactories=0,reloadCallbacks=0,itemDraws=0,itemRenders=0;
        int fmlConstructs=0,fmlEvents=0,fmlConfigs=0,autoSubs=0,mcTransitions=0,mcCompletes=0,mcConfigs=0;
        int loaderFilters=0,loaderWaits=0,loaderInlines=0,loaderBuilds=0,loaderEvents=0,deferredWork=0,coremods=0;
        int busAdds=0,busUnregisters=0,listenerUnregisters=0;
        for(MethodNode method:type.methods) {
            if((method.access&(Opcodes.ACC_ABSTRACT|Opcodes.ACC_NATIVE))!=0)continue;
            if(owner.equals(LISTENER_LIST)){
                if(method.name.equals("unregister")&&(method.access&Opcodes.ACC_STATIC)==0
                        &&method.desc.equals("(IL"+EVENT_LISTENER+";)V")){
                    LabelNode allow=new LabelNode();
                    InsnList guard=new InsnList();
                    guard.add(new VarInsnNode(Opcodes.ALOAD,2));
                    guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"blockForeignUnregisterListener","(Ljava/lang/Object;)Z",false));
                    guard.add(new JumpInsnNode(Opcodes.IFEQ,allow));
                    guard.add(new InsnNode(Opcodes.RETURN));
                    guard.add(allow);
                    guard.add(new FrameNode(Opcodes.F_NEW,3,new Object[]{LISTENER_LIST,Opcodes.INTEGER,EVENT_LISTENER},0,new Object[0]));
                    method.instructions.insert(guard);
                    listenerUnregisters++;
                }else if(method.name.equals("unregisterAll")&&(method.access&Opcodes.ACC_STATIC)!=0
                        &&method.desc.equals("(IL"+EVENT_LISTENER+";)V")){
                    LabelNode allow=new LabelNode();
                    InsnList guard=new InsnList();
                    guard.add(new VarInsnNode(Opcodes.ALOAD,1));
                    guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"blockForeignUnregisterListener","(Ljava/lang/Object;)Z",false));
                    guard.add(new JumpInsnNode(Opcodes.IFEQ,allow));
                    guard.add(new InsnNode(Opcodes.RETURN));
                    guard.add(allow);
                    guard.add(new FrameNode(Opcodes.F_NEW,2,new Object[]{Opcodes.INTEGER,EVENT_LISTENER},0,new Object[0]));
                    method.instructions.insert(guard);
                    listenerUnregisters++;
                }
                continue;
            }
            if(owner.equals(GUI)){
                if(method.name.equals("m_280405_")&&method.desc.equals(ITEM_DRAW)&&(method.access&Opcodes.ACC_STATIC)==0){
                    int poseFields=0;for(FieldNode field:type.fields)if(field.name.equals("f_279612_")&&field.desc.equals("L"+POSE+";"))poseFields++;
                    if(poseFields!=1)throw new IllegalStateException("GuiGraphics pose field ABI changed");
                    guardItemMethod(method,"item-draw:"+owner+"."+method.name+method.desc);itemDraws++;
                }
                continue;
            }
            if(owner.equals(ITEM_RENDERER)){
                if(method.name.equals("m_115143_")&&method.desc.equals(ITEM_RENDER)&&(method.access&Opcodes.ACC_STATIC)==0){
                    if(writesLocal(method,4))throw new IllegalStateException("ItemRenderer.render mutates PoseStack local 4");
                    guardItemRenderMethod(method,"item-render:"+owner+"."+method.name+method.desc);itemRenders++;
                }
                continue;
            }
            if(owner.equals(RENDERERS)) {
                if(rendererFactory(method)) {
                    guardMethod(method,"entity-renderer-factory:"+owner+"."+method.name+method.desc);
                    rendererFactories++;
                }
                continue;
            }
            if(owner.equals(AUTO_SUB)) {
                if((method.access&Opcodes.ACC_STATIC)!=0&&method.name.startsWith("lambda$inject$")
                        &&method.desc.equals("(Ljava/util/Map;Lnet/minecraftforge/fml/ModContainer;Ljava/lang/ClassLoader;Lnet/minecraftforge/forgespi/language/ModFileScanData$AnnotationData;)V")) {
                    guardMethodWithContext(method,1,MOD_CONTAINER,"fml-auto-subscriber:"+owner+"."+method.name+method.desc);
                    autoSubs++;
                }
                continue;
            }
            if(owner.equals(FML_CONTAINER)) {
                if((method.access&Opcodes.ACC_STATIC)==0&&method.name.equals("constructMod")&&method.desc.equals("()V")) {
                    guardMethodWithContext(method,0,FML_CONTAINER,"fml-construct-mod:"+owner+"."+method.name+method.desc);
                    method.instructions.insert(new MethodInsnNode(Opcodes.INVOKESTATIC,
                            "transcen/reinforced/reinforce2/NativeGate","resetThreadJvmtiDenial","()V",false));
                    fmlConstructs++;
                } else if((method.access&Opcodes.ACC_STATIC)==0&&method.name.equals("acceptEvent")
                        &&method.desc.equals("(Lnet/minecraftforge/eventbus/api/Event;)V")) {
                    guardMethodWithContext(method,0,FML_CONTAINER,"fml-mod-event:"+owner+"."+method.name+method.desc);
                    fmlEvents++;
                } else if((method.access&Opcodes.ACC_STATIC)==0&&method.desc.equals("(Lnet/minecraftforge/fml/config/IConfigEvent;)V")) {
                    guardMethodWithContext(method,0,FML_CONTAINER,"fml-config-event:"+owner+"."+method.name+method.desc);
                    fmlConfigs++;
                }
                continue;
            }
            if(owner.equals(MOD_CONTAINER)) {
                if((method.access&Opcodes.ACC_STATIC)!=0&&method.name.startsWith("lambda$buildTransitionHandler$")
                        &&method.desc.equals("(Lnet/minecraftforge/fml/ModContainer;Lnet/minecraftforge/fml/IModStateTransition$EventGenerator;)V")) {
                    guardMethodWithContext(method,0,MOD_CONTAINER,"fml-transition-step:"+owner+"."+method.name+method.desc);
                    mcTransitions++;
                } else if((method.access&Opcodes.ACC_STATIC)!=0&&method.name.startsWith("lambda$buildTransitionHandler$")
                        &&method.desc.equals("(Lnet/minecraftforge/fml/ModContainer;Ljava/util/function/BiFunction;Lnet/minecraftforge/fml/loading/progress/ProgressMeter;Ljava/lang/Void;Ljava/lang/Throwable;)V")) {
                    guardTransitionComplete(method,"fml-transition-complete:"+owner+"."+method.name+method.desc);
                    mcCompletes++;
                } else if((method.access&Opcodes.ACC_STATIC)==0&&method.name.equals("dispatchConfigEvent")
                        &&method.desc.equals("(Lnet/minecraftforge/fml/config/IConfigEvent;)V")) {
                    guardMethodWithContext(method,0,MOD_CONTAINER,"fml-dispatch-config:"+owner+"."+method.name+method.desc);
                    mcConfigs++;
                }
                continue;
            }
            if(owner.equals(DEFERRED_WORK)) {
                if((method.access&Opcodes.ACC_STATIC)!=0&&method.name.equals("captureException")
                        &&method.desc.equals("(Ljava/lang/String;Ljava/lang/RuntimeException;Ljava/lang/Throwable;)Ljava/lang/Object;")) {
                    guardDeferredWorkCapture(method,"fml-deferred-work:"+owner+"."+method.name+method.desc);
                    deferredWork++;
                }
                continue;
            }
            if(owner.equals(COREMOD_BASE)) {
                if((method.access&Opcodes.ACC_STATIC)==0&&method.name.equals("transform")
                        &&method.desc.equals("(Ljava/lang/Object;Lcpw/mods/modlauncher/api/ITransformerVotingContext;)Ljava/lang/Object;")) {
                    guardCoremodTransform(method,"coremod-transform:"+owner+"."+method.name+method.desc);
                    coremods++;
                }
                continue;
            }
            if(owner.equals(SIMPLE_RELOAD)) {
                if((method.access&Opcodes.ACC_STATIC)==0&&method.desc.equals("("+RESOURCE+"L"+PROFILER+";Ljava/lang/Object;)V")) {
                    guardMethodWithContext(method,0,SIMPLE_RELOAD,"simple-reload-apply:"+owner+"."+method.name+method.desc);
                    reloadCallbacks++;
                } else if((method.access&Opcodes.ACC_STATIC)==0&&method.desc.equals("("+RESOURCE+"L"+PROFILER+";)Ljava/lang/Object;")) {
                    guardObjectMethodWithContext(method,0,SIMPLE_RELOAD,"simple-reload-prepare:"+owner+"."+method.name+method.desc);
                    reloadCallbacks++;
                }
                continue;
            }
            if(owner.equals(RELOAD_INSTANCE)) {
                if((method.access&Opcodes.ACC_STATIC)!=0
                        &&method.desc.equals("(Ljava/util/concurrent/Executor;L"+BARRIER+";"+RESOURCE+"L"+PREPARABLE+";Ljava/util/concurrent/Executor;Ljava/util/concurrent/Executor;)Ljava/util/concurrent/CompletableFuture;")) {
                    guardPreparableReload(method,"preparable-reload:"+owner+"."+method.name+method.desc);
                    reloadCallbacks++;
                }
                continue;
            }
            if(owner.equals(MOD_LOADER)) {
                if((method.access&Opcodes.ACC_STATIC)==0&&method.name.equals("gatherAndInitializeMods")) {
                    loaderFilters+=filterModLoaderExceptions(method,"fml-modloader-exceptions:"+owner+"."+method.name+method.desc);
                } else if((method.access&Opcodes.ACC_STATIC)==0&&method.name.equals("waitForTransition")
                        &&method.desc.equals("(Lnet/minecraftforge/fml/IModLoadingState;Lnet/minecraftforge/fml/ModWorkManager$DrivenExecutor;Ljava/lang/Runnable;Ljava/util/concurrent/CompletableFuture;)V")) {
                    guardWaitForTransition(method,"fml-wait-transition:"+owner+"."+method.name+method.desc);
                    loaderWaits++;
                } else if((method.access&Opcodes.ACC_STATIC)==0&&method.name.equals("handleInlineTransition")
                        &&method.desc.equals("(Ljava/util/function/Consumer;Lnet/minecraftforge/fml/IModLoadingState;Lnet/minecraftforge/fml/ModWorkManager$DrivenExecutor;Ljava/lang/Runnable;)V")) {
                    Map<MethodInsnNode,Snapshot> snapshots=snapshots(owner,method);
                    for(AbstractInsnNode instruction:method.instructions.toArray()) {
                        if(!(instruction instanceof MethodInsnNode))continue;
                        MethodInsnNode call=(MethodInsnNode)instruction;
                        if(call.owner.equals("java/util/function/Consumer")&&call.name.equals("accept")
                                &&call.desc.equals("(Ljava/lang/Object;)V")) {
                            guardCall(method,call,snapshots.get(call),0,"fml-inline-transition:"+owner+"."+method.name+method.desc);
                            loaderInlines++;
                        }
                    }
                } else if((method.access&Opcodes.ACC_STATIC)==0&&method.name.equals("buildModContainerFromTOML")
                        &&method.desc.equals("(Lnet/minecraftforge/forgespi/locating/IModFile;Ljava/util/Map;Ljava/util/Map$Entry;)Lnet/minecraftforge/fml/ModContainer;")) {
                    guardBuildModContainer(method,"fml-build-container:"+owner+"."+method.name+method.desc);
                    loaderBuilds++;
                } else if((method.access&Opcodes.ACC_STATIC)!=0
                        &&((method.name.startsWith("lambda$runEventGenerator$")&&method.desc.equals("(Ljava/util/function/Function;Lnet/minecraftforge/fml/ModContainer;)V"))
                            ||(method.name.startsWith("lambda$postEvent$")&&method.desc.equals("(Lnet/minecraftforge/eventbus/api/Event;Lnet/minecraftforge/fml/ModContainer;)V"))
                            ||(method.name.startsWith("lambda$postEventWithReturn$")&&method.desc.equals("(Lnet/minecraftforge/eventbus/api/Event;Lnet/minecraftforge/fml/ModContainer;)V")))) {
                    guardMethodWithContext(method,1,MOD_CONTAINER,"fml-loader-event:"+owner+"."+method.name+method.desc);
                    loaderEvents++;
                } else if((method.access&Opcodes.ACC_STATIC)!=0&&method.name.startsWith("lambda$postEventWithWrapInModOrder$")
                        &&method.desc.equals("(Ljava/util/function/BiConsumer;Lnet/minecraftforge/eventbus/api/Event;Ljava/util/function/BiConsumer;Lnet/minecraftforge/fml/ModContainer;)V")) {
                    Map<MethodInsnNode,Snapshot> snapshots=snapshots(owner,method);
                    for(AbstractInsnNode instruction:method.instructions.toArray()) {
                        if(!(instruction instanceof MethodInsnNode))continue;
                        MethodInsnNode call=(MethodInsnNode)instruction;
                        if(call.owner.equals(MOD_CONTAINER)&&call.name.equals("acceptEvent")
                                &&call.desc.equals("(Lnet/minecraftforge/eventbus/api/Event;)V")) {
                            guardCall(method,call,snapshots.get(call),0,"fml-loader-event-wrap:"+owner+"."+method.name+method.desc);
                            loaderEvents++;
                        }
                    }
                }
                continue;
            }
            Map<MethodInsnNode,Snapshot> snapshots=snapshots(owner,method);
            for(AbstractInsnNode instruction:method.instructions.toArray()) {
                if(!(instruction instanceof MethodInsnNode))continue;
                MethodInsnNode call=(MethodInsnNode)instruction;int context=-1;String boundary=null;
                if(owner.equals(BUS)&&method.name.equals("post")
                        &&call.owner.equals("net/minecraftforge/eventbus/api/IEventBusInvokeDispatcher")
                        &&call.name.equals("invoke")
                        &&call.desc.equals("(Lnet/minecraftforge/eventbus/api/IEventListener;Lnet/minecraftforge/eventbus/api/Event;)V")) {
                    context=1;boundary="event-listener";dispatches++;
                } else if(owner.equals(HOLDERS)&&method.name.startsWith("lambda$applyObjectHolders$")
                        &&call.owner.equals("java/util/function/Consumer")&&call.name.equals("accept")
                        &&call.desc.equals("(Ljava/lang/Object;)V")) {
                    context=0;boundary="object-holder";holders++;
                } else if(owner.equals(DEFERRED)&&method.name.equals("addEntries")
                        &&call.owner.equals("net/minecraftforge/registries/RegistryObject")
                        &&call.name.equals("updateReference")
                        &&call.desc.equals("(Lnet/minecraftforge/registries/RegisterEvent;)V")) {
                    context=0;boundary="deferred-entry-reference";updates++;
                }
                if(owner.equals(RELOAD)&&(method.access&Opcodes.ACC_STATIC)==0
                        &&method.desc.equals("(L"+PROFILER+";"+RESOURCE+")V")
                        &&call.getOpcode()==Opcodes.INVOKEINTERFACE&&call.owner.equals(RELOAD)
                        &&call.desc.equals("("+RESOURCE+")V")) {
                    context=0;boundary="resource-reload-listener";reloadCallbacks++;
                }
                if(boundary!=null)guardCall(method,call,snapshots.get(call),context,boundary+":"+owner+"."+method.name+method.desc);
            }
            if(owner.equals(BUS)){
                if(method.name.equals("addToListeners")&&(method.access&Opcodes.ACC_STATIC)==0
                        &&method.desc.equals("(Ljava/lang/Object;Ljava/lang/Class;L"+EVENT_LISTENER+";Lnet/minecraftforge/eventbus/api/EventPriority;)V")){
                    InsnList hook=new InsnList();
                    hook.add(new VarInsnNode(Opcodes.ALOAD,1));
                    hook.add(new VarInsnNode(Opcodes.ALOAD,3));
                    hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"recordOwnListener","(Ljava/lang/Object;Ljava/lang/Object;)V",false));
                    method.instructions.insert(hook);
                    busAdds++;
                }else if(method.name.equals("unregister")&&(method.access&Opcodes.ACC_STATIC)==0
                        &&method.desc.equals("(Ljava/lang/Object;)V")){
                    LabelNode allow=new LabelNode();
                    InsnList guard=new InsnList();
                    guard.add(new VarInsnNode(Opcodes.ALOAD,1));
                    guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"blockForeignUnregisterTarget","(Ljava/lang/Object;)Z",false));
                    guard.add(new JumpInsnNode(Opcodes.IFEQ,allow));
                    guard.add(new InsnNode(Opcodes.RETURN));
                    guard.add(allow);
                    guard.add(new FrameNode(Opcodes.F_NEW,2,new Object[]{BUS,"java/lang/Object"},0,new Object[0]));
                    method.instructions.insert(guard);
                    busUnregisters++;
                }
            }
            boolean wrap=owner.equals(BUS)&&(method.name.equals("registerListener")
                    ||(method.access&Opcodes.ACC_PUBLIC)!=0&&(method.name.equals("register")
                        ||method.name.equals("addListener")||method.name.equals("addGenericListener")))
                    ||owner.equals(REGISTER)&&method.name.equals("register")&&(method.access&Opcodes.ACC_PUBLIC)!=0;
            if(wrap&&Type.getReturnType(method.desc).getSort()==Type.VOID) {
                guardMethod(method,(owner.equals(REGISTER)?"registry-entry:":"listener-registration:")+owner+"."+method.name+method.desc);
                registrations++;
            }
        }

        if(owner.equals(BUS)&&(dispatches!=1||registrations<2||busAdds!=1||busUnregisters!=1)
                ||owner.equals(LISTENER_LIST)&&listenerUnregisters!=2
                ||owner.equals(HOLDERS)&&holders!=1
                ||owner.equals(REGISTER)&&registrations!=2
                ||owner.equals(DEFERRED)&&updates!=1
                ||owner.equals(RENDERERS)&&rendererFactories!=2
                ||owner.equals(RELOAD)&&reloadCallbacks!=1
                ||owner.equals(SIMPLE_RELOAD)&&reloadCallbacks!=2
                ||owner.equals(RELOAD_INSTANCE)&&reloadCallbacks!=1
                ||owner.equals(GUI)&&itemDraws!=1
                ||owner.equals(ITEM_RENDERER)&&itemRenders!=1
                ||owner.equals(AUTO_SUB)&&autoSubs!=1
                ||owner.equals(FML_CONTAINER)&&(fmlConstructs!=1||fmlEvents!=1||fmlConfigs!=1)
                ||owner.equals(MOD_CONTAINER)&&(mcTransitions!=1||mcCompletes!=1||mcConfigs!=1)
                ||owner.equals(MOD_LOADER)&&(loaderFilters<2||loaderWaits!=1||loaderInlines!=1||loaderBuilds!=1||loaderEvents!=4)
                ||owner.equals(DEFERRED_WORK)&&deferredWork!=1
                ||owner.equals(COREMOD_BASE)&&coremods!=1)
            throw new IllegalStateException("Forge per-attempt compatibility boundary changed: "+owner
                    +" dispatch="+dispatches+" holder="+holders+" update="+updates+" registration="+registrations
                    +" busGuard=("+busAdds+","+busUnregisters+") listenerUnreg="+listenerUnregisters
                    +" rendererFactory="+rendererFactories+" reloadCallback="+reloadCallbacks+" itemDraw="+itemDraws+" itemRender="+itemRenders
                    +" autoSub="+autoSubs+" fml=("+fmlConstructs+","+fmlEvents+","+fmlConfigs+")"
                    +" mc=("+mcTransitions+","+mcCompletes+","+mcConfigs+")"
                    +" loader=("+loaderFilters+","+loaderWaits+","+loaderInlines+","+loaderBuilds+","+loaderEvents+")"
                    +" deferredWork="+deferredWork+" coremod="+coremods);

        for(MethodNode method:type.methods){FrameNode pending=null;for(AbstractInsnNode instruction:method.instructions.toArray()){
            if(instruction instanceof FrameNode){if(pending!=null)method.instructions.remove(pending);pending=(FrameNode)instruction;}
            else if(instruction.getOpcode()>=0)pending=null;
        }}
        ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);type.accept(writer);
        System.err.println("[reinforce2] Forge per-attempt boundaries installed: "+owner
                +" dispatch="+dispatches+" holder="+holders+" update="+updates+" registration="+registrations
                +" busGuard=("+busAdds+","+busUnregisters+") listenerUnreg="+listenerUnregisters
                +" rendererFactory="+rendererFactories+" reloadCallback="+reloadCallbacks+" itemDraw="+itemDraws+" itemRender="+itemRenders
                +" autoSub="+autoSubs+" fml=("+fmlConstructs+","+fmlEvents+","+fmlConfigs+")"
                +" mc=("+mcTransitions+","+mcCompletes+","+mcConfigs+")"
                +" loader=("+loaderFilters+","+loaderWaits+","+loaderInlines+","+loaderBuilds+","+loaderEvents+")"
                +" deferredWork="+deferredWork+" coremod="+coremods);
        return writer.toByteArray();
    }

    private static boolean writesLocal(MethodNode method,int slot){
        for(AbstractInsnNode insn:method.instructions){
            if(insn instanceof VarInsnNode){
                VarInsnNode v=(VarInsnNode)insn;
                int op=v.getOpcode();
                if(v.var==slot&&(op==Opcodes.ISTORE||op==Opcodes.LSTORE||op==Opcodes.FSTORE||op==Opcodes.DSTORE||op==Opcodes.ASTORE))return true;
            }else if(insn instanceof IincInsnNode&&((IincInsnNode)insn).var==slot)return true;
        }
        return false;
    }

    private static void guardMethodWithContext(MethodNode method,int contextSlot,String contextType,String boundary){
        if(writesLocal(method,contextSlot))throw new IllegalStateException("Forge boundary mutates context local "+contextSlot+": "+boundary);
        Object[] locals=new Object[contextSlot+1];
        Arrays.fill(locals,Opcodes.TOP);
        locals[contextSlot]=contextType;
        LabelNode begin=new LabelNode(),end=new LabelNode(),handler=new LabelNode(),rethrow=new LabelNode();
        method.instructions.insert(begin);
        InsnList after=new InsnList();after.add(end);after.add(handler);
        after.add(new FrameNode(Opcodes.F_NEW,locals.length,locals,1,new Object[]{"java/lang/Throwable"}));
        after.add(new VarInsnNode(Opcodes.ALOAD,contextSlot));after.add(new LdcInsnNode(boundary));
        after.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"failed","(Ljava/lang/Throwable;Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Throwable;",false));
        after.add(new InsnNode(Opcodes.DUP));after.add(new JumpInsnNode(Opcodes.IFNONNULL,rethrow));
        after.add(new InsnNode(Opcodes.POP));after.add(new InsnNode(Opcodes.RETURN));
        after.add(rethrow);
        after.add(new FrameNode(Opcodes.F_NEW,locals.length,locals,1,new Object[]{"java/lang/Throwable"}));
        after.add(new InsnNode(Opcodes.ATHROW));
        method.instructions.add(after);
        method.tryCatchBlocks.add(new TryCatchBlockNode(begin,end,handler,"java/lang/Throwable"));
    }

    private static void guardObjectMethodWithContext(MethodNode method,int contextSlot,String contextType,String boundary){
        if(writesLocal(method,contextSlot))throw new IllegalStateException("Forge boundary mutates context local "+contextSlot+": "+boundary);
        Object[] locals=new Object[contextSlot+1];
        Arrays.fill(locals,Opcodes.TOP);
        locals[contextSlot]=contextType;
        LabelNode begin=new LabelNode(),end=new LabelNode(),handler=new LabelNode(),rethrow=new LabelNode();
        method.instructions.insert(begin);
        InsnList after=new InsnList();after.add(end);after.add(handler);
        after.add(new FrameNode(Opcodes.F_NEW,locals.length,locals,1,new Object[]{"java/lang/Throwable"}));
        after.add(new VarInsnNode(Opcodes.ALOAD,contextSlot));after.add(new LdcInsnNode(boundary));
        after.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"failed","(Ljava/lang/Throwable;Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Throwable;",false));
        after.add(new InsnNode(Opcodes.DUP));after.add(new JumpInsnNode(Opcodes.IFNONNULL,rethrow));
        after.add(new InsnNode(Opcodes.POP));after.add(new InsnNode(Opcodes.ACONST_NULL));after.add(new InsnNode(Opcodes.ARETURN));
        after.add(rethrow);
        after.add(new FrameNode(Opcodes.F_NEW,locals.length,locals,1,new Object[]{"java/lang/Throwable"}));
        after.add(new InsnNode(Opcodes.ATHROW));
        method.instructions.add(after);
        method.tryCatchBlocks.add(new TryCatchBlockNode(begin,end,handler,"java/lang/Throwable"));
    }

    private static void guardPreparableReload(MethodNode method,String boundary){
        if(writesLocal(method,1)||writesLocal(method,3))
            throw new IllegalStateException("SimpleReloadInstance mutates barrier/listener locals: "+boundary);
        for(AbstractInsnNode ins:method.instructions.toArray()){
            if(ins.getOpcode()==Opcodes.ARETURN){
                InsnList wrap=new InsnList();
                wrap.add(new VarInsnNode(Opcodes.ALOAD,3));
                wrap.add(new LdcInsnNode(boundary));
                wrap.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"guardReloadFuture",
                        "(Ljava/util/concurrent/CompletableFuture;Ljava/lang/Object;Ljava/lang/String;)Ljava/util/concurrent/CompletableFuture;",false));
                method.instructions.insertBefore(ins,wrap);
            }
        }
        Object[] locals=new Object[]{Opcodes.TOP,BARRIER,Opcodes.TOP,PREPARABLE};
        LabelNode begin=new LabelNode(),end=new LabelNode(),handler=new LabelNode(),rethrow=new LabelNode();
        method.instructions.insert(begin);
        InsnList after=new InsnList();after.add(end);after.add(handler);
        after.add(new FrameNode(Opcodes.F_NEW,locals.length,locals,1,new Object[]{"java/lang/Throwable"}));
        after.add(new VarInsnNode(Opcodes.ALOAD,3));after.add(new LdcInsnNode(boundary));
        after.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"failed","(Ljava/lang/Throwable;Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Throwable;",false));
        after.add(new InsnNode(Opcodes.DUP));after.add(new JumpInsnNode(Opcodes.IFNONNULL,rethrow));
        after.add(new InsnNode(Opcodes.POP));
        after.add(new VarInsnNode(Opcodes.ALOAD,1));
        after.add(new InsnNode(Opcodes.ACONST_NULL));
        after.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE,BARRIER,"m_6769_","(Ljava/lang/Object;)Ljava/util/concurrent/CompletableFuture;",true));
        after.add(new InsnNode(Opcodes.ARETURN));
        after.add(rethrow);
        after.add(new FrameNode(Opcodes.F_NEW,locals.length,locals,1,new Object[]{"java/lang/Throwable"}));
        after.add(new InsnNode(Opcodes.ATHROW));
        method.instructions.add(after);
        method.tryCatchBlocks.add(new TryCatchBlockNode(begin,end,handler,"java/lang/Throwable"));
    }

    private static void guardTransitionComplete(MethodNode method,String boundary){
        LabelNode done=new LabelNode();
        InsnList prefix=new InsnList();
        prefix.add(new VarInsnNode(Opcodes.ALOAD,4));
        prefix.add(new JumpInsnNode(Opcodes.IFNULL,done));
        prefix.add(new VarInsnNode(Opcodes.ALOAD,4));
        prefix.add(new VarInsnNode(Opcodes.ALOAD,0));
        prefix.add(new LdcInsnNode(boundary));
        prefix.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"failed","(Ljava/lang/Throwable;Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Throwable;",false));
        prefix.add(new VarInsnNode(Opcodes.ASTORE,4));
        prefix.add(done);
        prefix.add(new FrameNode(Opcodes.F_NEW,5,new Object[]{
                MOD_CONTAINER,"java/util/function/BiFunction",
                "net/minecraftforge/fml/loading/progress/ProgressMeter",
                "java/lang/Void","java/lang/Throwable"},0,new Object[0]));
        method.instructions.insert(prefix);
    }

    private static void guardDeferredWorkCapture(MethodNode method,String boundary){
        LabelNode keep=new LabelNode();
        InsnList prefix=new InsnList();
        prefix.add(new VarInsnNode(Opcodes.ALOAD,2));
        prefix.add(new VarInsnNode(Opcodes.ALOAD,0));
        prefix.add(new LdcInsnNode(boundary));
        prefix.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"failed","(Ljava/lang/Throwable;Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Throwable;",false));
        prefix.add(new JumpInsnNode(Opcodes.IFNONNULL,keep));
        prefix.add(new InsnNode(Opcodes.ACONST_NULL));
        prefix.add(new InsnNode(Opcodes.ARETURN));
        prefix.add(keep);
        prefix.add(new FrameNode(Opcodes.F_NEW,3,new Object[]{
                "java/lang/String","java/lang/RuntimeException","java/lang/Throwable"},0,new Object[0]));
        method.instructions.insert(prefix);
    }

    private static int filterModLoaderExceptions(MethodNode method,String boundary){
        int count=0;
        for(AbstractInsnNode insn:method.instructions.toArray()){
            if(!(insn instanceof FieldInsnNode))continue;
            FieldInsnNode f=(FieldInsnNode)insn;
            if(f.getOpcode()!=Opcodes.GETFIELD||!f.owner.equals(MOD_LOADER)
                    ||!f.name.equals("loadingExceptions")||!f.desc.equals("Ljava/util/List;"))continue;
            AbstractInsnNode next=f.getNext();
            while(next!=null&&next.getOpcode()<0)next=next.getNext();
            if(!(next instanceof MethodInsnNode))continue;
            MethodInsnNode m=(MethodInsnNode)next;
            if(m.owner.equals("java/util/List")&&m.name.equals("isEmpty")&&m.desc.equals("()Z")){
                InsnList filter=new InsnList();
                filter.add(new LdcInsnNode(boundary));
                filter.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"filterModLoadingExceptions",
                        "(Ljava/util/List;Ljava/lang/String;)Ljava/util/List;",false));
                method.instructions.insert(f,filter);
                count++;
            }
        }
        return count;
    }

    private static void guardWaitForTransition(MethodNode method,String boundary){
        if(writesLocal(method,0))throw new IllegalStateException("ModLoader.waitForTransition mutates this");
        Object[] locals=new Object[]{MOD_LOADER};
        LabelNode begin=new LabelNode(),end=new LabelNode(),handler=new LabelNode(),rethrow=new LabelNode();
        method.instructions.insert(begin);
        InsnList after=new InsnList();after.add(end);after.add(handler);
        after.add(new FrameNode(Opcodes.F_NEW,locals.length,locals,1,new Object[]{"java/lang/Throwable"}));
        after.add(new InsnNode(Opcodes.ACONST_NULL));after.add(new LdcInsnNode(boundary));
        after.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"failed","(Ljava/lang/Throwable;Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Throwable;",false));
        after.add(new InsnNode(Opcodes.DUP));after.add(new JumpInsnNode(Opcodes.IFNONNULL,rethrow));
        after.add(new InsnNode(Opcodes.POP));
        after.add(new VarInsnNode(Opcodes.ALOAD,0));
        after.add(new InsnNode(Opcodes.ICONST_1));
        after.add(new FieldInsnNode(Opcodes.PUTFIELD,MOD_LOADER,"loadingStateValid","Z"));
        after.add(new InsnNode(Opcodes.RETURN));
        after.add(rethrow);
        after.add(new FrameNode(Opcodes.F_NEW,locals.length,locals,1,new Object[]{"java/lang/Throwable"}));
        after.add(new InsnNode(Opcodes.ATHROW));
        method.instructions.add(after);
        method.tryCatchBlocks.add(new TryCatchBlockNode(begin,end,handler,"java/lang/Throwable"));
    }

    private static void guardBuildModContainer(MethodNode method,String boundary){
        if(writesLocal(method,3))throw new IllegalStateException("ModLoader.buildModContainerFromTOML mutates entry slot");
        Object[] locals=new Object[]{Opcodes.TOP,Opcodes.TOP,Opcodes.TOP,"java/util/Map$Entry"};
        LabelNode begin=new LabelNode(),end=new LabelNode(),handler=new LabelNode(),rethrow=new LabelNode();
        method.instructions.insert(begin);
        InsnList after=new InsnList();after.add(end);after.add(handler);
        after.add(new FrameNode(Opcodes.F_NEW,locals.length,locals,1,new Object[]{"java/lang/Throwable"}));
        after.add(new VarInsnNode(Opcodes.ALOAD,3));after.add(new LdcInsnNode(boundary));
        after.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"failed","(Ljava/lang/Throwable;Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Throwable;",false));
        after.add(new InsnNode(Opcodes.DUP));after.add(new JumpInsnNode(Opcodes.IFNONNULL,rethrow));
        after.add(new InsnNode(Opcodes.POP));
        after.add(new TypeInsnNode(Opcodes.NEW,MOD_LOADER+"$ErroredModContainer"));
        after.add(new InsnNode(Opcodes.DUP));
        after.add(new MethodInsnNode(Opcodes.INVOKESPECIAL,MOD_LOADER+"$ErroredModContainer","<init>","()V",false));
        after.add(new InsnNode(Opcodes.ARETURN));
        after.add(rethrow);
        after.add(new FrameNode(Opcodes.F_NEW,locals.length,locals,1,new Object[]{"java/lang/Throwable"}));
        after.add(new InsnNode(Opcodes.ATHROW));
        method.instructions.add(after);
        method.tryCatchBlocks.add(new TryCatchBlockNode(begin,end,handler,"java/lang/Throwable"));
    }

    private static void guardCoremodTransform(MethodNode method,String boundary){
        TryCatchBlockNode target=null;
        for(TryCatchBlockNode tcb:method.tryCatchBlocks){
            if("java/lang/Exception".equals(tcb.type)){target=tcb;break;}
        }
        if(target==null)throw new IllegalStateException("CoreModBaseTransformer catch(Exception) ABI changed");
        target.type="java/lang/Throwable";
        FrameNode handlerFrame=null;
        VarInsnNode store=null;
        for(AbstractInsnNode cur=target.handler.getNext();cur!=null;cur=cur.getNext()){
            if(cur instanceof FrameNode&&handlerFrame==null)handlerFrame=(FrameNode)cur;
            else if(cur.getOpcode()==Opcodes.ASTORE){store=(VarInsnNode)cur;break;}
            else if(cur.getOpcode()>=0)break;
        }
        if(store==null)throw new IllegalStateException("CoreModBaseTransformer exception store ABI changed");
        List<Object> postLocals=new ArrayList<Object>();
        if(handlerFrame!=null){
            if(handlerFrame.stack!=null){
                for(int i=0;i<handlerFrame.stack.size();i++)
                    if("java/lang/Exception".equals(handlerFrame.stack.get(i)))handlerFrame.stack.set(i,"java/lang/Throwable");
            }
            if(handlerFrame.local!=null)postLocals.addAll(handlerFrame.local);
        }
        while(postLocals.size()<=store.var)postLocals.add(Opcodes.TOP);
        postLocals.set(store.var,"java/lang/Throwable");
        LabelNode swallow=new LabelNode();
        InsnList check=new InsnList();
        check.add(new VarInsnNode(Opcodes.ALOAD,store.var));
        check.add(new InsnNode(Opcodes.ACONST_NULL));
        check.add(new LdcInsnNode(boundary));
        check.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"failed","(Ljava/lang/Throwable;Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Throwable;",false));
        check.add(new InsnNode(Opcodes.DUP));
        check.add(new JumpInsnNode(Opcodes.IFNULL,swallow));
        check.add(new InsnNode(Opcodes.ATHROW));
        check.add(swallow);
        check.add(new FrameNode(Opcodes.F_NEW,postLocals.size(),postLocals.toArray(),1,new Object[]{"java/lang/Throwable"}));
        check.add(new InsnNode(Opcodes.POP));
        method.instructions.insert(store,check);
    }

    private static boolean rendererFactory(MethodNode method) {
        if((method.access&Opcodes.ACC_STATIC)==0)return false;
        String prefix="(L"+BUILDER+";"+CONTEXT;
        String suffix="L"+PROVIDER+";)V";
        if(!method.desc.equals(prefix+ENTITY+suffix)&&!method.desc.equals(prefix+"Ljava/lang/String;"+suffix))return false;
        boolean creates=false,inserts=false;
        for(AbstractInsnNode instruction:method.instructions)if(instruction instanceof MethodInsnNode) {
            MethodInsnNode call=(MethodInsnNode)instruction;
            if(call.owner.equals(PROVIDER)&&call.getOpcode()==Opcodes.INVOKEINTERFACE
                    &&call.desc.equals("("+CONTEXT+")Lnet/minecraft/client/renderer/entity/EntityRenderer;"))creates=true;
            if(call.owner.equals(BUILDER)&&call.name.equals("put")
                    &&call.desc.equals("(Ljava/lang/Object;Ljava/lang/Object;)L"+BUILDER+";"))inserts=true;
        }
        return creates&&inserts;
    }

    private static final class Snapshot {
        final List<Object> locals,stack;
        Snapshot(List<Object> locals,List<Object> stack){this.locals=new ArrayList<>(locals);this.stack=new ArrayList<>(stack);}
    }
    private static Map<MethodInsnNode,Snapshot> snapshots(String owner,MethodNode method) {
        List<MethodInsnNode> calls=new ArrayList<>();for(AbstractInsnNode instruction:method.instructions)
            if(instruction instanceof MethodInsnNode)calls.add((MethodInsnNode)instruction);
        Map<MethodInsnNode,Snapshot> result=new IdentityHashMap<>();
        method.accept(new AnalyzerAdapter(Opcodes.ASM9,owner,method.access,method.name,method.desc,null){
            int index;
            @Override public void visitMethodInsn(int opcode,String target,String name,String descriptor,boolean itf){
                MethodInsnNode call=calls.get(index++);if(locals!=null&&stack!=null)result.put(call,new Snapshot(locals,stack));
                super.visitMethodInsn(opcode,target,name,descriptor,itf);
            }
        });return result;
    }
    private static Object[] frameLocals(List<Object> locals) {
        List<Object> frame=new ArrayList<>();for(int i=0;i<locals.size();i++){
            Object value=locals.get(i);frame.add(value);if(value==Opcodes.LONG||value==Opcodes.DOUBLE)i++;
        }
        while(!frame.isEmpty()&&frame.get(frame.size()-1)==Opcodes.TOP)frame.remove(frame.size()-1);
        return frame.toArray();
    }
    private static void guardCall(MethodNode method,MethodInsnNode call,Snapshot snapshot,int context,String boundary) {
        Type[] args=Type.getArgumentTypes(call.desc);boolean instance=call.getOpcode()!=Opcodes.INVOKESTATIC;
        Type[] operands=new Type[args.length+(instance?1:0)];int offset=instance?1:0;
        if(instance)operands[0]=Type.getObjectType(call.owner);System.arraycopy(args,0,operands,offset,args.length);
        int words=0;for(Type operand:operands)words+=operand.getSize();
        if(snapshot==null||snapshot.stack.size()!=words||Type.getReturnType(call.desc).getSort()!=Type.VOID)
            throw new IllegalStateException("Forge per-attempt call is not a stack-empty void boundary: "+boundary);
        int base=method.maxLocals;int[] slots=new int[operands.length];int next=base;
        List<Object> saved=new ArrayList<>(snapshot.locals);while(saved.size()<base)saved.add(Opcodes.TOP);
        for(int i=0;i<operands.length;i++) {
            Type operand=operands[i];slots[i]=next;next+=operand.getSize();
            saved.add(operand.getInternalName());if(operand.getSize()==2)saved.add(Opcodes.TOP);
        }
        method.maxLocals=next;Object[] liveFrame=frameLocals(saved),ordinaryFrame=frameLocals(snapshot.locals);
        LabelNode begin=new LabelNode(),end=new LabelNode(),handler=new LabelNode(),rethrow=new LabelNode(),done=new LabelNode();
        InsnList before=new InsnList();
        for(int i=operands.length-1;i>=0;i--)before.add(new VarInsnNode(operands[i].getOpcode(Opcodes.ISTORE),slots[i]));
        for(int i=0;i<operands.length;i++)before.add(new VarInsnNode(operands[i].getOpcode(Opcodes.ILOAD),slots[i]));
        before.add(begin);method.instructions.insertBefore(call,before);
        InsnList after=new InsnList();after.add(end);after.add(new JumpInsnNode(Opcodes.GOTO,done));after.add(handler);
        after.add(new FrameNode(Opcodes.F_NEW,liveFrame.length,liveFrame,1,new Object[]{"java/lang/Throwable"}));
        after.add(new VarInsnNode(Opcodes.ALOAD,slots[context]));after.add(new LdcInsnNode(boundary));
        after.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"failed","(Ljava/lang/Throwable;Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Throwable;",false));
        after.add(new InsnNode(Opcodes.DUP));after.add(new JumpInsnNode(Opcodes.IFNONNULL,rethrow));after.add(new InsnNode(Opcodes.POP));after.add(new JumpInsnNode(Opcodes.GOTO,done));
        after.add(rethrow);after.add(new FrameNode(Opcodes.F_NEW,liveFrame.length,liveFrame,1,new Object[]{"java/lang/Throwable"}));after.add(new InsnNode(Opcodes.ATHROW));
        after.add(done);after.add(new FrameNode(Opcodes.F_NEW,ordinaryFrame.length,ordinaryFrame,0,new Object[0]));
        method.instructions.insert(call,after);method.tryCatchBlocks.add(0,new TryCatchBlockNode(begin,end,handler,"java/lang/Throwable"));
    }
    private static void guardItemMethod(MethodNode method,String boundary){

        for(AbstractInsnNode instruction:method.instructions.toArray())if(instruction.getOpcode()==Opcodes.RETURN)
            method.instructions.insertBefore(instruction,new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"endItemRender","()V",false));
        LabelNode begin=new LabelNode(),end=new LabelNode(),handler=new LabelNode(),rethrow=new LabelNode();
        InsnList entry=new InsnList();entry.add(new VarInsnNode(Opcodes.ALOAD,0));
        entry.add(new FieldInsnNode(Opcodes.GETFIELD,GUI,"f_279612_","L"+POSE+";"));
        entry.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"beginItemRender","(Ljava/lang/Object;)V",false));entry.add(begin);
        method.instructions.insert(entry);
        InsnList after=new InsnList();after.add(end);after.add(handler);
        after.add(new FrameNode(Opcodes.F_NEW,0,new Object[0],1,new Object[]{"java/lang/Throwable"}));
        after.add(new LdcInsnNode(boundary));
        after.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"itemRenderFailed","(Ljava/lang/Throwable;Ljava/lang/String;)Ljava/lang/Throwable;",false));
        after.add(new InsnNode(Opcodes.DUP));after.add(new JumpInsnNode(Opcodes.IFNONNULL,rethrow));after.add(new InsnNode(Opcodes.POP));
        after.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"com/mojang/blaze3d/platform/Lighting","m_84931_","()V",false));
        after.add(new InsnNode(Opcodes.RETURN));
        after.add(rethrow);after.add(new FrameNode(Opcodes.F_NEW,0,new Object[0],1,new Object[]{"java/lang/Throwable"}));after.add(new InsnNode(Opcodes.ATHROW));
        method.instructions.add(after);method.tryCatchBlocks.add(new TryCatchBlockNode(begin,end,handler,"java/lang/Throwable"));
    }

    private static void guardItemRenderMethod(MethodNode method,String boundary){
        for(AbstractInsnNode instruction:method.instructions.toArray())if(instruction.getOpcode()==Opcodes.RETURN)
            method.instructions.insertBefore(instruction,new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"endItemRender","()V",false));
        LabelNode begin=new LabelNode(),end=new LabelNode(),handler=new LabelNode(),rethrow=new LabelNode();
        InsnList entry=new InsnList();
        entry.add(new VarInsnNode(Opcodes.ALOAD,4));
        entry.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"beginItemRender","(Ljava/lang/Object;)V",false));
        entry.add(begin);
        method.instructions.insert(entry);
        InsnList after=new InsnList();after.add(end);after.add(handler);
        after.add(new FrameNode(Opcodes.F_NEW,0,new Object[0],1,new Object[]{"java/lang/Throwable"}));
        after.add(new LdcInsnNode(boundary));
        after.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"itemRenderFailed","(Ljava/lang/Throwable;Ljava/lang/String;)Ljava/lang/Throwable;",false));
        after.add(new InsnNode(Opcodes.DUP));after.add(new JumpInsnNode(Opcodes.IFNONNULL,rethrow));after.add(new InsnNode(Opcodes.POP));
        after.add(new InsnNode(Opcodes.RETURN));
        after.add(rethrow);after.add(new FrameNode(Opcodes.F_NEW,0,new Object[0],1,new Object[]{"java/lang/Throwable"}));after.add(new InsnNode(Opcodes.ATHROW));
        method.instructions.add(after);method.tryCatchBlocks.add(new TryCatchBlockNode(begin,end,handler,"java/lang/Throwable"));
    }

    private static void guardMethod(MethodNode method,String boundary) {
        LabelNode begin=new LabelNode(),end=new LabelNode(),handler=new LabelNode(),rethrow=new LabelNode();
        method.instructions.insert(begin);InsnList after=new InsnList();after.add(end);after.add(handler);

        after.add(new FrameNode(Opcodes.F_NEW,0,new Object[0],1,new Object[]{"java/lang/Throwable"}));
        after.add(new InsnNode(Opcodes.ACONST_NULL));after.add(new LdcInsnNode(boundary));
        after.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SELF,"failed","(Ljava/lang/Throwable;Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Throwable;",false));
        after.add(new InsnNode(Opcodes.DUP));after.add(new JumpInsnNode(Opcodes.IFNONNULL,rethrow));after.add(new InsnNode(Opcodes.POP));after.add(new InsnNode(Opcodes.RETURN));
        after.add(rethrow);after.add(new FrameNode(Opcodes.F_NEW,0,new Object[0],1,new Object[]{"java/lang/Throwable"}));after.add(new InsnNode(Opcodes.ATHROW));
        method.instructions.add(after);method.tryCatchBlocks.add(new TryCatchBlockNode(begin,end,handler,"java/lang/Throwable"));
    }
}
