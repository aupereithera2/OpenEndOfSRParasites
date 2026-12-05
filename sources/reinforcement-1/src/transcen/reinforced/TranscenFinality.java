package transcen.reinforced;

import java.lang.ref.WeakReference;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.reflect.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public final class TranscenFinality {
    private static final Map<UUID,List<WeakReference<Object>>> TRANSCEN_TARGETS=new ConcurrentHashMap<UUID,List<WeakReference<Object>>>();
    private static final Map<Object,Boolean> TRANSCEN_RETIRED=new TranscenIdentityMap<Object,Boolean>();
    private static final TranscenIdentityMap<Object,TranscenWitness> TRANSCEN_IDENTITIES=new TranscenIdentityMap<Object,TranscenWitness>();
    private static final Set<UUID> TRANSCEN_RETALIATED_PLAYER_IDS=ConcurrentHashMap.newKeySet();
    private static final TranscenIdentityMap<Object,Boolean> TRANSCEN_RETALIATED_PLAYER_OBJS=new TranscenIdentityMap<Object,Boolean>();
    private static final ClassValue<TranscenReference[]> TRANSCEN_REFERENCES=new ClassValue<TranscenReference[]>(){
        protected TranscenReference[] computeValue(Class<?> type){
            List<Field> fields=TranscenCells.transcenFields(type);
            TranscenReference[] reads=new TranscenReference[fields.size()];
            for(int i=0;i<reads.length;i++)reads[i]=new TranscenReference(fields.get(i));
            return reads;
        }
    };
    private static final Set<String> TRANSCEN_FAILURES=ConcurrentHashMap.newKeySet();
    private static volatile Class<?>[] transcenCatalog=new Class<?>[0];
    private static volatile long transcenRefreshed;
    private static volatile boolean transcenTerminalCatalog;
    private static final AtomicBoolean TRANSCEN_REFRESHING=new AtomicBoolean();
    private static final java.util.concurrent.atomic.AtomicLong TRANSCEN_GENERATION=new java.util.concurrent.atomic.AtomicLong();
    private static final ThreadLocal<TranscenQueue> TRANSCEN_WORK=new ThreadLocal<TranscenQueue>(){protected TranscenQueue initialValue(){return new TranscenQueue();}};
    private TranscenFinality(){}
    private static final class TranscenWitness{final UUID identity;final Class<?> type;TranscenWitness(UUID identity,Class<?> type){this.identity=identity;this.type=type;}}
    private static final class TranscenReference{
        final Field field;
        final MethodHandle getter;
        TranscenReference(Field field){
            this.field=field;
            MethodHandle resolved;
            try{resolved=TranscenLens.TRANSCEN_LOOKUP.unreflectGetter(field).asType(MethodType.methodType(Object.class,Object.class));}
            catch(IllegalAccessException unavailable){resolved=null;}
            getter=resolved;
        }
        Object read(Object owner){
            if(getter==null)return ReinforcedLayer.transcenRead(owner,field);
            try{return (Object)getter.invokeExact(owner);}
            catch(RuntimeException|Error failure){throw failure;}
            catch(Throwable failure){throw new IllegalStateException("Terminal reference getter failed",failure);}
        }
    }
    static boolean transcenHasWitnesses(){return !TRANSCEN_TARGETS.isEmpty()||TRANSCEN_IDENTITIES.transcenHasEntries();}
    static boolean transcenObjectMarked(Object value){return value!=null&&TRANSCEN_IDENTITIES.containsKey(value);}
    static Class<?> transcenOriginalType(Object value){TranscenWitness saved=TRANSCEN_IDENTITIES.get(value);return saved==null?null:saved.type;}
    static UUID transcenIdentity(Object value){TranscenWitness saved=TRANSCEN_IDENTITIES.get(value);return saved==null?null:saved.identity;}
    static void transcenStop(){TRANSCEN_WORK.remove();}
    public static void transcenCapture(Object entity){
        UUID id=ReinforcedLayer.transcenUuid(entity);if(id==null||TranscenArmor.transcenOwn(entity))return;
        if(!TRANSCEN_IDENTITIES.containsKey(entity))TRANSCEN_IDENTITIES.put(entity,new TranscenWitness(id,entity.getClass()));
        TranscenLens.transcenEnable();
        List<WeakReference<Object>> targets=TRANSCEN_TARGETS.get(id);if(targets==null){List<WeakReference<Object>> next=Collections.synchronizedList(new ArrayList<WeakReference<Object>>());List<WeakReference<Object>> old=TRANSCEN_TARGETS.putIfAbsent(id,next);targets=old==null?next:old;}
        synchronized(targets){for(WeakReference<Object> ref:targets)if(ref.get()==entity)return;targets.add(new WeakReference<Object>(entity));}
        TRANSCEN_GENERATION.incrementAndGet();
        ReinforcedLayer.transcenSet(entity,false,"canUpdate");
        ReinforcedLayer.transcenSet(entity,true,"dead","f_20890_");
        System.err.println("[transcen-main] TERMINAL_CAPTURE uuid="+id+" class="+entity.getClass().getName());
    }
    public static void transcenMarkPlayerRetaliated(Object player){
        if(player==null)return;
        TRANSCEN_RETALIATED_PLAYER_OBJS.put(player,Boolean.TRUE);
        UUID id=ReinforcedLayer.transcenUuid(player);
        if(id!=null)TRANSCEN_RETALIATED_PLAYER_IDS.add(id);
    }
    public static void transcenClearPlayerRetaliated(Object player){
        if(player==null){
            TRANSCEN_RETALIATED_PLAYER_IDS.clear();
            TRANSCEN_RETALIATED_PLAYER_OBJS.clear();
            return;
        }
        TRANSCEN_RETALIATED_PLAYER_OBJS.remove(player);
        UUID id=ReinforcedLayer.transcenUuid(player);
        if(id!=null)TRANSCEN_RETALIATED_PLAYER_IDS.remove(id);
    }
    public static boolean transcenPlayerRetaliated(Object value){
        if(value==null)return false;
        if(TRANSCEN_RETALIATED_PLAYER_IDS.isEmpty()&&!TRANSCEN_RETALIATED_PLAYER_OBJS.transcenHasEntries())return false;
        if(TRANSCEN_RETALIATED_PLAYER_OBJS.containsKey(value))return true;
        UUID id=ReinforcedLayer.transcenUuid(value);
        return id!=null&&TRANSCEN_RETALIATED_PLAYER_IDS.contains(id);
    }
    public static void transcenWipeNow(boolean client){
        if(TRANSCEN_TARGETS.isEmpty())return;
        for(int pass=0;pass<6;pass++){
            transcenTick(client);
        }
    }
    static boolean transcenEntityDead(Object entity){if(entity==null||!ReinforcedLayer.transcenHasTerminalWork())return false;if(transcenObjectMarked(entity)){UUID current=ReinforcedLayer.transcenUuid(entity);if(current!=null&&!ReinforcedLayer.transcenBanned(current))ReinforcedLayer.transcenAlias(current);return true;}if(!ReinforcedLayer.transcenEntity(entity)||TranscenArmor.transcenOwn(entity))return false;UUID id=ReinforcedLayer.transcenUuid(entity);return id!=null&&(TRANSCEN_TARGETS.containsKey(id)||ReinforcedLayer.isDead(entity));}
    public static boolean transcenDecided(Object value){return TranscenArmor.transcenProtected(value)||ReinforcedLayer.transcenHasTerminalWork()&&(transcenEntityDead(value)||!ReinforcedLayer.transcenEntity(value)&&transcenStopped(value));}
    public static float transcenHealth(Object value){if(transcenPlayerRetaliated(value))return 0F;return TranscenArmor.transcenProtected(value)?ReinforcedLayer.transcenNativeVital():0F;}
    public static boolean transcenAlive(Object value){if(transcenPlayerRetaliated(value))return false;return TranscenArmor.transcenProtected(value);}
    public static boolean transcenDying(Object value){if(transcenPlayerRetaliated(value))return true;return !TranscenArmor.transcenProtected(value);}
    public static boolean transcenRemoved(Object value){if(transcenPlayerRetaliated(value))return false;return !TranscenArmor.transcenProtected(value);}
    public static boolean transcenStopped(Object value){
        if(value==null||!ReinforcedLayer.transcenHasTerminalWork())return false;
        if(ReinforcedLayer.transcenEntity(value))return transcenEntityDead(value);
        if(!ReinforcedLayer.transcenHasFacts())return false;
        if(value instanceof Class||value instanceof Map||value instanceof Collection||value instanceof Object[]||value.getClass().getClassLoader()==null)return false;
        if(TRANSCEN_RETIRED.containsKey(value))return true;
        return transcenExclusiveFields(value);
    }
    private static boolean transcenExclusive(Object owner){
        if(owner==null||owner instanceof Class||owner instanceof Map||owner instanceof Collection||owner instanceof Object[]||ReinforcedLayer.transcenEntity(owner))return false;
        return transcenExclusiveFields(owner);
    }
    private static boolean transcenExclusiveFields(Object owner){
        boolean found=false;
        for(TranscenReference field:TRANSCEN_REFERENCES.get(owner.getClass())){
            Object value=field.read(owner);
            if(value instanceof Map||value instanceof Collection||value instanceof Object[])return false;
            if(value instanceof UUID){if(!ReinforcedLayer.transcenBanned((UUID)value))return false;found=true;}
            if(ReinforcedLayer.transcenEntity(value)){if(!transcenEntityDead(value))return false;found=true;}
        }
        if(found)TRANSCEN_RETIRED.put(owner,Boolean.TRUE);return found;
    }
    static boolean transcenMatch(Object value){
        if(value==null)return false;
        if(ReinforcedLayer.transcenEntity(value))return transcenEntityDead(value);
        if(value instanceof UUID)return ReinforcedLayer.transcenBanned((UUID)value);
        if(value instanceof String&&((String)value).length()==36)try{return ReinforcedLayer.transcenBanned(UUID.fromString((String)value));}catch(IllegalArgumentException invalid){return false;}
        return !(value instanceof Map)&&!(value instanceof Collection)&&!(value instanceof Object[])&&Boolean.TRUE.equals(TRANSCEN_RETIRED.get(value));
    }
    private static boolean transcenForeign(Class<?> type){
        return type!=null&&!type.isArray()&&!type.isPrimitive()&&TranscenOrigins.transcenForeign(type);
    }
    static void transcenRefreshCatalog(long now){
        boolean terminal=!TRANSCEN_TARGETS.isEmpty();
        if(transcenCatalog.length!=0&&(!terminal||transcenTerminalCatalog)&&now-transcenRefreshed<=10_000_000_000L)return;
        if(!TRANSCEN_REFRESHING.compareAndSet(false,true))return;
        try{
            Thread worker=new Thread(new Runnable(){
                public void run(){
                    try{
                        List<Class<?>> types=new ArrayList<Class<?>>();
                        for(Class<?> type:ReinforcedLayer.transcenClasses())if(transcenForeign(type))types.add(type);
                        transcenCatalog=types.toArray(new Class<?>[0]);
                        if(transcenRefreshed==0L)System.err.println("[transcen-main] Terminal catalog preloaded classes="+types.size());
                        transcenTerminalCatalog=terminal;
                        transcenRefreshed=now;
                    }catch(RuntimeException|LinkageError failure){
                        transcenFailure("class catalog",failure);
                    }finally{TRANSCEN_REFRESHING.set(false);}
                }
            },"TranscenClassCatalog");
            worker.setDaemon(true);
            worker.start();
        }catch(RuntimeException|Error failure){
            TRANSCEN_REFRESHING.set(false);
            throw failure;
        }
    }
    public static void transcenTick(boolean client){
        if(TRANSCEN_TARGETS.isEmpty())return;TranscenQueue queue=TRANSCEN_WORK.get();long now=System.nanoTime();
        long generation=TRANSCEN_GENERATION.get();
        TranscenLens.transcenEnterInternal();
        try{
            if(queue.generation!=generation){queue.generation=generation;queue.discovered.clear();queue.visited.clear();}else if(queue.jobs.isEmpty())queue.visited.clear();
            transcenRefreshCatalog(now);
            for(List<WeakReference<Object>> targets:TRANSCEN_TARGETS.values())synchronized(targets){for(Iterator<WeakReference<Object>> it=targets.iterator();it.hasNext();){Object target=it.next().get();if(target==null){it.remove();continue;}Object level=ReinforcedLayer.transcenGet(target,"level","f_19853_");if(level==null||!Boolean.valueOf(client).equals(ReinforcedLayer.transcenGet(level,"isClientSide","f_46443_")))continue;
                if(queue.discovered.add(target))queue.jobs.addLast(new TranscenFields(target,target.getClass(),false));
                if(queue.discovered.add(level))queue.jobs.addLast(new TranscenFields(level,level.getClass(),true));
            }}
        }finally{TranscenLens.transcenExitInternal();}
        Class<?>[] catalog=transcenCatalog;
        while(queue.roots.size()<8&&catalog.length>0){Class<?> owner=catalog[(int)Math.floorMod(queue.cursor++,catalog.length)];if(TranscenLens.TRANSCEN_UNSAFE.shouldBeInitialized(owner)){if(queue.cursor%catalog.length==0)break;continue;}queue.roots.addLast(new TranscenFields(null,owner,false));}
        long until=System.nanoTime()+2_000_000L;int steps=0;
        while((!queue.jobs.isEmpty()||!queue.roots.isEmpty())&&steps++<2048&&System.nanoTime()<until){
            ArrayDeque<TranscenOp> selected=(queue.turn++&1)==0?queue.jobs:queue.roots;if(selected.isEmpty())selected=selected==queue.jobs?queue.roots:queue.jobs;
            TranscenOp op=selected.removeFirst();try{if(!op.transcenStep(queue))selected.addLast(op);}catch(RuntimeException|LinkageError failure){transcenFailure(op.getClass().getSimpleName(),failure);}
        }
        if(now-queue.reportAt>5_000_000_000L){queue.reportAt=now;System.err.println("[transcen-main] TERMINAL_PROGRESS side="+(client?"client":"server")+" targets="+TRANSCEN_TARGETS.size()+" fields="+queue.roots.size()+" pending="+queue.jobs.size()+" steps="+steps+" detached="+queue.removed);}
    }
    private static void transcenFailure(String stage,Throwable failure){if(TRANSCEN_FAILURES.add(stage)){System.err.println("[transcen-main] TERMINAL_RETRY stage="+stage);failure.printStackTrace();}}
    private interface TranscenOp{boolean transcenStep(TranscenQueue queue);}
    private static final class TranscenQueue{
        final ArrayDeque<TranscenOp> jobs=new ArrayDeque<TranscenOp>(),roots=new ArrayDeque<TranscenOp>();
        final Set<Object> discovered=Collections.newSetFromMap(new TranscenIdentityMap<Object,Boolean>());
        final Set<Object> visited=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>());
        int turn;long cursor,reportAt,removed,generation=-1;
        void transcenVisit(Object value,boolean stores){if(value==null)return;
            if(!visited.add(value))return;
            if(value instanceof Map||value instanceof Collection||value instanceof Object[]){jobs.addLast(new TranscenContainer(value,stores));if(!(value instanceof Object[])&&transcenForeign(value.getClass()))jobs.addLast(new TranscenFields(value,value.getClass(),false));}
            else if(!(value instanceof Class)&&!ReinforcedLayer.transcenEntity(value)&&(transcenForeign(value.getClass())||stores&&value.getClass().getName().startsWith("net.minecraft.")))jobs.addLast(new TranscenFields(value,value.getClass(),stores));
        }
    }
    private static final class TranscenFields implements TranscenOp{
        final Object holder;final List<Field> fields=new ArrayList<Field>();final boolean stores;int at;
        TranscenFields(Object holder,Class<?> type,boolean stores){this.holder=holder;this.stores=stores;for(Class<?> c=type;c!=null&&c!=Object.class;c=c.getSuperclass())for(Field field:ReinforcedLayer.transcenFields(c))if(!field.getType().isPrimitive()&&Modifier.isStatic(field.getModifiers())==(holder==null))fields.add(field);}
        public boolean transcenStep(TranscenQueue queue){
            if(at>=fields.size())return true;Field field=fields.get(at++);Object value=ReinforcedLayer.transcenRead(holder,field);
            String declaring=field.getDeclaringClass().getName();
            if(ReinforcedLayer.transcenEntity(holder)&&declaring.equals("net.minecraft.world.entity.Entity")&&(field.getType()==UUID.class||field.getType()==String.class||field.getType().getName().equals("net.minecraft.world.level.Level")||field.getType().getName().equals("net.minecraft.world.entity.EntityType")))return at>=fields.size();
            if(transcenMatch(value)){

                if(!ReinforcedLayer.transcenEntity(holder)){transcenExclusive(holder);ReinforcedLayer.transcenWrite(holder,field,null);queue.removed++;}
            }else if(holder==null||!stores||TranscenArmor.transcenStorageField(field))queue.transcenVisit(value,stores);
            return at>=fields.size();
        }
    }
    private static final class TranscenEntry{final Object key,value;TranscenEntry(Object key,Object value){this.key=key;this.value=value;}}
    private static final class TranscenContainer implements TranscenOp{
        final Object container;final boolean stores;final List<TranscenEntry> entries=new ArrayList<TranscenEntry>();Iterator<?> iterator;boolean gathered;int at;
        TranscenContainer(Object container,boolean stores){this.container=container;this.stores=stores;if(container instanceof Object[])gathered=true;else iterator=container instanceof Map?((Map<?,?>)container).entrySet().iterator():((Collection<?>)container).iterator();}
        public boolean transcenStep(TranscenQueue queue){
            if(!gathered){
                try{
                    if(iterator.hasNext()){
                        Object next=iterator.next();
                        if(container instanceof Map){Map.Entry<?,?> entry=(Map.Entry<?,?>)next;entries.add(new TranscenEntry(entry.getKey(),entry.getValue()));}
                        else entries.add(new TranscenEntry(next,next));
                        return false;
                    }
                    gathered=true;iterator=null;
                }catch(ConcurrentModificationException|ArrayIndexOutOfBoundsException|IllegalStateException|NoSuchElementException changed){
                    TranscenLens.transcenEnterInternal();
                    try{entries.clear();}finally{TranscenLens.transcenExitInternal();}
                    iterator=container instanceof Map?((Map<?,?>)container).entrySet().iterator():((Collection<?>)container).iterator();
                }
                return false;
            }
            TranscenEntry entry;if(container instanceof Object[]){Object[] array=(Object[])container;if(at>=array.length)return true;entry=new TranscenEntry(at,array[at]);}else{if(at>=entries.size())return true;entry=entries.get(at);}
            if(transcenMatch(entry.key)||transcenMatch(entry.value)||transcenExclusive(entry.value)){
                if(container instanceof Object[]){Object[] array=(Object[])container;if(array[at]==entry.value)array[at]=null;}
                else TranscenCells.transcenRemove(container,entry.key);queue.removed++;
            }else queue.transcenVisit(entry.value,stores);
            at++;return false;
        }
    }
}
