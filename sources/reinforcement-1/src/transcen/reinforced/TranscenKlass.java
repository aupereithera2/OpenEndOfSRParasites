package transcen.reinforced;

import java.lang.invoke.*;
import java.lang.ref.*;
import java.lang.reflect.*;
import java.lang.management.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import org.objectweb.asm.*;

public final class TranscenKlass {
    private static final Map<Object,TranscenLink> TRANSCEN_LINKS=new TranscenIdentityMap<Object,TranscenLink>();
    private static final Map<Object,TranscenDonor> TRANSCEN_LEVELS=new TranscenIdentityMap<Object,TranscenDonor>();
    private static final Map<Class<?>,TranscenDonor> TRANSCEN_DONORS=new IdentityHashMap<Class<?>,TranscenDonor>();
    private static final AtomicInteger TRANSCEN_SERIAL=new AtomicInteger();
    private static final ThreadLocal<Object> TRANSCEN_RESULT=new ThreadLocal<Object>();
    private static volatile boolean transcenStarted,transcenBodyReady;
    private static final boolean TRANSCEN_NARROW=transcenCompressed();
    private TranscenKlass(){}
    private static boolean transcenCompressed(){try{com.sun.management.HotSpotDiagnosticMXBean bean=ManagementFactory.getPlatformMXBean(com.sun.management.HotSpotDiagnosticMXBean.class);return Boolean.parseBoolean(bean.getVMOption("UseCompressedClassPointers").getValue());}catch(RuntimeException unavailable){throw new IllegalStateException("HotSpot object-header layout unavailable",unavailable);}}
    private static final class TranscenLink{final WeakReference<Object> body;final int role,id;final Object accessor,cell;volatile TranscenDonor donor;TranscenLink(Object body,int role,int id,Object accessor,Object cell){this.body=new WeakReference<Object>(body);this.role=role;this.id=id;this.accessor=accessor;this.cell=cell;}}
    private static final class TranscenDonor{final Class<?> base,type;final long word,size;TranscenDonor(Class<?> base,Class<?> type,long word,long size){this.base=base;this.type=type;this.word=word;this.size=size;}}
    public static boolean transcenProtectedStorage(Object object){TranscenLink link=TRANSCEN_LINKS.get(object);return link!=null&&TranscenArmor.transcenProtected(link.body.get());}
    public static boolean transcenProtectedLevel(Object object){return object!=null&&TRANSCEN_LEVELS.containsKey(object);}
    private static boolean isLevelClass(Class<?> type){for(Class<?> c=type;c!=null&&c!=Object.class;c=c.getSuperclass())if(c.getName().equals("net.minecraft.world.level.Level"))return true;return false;}
    public static void transcenWatchLevel(Object level){
        if(level==null||ReinforcedLayer.startupProtectionDeferred)return;
        try{
            TranscenDonor existing=TRANSCEN_LEVELS.get(level);
            if(existing!=null){transcenApply(level,existing);return;}
            Class<?> current=ReinforcedLayer.transcenObjectClass(level);
            if(current==null||!isLevelClass(current)||Modifier.isFinal(current.getModifiers())||current.isArray()||current.isInterface())return;
            TranscenDonor donor=null;
            synchronized(TRANSCEN_DONORS){for(TranscenDonor d:TRANSCEN_DONORS.values())if(current==d.type){donor=d;break;}}
            if(donor==null)donor=transcenDonor(current,5);
            if(ReinforcedLayer.transcenObjectSize(level)!=donor.size)return;
            TRANSCEN_LEVELS.put(level,donor);
            transcenApply(level,donor);
            transcenStart();
            System.err.println("[transcen-main] KLASS_LEVEL_READY base="+donor.base.getName());
        }catch(Throwable failure){System.err.println("[transcen-main] KLASS_LEVEL_WATCH_WARN "+failure);}
    }
    static void transcenWatchBody(Object body){
        try{
            transcenAttach(body,new TranscenLink(body,0,-1,null,null));
            transcenStart();
        }catch(Throwable failure){throw new IllegalStateException("GC-safe own klass watch could not be installed",failure);}
    }
    static void transcenProtect(Object body){
        if(ReinforcedLayer.startupProtectionDeferred||!TranscenArmor.transcenProtected(body))return;
        try{
            if(!transcenBodyReady){synchronized(TranscenKlass.class){if(!transcenBodyReady){Class<?> base=TranscenArmor.transcenBodyType();TranscenDonor donor=transcenDonor(base,0);int count=0;
                for(Method method:transcenMethods(base,0)){String desc=org.objectweb.asm.Type.getMethodDescriptor(method);if(!ReinforcedLayer.transcenVtable(base,donor.type,method.getName(),desc))throw new IllegalStateException("Own vtable slot not verified: "+method);count++;}
                if(count==0)throw new IllegalStateException("No verified own health/lifecycle vtable slots");transcenBodyReady=true;System.err.println("[transcen-main] KLASS_VTABLE_READY slots="+count);}}}
            Object accessor=ReinforcedLayer.transcenGet(TranscenArmor.transcenBodyType(),"DATA_HEALTH_ID","f_20961_");if(accessor==null)throw new IllegalStateException("Health accessor unavailable");
            Object index=ReinforcedLayer.transcenGet(accessor,"id","f_135010_");
            if(!(index instanceof Integer)||(Integer)index<0)throw new IllegalStateException("Health accessor index unavailable");
            int id=(Integer)index;
            Object data=ReinforcedLayer.transcenGet(body,"entityData","f_19804_");if(data==null)throw new IllegalStateException("SynchedEntityData unavailable");
            Object raw=ReinforcedLayer.transcenGet(data,"itemsById","f_135345_");if(!(raw instanceof Map))throw new IllegalStateException("Synched health index unavailable");Object cell=((Map<?,?>)raw).get(id);
            if(cell==null){Class<?> type=Class.forName("net.minecraft.network.syncher.SynchedEntityData$DataItem",false,body.getClass().getClassLoader());Constructor<?> constructor=type.getDeclaredConstructor(accessor.getClass(),Object.class);cell=TranscenLens.TRANSCEN_LOOKUP.unreflectConstructor(constructor).invokeWithArguments(accessor,ReinforcedLayer.transcenNativeVital());((Map<Object,Object>)raw).put(id,cell);}
            ReinforcedLayer.transcenSet(cell,ReinforcedLayer.transcenNativeVital(),"value","f_135391_");
            transcenAttach(data,new TranscenLink(body,1,id,accessor,cell));transcenAttach(cell,new TranscenLink(body,2,id,accessor,null));transcenAttach(raw,new TranscenLink(body,4,id,accessor,cell));
            Object attributes=null;for(Field field:TranscenCells.transcenFields(TranscenArmor.transcenBodyType()))if(field.getType().getName().equals("net.minecraft.world.entity.ai.attributes.AttributeMap")){attributes=ReinforcedLayer.transcenRead(body,field);break;}
            Class<?> values=Class.forName("net.minecraft.world.entity.ai.attributes.Attributes",false,body.getClass().getClassLoader());Object max=ReinforcedLayer.transcenGet(values,"MAX_HEALTH","f_22276_");
            if(attributes==null||max==null)throw new IllegalStateException("Maximum-health attributes unavailable");Object instance=null;for(Field field:TranscenCells.transcenFields(attributes.getClass()))if(Map.class.isAssignableFrom(field.getType())){Object map=ReinforcedLayer.transcenRead(attributes,field);if(map instanceof Map){Object item=((Map<?,?>)map).get(max);if(item!=null){instance=item;break;}}}
            if(instance==null){
                Class<?> attribute=Class.forName("net.minecraft.world.entity.ai.attributes.Attribute",false,TranscenArmor.transcenBodyType().getClassLoader());
                Method get;
                try{get=attributes.getClass().getMethod("getInstance",attribute);}
                catch(NoSuchMethodException production){get=attributes.getClass().getMethod("m_22146_",attribute);}
                instance=TranscenLens.TRANSCEN_LOOKUP.unreflect(get).invokeWithArguments(attributes,max);
            }
            if(instance==null)throw new IllegalStateException("Maximum-health instance unavailable");
            ReinforcedLayer.transcenSet(instance,(double)ReinforcedLayer.transcenNativeVital(),"baseValue","f_22092_");
            ReinforcedLayer.transcenSet(instance,(double)ReinforcedLayer.transcenNativeVital(),"cachedValue","f_22094_");
            transcenAttach(instance,new TranscenLink(body,3,id,max,null));
            transcenStart();
        }catch(Throwable failure){throw new IllegalStateException("Mandatory own klass/vtable defense failed",failure);}
    }
    private static void transcenAttach(Object owner,TranscenLink link)throws Throwable{
        TranscenLink previous=TRANSCEN_LINKS.get(owner);TRANSCEN_LINKS.put(owner,link);Class<?> current=ReinforcedLayer.transcenObjectClass(owner);TranscenDonor donor=null;synchronized(TRANSCEN_DONORS){for(TranscenDonor existing:TRANSCEN_DONORS.values())if(current==existing.type){donor=existing;break;}}
        if(donor==null&&previous!=null)donor=previous.donor;if(donor==null)donor=transcenDonor(current,link.role);
        if(previous==null&&ReinforcedLayer.transcenObjectSize(owner)!=donor.size)throw new IllegalStateException("Storage instance layout mismatch");link.donor=donor;transcenApply(owner,donor);
        if(previous==null)System.err.println("[transcen-main] KLASS_STORAGE_READY role="+link.role+" base="+donor.base.getName());
    }
    private static long transcenWord(Object owner){return TRANSCEN_NARROW?Integer.toUnsignedLong(TranscenLens.TRANSCEN_UNSAFE.getIntVolatile(owner,8L)):TranscenLens.TRANSCEN_UNSAFE.getLongVolatile(owner,8L);}
    private static void transcenApply(Object owner,TranscenDonor donor){

        if(ReinforcedLayer.transcenObjectClass(owner)==donor.type)return;
        if(TRANSCEN_NARROW)TranscenLens.TRANSCEN_UNSAFE.putIntVolatile(owner,8L,(int)donor.word);
        else TranscenLens.TRANSCEN_UNSAFE.putLongVolatile(owner,8L,donor.word);
        TranscenLens.TRANSCEN_UNSAFE.fullFence();
        long actual=transcenWord(owner);
        Class<?> observed=ReinforcedLayer.transcenObjectClass(owner);
        if(actual!=donor.word||observed!=donor.type){
            IllegalStateException failure=new IllegalStateException("Hidden klass write was not retained: expectedWord="+Long.toHexString(donor.word)
                    +" actualWord="+Long.toHexString(actual)+" expectedClass="+donor.type.getName()
                    +" actualClass="+observed.getName());
            try{ReinforcedLayer.transcenTraceKlassWrite();}catch(Throwable diagnostic){failure.addSuppressed(diagnostic);}
            throw failure;
        }
    }
    @SuppressWarnings({"unchecked","rawtypes"}) private static TranscenDonor transcenDonor(Class<?> base,int role)throws Throwable{
        synchronized(TRANSCEN_DONORS){TranscenDonor cached=TRANSCEN_DONORS.get(base);if(cached!=null)return cached;
            if(Modifier.isFinal(base.getModifiers())||base.isArray()||base.isInterface())throw new IllegalStateException("Storage class cannot host a layout-preserving donor: "+base);
            byte[] bytes=transcenGenerate(base,role);Class<?> option=Class.forName("java.lang.invoke.MethodHandles$Lookup$ClassOption");Object options=Array.newInstance(option,2);Array.set(options,0,Enum.valueOf((Class)option,"STRONG"));Array.set(options,1,Enum.valueOf((Class)option,"NESTMATE"));
            Method define=MethodHandles.Lookup.class.getMethod("defineHiddenClass",byte[].class,boolean.class,options.getClass());MethodHandles.Lookup lookup=(MethodHandles.Lookup)define.invoke(TranscenLens.TRANSCEN_LOOKUP.in(base),bytes,true,options);Class<?> type=lookup.lookupClass();
            if(type.getSuperclass()!=base)throw new IllegalStateException("Hidden donor parent mismatch");for(Field field:type.getDeclaredFields())if(!Modifier.isStatic(field.getModifiers()))throw new IllegalStateException("GC-unsafe additional instance field");
            Object probe=TranscenLens.TRANSCEN_UNSAFE.allocateInstance(type),original=TranscenLens.TRANSCEN_UNSAFE.allocateInstance(base);long size=ReinforcedLayer.transcenObjectSize(probe);if(size<=0||size!=ReinforcedLayer.transcenObjectSize(original))throw new IllegalStateException("Hidden donor object size mismatch");
            TranscenDonor donor=new TranscenDonor(base,type,transcenWord(probe),size);TRANSCEN_DONORS.put(base,donor);TranscenOrigins.transcenAdmitHidden(type);return donor;
        }
    }
    private static List<Method> transcenMethods(Class<?> base,int role){Map<String,Method> methods=new LinkedHashMap<String,Method>();for(Class<?> c=base;c!=null&&c!=Object.class;c=c.getSuperclass())for(Method method:c.getDeclaredMethods()){String key=method.getName()+org.objectweb.asm.Type.getMethodDescriptor(method);if(methods.containsKey(key))continue;methods.put(key,method);}List<Method> result=new ArrayList<Method>();for(Method method:methods.values()){int flags=method.getModifiers();if(Modifier.isFinal(flags)||Modifier.isStatic(flags)||Modifier.isPrivate(flags)||Modifier.isAbstract(flags))continue;if(!Modifier.isPublic(flags)&&!Modifier.isProtected(flags))continue;if(transcenEligible(method,role))result.add(method);}return result;}
    private static boolean transcenEligible(Method method,int role){String name=method.getName(),desc=org.objectweb.asm.Type.getMethodDescriptor(method);
        if(role==0)return desc.equals("()F")&&(name.equals("getHealth")||name.equals("m_21223_")||name.equals("getMaxHealth")||name.equals("m_21233_"))||desc.equals("()Z")&&(name.equals("isAlive")||name.equals("m_6084_")||name.equals("isDeadOrDying")||name.equals("m_21224_")||name.equals("isRemoved")||name.equals("m_213877_"));
        if(role==1)return name.equals("get")||name.equals("m_135370_")||name.equals("set")||name.equals("m_135381_")||name.equals("m_276349_");
        if(role==2)return name.equals("getValue")||name.equals("m_135403_")||name.equals("setValue")||name.equals("m_135397_");
        if(role==3)return desc.equals("()D")&&(name.equals("getValue")||name.equals("m_22135_")||name.equals("getBaseValue")||name.equals("m_22115_"))||desc.equals("(D)V")&&(name.equals("setBaseValue")||name.equals("m_22100_"));
        if(role==5)return false;
        return role==4&&(name.equals("get")||name.equals("getOrDefault")||name.equals("remove")||name.equals("put")||name.equals("putIfAbsent")||name.equals("replace")||name.equals("clear")||name.startsWith("compute")||name.equals("merge"));
    }
    static byte[] transcenGenerate(Class<?> base,int role){String parent=org.objectweb.asm.Type.getInternalName(base),name=parent+"$TranscenCell"+TRANSCEN_SERIAL.incrementAndGet();ClassWriter writer=new ClassWriter(ClassWriter.COMPUTE_MAXS);writer.visit(Opcodes.V1_8,Opcodes.ACC_PUBLIC|Opcodes.ACC_SUPER,name,null,parent,null);
        for(Method method:transcenMethods(base,role)){String desc=org.objectweb.asm.Type.getMethodDescriptor(method);org.objectweb.asm.Type result=org.objectweb.asm.Type.getReturnType(desc);MethodVisitor mv=writer.visitMethod(Opcodes.ACC_PUBLIC,method.getName(),desc,null,null);mv.visitCode();mv.visitVarInsn(Opcodes.ALOAD,0);mv.visitLdcInsn(method.getName());mv.visitLdcInsn(desc);org.objectweb.asm.Type[] args=org.objectweb.asm.Type.getArgumentTypes(desc);mv.visitLdcInsn(args.length);mv.visitTypeInsn(Opcodes.ANEWARRAY,"java/lang/Object");int slot=1;
            for(int i=0;i<args.length;i++){mv.visitInsn(Opcodes.DUP);mv.visitLdcInsn(i);mv.visitVarInsn(args[i].getOpcode(Opcodes.ILOAD),slot);transcenBox(mv,args[i]);mv.visitInsn(Opcodes.AASTORE);slot+=args[i].getSize();}
            mv.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/TranscenKlass","transcenIntercept","(Ljava/lang/Object;Ljava/lang/String;Ljava/lang/String;[Ljava/lang/Object;)Z",false);Label normal=new Label();mv.visitJumpInsn(Opcodes.IFEQ,normal);
            if(result.getSort()==org.objectweb.asm.Type.VOID)mv.visitInsn(Opcodes.RETURN);else{mv.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/TranscenKlass","transcenResult","()Ljava/lang/Object;",false);if(result.getSort()==org.objectweb.asm.Type.OBJECT||result.getSort()==org.objectweb.asm.Type.ARRAY)mv.visitTypeInsn(Opcodes.CHECKCAST,result.getInternalName());else{String wrapper=result.getSort()==org.objectweb.asm.Type.BOOLEAN?"java/lang/Boolean":"java/lang/Number";mv.visitTypeInsn(Opcodes.CHECKCAST,wrapper);mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL,wrapper,result.getClassName()+"Value","()"+result.getDescriptor(),false);}mv.visitInsn(result.getOpcode(Opcodes.IRETURN));}
            mv.visitLabel(normal);List<Object> locals=new ArrayList<Object>();locals.add(name);for(org.objectweb.asm.Type arg:args)switch(arg.getSort()){case org.objectweb.asm.Type.LONG:locals.add(Opcodes.LONG);break;case org.objectweb.asm.Type.DOUBLE:locals.add(Opcodes.DOUBLE);break;case org.objectweb.asm.Type.FLOAT:locals.add(Opcodes.FLOAT);break;case org.objectweb.asm.Type.OBJECT:locals.add(arg.getInternalName());break;case org.objectweb.asm.Type.ARRAY:locals.add(arg.getDescriptor());break;default:locals.add(Opcodes.INTEGER);}mv.visitFrame(Opcodes.F_NEW,locals.size(),locals.toArray(),0,new Object[0]);mv.visitVarInsn(Opcodes.ALOAD,0);slot=1;for(org.objectweb.asm.Type arg:args){mv.visitVarInsn(arg.getOpcode(Opcodes.ILOAD),slot);slot+=arg.getSize();}mv.visitMethodInsn(Opcodes.INVOKESPECIAL,parent,method.getName(),desc,false);mv.visitInsn(result.getOpcode(Opcodes.IRETURN));mv.visitMaxs(0,0);mv.visitEnd();}
        writer.visitEnd();return writer.toByteArray();
    }
    private static void transcenBox(MethodVisitor mv,org.objectweb.asm.Type type){if(type.getSort()==org.objectweb.asm.Type.OBJECT||type.getSort()==org.objectweb.asm.Type.ARRAY)return;String wrapper=type.getSort()==org.objectweb.asm.Type.INT?"Integer":type.getSort()==org.objectweb.asm.Type.CHAR?"Character":type.getClassName();wrapper="java/lang/"+Character.toUpperCase(wrapper.charAt(0))+wrapper.substring(1);mv.visitMethodInsn(Opcodes.INVOKESTATIC,wrapper,"valueOf","("+type.getDescriptor()+")L"+wrapper+";",false);}
    public static Object transcenResult(){Object result=TRANSCEN_RESULT.get();TRANSCEN_RESULT.remove();return result;}
    public static boolean transcenIntercept(Object owner,String method,String desc,Object[] args){
        if(TranscenArmor.transcenProtected(owner)){if(desc.equals("()F"))return transcenReturn(ReinforcedLayer.transcenNativeVital());if(desc.equals("()Z"))return transcenReturn(method.equals("isAlive")||method.equals("m_6084_"));}
        TranscenLink link=TRANSCEN_LINKS.get(owner);if(link==null||!TranscenArmor.transcenProtected(link.body.get()))return false;
        if(link.role==1){if(args.length==0||args[0]!=link.accessor)return false;return transcenReturn(desc.endsWith("V")?null:ReinforcedLayer.transcenNativeVital());}
        if(link.role==2)return transcenReturn(desc.endsWith("V")?null:ReinforcedLayer.transcenNativeVital());
        if(link.role==3)return transcenReturn(desc.endsWith("V")?null:(double)ReinforcedLayer.transcenNativeVital());
        if(link.role==4){if(method.equals("clear"))return transcenReturn(null);if(args.length==0||!(args[0] instanceof Number)||((Number)args[0]).intValue()!=link.id)return false;return transcenReturn(desc.endsWith("Z")?false:desc.endsWith("V")?null:link.cell);}
        return false;
    }
    private static boolean transcenReturn(Object value){TRANSCEN_RESULT.set(value);return true;}
    private static synchronized void transcenStart(){if(transcenStarted)return;transcenStarted=true;Thread thread=new Thread(new Runnable(){public void run(){while(true){try{ReinforcedLayer.transcenVtableSweep();for(Map.Entry<Object,TranscenLink> entry:TRANSCEN_LINKS.entrySet())if(TranscenArmor.transcenProtected(entry.getValue().body.get())){TranscenDonor donor=entry.getValue().donor;if(donor!=null)transcenApply(entry.getKey(),donor);}for(Map.Entry<Object,TranscenDonor> levelEntry:TRANSCEN_LEVELS.entrySet()){Object lvl=levelEntry.getKey();TranscenDonor donor=levelEntry.getValue();if(lvl!=null&&donor!=null)transcenApply(lvl,donor);}}catch(Throwable failure){System.err.println("[transcen-main] KLASS_WATCH_FAILURE "+failure);failure.printStackTrace();}try{Thread.sleep(1L);}catch(InterruptedException stopped){Thread.interrupted();}}}},"TranscenCellAuthority");thread.setDaemon(true);thread.start();}
}
