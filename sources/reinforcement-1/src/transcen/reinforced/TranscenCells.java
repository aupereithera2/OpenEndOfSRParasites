package transcen.reinforced;

import java.lang.invoke.*;
import java.lang.reflect.*;
import java.util.*;

public final class TranscenCells {
    private static final ClassValue<List<Field>> TRANSCEN_FIELDS=new ClassValue<List<Field>>() {
        protected List<Field> computeValue(Class<?> type){List<Field> result=new ArrayList<Field>();for(Class<?> c=type;c!=null&&c!=Object.class;c=c.getSuperclass())for(Field f:ReinforcedLayer.transcenFields(c))if(!Modifier.isStatic(f.getModifiers())&&!f.getType().isPrimitive())result.add(f);return result;}
    };
    private static final Map<Object,Map<Object,Object>> TRANSCEN_PINS=new TranscenIdentityMap<Object,Map<Object,Object>>();
    private static final Map<Object,Map<String,Object>> TRANSCEN_STORES=new TranscenIdentityMap<Object,Map<String,Object>>();
    private TranscenCells(){}
    static void transcenRememberStore(Object owner,String name,Object value){
        if(owner==null||value==null||(!(value instanceof Map)&&!(value instanceof Collection)
                &&!value.getClass().getName().startsWith("net.minecraft."))
                ||TranscenOrigins.transcenForeign(owner.getClass())||TranscenOrigins.transcenForeign(value.getClass()))return;
        synchronized(TRANSCEN_STORES){
            Map<String,Object> stores=TRANSCEN_STORES.get(owner);
            if(stores==null){stores=new HashMap<String,Object>();TRANSCEN_STORES.put(owner,stores);}
            if(!stores.containsKey(name))stores.put(name,value);
        }
    }
    private static Object transcenSavedStore(Object owner,String name){
        synchronized(TRANSCEN_STORES){
            Map<String,Object> stores=TRANSCEN_STORES.get(owner);
            return stores==null?null:stores.get(name);
        }
    }
    static boolean transcenStoreReplacement(Object owner,String name,Object proposed){
        Object saved=transcenSavedStore(owner,name);
        return saved!=null&&proposed!=saved&&(proposed==null||TranscenOrigins.transcenForeign(proposed.getClass()));
    }
    public static Object transcenReadStore(Object owner,Object current,String name){
        if(!ReinforcedLayer.transcenSuppressReplacement())return current;
        return transcenResolveStore(owner,current,name);
    }
    static void transcenRestoreStores(){
        List<Map.Entry<Object,Map<String,Object>>> owners;
        synchronized(TRANSCEN_STORES){owners=new ArrayList<Map.Entry<Object,Map<String,Object>>>(TRANSCEN_STORES.entrySet());}
        for(Map.Entry<Object,Map<String,Object>> owner:owners){
            List<String> names;
            synchronized(TRANSCEN_STORES){names=new ArrayList<String>(owner.getValue().keySet());}
            for(String name:names)transcenResolveStore(owner.getKey(),ReinforcedLayer.transcenGet(owner.getKey(),name),name);
        }
    }
    private static Object transcenResolveStore(Object owner,Object current,String name){
        Object saved=transcenSavedStore(owner,name);
        if(saved==null){
            if(current!=null&&TranscenOrigins.transcenForeign(current.getClass()))
                for(Field field:transcenFields(owner.getClass()))if(field.getName().equals(name)){
                    Object delegate=transcenLiveStore(current,field.getType());
                    if(delegate!=null){
                        transcenRememberStore(owner,name,delegate);
                        ReinforcedLayer.transcenSet(owner,delegate,name);
                        return delegate;
                    }
                }
            transcenRememberStore(owner,name,current);
            return current;
        }
        if(current==saved||current!=null&&!TranscenOrigins.transcenForeign(current.getClass()))return current;
        Object delegate=transcenLiveStore(current,saved.getClass());
        if(delegate!=null){
            saved=delegate;
            synchronized(TRANSCEN_STORES){TRANSCEN_STORES.get(owner).put(name,saved);}
        }
        ReinforcedLayer.transcenSet(owner,saved,name);
        return saved;
    }
    private static Object transcenLiveStore(Object wrapper,Class<?> contract){
        if(wrapper==null)return null;
        Set<Object> seen=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
        ArrayDeque<Object> pending=new ArrayDeque<Object>();
        pending.add(wrapper);
        while(!pending.isEmpty()){
            Object current=pending.removeFirst();
            if(!seen.add(current))continue;
            for(Field field:transcenFields(current.getClass())){
                Object value=ReinforcedLayer.transcenRead(current,field);
                if(value==null||seen.contains(value))continue;
                if(contract.isInstance(value)&&!TranscenOrigins.transcenForeign(value.getClass()))return value;
                if(!value.getClass().isArray()&&TranscenOrigins.transcenForeign(value.getClass()))pending.addLast(value);
            }
        }
        return null;
    }
    static List<Field> transcenFields(Class<?> type){return TRANSCEN_FIELDS.get(type);}
    @SuppressWarnings({"rawtypes","unchecked"})
    static boolean transcenRetain(Object old,Object proposed){
        if(old instanceof Map){
            Map map=(Map)old;List<Map.Entry> entries=new ArrayList<Map.Entry>();
            try{
                for(Object raw:map.entrySet()){
                    Map.Entry entry=(Map.Entry)raw;
                    try{entries.add(new AbstractMap.SimpleImmutableEntry<Object,Object>(entry.getKey(),entry.getValue()));}catch(Throwable ignored){}
                }
            }catch(Throwable ignored){}
            Map<Object,Object> pins=TRANSCEN_PINS.get(old);if(pins!=null)entries.addAll(pins.entrySet());
            boolean blocked=false;for(Map.Entry entry:entries)if(TranscenArmor.transcenPinned(entry.getValue())){
                if(!(proposed instanceof Map))return true;Map next=(Map)proposed;
                try{next.put(entry.getKey(),entry.getValue());boolean visible=false;for(Object value:next.values())if(value==entry.getValue()){visible=true;break;}if(next.get(entry.getKey())!=entry.getValue()||!visible)blocked=true;}catch(RuntimeException failure){blocked=true;}
                transcenPin(proposed,entry.getKey(),entry.getValue());
            }return blocked;
        }
        if(old instanceof Collection){for(Object value:new ArrayList((Collection)old))if(TranscenArmor.transcenPinned(value)){
            if(!(proposed instanceof Collection))return true;
            Collection next=(Collection)proposed;try{if(!next.contains(value))next.add(value);if(!next.contains(value))return true;}catch(RuntimeException failure){return true;}
        }return false;}

        if(old!=null&&old.getClass().getName().startsWith("net.minecraft.")){
            for(Field field:transcenFields(old.getClass()))if(TranscenArmor.transcenStorageField(field)){
                Object before=ReinforcedLayer.transcenRead(old,field);if(before==null)continue;
                if(proposed==null||!field.getDeclaringClass().isInstance(proposed)){if(transcenHasPin(before,Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>())))return true;continue;}
                if(transcenRetain(before,ReinforcedLayer.transcenRead(proposed,field)))return true;
            }
        }return false;
    }
    private static boolean transcenHasPin(Object value,Set<Object> seen){
        if(value==null||!seen.add(value))return false;if(TranscenArmor.transcenPinned(value))return true;
        if(value instanceof Map){for(Object next:((Map<?,?>)value).values())if(transcenHasPin(next,seen))return true;}
        else if(value instanceof Collection){for(Object next:(Collection<?>)value)if(transcenHasPin(next,seen))return true;}
        else if(value.getClass().getName().startsWith("net.minecraft."))for(Field field:transcenFields(value.getClass()))if(TranscenArmor.transcenStorageField(field)&&transcenHasPin(ReinforcedLayer.transcenRead(value,field),seen))return true;
        return false;
    }
    static synchronized void transcenPin(Object map,Object key,Object value){
        Map<Object,Object> pins=TRANSCEN_PINS.get(map);if(pins==null){pins=new LinkedHashMap<Object,Object>();TRANSCEN_PINS.put(map,pins);}pins.put(key,value);
    }
    static Object transcenPinnedRead(Object map,Object key){
        Map<Object,Object> pins=TRANSCEN_PINS.get(map);
        if(pins==null)return null;
        synchronized(TranscenCells.class){Object value=pins.get(key);return TranscenArmor.transcenPinned(value)?value:null;}
    }
    static boolean transcenHasPins(Object map){
        Map<Object,Object> pins=TRANSCEN_PINS.get(map);
        if(pins==null)return false;
        synchronized(TranscenCells.class){for(Object value:pins.values())if(TranscenArmor.transcenPinned(value))return true;return false;}
    }
    static synchronized void transcenStop(boolean client){
        TranscenLens.transcenEnterInternal();
        try{
            for(Map.Entry<Object,Map<Object,Object>> entry:TRANSCEN_PINS.entrySet())
                for(Iterator<Object> it=entry.getValue().values().iterator();it.hasNext();){
                    Object value=it.next();
                    Object level=ReinforcedLayer.transcenGet(value,"level","f_19853_");
                    if(level==null||Boolean.valueOf(client).equals(ReinforcedLayer.transcenGet(level,"isClientSide","f_46443_")))it.remove();
                }
            if(!client)synchronized(TRANSCEN_STORES){TRANSCEN_STORES.clear();}
        }finally{TranscenLens.transcenExitInternal();}
    }
    @SuppressWarnings({"rawtypes","unchecked"})
    static void transcenAnchor(Object level,Object entity){
        Set<Object> seen=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());ArrayDeque<Object> pending=new ArrayDeque<Object>();pending.add(level);
        Object current=transcenCurrentSection(entity);if(current!=null)pending.add(current);
        Object id=ReinforcedLayer.transcenGet(entity,"id","f_19848_");UUID uuid=ReinforcedLayer.transcenUuid(entity);
        while(!pending.isEmpty()){
            Object owner=pending.removeFirst();if(!seen.add(owner))continue;
            for(Field field:transcenFields(owner.getClass())){
                if(!TranscenArmor.transcenStorageField(field))continue;Object value=ReinforcedLayer.transcenRead(owner,field);if(value==null)continue;String name=field.getName();
                if(value instanceof Map){Map map=(Map)value;Object key=null;
                    if(name.equals("byId")||name.equals("f_156807_")||name.equals("active")||name.equals("f_156903_"))key=id;
                    if(name.equals("byUuid")||name.equals("f_156808_"))key=uuid;
                    if(key!=null){transcenPin(map,key,entity);if(map.get(key)!=entity)map.put(key,entity);
                        if(TranscenOrigins.transcenForeign(map.getClass())){boolean visible=false;try{for(Object item:map.values())if(item==entity){visible=true;break;}}catch(RuntimeException hidden){}
                            if(map.get(key)!=entity||!visible){Map backing=transcenBacking(map,key,entity,field.getType());if(backing!=null){ReinforcedLayer.transcenWrite(owner,field,backing);transcenPin(backing,key,entity);}}}
                    }

                }else if(value instanceof Collection){Collection values=(Collection)value;
                    if(name.equals("allInstances")||name.equals("f_13529_")){if(!values.contains(entity)&&transcenSameSection(owner,entity))values.add(entity);}
                    else if(name.equals("knownUuids")||name.equals("f_157491_"))values.add(uuid);
                }else if(value.getClass().getName().startsWith("net.minecraft."))pending.add(value);
            }
        }
    }
    private static Map<?,?> transcenBacking(Map<?,?> facade,Object key,Object entity,Class<?> contract){
        Set<Object> seen=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());ArrayDeque<Object> pending=new ArrayDeque<Object>();pending.add(facade);
        while(!pending.isEmpty()){Object owner=pending.removeFirst();if(!seen.add(owner))continue;for(Field field:transcenFields(owner.getClass())){Object value=ReinforcedLayer.transcenRead(owner,field);if(!(value instanceof Map)||seen.contains(value))continue;Map<?,?> map=(Map<?,?>)value;
            if(contract.isInstance(map)&&map.get(key)==entity){for(Object item:map.values())if(item==entity)return map;}pending.addLast(map);
        }}return null;
    }
    private static boolean transcenSameSection(Object owner,Object entity){
        Object section=transcenCurrentSection(entity);return section==owner||section!=null&&ReinforcedLayer.transcenGet(section,"storage","f_156827_")==owner;
    }
    private static Object transcenCurrentSection(Object entity){
        Object callback=ReinforcedLayer.transcenGet(entity,"levelCallback","f_146801_");if(callback==null)return null;
        for(Field field:transcenFields(callback.getClass()))if(field.getType().getName().equals("net.minecraft.world.level.entity.EntitySection")){
            return ReinforcedLayer.transcenRead(callback,field);
        }return null;
    }
    static void transcenRemove(Object container,Object key){
        try{if(container instanceof Map)((Map<?,?>)container).remove(key);else if(container instanceof Collection)((Collection<?>)container).remove(key);}catch(RuntimeException failure){ }
        for(Class<?> type=container.getClass().getSuperclass();type!=null&&type!=Object.class;type=type.getSuperclass())for(Method method:type.getDeclaredMethods()){
            if(!method.getName().equals("remove")||method.getParameterTypes().length!=1||Modifier.isStatic(method.getModifiers()))continue;
            Class<?> arg=method.getParameterTypes()[0];if(arg.isPrimitive()||key!=null&&!arg.isInstance(key))continue;
            try{TranscenLens.TRANSCEN_LOOKUP.unreflectSpecial(method,container.getClass()).bindTo(container).invokeWithArguments(key);}catch(Throwable failure){ }
        }
    }
}
