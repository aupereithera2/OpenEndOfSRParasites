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
    public static boolean active(){return active;}
    public static boolean protectedObject(Object owner) {
        return active&&owner!=null&&protectedObjects.contains(owner);
    }
    public static synchronized boolean denyWrite(Object owner,Field field,Object proposed) {
        if(!active)return false;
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
