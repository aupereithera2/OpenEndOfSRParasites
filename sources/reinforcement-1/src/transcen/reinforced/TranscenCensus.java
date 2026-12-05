package transcen.reinforced;

import java.lang.invoke.*;
import java.lang.reflect.*;
import java.util.*;

public final class TranscenCensus {
    private static final Map<Object,Boolean> TRANSCEN_READY=new TranscenIdentityMap<Object,Boolean>();
    private static volatile MethodHandle transcenNever,transcenProjectile,transcenStrike;
    private static final ClassValue<Field> TRANSCEN_SERVERS=new ClassValue<Field>(){
        protected Field computeValue(Class<?> type){for(Class<?> c=type;c!=null;c=c.getSuperclass())if(c.getName().startsWith("net.minecraft."))for(Field field:ReinforcedLayer.transcenFields(c))if(!Modifier.isStatic(field.getModifiers())&&field.getType().getName().equals("net.minecraft.server.MinecraftServer"))return field;return null;}
    };
    private TranscenCensus(){}
    public static void transcenConstructed(Object entity,String declared){
        String actual=entity.getClass().getName();int suffix=actual.indexOf('/');if(suffix>=0)actual=actual.substring(0,suffix);
        if(actual.equals(declared.replace('/','.')))transcenAdmit(entity);
    }
    public static void transcenAdmit(Object entity){if(!ReinforcedLayer.transcenEntity(entity))return;ReinforcedLayer.observe(entity);TRANSCEN_READY.put(entity,Boolean.TRUE);}
    private static Object transcenServer(Object level){if(level==null)return null;Field field=TRANSCEN_SERVERS.get(level.getClass());return field==null?null:ReinforcedLayer.transcenRead(level,field);}
    static void transcenStop(boolean client){TranscenLens.transcenEnterInternal();try{for(Object entity:new ArrayList<Object>(TRANSCEN_READY.keySet())){Object level=ReinforcedLayer.transcenGet(entity,"level","f_19853_");if(level==null||Boolean.valueOf(client).equals(ReinforcedLayer.transcenGet(level,"isClientSide","f_46443_")))TRANSCEN_READY.remove(entity);}}finally{TranscenLens.transcenExitInternal();}}
    static void transcenTick(){
        List<Object> bodies=TranscenArmor.transcenAnchors();if(bodies.isEmpty())return;
        Set<Object> servers=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
        for(Object body:bodies){Object level=ReinforcedLayer.transcenGet(body,"level","f_19853_");if(level!=null&&!Boolean.TRUE.equals(ReinforcedLayer.transcenGet(level,"isClientSide","f_46443_"))){Object server=transcenServer(level);if(server!=null)servers.add(server);}}
        if(servers.isEmpty())return;
        try{
            ClassLoader loader=TranscenArmor.transcenBodyType().getClassLoader();Class<?> events=Class.forName("com.example.transcenmod.event.TranscenEvents",false,loader);
            if(Boolean.TRUE.equals(ReinforcedLayer.transcenGet(events,"encounterEnded")))return;
            if(transcenStrike==null){Class<?> entity=Class.forName("net.minecraft.world.entity.Entity",false,loader),server=Class.forName("net.minecraft.server.level.ServerLevel",false,loader);
                transcenNever=TranscenLens.TRANSCEN_LOOKUP.unreflect(events.getDeclaredMethod("isNeverRemovable",entity)).asType(MethodType.methodType(boolean.class,Object.class));
                transcenProjectile=TranscenLens.TRANSCEN_LOOKUP.unreflect(events.getDeclaredMethod("isOwnProjectile",entity)).asType(MethodType.methodType(boolean.class,Object.class));
                transcenStrike=TranscenLens.TRANSCEN_LOOKUP.unreflect(events.getDeclaredMethod("annihilateIllegalEntities",server,List.class));
            }
            Map<Object,List<Object>> batches=new IdentityHashMap<Object,List<Object>>();
            for(Object entity:new ArrayList<Object>(TRANSCEN_READY.keySet())){
                if(TranscenArmor.transcenOwn(entity)||ReinforcedLayer.isDead(entity))continue;
                Object level=ReinforcedLayer.transcenGet(entity,"level","f_19853_");if(level==null||!servers.contains(transcenServer(level)))continue;
                if((boolean)transcenNever.invokeExact(entity)||(boolean)transcenProjectile.invokeExact(entity))continue;
                List<Object> batch=batches.get(level);if(batch==null){batch=new ArrayList<Object>();batches.put(level,batch);}batch.add(entity);
            }
            for(Map.Entry<Object,List<Object>> entry:batches.entrySet())transcenStrike.invokeWithArguments(entry.getKey(),entry.getValue());
        }catch(Throwable failure){throw new IllegalStateException("Query-independent original elimination pipeline failed",failure);}
    }
}
