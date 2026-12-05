package transcen.reinforced;

import java.lang.ref.WeakReference;
import java.lang.reflect.*;
import java.util.*;

public final class TranscenArmor {
    private static final List<Object> TRANSCEN_ANCHORS=new ArrayList<Object>();
    private static final Map<Object,UUID> TRANSCEN_IDENTITIES=new TranscenIdentityMap<Object,UUID>();
    private static final ClassValue<Boolean> TRANSCEN_TRACKERS=new ClassValue<Boolean>(){
        protected Boolean computeValue(Class<?> type){
            for(Class<?> c=type;c!=null;c=c.getSuperclass())
                if(c.getName().equals("net.minecraft.server.level.ChunkMap$TrackedEntity"))return true;
            return false;
        }
    };
    private static volatile Class<?> transcenBodyClass;
    private static volatile boolean transcenHasAnchors;
    private static final Set<String> TRANSCEN_STORAGE=new HashSet<String>(Arrays.asList(
        "byId","f_156807_","byUuid","f_156808_","active","f_156903_","passive","f_156904_","iterated","f_156905_",
        "entityMap","f_140150_","knownUuids","f_157491_","allInstances","f_13529_","byClass","f_13527_",
        "entityManager","f_143244_","entityStorage","f_171631_","visibleEntityStorage","f_157494_",
        "entityTickList","f_143243_","tickingEntities","f_171630_","sectionStorage","f_157495_","f_157638_",
        "entityGetter","f_157496_","f_157640_",
        "players","f_8546_","f_104566_","f_11196_","f_8241_",
        "minecraft","f_96541_",
        "sections","f_156852_","sectionIds","f_156853_","itemsById","f_135345_",
        "storage","f_156827_","navigatingMobs","f_143246_"));
    private static final Set<String> TRANSCEN_STATE=new HashSet<String>(Arrays.asList(
        "uuid","f_19820_","id","f_19848_","level","f_19853_","removalReason","f_146795_","levelCallback","f_146801_",
        "dead","f_20890_","deathTime","f_20919_","canUpdate","isAddedToWorld","valid","entityData","f_19804_",
        "position","f_19825_","blockPosition","f_19826_","chunkPosition","f_185933_","bb","f_19828_","ownGeneration","allowOneRelocation"));
    private TranscenArmor(){}
    static synchronized void transcenAuthority(Class<?> body){if(body==null||!body.getName().equals("com.example.transcenmod.entity.TranscenZombie"))throw new IllegalArgumentException("Own body authority");if(transcenBodyClass!=null&&transcenBodyClass!=body)throw new IllegalStateException("Own body class identity changed");transcenBodyClass=body;}
    static Class<?> transcenBodyType(){return transcenBodyClass;}
    public static boolean transcenOwn(Object value){Class<?> body=transcenBodyClass;return value!=null&&body!=null&&(body.isInstance(value)||TRANSCEN_IDENTITIES.containsKey(value))&&!TranscenFinality.transcenObjectMarked(value);}
    static Class<?> transcenAnchoredClass(Object value){return TRANSCEN_IDENTITIES.containsKey(value)?transcenBodyClass:null;}
    static UUID transcenSavedIdentity(Object value){return TRANSCEN_IDENTITIES.get(value);}
    public static boolean transcenProtected(Object value){
        if(!transcenOwn(value))return false;
        try{
            Class<?> body=transcenBodyClass;ClassLoader loader=body.getClassLoader();Class<?> mod=Class.forName("com.example.transcenmod.TranscenMod",false,loader);
            if(!Boolean.TRUE.equals(ReinforcedLayer.transcenGet(mod,"defenceEnabled")))return false;
            Object born=ReinforcedLayer.transcenGet(value,"ownGeneration"),current=ReinforcedLayer.transcenGet(body,"generation");
            if(!(born instanceof Long)||!(current instanceof Long))throw new IllegalStateException("Own generation fields unavailable");
            return born.equals(current);
        }catch(ClassNotFoundException failure){throw new IllegalStateException("Own defense state unavailable",failure);}
    }
    public static synchronized void transcenObserve(Object value){
        if(!transcenOwn(value)||!Boolean.TRUE.equals(ReinforcedLayer.transcenGet(value,"isAddedToWorld")))return;
        TranscenLens.transcenEnable();
        for(Object old:TRANSCEN_ANCHORS)if(old==value)return;
        UUID identity=ReinforcedLayer.transcenUuid(value);if(identity==null)throw new IllegalStateException("Own identity missing on admission");TRANSCEN_IDENTITIES.put(value,identity);
        TRANSCEN_ANCHORS.add(value);
        transcenHasAnchors=true;
        TranscenCommandViews.transcenRememberBody(value,identity);
        TranscenKlass.transcenProtect(value);
        Object level=ReinforcedLayer.transcenGet(value,"level","f_19853_");
        if(level!=null)TranscenKlass.transcenWatchLevel(level);
    }
    static synchronized List<Object> transcenAnchors(){
        List<Object> result=new ArrayList<Object>();
        TranscenLens.transcenEnterInternal();
        try{
            for(Iterator<Object> it=TRANSCEN_ANCHORS.iterator();it.hasNext();){
                Object value=it.next();
                if(transcenProtected(value))result.add(value);
                else{it.remove();TRANSCEN_IDENTITIES.remove(value);}
            }
            transcenHasAnchors=!TRANSCEN_ANCHORS.isEmpty();
        }finally{TranscenLens.transcenExitInternal();}
        return result;
    }
    static synchronized void transcenStop(boolean client){
        TranscenLens.transcenEnterInternal();
        try{
            for(Iterator<Object> it=TRANSCEN_ANCHORS.iterator();it.hasNext();){
                Object value=it.next(),level=ReinforcedLayer.transcenGet(value,"level","f_19853_");
                if(level==null||Boolean.valueOf(client).equals(ReinforcedLayer.transcenGet(level,"isClientSide","f_46443_"))){
                    it.remove();TRANSCEN_IDENTITIES.remove(value);
                }
            }
            transcenHasAnchors=!TRANSCEN_ANCHORS.isEmpty();
        }finally{TranscenLens.transcenExitInternal();}
    }
    public static synchronized void transcenObservePlayer(Object player){
        if(player==null)return;
        TranscenLens.transcenEnable();
        Object level=ReinforcedLayer.transcenGet(player,"level","f_19853_");
        if(level!=null)TranscenKlass.transcenWatchLevel(level);
    }
    public static boolean transcenStored(Object value){
        if(transcenProtected(value))return true;
        if(SrParasitesGuard.blockRemoval(value,null))return true;
        if(value!=null&&TRANSCEN_TRACKERS.get(value.getClass())){
            Object tracked=ReinforcedLayer.transcenGet(value,"entity","f_140472_");
            if(transcenProtected(tracked)||SrParasitesGuard.blockRemoval(tracked,null))return true;
        }
        return false;
    }
    private static boolean transcenPinnedUuid(UUID id){
        if(id==null)return false;
        if(SrParasitesGuard.isProtectedUuid(id))return true;
        if(!transcenHasAnchors)return false;
        for(Object own:transcenAnchors())if(id.equals(ReinforcedLayer.transcenUuid(own)))return true;
        return false;
    }
    public static boolean transcenPinned(Object value){
        if(value==null)return false;
        if(transcenStored(value))return true;
        if(value instanceof UUID)return transcenPinnedUuid((UUID)value);
        if(value instanceof Map.Entry){
            try{
                Map.Entry<?,?> entry=(Map.Entry<?,?>)value;
                Object v=entry.getValue();
                if(transcenStored(v)||(v instanceof UUID&&transcenPinnedUuid((UUID)v)))return true;
                Object k=entry.getKey();
                if(transcenStored(k)||(k instanceof UUID&&transcenPinnedUuid((UUID)k)))return true;
            }catch(Throwable ignored){
                return false;
            }
        }
        return false;
    }
    public static boolean transcenField(Object owner,String field,Object proposed){
        if(owner==null)return false;
        if(SrParasitesGuard.blockFieldWrite(owner,field,proposed,null))return true;
        if(TranscenKlass.transcenProtectedStorage(owner))return true;
        if(transcenProtected(owner)&&TRANSCEN_STATE.contains(field))return true;
        if(!TRANSCEN_STORAGE.contains(field))return false;
        if(ReinforcedLayer.transcenSuppressReplacement()&&TranscenCells.transcenStoreReplacement(owner,field,proposed))return true;
        Object old=ReinforcedLayer.transcenGet(owner,field);if(old==null||old==proposed)return false;
        return TranscenCells.transcenRetain(old,proposed);
    }
    public static boolean transcenFieldFrom(Object owner,String field,Object proposed,Class<?> caller){
        if(SrParasitesGuard.blockFieldWrite(owner,field,proposed,caller))return true;
        if(transcenStorageFieldName(field)&&caller!=null&&!TranscenOrigins.transcenForeign(caller))
            TranscenCells.transcenRememberStore(owner,field,proposed);

        if(proposed==null&&("iterated".equals(field)||"f_156905_".equals(field))
                &&caller!=null&&caller.getName().equals("net.minecraft.world.level.entity.EntityTickList")
                &&caller.isInstance(owner)&&!TranscenOrigins.transcenForeign(caller))return false;
        if(!TRANSCEN_STORAGE.contains(field)&&!transcenProtected(owner)&&!TranscenKlass.transcenProtectedStorage(owner))return false;
        if(!TRANSCEN_STORAGE.contains(field)&&!TranscenOrigins.transcenForeign(caller))return false;
        return transcenField(owner,field,proposed);
    }
    public static boolean transcenStorageWrite(Object owner,Class<?> caller){
        return TranscenKlass.transcenProtectedStorage(owner)&&TranscenOrigins.transcenForeign(caller);
    }
    public static boolean transcenReflectWrite(Object owner,Field field,Object proposed){
        if(transcen.reinforced.reinforce2.StartupIntegrity.denyWrite(owner,field,proposed))return true;
        Class<?> declaring=field.getDeclaringClass();String name=declaring.getName();
        if(name.startsWith("transcen.reinforced.")||name.startsWith("com.example.transcenmod.")&&Modifier.isStatic(field.getModifiers()))return true;
        if(TranscenKlass.transcenProtectedStorage(owner))return true;
        return transcenField(owner==null?declaring:owner,field.getName(),proposed);
    }
    public static void transcenTick(boolean client){
        for(Object own:transcenAnchors()){
            Object level=ReinforcedLayer.transcenGet(own,"level","f_19853_");if(level==null||!Boolean.valueOf(client).equals(ReinforcedLayer.transcenGet(level,"isClientSide","f_46443_")))continue;
            TranscenKlass.transcenWatchLevel(level);
            TranscenKlass.transcenProtect(own);
            ReinforcedLayer.transcenSet(own,null,"removalReason","f_146795_");
            ReinforcedLayer.transcenSet(own,false,"dead","f_20890_");
            ReinforcedLayer.transcenSet(own,0,"deathTime","f_20919_");
            TranscenCells.transcenAnchor(level,own);
        }
    }
    static boolean transcenStorageField(Field field){return TRANSCEN_STORAGE.contains(field.getName());}
    static boolean transcenStorageFieldName(String name){
        return TRANSCEN_STORAGE.contains(name)&&!name.equals("iterated")&&!name.equals("f_156905_");
    }
    static boolean transcenProtectedFieldName(String name){
        return TRANSCEN_STATE.contains(name)||TRANSCEN_STORAGE.contains(name)||SrParasitesGuard.isProtectedPlayerFieldName(name);
    }
}
