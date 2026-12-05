package transcen.reinforced.reinforce2;

import java.lang.module.ResolvedModule;
import java.lang.reflect.*;
import java.util.*;
import transcen.reinforced.ReinforcedLayer;
import transcen.reinforced.TranscenOrigins;

public final class StartupIntegrity {
    private static final List<Pin> PINS = new ArrayList<Pin>();
    private static volatile boolean active;
    private static volatile Set<Object> protectedObjects=Collections.emptySet();
    private static final StackWalker WRITERS=StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static final java.util.concurrent.atomic.AtomicInteger LAUNCH_WRITES=new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicInteger MIXIN_BLOCKS=new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.CopyOnWriteArrayList<Object> OWN_MIXIN_CONFIGS=new java.util.concurrent.CopyOnWriteArrayList<Object>();
    private static volatile boolean hasProtectedMixins;
    public static volatile Class<?> MIXIN_CONFIG_TYPE,MIXIN_WRAPPER_TYPE,MIXIN_INFO_TYPE;
    private static volatile Field configInnerField,mixinInfoParentField;
    private static volatile Set<Object> protectedMixinContainers=Collections.emptySet();
    private static final Field MISSING_FIELD=missingField();
    private static Field missingField(){
        try{return StartupIntegrity.class.getDeclaredField("active");}
        catch(NoSuchFieldException impossible){throw new ExceptionInInitializerError(impossible);}
    }
    private static final ClassValue<Field> MIXIN_PARENT_FIELD=new ClassValue<Field>(){
        @Override protected Field computeValue(Class<?> type){
            String name=type.getName();
            String fieldName="org.spongepowered.asm.mixin.transformer.Config".equals(name)?"config"
                    :"org.spongepowered.asm.mixin.transformer.MixinInfo".equals(name)?"parent"
                    :name.startsWith("org.spongepowered.asm.mixin.transformer.MixinInfo$")?"this$0":null;
            if(fieldName==null)return MISSING_FIELD;
            for(Class<?> c=type;c!=null&&c!=Object.class;c=c.getSuperclass()){
                try{return c.getDeclaredField(fieldName);}catch(NoSuchFieldException ignored){}
            }
            return MISSING_FIELD;
        }
    };
    private static final ClassValue<Boolean> LAUNCH_TYPES=new ClassValue<Boolean>(){
        @Override protected Boolean computeValue(Class<?> type){
            return type.getName().startsWith("cpw.mods.modlauncher.")
                    &&TranscenOrigins.transcenTrustedService(type);
        }
    };
    private static boolean trustedLauncherWriter(){
        return WRITERS.walk(frames->frames.map(StackWalker.StackFrame::getDeclaringClass)
                .filter(type->!TranscenOrigins.transcenOwn(type)&&!TranscenOrigins.transcenJdk(type)
                        &&!(type.getClassLoader()==null&&type.getName().startsWith("transcen.reinforced.strings.")))
                .findFirst().map(TranscenOrigins::transcenTrustedService).orElse(false));
    }
    private static final class Pin {
        final Object owner, container, member;
        final Field field;
        final long offset;
        Pin(Object o, Field f, Object c, Object m) {owner=o;field=f;container=c;member=m;offset=ReinforcedLayer.reinforce2Offset(f);}
    }
    private StartupIntegrity() {}
    public static synchronized void install(Class<?> anchor) {
        if (!TranscenOrigins.transcenControl()) throw new SecurityException("Foreign module pin request");
        Module module=anchor.getModule();
        ModuleLayer layer=module.getLayer();
        if(layer==null) return;
        ResolvedModule resolved=layer.configuration().findModule(module.getName())
                .orElseThrow(()->new IllegalStateException("Own bootstrap module missing before pin"));
        capture(layer, module);
        capture(layer.configuration(), resolved);
        capture(module.getClassLoader(), resolved);
        if(PINS.isEmpty()) throw new IllegalStateException("Own module membership unavailable");
        Set<Object> objects=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
        for(Pin pin:PINS){objects.add(pin.owner);objects.add(pin.container);}
        protectedObjects=Collections.unmodifiableSet(objects);
        active=true;
        System.err.println("[reinforce2] Startup module integrity ready, pinned fields="+PINS.size());
    }
    private static void capture(Object owner,Object member) {
        if(owner==null)return;
        for(Class<?> t=owner.getClass();t!=null&&t!=Object.class;t=t.getSuperclass())
            for(Field f:t.getDeclaredFields()) {
                if(Modifier.isStatic(f.getModifiers())||f.getType().isPrimitive())continue;
                Object value=ReinforcedLayer.reinforce2Read(owner,f);
                if(contains(value,member)) PINS.add(new Pin(owner,f,value,member));
            }
    }
    private static boolean contains(Object container,Object member) {
        if(container instanceof Map) {
            for(Object value:((Map<?,?>)container).values())if(value==member)return true;
        } else if(container instanceof Collection) {
            for(Object value:(Collection<?>)container)if(value==member)return true;
        }
        return false;
    }
    public static void pinOwnMixinConfig(Object config){
        if(config==null)return;
        if(!TranscenOrigins.transcenControl())throw new SecurityException("Foreign mixin pin request");
        for(Object existing:OWN_MIXIN_CONFIGS)if(existing==config)return;
        OWN_MIXIN_CONFIGS.add(config);
        Class<?> cfgType=config.getClass();
        MIXIN_CONFIG_TYPE=cfgType;
        try{
            ClassLoader cl=cfgType.getClassLoader();
            Class<?> wrapper=Class.forName("org.spongepowered.asm.mixin.transformer.Config",false,cl);
            Class<?> info=Class.forName("org.spongepowered.asm.mixin.transformer.MixinInfo",false,cl);
            MIXIN_WRAPPER_TYPE=wrapper;
            MIXIN_INFO_TYPE=info;
            try{configInnerField=wrapper.getDeclaredField("config");}catch(NoSuchFieldException ignored){}
            try{mixinInfoParentField=info.getDeclaredField("parent");}catch(NoSuchFieldException ignored){}
            Set<Object> containers=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
            containers.addAll(protectedMixinContainers);
            try{
                Object rawConfigs=Class.forName("org.spongepowered.asm.mixin.Mixins",false,cl).getMethod("getConfigs").invoke(null);
                if(rawConfigs!=null)containers.add(rawConfigs);
            }catch(Throwable ignored){}
            protectedMixinContainers=Collections.unmodifiableSet(containers);
        }catch(Throwable ignored){}
        hasProtectedMixins=true;
        System.err.println("[reinforce2] Pinned own Mixin configuration against external reflection/removal");
    }
    public static boolean hasProtectedMixins(){return hasProtectedMixins;}
    public static boolean isProtectedMixinContainer(Object owner){
        return hasProtectedMixins&&owner!=null&&protectedMixinContainers.contains(owner);
    }
    public static boolean isProtectedMixinObject(Object value){
        if(!hasProtectedMixins||value==null)return false;
        Class<?> cls=value.getClass();
        Class<?> cfgType=MIXIN_CONFIG_TYPE;
        if(cls==cfgType){
            for(Object cfg:OWN_MIXIN_CONFIGS)if(cfg==value)return true;
            return false;
        }
        if(cls==MIXIN_WRAPPER_TYPE){
            Field f=configInnerField;
            if(f==null)return false;
            try{
                Object inner=ReinforcedLayer.reinforce2Read(value,f);
                for(Object cfg:OWN_MIXIN_CONFIGS)if(cfg==inner)return true;
            }catch(Throwable ignored){}
            return false;
        }
        if(cls==MIXIN_INFO_TYPE){
            Field f=mixinInfoParentField;
            if(f==null)return false;
            try{
                Object parent=ReinforcedLayer.reinforce2Read(value,f);
                for(Object cfg:OWN_MIXIN_CONFIGS)if(cfg==parent)return true;
            }catch(Throwable ignored){}
            return false;
        }
        if(cfgType==null||cls.getClassLoader()!=cfgType.getClassLoader())return false;
        if(!cls.getName().startsWith("org.spongepowered.asm.mixin.transformer.MixinInfo$"))return false;
        Object cur=value;
        for(int depth=0;depth<4&&cur!=null;depth++){
            for(Object cfg:OWN_MIXIN_CONFIGS)if(cfg==cur)return true;
            Field link=MIXIN_PARENT_FIELD.get(cur.getClass());
            if(link==MISSING_FIELD)return false;
            try{cur=ReinforcedLayer.reinforce2Read(cur,link);}
            catch(Throwable ignored){return false;}
        }
        return false;
    }
    public static boolean denyRead(Object owner,Field field){
        if(!hasProtectedMixins||owner==null||field==null)return false;
        if(!isProtectedMixinObject(owner))return false;
        if(trustedLauncherWriter())return false;
        if(MIXIN_BLOCKS.getAndIncrement()<32)
            System.err.println("[reinforce2] Blocked foreign reflection read on protected Mixin config: "+field);
        return true;
    }
    public static boolean denyMixinMutation(Object value){
        if(!hasProtectedMixins||value==null)return false;
        if(!isProtectedMixinObject(value))return false;
        if(trustedLauncherWriter())return false;
        if(MIXIN_BLOCKS.getAndIncrement()<32)
            System.err.println("[reinforce2] Blocked foreign removal of protected Mixin config: "+value.getClass().getName());
        return true;
    }
    public static boolean active(){return active;}
    public static boolean protectedObject(Object owner) {
        if(owner==null)return false;
        if(active&&protectedObjects.contains(owner))return true;
        return hasProtectedMixins&&protectedMixinContainers.contains(owner);
    }
    public static synchronized boolean denyWrite(Object owner,Field field,Object proposed) {
        if(hasProtectedMixins&&owner!=null&&isProtectedMixinObject(owner)&&!trustedLauncherWriter()){
            if(MIXIN_BLOCKS.getAndIncrement()<32)
                System.err.println("[reinforce2] Blocked foreign reflection write on protected Mixin config: "+field);
            return true;
        }
        if(!active)return false;
        if(LAUNCH_TYPES.get(field.getDeclaringClass())&&!trustedLauncherWriter()){
            if(LAUNCH_WRITES.getAndIncrement()<32)System.err.println("[reinforce2] Blocked foreign ModLauncher control-field replacement; original field retained: "+field);
            return true;
        }
        for(Pin p:PINS)if(p.owner==owner&&p.field.equals(field)&&!contains(proposed,p.member)) {
            System.err.println("[reinforce2] Blocked own module membership replacement: "+field);
            return true;
        }
        return false;
    }
    public static synchronized boolean denyUnsafe(Object owner,long offset,Object proposed) {
        if(!active)return false;
        for(Pin p:PINS)if(p.owner==owner&&p.offset==offset)return denyWrite(owner,p.field,proposed);
        return false;
    }
    public static synchronized boolean denyMutation(Object owner,String operation) {
        if(!active)return false;
        for(Pin p:PINS)if(p.container==owner && (operation.startsWith("remove")
                ||operation.equals("clear")||operation.equals("retainAll")
                ||operation.startsWith("compute")||operation.startsWith("replace")
                ||operation.equals("put")||operation.equals("putAll")||operation.equals("merge")))return true;
        return false;
    }
}
