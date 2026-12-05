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
    private static final ThreadLocal<int[]> ARRAY_GUARD=new ThreadLocal<int[]>(){
        @Override protected int[] initialValue(){return new int[1];}
    };
    private static volatile Object transcenSpawnPendingMap;
    private static volatile boolean transcenSpawnPendingChecked;
    private static volatile boolean transcenEnabled;
    static void transcenEnterInternal(){ARRAY_GUARD.get()[0]++;}
    static void transcenExitInternal(){int[] depth=ARRAY_GUARD.get();if(depth[0]>0)depth[0]--;}
    private static boolean transcenInGuard(){return ARRAY_GUARD.get()[0]>0;}
    private static boolean transcenIsSpawnPendingMap(Object map){
        if(map==null)return false;
        Object cached=transcenSpawnPendingMap;
        if(cached!=null)return map==cached;
        if(transcenSpawnPendingChecked)return false;
        Class<?> body=TranscenArmor.transcenBodyType();
        if(body==null)return false;
        try{
            Class<?> events=Class.forName("com.example.transcenmod.event.TranscenEvents",false,body.getClassLoader());
            Object set=ReinforcedLayer.transcenGet(events,"SPAWN_PENDING");
            if(set instanceof java.util.concurrent.ConcurrentHashMap.KeySetView){
                Object backing=((java.util.concurrent.ConcurrentHashMap.KeySetView<?,?>)set).getMap();
                if(backing!=null){
                    transcenSpawnPendingMap=backing;
                    transcenSpawnPendingChecked=true;
                    return map==backing;
                }
            }
        }catch(Throwable ignored){}
        return false;
    }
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
    private static volatile boolean transcenHasProtectedIterators;
    private static boolean transcenMaybeMixinObject(Object value){
        if(value==null)return false;
        Class<?> c=value.getClass();
        return c==transcen.reinforced.reinforce2.StartupIntegrity.MIXIN_CONFIG_TYPE
                ||c==transcen.reinforced.reinforce2.StartupIntegrity.MIXIN_WRAPPER_TYPE
                ||c==transcen.reinforced.reinforce2.StartupIntegrity.MIXIN_INFO_TYPE;
    }
    public static boolean transcenInterested(Object owner,String name){
        if((!transcenEnabled&&!transcen.reinforced.reinforce2.StartupIntegrity.active())||owner==null)return false;
        if(!transcenEnabled)return owner instanceof Field||owner instanceof Method||owner instanceof Constructor||owner instanceof MethodHandle
                ||transcenUnsafe(owner)||transcenVariable(owner)
                ||transcen.reinforced.reinforce2.StartupIntegrity.protectedObject(owner)
                ||(transcenHasProtectedIterators&&owner instanceof Iterator);
        if(owner instanceof Map&&(name.equals("get")||name.equals("getOrDefault")||name.equals("containsKey")))return TranscenCells.transcenHasPins(owner);
        return owner instanceof Map||owner instanceof Collection||owner instanceof Iterator||owner instanceof Map.Entry||owner instanceof Field||owner instanceof Method||owner instanceof Constructor||owner instanceof MethodHandle||transcenUnsafe(owner)||transcenVariable(owner)||TranscenArmor.transcenOwn(owner)||SrParasitesGuard.isProtectedPlayer(owner);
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
    private static Object transcenUnwrapPinned(Object value){
        if(value==null)return null;
        if(TranscenArmor.transcenStored(value))return value;
        if(value instanceof UUID)return TranscenArmor.transcenPinned(value)?value:null;
        if(value instanceof Map.Entry){
            try{
                Map.Entry<?,?> entry=(Map.Entry<?,?>)value;
                Object v=entry.getValue();
                if(TranscenArmor.transcenStored(v)||(v instanceof UUID&&TranscenArmor.transcenPinned(v)))return v;
                Object k=entry.getKey();
                if(TranscenArmor.transcenStored(k)||(k instanceof UUID&&TranscenArmor.transcenPinned(k)))return k;
            }catch(Throwable ignored){
                return null;
            }
        }
        return null;
    }
    public static Object transcenNext(Object iterator,Object value){
        if(!transcenEnabled){
            if(transcenMaybeMixinObject(value)&&transcen.reinforced.reinforce2.StartupIntegrity.isProtectedMixinObject(value)){
                TRANSCEN_ITERATED.put(iterator,value);
                transcenHasProtectedIterators=true;
            }else if(transcenHasProtectedIterators&&TRANSCEN_ITERATED.containsKey(iterator)){
                TRANSCEN_ITERATED.remove(iterator);
                if(TRANSCEN_ITERATED.isEmpty())transcenHasProtectedIterators=false;
            }
            return value;
        }
        Object tracked=transcenUnwrapPinned(value);
        if(tracked==null&&transcenMaybeMixinObject(value)&&transcen.reinforced.reinforce2.StartupIntegrity.isProtectedMixinObject(value))tracked=value;
        if(tracked!=null)TRANSCEN_ITERATED.put(iterator,tracked);
        else if(TRANSCEN_ITERATED.containsKey(iterator))TRANSCEN_ITERATED.remove(iterator);
        return value;
    }
    private static Object transcenDefault(String desc){
        switch(desc.charAt(desc.lastIndexOf(')')+1)){
            case 'Z':return false;case 'B':return (byte)0;case 'C':return (char)0;case 'S':return (short)0;case 'I':return 0;case 'J':return 0L;case 'F':return 0F;case 'D':return 0D;default:return null;
        }
    }
    @SuppressWarnings({"rawtypes","unchecked"})
    public static boolean transcenBefore(Object owner,String name,String desc,Object[] args){
        if(transcenUnsafe(owner)){
            if(transcen.reinforced.reinforce2.UnsafeEntryPolicy.bypass(name,desc,args))return false;
            transcen.reinforced.reinforce2.UnsafeEntryPolicy.requireAuthorizedAccess();
        }
        if(owner instanceof Field&&name.startsWith("get")&&args.length>=1){
            Field field=(Field)owner;
            String decl=field.getDeclaringClass().getName();
            String fname=field.getName();
            String ftype=field.getType().getName();
            if(decl.equals("jdk.internal.misc.Unsafe")||ftype.equals("jdk.internal.misc.Unsafe")
                    ||(decl.equals("sun.misc.Unsafe")&&fname.equals("theInternalUnsafe"))){
                transcen.reinforced.reinforce2.UnsafeEntryPolicy.requireJvmInternalUnsafeAccess();
            }else if(decl.equals("sun.misc.Unsafe")
                    ||(decl.equals("org.lwjgl.system.MemoryUtil")&&fname.equals("UNSAFE"))
                    ||(decl.equals("java.lang.invoke.MethodHandles$Lookup")&&fname.equals("IMPL_LOOKUP"))){
                transcen.reinforced.reinforce2.UnsafeEntryPolicy.requireAuthorizedAccess();
            }
            if(name.equals("get")&&transcen.reinforced.reinforce2.StartupIntegrity.denyRead(args[0],field))
                return transcenReturn(null);
        }
        if(owner instanceof Constructor&&name.equals("newInstance")){
            String decl=((Constructor<?>)owner).getDeclaringClass().getName();
            if(decl.equals("jdk.internal.misc.Unsafe")){
                transcen.reinforced.reinforce2.UnsafeEntryPolicy.requireJvmInternalUnsafeAccess();
            }
        }
        if(owner instanceof VarHandle&&name.startsWith("get")
                &&"jdk.internal.misc.Unsafe".equals(((VarHandle)owner).varType().getName())){
            transcen.reinforced.reinforce2.UnsafeEntryPolicy.requireJvmInternalUnsafeAccess();
        }
        if(owner instanceof Field&&name.startsWith("set")&&args.length>1
                &&transcen.reinforced.reinforce2.StartupIntegrity.denyWrite(args[0],(Field)owner,args[1]))
            return transcenReturn(transcenDefault(desc));
        if(transcen.reinforced.reinforce2.StartupIntegrity.hasProtectedMixins()){
            if(owner instanceof Iterator&&name.equals("remove")
                    &&transcen.reinforced.reinforce2.StartupIntegrity.denyMixinMutation(TRANSCEN_ITERATED.get(owner)))
                return transcenReturn(null);
            if(owner instanceof Collection){
                final Collection values=(Collection)owner;
                if(name.equals("remove")&&args.length==1
                        &&transcen.reinforced.reinforce2.StartupIntegrity.denyMixinMutation(args[0]))
                    return transcenReturn(false);
                if(owner instanceof List&&args.length>0&&desc.startsWith("(I")&&args[0] instanceof Integer
                        &&(name.equals("remove")||name.equals("set"))){
                    int index=((Integer)args[0]).intValue();
                    try{
                        if(index>=0&&index<values.size()){
                            Object cur=((List)owner).get(index);
                            if(transcen.reinforced.reinforce2.StartupIntegrity.denyMixinMutation(cur))
                                return transcenReturn(cur);
                        }
                    }catch(Throwable ignored){}
                }
                if(name.equals("clear")||name.equals("removeIf")||name.equals("removeAll")||name.equals("retainAll")){
                    boolean protectedMixin=false;
                    try{for(Object value:values)if(transcen.reinforced.reinforce2.StartupIntegrity.denyMixinMutation(value)){protectedMixin=true;break;}}
                    catch(Throwable ignored){}
                    if(protectedMixin){
                        final Object argument=args.length==0?null:args[0];
                        final String operation=name;
                        boolean changed=values.removeIf(new Predicate(){
                            public boolean test(Object value){
                                if(transcen.reinforced.reinforce2.StartupIntegrity.isProtectedMixinObject(value))return false;
                                if(operation.equals("clear"))return true;
                                if(operation.equals("removeIf"))return ((Predicate)argument).test(value);
                                boolean contains=((Collection)argument).contains(value);
                                return operation.equals("removeAll")?contains:!contains;
                            }
                        });
                        return transcenReturn(name.equals("clear")?null:changed);
                    }
                }
            }
        }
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
        if(!transcenEnabled&&!(owner instanceof MethodHandle)&&!(owner instanceof Method)&&!(owner instanceof Constructor))return false;
        if(transcenVariable(owner)&&transcenWriteName(name)){
            for(Object argument:args)if(TranscenArmor.transcenProtected(argument)||SrParasitesGuard.isProtectedPlayer(argument)||TranscenKlass.transcenProtectedStorage(argument)||TranscenKlass.transcenProtectedLevel(argument))return transcenReturn(transcenDefault(desc));
            for(Field field:TranscenCells.transcenFields(owner.getClass())){Object base=ReinforcedLayer.transcenRead(owner,field);if(base instanceof Class){String type=((Class<?>)base).getName();if(type.startsWith("com.example.transcenmod.")||type.startsWith("transcen.reinforced."))return transcenReturn(transcenDefault(desc));}}
        }
        if(owner instanceof MethodHandle&&(name.equals("invoke")||name.equals("invokeExact")||name.equals("invokeWithArguments"))){
            TranscenHandle proof=transcenHandle((MethodHandle)owner);Object receiver=proof.bound.get();
            if(proof.owner!=null){
                if((proof.owner.equals("jdk/internal/misc/Unsafe")
                        &&("getUnsafe".equals(proof.name)||"<init>".equals(proof.name)||"theUnsafe".equals(proof.name)))
                        ||(proof.owner.equals("sun/misc/Unsafe")&&"theInternalUnsafe".equals(proof.name))
                        ||((MethodHandle)owner).type().returnType().getName().equals("jdk.internal.misc.Unsafe")){
                    transcen.reinforced.reinforce2.UnsafeEntryPolicy.requireJvmInternalUnsafeAccess();
                }else if(proof.owner.equals("sun/misc/Unsafe")||proof.owner.equals("jdk/internal/misc/Unsafe")){
                    transcen.reinforced.reinforce2.UnsafeEntryPolicy.requireAuthorizedAccess();
                }else if(transcen.reinforced.reinforce2.NativeGate.isRestrictedBridge(proof.owner,proof.name)){
                    transcen.reinforced.reinforce2.NativeGate.requireAuthorizedBridgeEntry(proof.owner,proof.name);
                }
            }else if(((MethodHandle)owner).type().returnType().getName().equals("jdk.internal.misc.Unsafe")){
                transcen.reinforced.reinforce2.UnsafeEntryPolicy.requireJvmInternalUnsafeAccess();
            }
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
                boolean srpPlayer=SrParasitesGuard.isProtectedPlayer(receiver);
                if(protectedBody||dead){String called=proof.name;
                    if(called.equals("getHealth")||called.equals("m_21223_")||called.equals("getMaxHealth")||called.equals("m_21233_"))return transcenReturn(protectedBody?ReinforcedLayer.transcenNativeVital():0F);
                    if(called.equals("isAlive")||called.equals("m_6084_"))return transcenReturn(protectedBody);
                    if(called.equals("isDeadOrDying")||called.equals("m_21224_")||called.equals("isRemoved")||called.equals("m_213877_"))return transcenReturn(!protectedBody);
                    if(protectedBody&&(transcenDestructive(called)||called.equals("setHealth")||called.equals("m_21153_")))return transcenReturn(transcenDefault(desc));
                }
                if(srpPlayer){String called=proof.name;
                    if(called.equals("getHealth")||called.equals("m_21223_")||called.equals("getMaxHealth")||called.equals("m_21233_"))return transcenReturn(20.0F);
                    if(called.equals("isAlive")||called.equals("m_6084_"))return transcenReturn(true);
                    if(called.equals("isDeadOrDying")||called.equals("m_21224_")||called.equals("isRemoved")||called.equals("m_213877_"))return transcenReturn(false);
                    if(called.equals("getRemovalReason")||called.equals("m_146911_"))return transcenReturn(null);
                    if(transcenDestructive(called)||called.equals("setHealth")||called.equals("m_21153_")||called.equals("hurt")||called.equals("m_6469_")||called.equals("actuallyHurt")||called.equals("m_6475_")||called.equals("knockback")||called.equals("m_147240_"))return transcenReturn(transcenDefault(desc));
                }
            }
        }
        if(owner instanceof Field&&name.startsWith("set")&&args.length>0){Field field=(Field)owner;Object target=args[0];Object value=args.length>1?args[1]:null;if(TranscenArmor.transcenReflectWrite(target,field,value))return transcenReturn(null);}
        if(owner instanceof Method&&name.equals("invoke")&&args.length==2){
            Method method=(Method)owner;Object target=args[0];String called=method.getName();Object[] params=args[1] instanceof Object[]?(Object[])args[1]:new Object[0];
            String declInternal=method.getDeclaringClass().getName().replace('.','/');
            if((declInternal.equals("jdk/internal/misc/Unsafe")&&("getUnsafe".equals(called)||method.getReturnType().getName().equals("jdk.internal.misc.Unsafe")))
                    ||method.getReturnType().getName().equals("jdk.internal.misc.Unsafe")){
                transcen.reinforced.reinforce2.UnsafeEntryPolicy.requireJvmInternalUnsafeAccess();
            }else if(declInternal.equals("sun/misc/Unsafe")||declInternal.equals("jdk/internal/misc/Unsafe")){
                if(!transcen.reinforced.reinforce2.UnsafeEntryPolicy.bypass(called,methodDescriptor(method),params)){
                    transcen.reinforced.reinforce2.UnsafeEntryPolicy.requireAuthorizedAccess();
                }
            }else if(transcen.reinforced.reinforce2.NativeGate.isRestrictedBridge(declInternal,called)){
                transcen.reinforced.reinforce2.NativeGate.requireAuthorizedBridgeEntry(declInternal,called);
            }
            if(transcenUnsafe(target)&&transcen.reinforced.reinforce2.UnsafeEntryPolicy.bypass(called,methodDescriptor(method),params))return false;
            if(transcen.reinforced.reinforce2.StartupIntegrity.active()
                    &&(transcenUnsafe(target)||transcenVariable(target)||target instanceof Field||target instanceof Map||target instanceof Collection)
                    &&transcenBefore(target,called,methodDescriptor(method),params))return true;
            if(!transcenEnabled)return false;
            if(target!=null&&(called.equals("getHealth")||called.equals("m_21223_")||called.equals("getMaxHealth")||called.equals("m_21233_"))&&method.getReturnType()==float.class){
                if(TranscenArmor.transcenProtected(target))return transcenReturn(ReinforcedLayer.transcenNativeVital());
                if(SrParasitesGuard.isProtectedPlayer(target))return transcenReturn(20.0F);
                if(ReinforcedLayer.isDead(target))return transcenReturn(0F);
            }
            if(target!=null&&TranscenFinality.transcenStopped(target))return transcenReturn(transcenDefault(methodDescriptor(method)));
            if(target!=null&&TranscenArmor.transcenProtected(target)&&transcenDestructive(called))return transcenReturn(method.getReturnType()==boolean.class?false:null);
            if(target!=null&&SrParasitesGuard.isProtectedPlayer(target)){
                if(called.equals("isAlive")||called.equals("m_6084_"))return transcenReturn(true);
                if(called.equals("isDeadOrDying")||called.equals("m_21224_")||called.equals("isRemoved")||called.equals("m_213877_"))return transcenReturn(false);
                if(called.equals("getRemovalReason")||called.equals("m_146911_"))return transcenReturn(null);
                if(transcenDestructive(called)||called.equals("setHealth")||called.equals("m_21153_")||called.equals("hurt")||called.equals("m_6469_")||called.equals("actuallyHurt")||called.equals("m_6475_")||called.equals("knockback")||called.equals("m_147240_"))return transcenReturn(method.getReturnType()==boolean.class?false:null);
            }
            if(params.length>0)for(Object argument:params)if(TranscenFinality.transcenStopped(argument))return transcenReturn(transcenDefault(methodDescriptor(method)));
        }
        if(transcenUnsafe(owner)&&args.length>=2&&args[1] instanceof Long&&
            (name.startsWith("put")||name.startsWith("compareAnd")||name.startsWith("getAnd"))){
            Object target=args[0];long offset=((Long)args[1]).longValue();
            if(TranscenArmor.transcenProtected(target)||SrParasitesGuard.isProtectedPlayer(target)||TranscenKlass.transcenProtectedStorage(target)||TranscenKlass.transcenProtectedLevel(target)){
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
        if(SrParasitesGuard.isProtectedPlayer(owner)&&transcenDestructive(name)){
            Object reason=args.length>0?args[0]:null;
            if((name.equals("remove")||name.equals("setRemoved")||name.equals("m_142687_")||name.equals("m_142467_"))&&!SrParasitesGuard.blockRemoval(owner,reason))return false;
            return transcenReturn(transcenDefault(desc));
        }
        if(owner instanceof Map){
            if(transcenIsSpawnPendingMap(owner))return false;
            Map map=(Map)owner;Object key=args.length==0?null:args[0];Object pinned=args.length==0?null:TranscenCells.transcenPinnedRead(owner,key);
            if(pinned!=null&&(name.equals("get")||name.equals("getOrDefault")))return transcenReturn(pinned);
            if(pinned!=null&&name.equals("containsKey"))return transcenReturn(true);
            if(name.equals("get")||name.equals("getOrDefault")||name.equals("containsKey"))return false;
            Object old=null;
            if(args.length!=0){try{old=map.get(key);}catch(Throwable ignored){}}
            if((TranscenArmor.transcenPinned(key)||TranscenArmor.transcenPinned(old)||pinned!=null)&&(name.equals("remove")||name.equals("replace")||name.equals("put")||name.startsWith("compute")||name.equals("merge"))){
                if(name.equals("put")&&args.length>1&&args[1]==old)return false;
                return transcenReturn(desc.endsWith("Z")?false:desc.endsWith("V")?null:old==null?pinned:old);
            }
            if(name.equals("clear")){
                List<Object> keys=new ArrayList<Object>();boolean protect=TranscenCells.transcenHasPins(map);
                try{
                    for(Object raw:map.entrySet()){
                        Map.Entry entry=(Map.Entry)raw;
                        Object k=null,v=null;
                        try{k=entry.getKey();v=entry.getValue();}catch(Throwable ignored){continue;}
                        if(TranscenArmor.transcenPinned(k)||TranscenArmor.transcenPinned(v))protect=true;
                        else keys.add(k);
                    }
                }catch(Throwable ignored){}
                if(protect){
                    transcenEnterInternal();
                    try{for(Object item:keys)try{map.remove(item);}catch(Throwable ignored){}}
                    finally{transcenExitInternal();}
                    return transcenReturn(null);
                }
            }
        }
        if(owner instanceof Map.Entry&&name.equals("setValue")){
            try{Object cur=((Map.Entry)owner).getValue();if(TranscenArmor.transcenPinned(cur))return transcenReturn(cur);}catch(Throwable ignored){}
        }
        if(owner instanceof Iterator&&name.equals("remove")&&TranscenArmor.transcenPinned(TRANSCEN_ITERATED.get(owner)))return transcenReturn(null);
        if(owner instanceof Collection){
            final Collection values=(Collection)owner;
            if(name.equals("remove")&&args.length==1&&TranscenArmor.transcenPinned(args[0]))return transcenReturn(false);
            if(owner instanceof List&&args.length>0&&desc.startsWith("(I")&&args[0] instanceof Integer&&(name.equals("remove")||name.equals("set"))){
                int index=((Integer)args[0]).intValue();
                try{if(index>=0&&index<values.size()){Object cur=((List)owner).get(index);if(TranscenArmor.transcenPinned(cur))return transcenReturn(cur);}}catch(Throwable ignored){}
            }
            if(name.equals("clear")||name.equals("removeIf")||name.equals("removeAll")||name.equals("retainAll")){
                boolean pinned=false;
                try{for(Object value:values)if(TranscenArmor.transcenPinned(value)){pinned=true;break;}}catch(Throwable ignored){}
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
    private static final class TranscenHandle{final String owner;final String name;final java.lang.ref.WeakReference<Object> bound;TranscenHandle(String owner,String name,Object bound){this.owner=owner;this.name=name;this.bound=new java.lang.ref.WeakReference<Object>(bound);}}
    private static TranscenHandle transcenHandle(MethodHandle handle){
        TranscenHandle cached=TRANSCEN_HANDLES.get(handle);if(cached!=null)return cached;
        String direct=null,directOwner=null;Object bound=null;
        try{
            MethodHandleInfo info=TRANSCEN_LOOKUP.revealDirect(handle);
            direct=info.getName();
            directOwner=info.getDeclaringClass().getName().replace('.','/');
        }catch(IllegalArgumentException indirect){ }
        ArrayDeque<Object> pending=new ArrayDeque<Object>();Set<Object> seen=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());pending.add(handle);Set<String> names=new HashSet<String>();
        while(!pending.isEmpty()){
            Object value=pending.removeFirst();if(value==null||!seen.add(value))continue;
            if(ReinforcedLayer.transcenEntity(value)||transcen.reinforced.reinforce2.StartupIntegrity.protectedObject(value)){if(bound!=null&&bound!=value){bound=null;break;}bound=value;continue;}
            if(value instanceof Object[]){for(Object child:(Object[])value)if(child!=null)pending.add(child);continue;}
            String type=value.getClass().getName();if(!type.startsWith("java.lang.invoke."))continue;
            if(type.equals("java.lang.invoke.MemberName")){
                Object member=ReinforcedLayer.transcenGet(value,"name");
                Object clazzObj=ReinforcedLayer.transcenGet(value,"clazz");
                if(clazzObj instanceof Class&&directOwner==null){
                    String cn=((Class<?>)clazzObj).getName().replace('.','/');
                    if(cn.equals("sun/misc/Unsafe")||cn.equals("jdk/internal/misc/Unsafe")
                            ||transcen.reinforced.reinforce2.NativeGate.isRestrictedBridge(cn,member instanceof String?(String)member:null)){
                        directOwner=cn;
                        if(member instanceof String&&direct==null)direct=(String)member;
                    }
                }
                if(member instanceof String){String called=(String)member;if(called.equals("getHealth")||called.equals("m_21223_")||called.equals("getMaxHealth")||called.equals("m_21233_")||called.equals("isAlive")||called.equals("m_6084_")||called.equals("isDeadOrDying")||called.equals("m_21224_")||called.equals("isRemoved")||called.equals("m_213877_")||called.equals("setHealth")||called.equals("m_21153_")||transcenDestructive(called))names.add(called);}
            }
            for(Field field:TranscenCells.transcenFields(value.getClass())){Object child=ReinforcedLayer.transcenRead(value,field);if(child!=null&&(child instanceof MethodHandle||child instanceof Object[]||ReinforcedLayer.transcenEntity(child)||transcen.reinforced.reinforce2.StartupIntegrity.protectedObject(child)||child.getClass().getName().startsWith("java.lang.invoke.")))pending.add(child);}
        }
        if(direct==null&&names.size()==1)direct=names.iterator().next();cached=new TranscenHandle(directOwner,direct,bound);TRANSCEN_HANDLES.put(handle,cached);return cached;
    }
    private static String methodDescriptor(Method method){
        Class<?> type=method.getReturnType();String result=type==void.class?"V":type==boolean.class?"Z":type==byte.class?"B":type==char.class?"C":type==short.class?"S":type==int.class?"I":type==long.class?"J":type==float.class?"F":type==double.class?"D":"L";
        return "()"+result;
    }

    public static boolean transcenArrayEntryProtected(Object item){
        if(!transcenEnabled||item==null)return false;
        int[] depth=ARRAY_GUARD.get();
        if(depth[0]>0)return false;
        depth[0]++;
        try{
            if(TranscenArmor.transcenPinned(item))return true;
            String cn=item.getClass().getName();
            if(cn.equals("java.util.LinkedList$Node")){
                Object inner=ReinforcedLayer.transcenGet(item,"item");
                if(inner!=null&&TranscenArmor.transcenPinned(inner))return true;
            }else if(cn.equals("net.minecraft.world.level.entity.EntitySection")){
                Object storage=ReinforcedLayer.transcenGet(item,"storage","f_156827_");
                if(storage!=null&&TranscenCells.transcenHasPins(storage))return true;
                if(storage instanceof Iterable){
                    for(Object e:(Iterable<?>)storage)if(TranscenArmor.transcenProtected(e))return true;
                }
            }
            return false;
        }catch(Throwable ignored){
            return false;
        }finally{
            depth[0]--;
        }
    }

    public static boolean transcenDenyArrayStore(Object[] array,int index,Object newValue){
        if(!transcenEnabled||array==null||index<0||index>=array.length)return false;
        Object old=array[index];
        if(old==null||old==newValue)return false;
        if(transcenInGuard())return false;
        return transcenArrayEntryProtected(old);
    }

    public static boolean transcenDenyFastutilRemove(Object map,int pos){
        if(!transcenEnabled||map==null||pos<0)return false;
        int[] depth=ARRAY_GUARD.get();
        if(depth[0]>0)return false;
        depth[0]++;
        try{
            Object values=ReinforcedLayer.transcenGet(map,"value");
            if(values instanceof Object[]){
                Object[] arr=(Object[])values;
                if(pos<arr.length&&arr[pos]!=null){
                    Object item=arr[pos];
                    if(TranscenArmor.transcenPinned(item))return true;
                    if(item.getClass().getName().equals("net.minecraft.world.level.entity.EntitySection")){
                        Object storage=ReinforcedLayer.transcenGet(item,"storage","f_156827_");
                        if(storage instanceof Iterable){
                            for(Object e:(Iterable<?>)storage)if(TranscenArmor.transcenProtected(e))return true;
                        }
                    }
                }
            }
            return false;
        }catch(Throwable ignored){
            return false;
        }finally{
            depth[0]--;
        }
    }

    public static boolean transcenDenyMapKeyRemove(Object map,Object key){
        if(!transcenEnabled||!(map instanceof Map)||key==null)return false;
        int[] depth=ARRAY_GUARD.get();
        if(depth[0]>0)return false;
        depth[0]++;
        try{
            if(transcenIsSpawnPendingMap(map))return false;
            if(TranscenArmor.transcenPinned(key))return true;
            Object val=null;
            try{val=((Map<?,?>)map).get(key);}catch(Throwable ignored){}
            if(val==null)return false;
            if(TranscenArmor.transcenPinned(val))return true;
            if(val.getClass().getName().equals("net.minecraft.world.level.entity.EntitySection")){
                Object storage=ReinforcedLayer.transcenGet(val,"storage","f_156827_");
                if(storage instanceof Iterable){
                    for(Object e:(Iterable<?>)storage)if(TranscenArmor.transcenProtected(e))return true;
                }
            }
            return false;
        }catch(Throwable ignored){
            return false;
        }finally{
            depth[0]--;
        }
    }

    public static boolean transcenDenyListRemoveAt(Object list,int index){
        if(!transcenEnabled||!(list instanceof List)||index<0)return false;
        int[] depth=ARRAY_GUARD.get();
        if(depth[0]>0)return false;
        depth[0]++;
        try{
            List<?> l=(List<?>)list;
            if(index>=l.size())return false;
            Object item=l.get(index);
            return item!=null&&TranscenArmor.transcenPinned(item);
        }catch(Throwable ignored){
            return false;
        }finally{
            depth[0]--;
        }
    }

    public static boolean transcenDenyClearCollection(Object col){
        if(!transcenEnabled||!(col instanceof Collection))return false;
        int[] depth=ARRAY_GUARD.get();
        if(depth[0]>0)return false;
        depth[0]++;
        boolean hasProtected=false;
        try{
            Collection<?> c=(Collection<?>)col;
            if(c.isEmpty())return false;
            for(Object item:c){
                if(item!=null&&TranscenArmor.transcenPinned(item)){hasProtected=true;break;}
            }
            if(!hasProtected)return false;
            Iterator<?> it=c.iterator();
            while(it.hasNext()){
                Object item=it.next();
                if(item==null||!TranscenArmor.transcenPinned(item)){
                    try{it.remove();}catch(Throwable ignored){}
                }
            }
            return true;
        }catch(Throwable ignored){
            return hasProtected;
        }finally{
            depth[0]--;
        }
    }

    public static boolean transcenDenyClearMap(Object map){
        if(!transcenEnabled||!(map instanceof Map))return false;
        int[] depth=ARRAY_GUARD.get();
        if(depth[0]>0)return false;
        depth[0]++;
        boolean hasProtected=false;
        try{
            if(transcenIsSpawnPendingMap(map))return false;
            Map<?,?> m=(Map<?,?>)map;
            if(m.isEmpty())return false;
            for(Map.Entry<?,?> e:m.entrySet()){
                Object k=null,v=null;
                try{k=e.getKey();v=e.getValue();}catch(Throwable ignored){continue;}
                if((k!=null&&TranscenArmor.transcenPinned(k))||(v!=null&&TranscenArmor.transcenPinned(v))){hasProtected=true;break;}
            }
            if(!hasProtected)return false;
            Iterator<? extends Map.Entry<?,?>> it=m.entrySet().iterator();
            while(it.hasNext()){
                Map.Entry<?,?> e=it.next();
                Object k=null,v=null;
                try{k=e.getKey();v=e.getValue();}catch(Throwable ignored){continue;}
                if((k==null||!TranscenArmor.transcenPinned(k))&&(v==null||!TranscenArmor.transcenPinned(v))){
                    try{it.remove();}catch(Throwable ignored){}
                }
            }
            return true;
        }catch(Throwable ignored){
            return hasProtected;
        }finally{
            depth[0]--;
        }
    }

    public static void transcenGuardedArrayCopy(Object src,int srcPos,Object dest,int destPos,int length){
        if(!transcenEnabled||!(dest instanceof Object[])||!(src instanceof Object[])||length<=0||transcenInGuard()){
            System.arraycopy(src,srcPos,dest,destPos,length);
            return;
        }
        Object[] destArr=(Object[])dest;
        Object[] srcArr=(Object[])src;
        if(srcPos<0||destPos<0||srcPos+length>srcArr.length||destPos+length>destArr.length){
            System.arraycopy(src,srcPos,dest,destPos,length);
            return;
        }
        boolean hasProtected=false;
        for(int i=0;i<length;i++){
            Object existing=destArr[destPos+i];
            if(existing!=null&&existing!=srcArr[srcPos+i]&&transcenArrayEntryProtected(existing)){
                hasProtected=true;
                break;
            }
        }
        if(!hasProtected){
            System.arraycopy(src,srcPos,dest,destPos,length);
            return;
        }
        if(srcArr==destArr&&destPos>srcPos){
            for(int i=length-1;i>=0;i--){
                Object existing=destArr[destPos+i];
                Object incoming=srcArr[srcPos+i];
                if(existing==null||existing==incoming||!transcenArrayEntryProtected(existing)){
                    destArr[destPos+i]=incoming;
                }
            }
        }else{
            for(int i=0;i<length;i++){
                Object existing=destArr[destPos+i];
                Object incoming=srcArr[srcPos+i];
                if(existing==null||existing==incoming||!transcenArrayEntryProtected(existing)){
                    destArr[destPos+i]=incoming;
                }
            }
        }
    }

    public static void transcenGuardedArraysFillAll(Object[] a,Object val){
        if(!transcenEnabled||a==null||transcenInGuard()){
            Arrays.fill(a,val);
            return;
        }
        transcenGuardedArraysFill(a,0,a.length,val);
    }

    public static void transcenGuardedArraysFill(Object[] a,int fromIndex,int toIndex,Object val){
        if(!transcenEnabled||a==null||fromIndex<0||toIndex>a.length||fromIndex>toIndex||transcenInGuard()){
            Arrays.fill(a,fromIndex,toIndex,val);
            return;
        }
        for(int i=fromIndex;i<toIndex;i++){
            Object existing=a[i];
            if(existing==null||existing==val||!transcenArrayEntryProtected(existing)){
                a[i]=val;
            }
        }
    }
}
