package transcen.reinforced;

import java.lang.invoke.*;
import java.lang.reflect.*;
import java.util.*;
import java.util.function.*;
import sun.misc.Unsafe;

public final class TranscenLens {
    static final Unsafe TRANSCEN_UNSAFE;
    static final MethodHandles.Lookup TRANSCEN_LOOKUP;
    private static final ThreadLocal<Object> TRANSCEN_RESULT=new ThreadLocal<Object>();
    private static volatile boolean transcenEnabled;
    private static final Map<Object,Object> TRANSCEN_ITERATED=new TranscenIdentityMap<Object,Object>();
    private static final Map<Object,TranscenHandle> TRANSCEN_HANDLES=new TranscenIdentityMap<Object,TranscenHandle>();
    private static final ClassValue<Map<Long,List<Field>>> TRANSCEN_OFFSETS=new ClassValue<Map<Long,List<Field>>>() {
        @Override protected Map<Long,List<Field>> computeValue(Class<?> owner) {
            Map<Long,List<Field>> offsets=new HashMap<Long,List<Field>>();
            for(Class<?> type=owner;type!=null&&type!=Object.class;type=type.getSuperclass())
                for(Field field:ReinforcedLayer.transcenFields(type)) {
                    long offset;
                    try{offset=Modifier.isStatic(field.getModifiers())?TRANSCEN_UNSAFE.staticFieldOffset(field):TRANSCEN_UNSAFE.objectFieldOffset(field);}
                    catch(UnsupportedOperationException unavailable){continue;}
                    List<Field> matches=offsets.get(offset);
                    if(matches==null){matches=new ArrayList<Field>();offsets.put(offset,matches);}
                    matches.add(field);
                }
            Map<Long,List<Field>> immutable=new HashMap<Long,List<Field>>();
            for(Map.Entry<Long,List<Field>> entry:offsets.entrySet())immutable.put(entry.getKey(),Collections.unmodifiableList(entry.getValue()));
            return Collections.unmodifiableMap(immutable);
        }
    };
    static {
        try{
            Field field=Unsafe.class.getDeclaredField("theUnsafe");field.setAccessible(true);TRANSCEN_UNSAFE=(Unsafe)field.get(null);
            Field lookup=MethodHandles.Lookup.class.getDeclaredField("IMPL_LOOKUP");TRANSCEN_LOOKUP=(MethodHandles.Lookup)TRANSCEN_UNSAFE.getObject(TRANSCEN_UNSAFE.staticFieldBase(lookup),TRANSCEN_UNSAFE.staticFieldOffset(lookup));
        }catch(ReflectiveOperationException failure){throw new ExceptionInInitializerError(failure);}
    }
    private TranscenLens(){}
    static void transcenEnable(){transcenEnabled=true;}
    public static boolean transcenInterested(Object owner,String name){
        if((!transcenEnabled&&!transcen.reinforced.reinforce2.StartupIntegrity.active())||owner==null)return false;
        if(!transcenEnabled)return owner instanceof Field||owner instanceof Method||owner instanceof MethodHandle
                ||transcenUnsafe(owner)||transcenVariable(owner)
                ||transcen.reinforced.reinforce2.StartupIntegrity.protectedObject(owner);
        if(owner instanceof Map&&(name.equals("get")||name.equals("getOrDefault")||name.equals("containsKey")))return TranscenCells.transcenHasPins(owner);
        return owner instanceof Map||owner instanceof Collection||owner instanceof Iterator||owner instanceof Map.Entry||owner instanceof Field||owner instanceof Method||owner instanceof MethodHandle||transcenUnsafe(owner)||transcenVariable(owner)||TranscenArmor.transcenOwn(owner);
    }
    public static Object transcenResult(){Object value=TRANSCEN_RESULT.get();TRANSCEN_RESULT.remove();return value;}
    public static CallSite transcenLinkRead(MethodHandles.Lookup caller,String name,MethodType type)
            throws ReflectiveOperationException {
        Class<?> receiver=type.parameterType(0);
        MethodType method=type.dropParameterTypes(0,1);
        MethodHandle original=caller.findVirtual(receiver,name,method).asType(type);
        MethodHandles.Lookup own=MethodHandles.lookup();
        MethodHandle interested=own.findStatic(TranscenLens.class,"transcenInterested",
                MethodType.methodType(boolean.class,Object.class,String.class));
        interested=MethodHandles.insertArguments(interested,1,name)
                .asType(MethodType.methodType(boolean.class,receiver));
        MethodHandle check=own.findStatic(TranscenLens.class,"transcenBefore",
                MethodType.methodType(boolean.class,Object.class,String.class,String.class,Object[].class));
        check=MethodHandles.insertArguments(check,1,name,method.toMethodDescriptorString())
                .asCollector(Object[].class,method.parameterCount()).asType(type.changeReturnType(boolean.class));
        MethodHandle result=own.findStatic(TranscenLens.class,"transcenResult",MethodType.methodType(Object.class))
                .asType(MethodType.methodType(type.returnType()));
        result=MethodHandles.dropArguments(result,0,type.parameterList());
        return new ConstantCallSite(MethodHandles.guardWithTest(interested,
                MethodHandles.guardWithTest(check,result,original),original));
    }
    private static boolean transcenReturn(Object value){TRANSCEN_RESULT.set(value);return true;}
    public static Object transcenNext(Object iterator,Object value){if(TranscenArmor.transcenPinned(value))TRANSCEN_ITERATED.put(iterator,value);else TRANSCEN_ITERATED.remove(iterator);return value;}
    private static Object transcenDefault(String desc){
        switch(desc.charAt(desc.lastIndexOf(')')+1)){
            case 'Z':return false;case 'B':return (byte)0;case 'C':return (char)0;case 'S':return (short)0;case 'I':return 0;case 'J':return 0L;case 'F':return 0F;case 'D':return 0D;default:return null;
        }
    }
    @SuppressWarnings({"rawtypes","unchecked"})
    public static boolean transcenBefore(Object owner,String name,String desc,Object[] args){
        if(transcenUnsafe(owner))transcen.reinforced.reinforce2.UnsafeEntryPolicy.requireAuthorizedAccess();
        if(owner instanceof Field&&name.startsWith("set")&&args.length>1
                &&transcen.reinforced.reinforce2.StartupIntegrity.denyWrite(args[0],(Field)owner,args[1]))
            return transcenReturn(transcenDefault(desc));
        if(transcenUnsafe(owner)&&transcenWriteName(name)&&args.length>1&&args[1] instanceof Long
                &&transcen.reinforced.reinforce2.StartupIntegrity.denyUnsafe(args[0],((Long)args[1]).longValue(),args[args.length-1]))
            return transcenReturn(transcenDefault(desc));
        if(transcen.reinforced.reinforce2.StartupIntegrity.denyMutation(owner,name))
            return transcenReturn(transcenDefault(desc));
        if(transcenVariable(owner)&&transcenWriteName(name))
            for(Object argument:args)if(transcen.reinforced.reinforce2.StartupIntegrity.protectedObject(argument))
                return transcenReturn(transcenDefault(desc));
        if(transcenUnsafe(owner)&&(name.equals("copyMemory")||name.equals("copySwapMemory")||name.equals("setMemory")))
            for(Object argument:args)if(transcen.reinforced.reinforce2.StartupIntegrity.protectedObject(argument))
                return transcenReturn(transcenDefault(desc));
        if(!transcenEnabled&&!(owner instanceof MethodHandle)&&!(owner instanceof Method))return false;
        if(transcenVariable(owner)&&transcenWriteName(name)){
            for(Object argument:args)if(TranscenArmor.transcenProtected(argument)||TranscenKlass.transcenProtectedStorage(argument))return transcenReturn(transcenDefault(desc));
            for(Field field:TranscenCells.transcenFields(owner.getClass())){Object base=ReinforcedLayer.transcenRead(owner,field);if(base instanceof Class){String type=((Class<?>)base).getName();if(type.startsWith("com.example.transcenmod.")||type.startsWith("transcen.reinforced."))return transcenReturn(transcenDefault(desc));}}
        }
        if(owner instanceof MethodHandle&&(name.equals("invoke")||name.equals("invokeExact")||name.equals("invokeWithArguments"))){
            TranscenHandle proof=transcenHandle((MethodHandle)owner);Object receiver=proof.bound.get();
            if(transcen.reinforced.reinforce2.StartupIntegrity.active()
                    &&(((MethodHandle)owner).type().returnType()==void.class||proof.name!=null&&transcenWriteName(proof.name))){
                if(transcen.reinforced.reinforce2.StartupIntegrity.protectedObject(receiver))return transcenReturn(transcenDefault(desc));
                for(Object argument:args){
                    if(transcen.reinforced.reinforce2.StartupIntegrity.protectedObject(argument))return transcenReturn(transcenDefault(desc));
                    if(argument instanceof Object[])for(Object item:(Object[])argument)
                        if(transcen.reinforced.reinforce2.StartupIntegrity.protectedObject(item))return transcenReturn(transcenDefault(desc));
                    if(argument instanceof List)for(Object item:(List<?>)argument)
                        if(transcen.reinforced.reinforce2.StartupIntegrity.protectedObject(item))return transcenReturn(transcenDefault(desc));
                }
            }
            if(!transcenEnabled)return false;
            if(receiver==null)for(Object argument:args){if(ReinforcedLayer.transcenEntity(argument)){receiver=argument;break;}if(argument instanceof Object[])for(Object value:(Object[])argument)if(ReinforcedLayer.transcenEntity(value)){receiver=value;break;}if(argument instanceof List)for(Object value:(List<?>)argument)if(ReinforcedLayer.transcenEntity(value)){receiver=value;break;}}
            if(receiver!=null&&proof.name!=null){boolean protectedBody=TranscenArmor.transcenProtected(receiver),dead=TranscenFinality.transcenEntityDead(receiver);
                if(protectedBody||dead){String called=proof.name;
                    if(called.equals("getHealth")||called.equals("m_21223_")||called.equals("getMaxHealth")||called.equals("m_21233_"))return transcenReturn(protectedBody?ReinforcedLayer.transcenNativeVital():0F);
                    if(called.equals("isAlive")||called.equals("m_6084_"))return transcenReturn(protectedBody);
                    if(called.equals("isDeadOrDying")||called.equals("m_21224_")||called.equals("isRemoved")||called.equals("m_213877_"))return transcenReturn(!protectedBody);
                    if(protectedBody&&(transcenDestructive(called)||called.equals("setHealth")||called.equals("m_21153_")))return transcenReturn(transcenDefault(desc));
                }
            }
        }
        if(owner instanceof Field&&name.startsWith("set")&&args.length>0){Field field=(Field)owner;Object target=args[0];Object value=args.length>1?args[1]:null;if(TranscenArmor.transcenReflectWrite(target,field,value))return transcenReturn(null);}
        if(owner instanceof Method&&name.equals("invoke")&&args.length==2){
            Method method=(Method)owner;Object target=args[0];String called=method.getName();Object[] params=args[1] instanceof Object[]?(Object[])args[1]:new Object[0];
            if(transcen.reinforced.reinforce2.StartupIntegrity.active()
                    &&(transcenUnsafe(target)||transcenVariable(target)||target instanceof Field||target instanceof Map||target instanceof Collection)
                    &&transcenBefore(target,called,methodDescriptor(method),params))return true;
            if(!transcenEnabled)return false;
            if(target!=null&&(called.equals("getHealth")||called.equals("m_21223_")||called.equals("getMaxHealth")||called.equals("m_21233_"))&&method.getReturnType()==float.class){
                if(TranscenArmor.transcenProtected(target))return transcenReturn(ReinforcedLayer.transcenNativeVital());
                if(ReinforcedLayer.isDead(target))return transcenReturn(0F);
            }
            if(target!=null&&TranscenFinality.transcenStopped(target))return transcenReturn(transcenDefault(methodDescriptor(method)));
            if(target!=null&&TranscenArmor.transcenProtected(target)&&transcenDestructive(called))return transcenReturn(method.getReturnType()==boolean.class?false:null);
            if(params.length>0)for(Object argument:params)if(TranscenFinality.transcenStopped(argument))return transcenReturn(transcenDefault(methodDescriptor(method)));
        }
        if(transcenUnsafe(owner)&&args.length>=2&&args[1] instanceof Long&&
            (name.startsWith("put")||name.startsWith("compareAnd")||name.startsWith("getAnd"))){
            Object target=args[0];long offset=((Long)args[1]).longValue();
            if(TranscenArmor.transcenProtected(target)||TranscenKlass.transcenProtectedStorage(target)){
                long first=Long.MAX_VALUE;for(Field field:TranscenCells.transcenFields(target.getClass()))try{first=Math.min(first,TRANSCEN_UNSAFE.objectFieldOffset(field));}catch(UnsupportedOperationException unavailable){ }
                if(offset>=0&&offset<first)return transcenReturn(transcenDefault(desc));
            }
            if(target!=null){
                List<Field> matches=TRANSCEN_OFFSETS.get(target instanceof Class?(Class<?>)target:target.getClass()).get(offset);
                if(matches!=null)for(Field field:matches)
                    if(TranscenArmor.transcenReflectWrite(target,field,args[args.length-1]))return transcenReturn(transcenDefault(desc));
            }
        }
        if(TranscenArmor.transcenProtected(owner)&&transcenDestructive(name))return transcenReturn(transcenDefault(desc));
        if(owner instanceof Map){
            Map map=(Map)owner;Object key=args.length==0?null:args[0];Object pinned=args.length==0?null:TranscenCells.transcenPinnedRead(owner,key);
            if(pinned!=null&&(name.equals("get")||name.equals("getOrDefault")))return transcenReturn(pinned);
            if(pinned!=null&&name.equals("containsKey"))return transcenReturn(true);
            if(name.equals("get")||name.equals("getOrDefault")||name.equals("containsKey"))return false;
            Object old=args.length==0?null:map.get(key);
            if((TranscenArmor.transcenPinned(old)||pinned!=null)&&(name.equals("remove")||name.equals("replace")||name.equals("put")||name.startsWith("compute")||name.equals("merge"))){
                if(name.equals("put")&&args.length>1&&args[1]==old)return false;
                return transcenReturn(desc.endsWith("Z")?false:desc.endsWith("V")?null:old==null?pinned:old);
            }
            if(name.equals("clear")){
                List<Object> keys=new ArrayList<Object>();boolean protect=TranscenCells.transcenHasPins(map);
                for(Object raw:map.entrySet()){Map.Entry entry=(Map.Entry)raw;if(TranscenArmor.transcenPinned(entry.getValue()))protect=true;else keys.add(entry.getKey());}
                if(protect){for(Object item:keys)map.remove(item);return transcenReturn(null);}
            }
        }
        if(owner instanceof Map.Entry&&name.equals("setValue")&&TranscenArmor.transcenPinned(((Map.Entry)owner).getValue()))return transcenReturn(((Map.Entry)owner).getValue());
        if(owner instanceof Iterator&&name.equals("remove")&&TranscenArmor.transcenPinned(TRANSCEN_ITERATED.get(owner)))return transcenReturn(null);
        if(owner instanceof Collection){
            final Collection values=(Collection)owner;
            if(name.equals("remove")&&args.length==1&&TranscenArmor.transcenPinned(args[0]))return transcenReturn(false);
            if(owner instanceof List&&args.length>0&&desc.startsWith("(I")&&args[0] instanceof Integer&&(name.equals("remove")||name.equals("set"))){int index=((Integer)args[0]).intValue();if(index>=0&&index<values.size()&&TranscenArmor.transcenPinned(((List)owner).get(index)))return transcenReturn(((List)owner).get(index));}
            if(name.equals("clear")||name.equals("removeIf")||name.equals("removeAll")||name.equals("retainAll")){
                boolean pinned=false;for(Object value:values)if(TranscenArmor.transcenPinned(value)){pinned=true;break;}
                if(pinned){final Object argument=args.length==0?null:args[0];final String operation=name;boolean changed=values.removeIf(new Predicate(){public boolean test(Object value){if(TranscenArmor.transcenPinned(value))return false;if(operation.equals("clear"))return true;if(operation.equals("removeIf"))return ((Predicate)argument).test(value);boolean contains=((Collection)argument).contains(value);return operation.equals("removeAll")?contains:!contains;}});return transcenReturn(name.equals("clear")?null:changed);}
            }
        }
        if(args.length>0&&(name.equals("put")||name.equals("putIfAbsent")||name.equals("add")||name.equals("offer")))for(Object value:args)if(TranscenFinality.transcenEntityDead(value))return transcenReturn(transcenDefault(desc));
        return false;
    }
    private static boolean transcenDestructive(String name){return name.equals("remove")||name.equals("setRemoved")||name.equals("discard")||name.equals("kill")||name.equals("die")||name.equals("m_142687_")||name.equals("m_142467_")||name.equals("m_146870_")||name.equals("m_6074_")||name.equals("m_6667_");}
    private static boolean transcenUnsafe(Object value){if(value==null)return false;String name=value.getClass().getName();return name.equals("sun.misc.Unsafe")||name.equals("jdk.internal.misc.Unsafe");}
    private static boolean transcenVariable(Object value){if(value==null)return false;for(Class<?> type=value.getClass();type!=null;type=type.getSuperclass())if(type.getName().equals("java.lang.invoke.VarHandle"))return true;return false;}
    private static boolean transcenWriteName(String name){return name.startsWith("set")||name.startsWith("put")||name.startsWith("compareAnd")||name.startsWith("getAnd");}
    private static final class TranscenHandle{final String name;final java.lang.ref.WeakReference<Object> bound;TranscenHandle(String name,Object bound){this.name=name;this.bound=new java.lang.ref.WeakReference<Object>(bound);}}
    private static TranscenHandle transcenHandle(MethodHandle handle){
        TranscenHandle cached=TRANSCEN_HANDLES.get(handle);if(cached!=null)return cached;
        String direct=null;Object bound=null;
        try{direct=TRANSCEN_LOOKUP.revealDirect(handle).getName();}catch(IllegalArgumentException indirect){ }
        ArrayDeque<Object> pending=new ArrayDeque<Object>();Set<Object> seen=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());pending.add(handle);Set<String> names=new HashSet<String>();
        while(!pending.isEmpty()){
            Object value=pending.removeFirst();if(value==null||!seen.add(value))continue;
            if(ReinforcedLayer.transcenEntity(value)||transcen.reinforced.reinforce2.StartupIntegrity.protectedObject(value)){if(bound!=null&&bound!=value){bound=null;break;}bound=value;continue;}
            if(value instanceof Object[]){for(Object child:(Object[])value)if(child!=null)pending.add(child);continue;}
            String type=value.getClass().getName();if(!type.startsWith("java.lang.invoke."))continue;
            if(type.equals("java.lang.invoke.MemberName")){Object member=ReinforcedLayer.transcenGet(value,"name");if(member instanceof String){String called=(String)member;if(called.equals("getHealth")||called.equals("m_21223_")||called.equals("getMaxHealth")||called.equals("m_21233_")||called.equals("isAlive")||called.equals("m_6084_")||called.equals("isDeadOrDying")||called.equals("m_21224_")||called.equals("isRemoved")||called.equals("m_213877_")||called.equals("setHealth")||called.equals("m_21153_")||transcenDestructive(called))names.add(called);}}
            for(Field field:TranscenCells.transcenFields(value.getClass())){Object child=ReinforcedLayer.transcenRead(value,field);if(child!=null&&(child instanceof MethodHandle||child instanceof Object[]||ReinforcedLayer.transcenEntity(child)||transcen.reinforced.reinforce2.StartupIntegrity.protectedObject(child)||child.getClass().getName().startsWith("java.lang.invoke.")))pending.add(child);}
        }
        if(direct==null&&names.size()==1)direct=names.iterator().next();cached=new TranscenHandle(direct,bound);TRANSCEN_HANDLES.put(handle,cached);return cached;
    }
    private static String methodDescriptor(Method method){
        Class<?> type=method.getReturnType();String result=type==void.class?"V":type==boolean.class?"Z":type==byte.class?"B":type==char.class?"C":type==short.class?"S":type==int.class?"I":type==long.class?"J":type==float.class?"F":type==double.class?"D":"L";
        return "()"+result;
    }
}
