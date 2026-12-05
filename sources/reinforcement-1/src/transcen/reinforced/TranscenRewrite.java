package transcen.reinforced;

import java.io.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

public final class TranscenRewrite {
    private static final String TRANSCEN_LENS="transcen/reinforced/TranscenLens";
    private static final String TRANSCEN_ARMOR="transcen/reinforced/TranscenArmor";
    private static final String TRANSCEN_FINAL="transcen/reinforced/TranscenFinality";
    private static final String SRP_GUARD="transcen/reinforced/SrParasitesGuard";
    private static final String SAVED_DATA="net/minecraft/world/level/saveddata/SavedData";
    private static final String COMPOUND_TAG="net/minecraft/nbt/CompoundTag";
    private static final String SAVE_TAG="(L"+COMPOUND_TAG+";)L"+COMPOUND_TAG+";";
    private static final String ENTITY="net/minecraft/world/entity/Entity";
    private static final String LAUNCH_HANDLER="cpw/mods/modlauncher/LaunchPluginHandler";
    private static final String LAUNCH_PLUGIN="cpw/mods/modlauncher/serviceapi/ILaunchPluginService";
    private static final String LAYER="transcen/reinforced/ReinforcedLayer";
    private static final Handle TRANSCEN_COMPACT_READ=new Handle(Opcodes.H_INVOKESTATIC,TRANSCEN_LENS,
            "transcenLinkRead","(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;",false);
    private static final Set<String> TRANSCEN_CALLS=new HashSet<String>(Arrays.asList(
        "get","getOrDefault","containsKey","remove","clear","put","putAll","putIfAbsent","add","offer","replace","replaceAll","merge","compute","computeIfPresent","computeIfAbsent","copyMemory","copySwapMemory","setMemory",
        "removeIf","removeAll","retainAll","set","setValue","next","invoke","invokeExact","invokeWithArguments","newInstance","setBoolean","setByte","setShort","setChar","setInt","setLong","setFloat","setDouble",
        "remove","setRemoved","discard","kill","die","m_142687_","m_142467_","m_146870_","m_6074_","m_6667_"));
    private TranscenRewrite(){}
    static boolean transcenCandidate(String name){
        if(name==null||"module-info".equals(name))return false;
        return !name.startsWith("net/lingala/zip4j/")
                &&!name.startsWith("org/apache/logging/")
                &&!name.startsWith("com/electronwill/nightconfig/")
                &&!name.startsWith("joptsimple/")
                &&!name.startsWith("org/lwjgl/")
                &&!name.startsWith("com/sun/jna/")
                &&!name.startsWith("net/minecrell/")
                &&!name.startsWith("org/jline/")
                &&!name.startsWith("org/slf4j/")
                &&!name.startsWith("org/objectweb/asm/")
                &&!name.startsWith("org/antlr/")
                &&!name.startsWith("com/typesafe/");
    }
    public static byte[] transcenTransform(ClassLoader loader,byte[] bytes){
        ClassReader reader=new ClassReader(bytes);String owner=reader.getClassName();if(!transcenCandidate(owner))return null;
        ClassNode node=new ClassNode();reader.accept(node,ClassReader.EXPAND_FRAMES);boolean changed=false;
        String inputDigest=null;
        boolean own=TranscenOrigins.transcenOwnName(loader,owner);
        boolean entity=owner.equals("net/minecraft/world/entity/Entity")||Defense.entityType(loader,node.superName,new HashSet<String>());

        boolean plainFinalValue=(node.access&Opcodes.ACC_FINAL)!=0
                &&"java/lang/Object".equals(node.superName)&&node.interfaces.isEmpty();
        boolean supportsDynamicCalls=(node.version&0xffff)>=Opcodes.V1_7;
        Set<String> frameMethods=new HashSet<String>();
        for(int index=0;index<node.methods.size();index++){
            MethodNode method=node.methods.get(index);if((method.access&(Opcodes.ACC_ABSTRACT|Opcodes.ACC_NATIVE))!=0)continue;
            if(owner.equals(SAVED_DATA)&&(method.name.equals("save")||method.name.equals("m_77757_"))
                    &&method.desc.equals("(Ljava/io/File;)V")&&transcenDeferNullSave(method)){
                frameMethods.add(method.name+method.desc);
                changed=true;
            }
            if(owner.equals(ENTITY)&&method.desc.equals("(DDD)V")
                    &&Arrays.asList("setPos","m_6034_","setPosRaw","m_20343_").contains(method.name)
                    &&transcenGuardPositionCall(method)){
                frameMethods.add(method.name+method.desc);
                changed=true;
            }
            if(owner.equals(LAUNCH_HANDLER)&&method.name.equals("offerClassNodeToPlugins")
                    &&transcenGuardLaunchDispatch(method)){
                frameMethods.add(method.name+method.desc);
                changed=true;
            }
            if(owner.equals("net/minecraft/client/gui/GuiGraphics")
                    &&(method.name.equals("m_280497_")||method.name.equals("renderTooltipInternal"))
                    &&method.desc.equals("(Lnet/minecraft/client/gui/Font;Ljava/util/List;IILnet/minecraft/client/gui/screens/inventory/tooltip/ClientTooltipPositioner;)V")
                    &&!transcenHas(method,"onVanillaRenderTooltipInternal")){
                InsnList hook=new InsnList();
                LabelNode cont=new LabelNode();
                hook.add(new VarInsnNode(Opcodes.ALOAD,0));
                hook.add(new InsnNode(Opcodes.DUP));
                hook.add(new FieldInsnNode(Opcodes.GETFIELD,"net/minecraft/client/gui/GuiGraphics","tooltipStack","Lnet/minecraft/world/item/ItemStack;"));
                hook.add(new VarInsnNode(Opcodes.ALOAD,1));
                hook.add(new VarInsnNode(Opcodes.ILOAD,3));
                hook.add(new VarInsnNode(Opcodes.ILOAD,4));
                hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"com/example/transcenmod/client/EndOfSrParasitesTooltipOverlay",
                        "onVanillaRenderTooltipInternal","(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/world/item/ItemStack;Lnet/minecraft/client/gui/Font;II)Z",false));
                hook.add(new JumpInsnNode(Opcodes.IFEQ,cont));
                hook.add(new InsnNode(Opcodes.RETURN));
                hook.add(cont);
                method.instructions.insert(hook);
                frameMethods.add(method.name+method.desc);
                changed=true;
            }
            if(owner.equals("net/minecraft/client/gui/GuiGraphics")
                    &&(method.name.equals("m_280614_")||method.name.equals("drawString"))
                    &&method.desc.equals("(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)I")
                    &&!transcenHas(method,"onVanillaDrawComponent")){
                InsnList hook=new InsnList();
                LabelNode cont=new LabelNode();
                hook.add(new VarInsnNode(Opcodes.ALOAD,0));
                hook.add(new VarInsnNode(Opcodes.ALOAD,1));
                hook.add(new VarInsnNode(Opcodes.ALOAD,2));
                hook.add(new VarInsnNode(Opcodes.ILOAD,3));
                hook.add(new VarInsnNode(Opcodes.ILOAD,4));
                hook.add(new VarInsnNode(Opcodes.ILOAD,5));
                hook.add(new VarInsnNode(Opcodes.ILOAD,6));
                hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"com/example/transcenmod/client/EndOfSrParasitesTooltipOverlay",
                        "onVanillaDrawComponent","(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;IIIZ)I",false));
                hook.add(new InsnNode(Opcodes.DUP));
                hook.add(new JumpInsnNode(Opcodes.IFLT,cont));
                hook.add(new InsnNode(Opcodes.IRETURN));
                hook.add(cont);
                hook.add(new InsnNode(Opcodes.POP));
                method.instructions.insert(hook);
                frameMethods.add(method.name+method.desc);
                changed=true;
            }
            if(owner.equals("net/minecraft/client/gui/Gui")
                    &&method.name.equals("renderSelectedItemName")
                    &&method.desc.equals("(Lnet/minecraft/client/gui/GuiGraphics;I)V")
                    &&!transcenHas(method,"onVanillaRenderSelectedItemName")){
                InsnList hook=new InsnList();
                LabelNode cont=new LabelNode();
                hook.add(new VarInsnNode(Opcodes.ALOAD,0));
                hook.add(new VarInsnNode(Opcodes.ALOAD,1));
                hook.add(new VarInsnNode(Opcodes.ILOAD,2));
                hook.add(new VarInsnNode(Opcodes.ALOAD,0));
                hook.add(new FieldInsnNode(Opcodes.GETFIELD,"net/minecraft/client/gui/Gui","f_92994_","Lnet/minecraft/world/item/ItemStack;"));
                hook.add(new VarInsnNode(Opcodes.ALOAD,0));
                hook.add(new FieldInsnNode(Opcodes.GETFIELD,"net/minecraft/client/gui/Gui","f_92993_","I"));
                hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"com/example/transcenmod/client/EndOfSrParasitesTooltipOverlay",
                        "onVanillaRenderSelectedItemName","(Lnet/minecraft/client/gui/Gui;Lnet/minecraft/client/gui/GuiGraphics;ILnet/minecraft/world/item/ItemStack;I)Z",false));
                hook.add(new JumpInsnNode(Opcodes.IFEQ,cont));
                hook.add(new InsnNode(Opcodes.RETURN));
                hook.add(cont);
                method.instructions.insert(hook);
                frameMethods.add(method.name+method.desc);
                changed=true;
            }
            if(owner.equals("net/minecraft/server/MinecraftServer")
                    &&(method.name.equals("tickChildren")||method.name.equals("m_5703_"))
                    &&method.desc.equals("(Ljava/util/function/BooleanSupplier;)V")&&!transcenHas(method,"transcenSweepBeforeTick")){
                method.instructions.insert(new MethodInsnNode(Opcodes.INVOKESTATIC,"transcen/reinforced/ReinforcedLayer",
                        "transcenSweepBeforeTick","()V",false));
                changed=true;
            }
            if(transcenApplySrParasitesDefenseHooks(owner,method)){
                frameMethods.add(method.name+method.desc);
                changed=true;
            }
            if(own&&owner.equals("com/example/transcenmod/event/TranscenEvents")
                    &&method.name.equals("annihilateIllegalEntities")
                    &&method.desc.equals("(Lnet/minecraft/server/level/ServerLevel;Ljava/util/List;)V"))
                changed|=transcenExecutionMetadata(method);
            if(owner.equals("net/minecraft/world/level/entity/PersistentEntitySectionManager")
                    &&(method.name.equals("transcen$add")&&method.desc.equals("(Lnet/minecraft/world/entity/Entity;)Z")
                    ||method.name.equals("addEntityWithoutEvent")&&method.desc.equals("(Lnet/minecraft/world/level/entity/EntityAccess;Z)Z"))
                    &&!transcenHas(method,"transcenRepairUuidIndex")){
                InsnList hook=new InsnList();
                hook.add(new VarInsnNode(Opcodes.ALOAD,0));
                hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"transcen/reinforced/ReinforcedLayer",
                        "transcenRepairUuidIndex","(Ljava/lang/Object;)V",false));
                method.instructions.insert(hook);changed=true;
            }
            if(own&&owner.equals("com/example/transcenmod/allreturn/AllReturn")&&method.name.equals("set")&&method.desc.equals("(Z)V")){
                InsnList authorization=new InsnList();LabelNode authorized=new LabelNode();
                authorization.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"transcen/reinforced/TranscenOrigins","transcenControl","()Z",false));
                authorization.add(new JumpInsnNode(Opcodes.IFNE,authorized));authorization.add(new InsnNode(Opcodes.RETURN));
                authorization.add(authorized);authorization.add(new FrameNode(Opcodes.F_NEW,1,new Object[]{Opcodes.INTEGER},0,new Object[0]));
                method.instructions.insert(authorization);
                InsnList permit=new InsnList();LabelNode resume=new LabelNode();
                permit.add(new VarInsnNode(Opcodes.ILOAD,0));
                permit.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"transcen/reinforced/ReinforcedLayer","transcenReturnState","(Z)Z",false));
                permit.add(new JumpInsnNode(Opcodes.IFNE,resume));permit.add(new InsnNode(Opcodes.RETURN));
                permit.add(resume);permit.add(new FrameNode(Opcodes.F_NEW,1,new Object[]{Opcodes.INTEGER},0,new Object[0]));

                for(AbstractInsnNode instruction:method.instructions.toArray()){
                    if(instruction.getOpcode()!=Opcodes.PUTSTATIC)continue;
                    FieldInsnNode write=(FieldInsnNode)instruction;
                    if(!write.owner.equals(owner)||!write.name.equals("allReturn")||!write.desc.equals("Z"))continue;
                    AbstractInsnNode value=write.getPrevious();
                    if(!(value instanceof VarInsnNode)||value.getOpcode()!=Opcodes.ILOAD||((VarInsnNode)value).var!=0)
                        throw new IllegalStateException("Unexpected AllReturn state assignment");
                    method.instructions.insertBefore(value,permit);
                    changed=true;
                    break;
                }
            }
            boolean constructor=entity&&method.name.equals("<init>");
            boolean census=constructor&&!transcenHas(method,"transcenConstructed");
            boolean observe=(constructor&&(owner.equals("net/minecraft/world/entity/Entity")||!Defense.platform(owner))
                    ||owner.equals("com/example/transcenmod/entity/TranscenZombie")&&method.name.equals("onAddedToWorld"))
                    &&!transcenHas(method,"observe");
            if((census||observe)&&transcenTrackReceiver(method,owner,census,observe)){
                frameMethods.add(method.name+method.desc);
                changed=true;
            }
            if(owner.equals("com/example/transcenmod/util/CustomEntityRemover")&&method.name.equals("removeEntity")&&method.desc.equals("(Lnet/minecraft/world/entity/Entity;)V")){
                InsnList hook=new InsnList();hook.add(new VarInsnNode(Opcodes.ALOAD,0));hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"transcen/reinforced/ReinforcedLayer","captureExecution","(Ljava/lang/Object;)V",false));method.instructions.insert(hook);changed=true;continue;
            }
            if(owner.equals("com/example/transcenmod/entity/TranscenZombie")&&(method.name.equals("hurt")||method.name.equals("m_6469_"))&&method.desc.equals("(Lnet/minecraft/world/damagesource/DamageSource;F)Z")&&!transcenHas(method,"transcenCounter")){
                InsnList hook=new InsnList();hook.add(new VarInsnNode(Opcodes.ALOAD,0));hook.add(new VarInsnNode(Opcodes.ALOAD,1));hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"transcen/reinforced/ReinforcedLayer","transcenCounter","(Ljava/lang/Object;Ljava/lang/Object;)V",false));method.instructions.insert(hook);changed=true;
            }
            if((method.access&Opcodes.ACC_STATIC)==0){
                String decision=null;int returnOp=Opcodes.IRETURN;
                boolean retaliateHealth=false,retaliateAlive=false,retaliateDying=false;
                if(method.desc.equals("()F")&&(method.name.equals("getHealth")||method.name.equals("m_21223_"))){decision="transcenHealth";returnOp=Opcodes.FRETURN;retaliateHealth=true;}
                else if(method.desc.equals("()F")&&(method.name.equals("getMaxHealth")||method.name.equals("m_21233_"))){decision="transcenHealth";returnOp=Opcodes.FRETURN;}
                if(method.desc.equals("()Z")&&(method.name.equals("isAlive")||method.name.equals("m_6084_"))){decision="transcenAlive";retaliateAlive=true;}
                if(method.desc.equals("()Z")&&(method.name.equals("isDeadOrDying")||method.name.equals("m_21224_"))){decision="transcenDying";retaliateDying=true;}
                if(method.desc.equals("()Z")&&(method.name.equals("isRemoved")||method.name.equals("m_213877_")))decision="transcenRemoved";
                if(decision!=null&&!transcenHas(method,decision)){
                    InsnList hook=new InsnList();LabelNode resume=new LabelNode();hook.add(new VarInsnNode(Opcodes.ALOAD,0));hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,TRANSCEN_FINAL,"transcenDecided","(Ljava/lang/Object;)Z",false));hook.add(new JumpInsnNode(Opcodes.IFEQ,resume));hook.add(new VarInsnNode(Opcodes.ALOAD,0));hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,TRANSCEN_FINAL,decision,returnOp==Opcodes.FRETURN?"(Ljava/lang/Object;)F":"(Ljava/lang/Object;)Z",false));hook.add(new InsnNode(returnOp));hook.add(resume);hook.add(new FrameNode(Opcodes.F_NEW,1,new Object[]{owner},0,new Object[0]));method.instructions.insert(hook);changed=true;
                }
                if((retaliateHealth||retaliateAlive||retaliateDying)&&!transcenHas(method,"transcenPlayerRetaliated")){
                    InsnList rhook=new InsnList();LabelNode rresume=new LabelNode();
                    rhook.add(new VarInsnNode(Opcodes.ALOAD,0));
                    rhook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,TRANSCEN_FINAL,"transcenPlayerRetaliated","(Ljava/lang/Object;)Z",false));
                    rhook.add(new JumpInsnNode(Opcodes.IFEQ,rresume));
                    if(retaliateHealth){rhook.add(new InsnNode(Opcodes.FCONST_0));rhook.add(new InsnNode(Opcodes.FRETURN));}
                    else if(retaliateAlive){rhook.add(new InsnNode(Opcodes.ICONST_0));rhook.add(new InsnNode(Opcodes.IRETURN));}
                    else{rhook.add(new InsnNode(Opcodes.ICONST_1));rhook.add(new InsnNode(Opcodes.IRETURN));}
                    rhook.add(rresume);
                    rhook.add(new FrameNode(Opcodes.F_NEW,1,new Object[]{owner},0,new Object[0]));
                    method.instructions.insert(rhook);
                    changed=true;
                }
            }
            if(own)continue;
            if(!method.name.startsWith("<")&&(!owner.startsWith("net/minecraft/")||owner.equals("net/minecraft/client/renderer/entity/EntityRenderDispatcher"))&&Type.getReturnType(method.desc).getSort()==Type.VOID&&!transcenHas(method,"transcenStopped")){
                List<Integer> args=new ArrayList<Integer>();int slot=0;if((method.access&Opcodes.ACC_STATIC)==0){args.add(0);slot=1;}
                List<Object> initial=new ArrayList<Object>();if((method.access&Opcodes.ACC_STATIC)==0)initial.add(owner);
                for(Type arg:Type.getArgumentTypes(method.desc)){if(arg.getSort()==Type.OBJECT||arg.getSort()==Type.ARRAY)args.add(slot);initial.add(transcenFrame(arg));slot+=arg.getSize();}
                InsnList hook=new InsnList();for(Integer argument:args){LabelNode resume=new LabelNode();hook.add(new VarInsnNode(Opcodes.ALOAD,argument));hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,TRANSCEN_FINAL,"transcenStopped","(Ljava/lang/Object;)Z",false));hook.add(new JumpInsnNode(Opcodes.IFEQ,resume));hook.add(new InsnNode(Opcodes.RETURN));hook.add(resume);hook.add(new FrameNode(Opcodes.F_NEW,initial.size(),initial.toArray(),0,new Object[0]));}if(!args.isEmpty()){method.instructions.insert(hook);changed=true;}
            }

            if(!needsMethodAnalysis(owner,method))continue;
            if(inputDigest==null)inputDigest=TranscenRewriteAnalysis.inputDigest(bytes);

            Map<AbstractInsnNode,TranscenRewriteAnalysis.State> states=TranscenRewriteAnalysis.analyze(owner,method,inputDigest);
            TranscenTree guards=new TranscenTree(owner,method,plainFinalValue,supportsDynamicCalls,states,inputDigest);
            changed|=guards.transform();
            changed|=TranscenArrayDefense.weaveMethod(owner,method,states);
        }
        if(!changed)return null;
        if(inputDigest==null)inputDigest=TranscenRewriteAnalysis.inputDigest(bytes);

        return TranscenReceiverFrames.write(loader,reader,node,inputDigest);
    }

    private static boolean needsMethodAnalysis(String owner,MethodNode method){
        if(TranscenArrayDefense.isJdkCollectionTarget(owner)
                ||owner.startsWith("it/unimi/dsi/fastutil/"))return true;
        boolean arrayScope=TranscenArrayDefense.isArrayGuardScope(owner);
        for(AbstractInsnNode insn=method.instructions.getFirst();insn!=null;insn=insn.getNext()){
            int op=insn.getOpcode();
            if(op==Opcodes.PUTFIELD||op==Opcodes.PUTSTATIC)return true;
            if(op==Opcodes.GETFIELD&&TranscenArmor.transcenStorageFieldName(((FieldInsnNode)insn).name))return true;
            if(arrayScope&&op==Opcodes.AASTORE)return true;
            if(insn instanceof MethodInsnNode){
                MethodInsnNode call=(MethodInsnNode)insn;
                String cname=call.name;
                String cowner=call.owner;
                if(TRANSCEN_CALLS.contains(cname)||cname.equals("clone"))return true;
                if(cowner.equals("sun/misc/Unsafe")||cowner.equals("jdk/internal/misc/Unsafe")
                        ||cowner.equals("java/lang/invoke/VarHandle"))return true;
                if(arrayScope&&(cname.equals("arraycopy")||cname.equals("fill")))return true;
            }
        }
        return false;
    }

    private static boolean transcenGuardPositionCall(MethodNode method){
        if(transcenHas(method,"transcenGlobalReturnForPosition"))return false;
        boolean changed=false;
        for(AbstractInsnNode instruction:method.instructions.toArray()){
            if(!(instruction instanceof MethodInsnNode))continue;
            MethodInsnNode call=(MethodInsnNode)instruction;
            if(call.getOpcode()!=Opcodes.INVOKESTATIC||!call.desc.equals("(L"+ENTITY+";DDD)Z"))continue;
            LabelNode invoke=new LabelNode(),done=new LabelNode();
            InsnList check=new InsnList();
            check.add(new LdcInsnNode(Type.getObjectType(call.owner)));
            check.add(new MethodInsnNode(Opcodes.INVOKESTATIC,LAYER,"transcenGlobalReturnForPosition","(Ljava/lang/Class;)Z",false));
            check.add(new JumpInsnNode(Opcodes.IFEQ,invoke));
            for(int i=0;i<3;i++)check.add(new InsnNode(Opcodes.POP2));
            check.add(new InsnNode(Opcodes.POP));
            check.add(new InsnNode(Opcodes.ICONST_0));
            check.add(new JumpInsnNode(Opcodes.GOTO,done));
            check.add(invoke);
            method.instructions.insertBefore(call,check);
            method.instructions.insert(call,done);
            changed=true;
        }
        return changed;
    }

    private static boolean transcenGuardLaunchDispatch(MethodNode method){
        if(transcenHas(method,"transcenSkipLaunchPlugin"))return false;
        LabelNode next=null;
        boolean changed=false;
        for(AbstractInsnNode instruction:method.instructions.toArray()){
            if(instruction instanceof JumpInsnNode&&instruction.getOpcode()==Opcodes.GOTO){
                LabelNode destination=((JumpInsnNode)instruction).label;
                if(method.instructions.indexOf(destination)<method.instructions.indexOf(instruction))next=destination;
            }
        }
        if(next==null)return false;
        for(AbstractInsnNode instruction:method.instructions.toArray()){
            if(!(instruction instanceof TypeInsnNode)||instruction.getOpcode()!=Opcodes.CHECKCAST
                    ||!((TypeInsnNode)instruction).desc.equals(LAUNCH_PLUGIN))continue;
            AbstractInsnNode store=instruction.getNext();
            while(store!=null&&store.getOpcode()<0)store=store.getNext();
            if(!(store instanceof VarInsnNode)||store.getOpcode()!=Opcodes.ASTORE)continue;
            InsnList check=new InsnList();
            check.add(new VarInsnNode(Opcodes.ALOAD,((VarInsnNode)store).var));
            check.add(new MethodInsnNode(Opcodes.INVOKESTATIC,LAYER,"transcenSkipLaunchPlugin","(Ljava/lang/Object;)Z",false));
            check.add(new JumpInsnNode(Opcodes.IFNE,next));
            method.instructions.insert(store,check);
            changed=true;
        }
        return changed;
    }

    private static boolean transcenDeferNullSave(MethodNode method){
        if(transcenHas(method,"transcenSuppressReplacement"))return false;
        for(AbstractInsnNode instruction:method.instructions.toArray()){
            if(!(instruction instanceof MethodInsnNode))continue;
            MethodInsnNode call=(MethodInsnNode)instruction;
            if(call.getOpcode()!=Opcodes.INVOKEVIRTUAL||!call.owner.equals(SAVED_DATA)||!call.desc.equals(SAVE_TAG)
                    ||!(call.name.equals("save")||call.name.equals("m_7176_")))continue;

            LabelNode write=new LabelNode();
            InsnList guard=new InsnList();
            guard.add(new InsnNode(Opcodes.DUP));
            guard.add(new JumpInsnNode(Opcodes.IFNONNULL,write));
            guard.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"transcen/reinforced/ReinforcedLayer",
                    "transcenSuppressReplacement","()Z",false));
            guard.add(new JumpInsnNode(Opcodes.IFEQ,write));
            guard.add(new InsnNode(Opcodes.POP));
            guard.add(new InsnNode(Opcodes.POP2));

            guard.add(new InsnNode(Opcodes.RETURN));
            guard.add(write);
            method.instructions.insert(call,guard);
            return true;
        }
        throw new IllegalStateException("SavedData serializer call unavailable");
    }
    private static boolean transcenTrackReceiver(MethodNode method,String owner,boolean census,boolean observe){
        int receiver=method.maxLocals;
        boolean added=false;
        for(AbstractInsnNode instruction:method.instructions.toArray()){
            if(instruction.getOpcode()!=Opcodes.RETURN)continue;
            InsnList hook=new InsnList();
            if(observe){
                hook.add(new VarInsnNode(Opcodes.ALOAD,receiver));
                hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"transcen/reinforced/ReinforcedLayer",
                        "observe","(Ljava/lang/Object;)V",false));
            }
            if(census){
                hook.add(new VarInsnNode(Opcodes.ALOAD,receiver));
                hook.add(new LdcInsnNode(owner));
                hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"transcen/reinforced/TranscenCensus",
                        "transcenConstructed","(Ljava/lang/Object;Ljava/lang/String;)V",false));
            }
            method.instructions.insertBefore(instruction,hook);
            added=true;
        }
        if(added){

            InsnList save=new InsnList();
            save.add(new VarInsnNode(Opcodes.ALOAD,0));
            save.add(new VarInsnNode(Opcodes.ASTORE,receiver));
            method.instructions.insert(save);
            method.maxLocals++;
        }
        return added;
    }
    private static boolean transcenHas(MethodNode method,String name){for(AbstractInsnNode i:method.instructions.toArray())if(i instanceof MethodInsnNode&&((MethodInsnNode)i).owner.startsWith("transcen/reinforced/")&&((MethodInsnNode)i).name.equals(name))return true;return false;}
    private static boolean transcenApplySrParasitesDefenseHooks(String owner,MethodNode method){
        if((method.access&Opcodes.ACC_STATIC)!=0||method.name.startsWith("<"))return false;
        String m=method.name,d=method.desc;
        if(owner.equals("net/minecraft/world/entity/Entity")){
            if((m.equals("m_6084_")||m.equals("isAlive"))&&d.equals("()Z")&&!transcenHas(method,"isProtectedPlayer")){
                insertBoolReturnIfTrue(method,"isProtectedPlayer",true);return true;
            }
            if((m.equals("m_213877_")||m.equals("isRemoved"))&&d.equals("()Z")&&!transcenHas(method,"isProtectedPlayer")){
                insertBoolReturnIfTrue(method,"isProtectedPlayer",false);return true;
            }
            if((m.equals("m_146911_")||m.equals("getRemovalReason"))&&d.equals("()Lnet/minecraft/world/entity/Entity$RemovalReason;")&&!transcenHas(method,"blockRemoval")){
                InsnList h=new InsnList();LabelNode c=new LabelNode();
                h.add(new VarInsnNode(Opcodes.ALOAD,0));h.add(new InsnNode(Opcodes.ACONST_NULL));
                h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockRemoval","(Ljava/lang/Object;Ljava/lang/Object;)Z",false));
                h.add(new JumpInsnNode(Opcodes.IFEQ,c));h.add(new InsnNode(Opcodes.ACONST_NULL));h.add(new InsnNode(Opcodes.ARETURN));h.add(c);
                method.instructions.insert(h);return true;
            }
            if((m.equals("m_142687_")||m.equals("remove")||m.equals("m_142467_")||m.equals("setRemoved"))
                    &&d.equals("(Lnet/minecraft/world/entity/Entity$RemovalReason;)V")&&!transcenHas(method,"blockRemoval")){
                InsnList h=new InsnList();LabelNode c=new LabelNode();
                h.add(new VarInsnNode(Opcodes.ALOAD,0));h.add(new VarInsnNode(Opcodes.ALOAD,1));
                h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockRemoval","(Ljava/lang/Object;Ljava/lang/Object;)Z",false));
                h.add(new JumpInsnNode(Opcodes.IFEQ,c));h.add(new InsnNode(Opcodes.RETURN));h.add(c);
                method.instructions.insert(h);return true;
            }
            if((m.equals("m_146870_")||m.equals("discard")||m.equals("m_6074_")||m.equals("kill")||m.equals("onRemovedFromWorld"))
                    &&d.equals("()V")&&!transcenHas(method,"blockRemoval")){
                InsnList h=new InsnList();LabelNode c=new LabelNode();
                h.add(new VarInsnNode(Opcodes.ALOAD,0));h.add(new InsnNode(Opcodes.ACONST_NULL));
                h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockRemoval","(Ljava/lang/Object;Ljava/lang/Object;)Z",false));
                h.add(new JumpInsnNode(Opcodes.IFEQ,c));h.add(new InsnNode(Opcodes.RETURN));h.add(c);
                method.instructions.insert(h);return true;
            }
            if((m.equals("m_6842_")||m.equals("setInvisible"))&&d.equals("(Z)V")&&!transcenHas(method,"blockSetInvisible")){
                InsnList h=new InsnList();LabelNode c=new LabelNode();
                h.add(new VarInsnNode(Opcodes.ALOAD,0));h.add(new VarInsnNode(Opcodes.ILOAD,1));
                h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockSetInvisible","(Ljava/lang/Object;Z)Z",false));
                h.add(new JumpInsnNode(Opcodes.IFEQ,c));h.add(new InsnNode(Opcodes.RETURN));h.add(c);
                method.instructions.insert(h);return true;
            }
            return false;
        }
        if(owner.equals("net/minecraft/world/entity/LivingEntity")){
            if((m.equals("m_21223_")||m.equals("getHealth"))&&d.equals("()F")&&!transcenHas(method,"filterHealth")){
                return wrapFloatReturn(method,"filterHealth");
            }
            if((m.equals("m_21233_")||m.equals("getMaxHealth"))&&d.equals("()F")&&!transcenHas(method,"filterMaxHealth")){
                return wrapFloatReturn(method,"filterMaxHealth");
            }
            if((m.equals("m_21224_")||m.equals("isDeadOrDying"))&&d.equals("()Z")&&!transcenHas(method,"isProtectedPlayer")){
                insertBoolReturnIfTrue(method,"isProtectedPlayer",false);return true;
            }
            if((m.equals("m_21153_")||m.equals("setHealth"))&&d.equals("(F)V")&&!transcenHas(method,"blockSetHealth")){
                InsnList h=new InsnList();LabelNode c=new LabelNode();
                h.add(new VarInsnNode(Opcodes.ALOAD,0));h.add(new VarInsnNode(Opcodes.FLOAD,1));
                h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockSetHealth","(Ljava/lang/Object;F)Z",false));
                h.add(new JumpInsnNode(Opcodes.IFEQ,c));h.add(new InsnNode(Opcodes.RETURN));h.add(c);
                method.instructions.insert(h);return true;
            }
            if((m.equals("m_6469_")||m.equals("hurt"))&&d.equals("(Lnet/minecraft/world/damagesource/DamageSource;F)Z")&&!transcenHas(method,"blockHarmful")){
                insertBoolReturnIfTrue(method,"blockHarmful",false);return true;
            }
            if(((m.equals("m_6475_")||m.equals("actuallyHurt"))&&d.equals("(Lnet/minecraft/world/damagesource/DamageSource;F)V"))
                    ||((m.equals("m_6667_")||m.equals("die"))&&d.equals("(Lnet/minecraft/world/damagesource/DamageSource;)V"))
                    ||((m.equals("m_147240_")||m.equals("knockback"))&&d.equals("(DDD)V"))){
                if(!transcenHas(method,"blockHarmful")){
                    InsnList h=new InsnList();LabelNode c=new LabelNode();
                    h.add(new VarInsnNode(Opcodes.ALOAD,0));
                    h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockHarmful","(Ljava/lang/Object;)Z",false));
                    h.add(new JumpInsnNode(Opcodes.IFEQ,c));h.add(new InsnNode(Opcodes.RETURN));h.add(c);
                    method.instructions.insert(h);return true;
                }
            }
            if(((m.equals("m_7292_")||m.equals("addEffect"))&&d.equals("(Lnet/minecraft/world/effect/MobEffectInstance;)Z"))
                    ||((m.equals("m_147207_")||m.equals("addEffect"))&&d.equals("(Lnet/minecraft/world/effect/MobEffectInstance;Lnet/minecraft/world/entity/Entity;)Z"))){
                if(!transcenHas(method,"blockAddEffect")){
                    InsnList h=new InsnList();LabelNode c=new LabelNode();
                    h.add(new VarInsnNode(Opcodes.ALOAD,0));h.add(new VarInsnNode(Opcodes.ALOAD,1));
                    h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockAddEffect","(Ljava/lang/Object;Ljava/lang/Object;)Z",false));
                    h.add(new JumpInsnNode(Opcodes.IFEQ,c));h.add(new InsnNode(Opcodes.ICONST_0));h.add(new InsnNode(Opcodes.IRETURN));h.add(c);
                    method.instructions.insert(h);return true;
                }
            }
            return false;
        }
        if(owner.equals("net/minecraft/world/entity/player/Player")){
            if(((m.equals("m_36176_")||m.equals("drop"))&&d.equals("(Lnet/minecraft/world/item/ItemStack;Z)Lnet/minecraft/world/entity/item/ItemEntity;"))
                    ||((m.equals("m_7197_")||m.equals("drop"))&&d.equals("(Lnet/minecraft/world/item/ItemStack;ZZ)Lnet/minecraft/world/entity/item/ItemEntity;"))){
                if(!transcenHas(method,"blockPlayerDrop")){
                    InsnList h=new InsnList();LabelNode c=new LabelNode();
                    h.add(new VarInsnNode(Opcodes.ALOAD,0));h.add(new VarInsnNode(Opcodes.ALOAD,1));
                    h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockPlayerDrop","(Ljava/lang/Object;Ljava/lang/Object;)Z",false));
                    h.add(new JumpInsnNode(Opcodes.IFEQ,c));h.add(new InsnNode(Opcodes.ACONST_NULL));h.add(new InsnNode(Opcodes.ARETURN));h.add(c);
                    method.instructions.insert(h);return true;
                }
            }
            return false;
        }
        if(owner.equals("net/minecraft/world/entity/player/Inventory")){
            if((m.equals("m_6211_")||m.equals("clearContent")||m.equals("m_36071_")||m.equals("dropAll"))
                    &&d.equals("()V")&&!transcenHas(method,"blockInventoryClearOrDropAll")){
                InsnList h=new InsnList();LabelNode c=new LabelNode();
                h.add(new VarInsnNode(Opcodes.ALOAD,0));
                h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockInventoryClearOrDropAll","(Ljava/lang/Object;)Z",false));
                h.add(new JumpInsnNode(Opcodes.IFEQ,c));h.add(new InsnNode(Opcodes.RETURN));h.add(c);
                method.instructions.insert(h);return true;
            }
            if((m.equals("m_6836_")||m.equals("setItem"))&&d.equals("(ILnet/minecraft/world/item/ItemStack;)V")&&!transcenHas(method,"blockInventorySlotMutation")){
                InsnList h=new InsnList();LabelNode c=new LabelNode();
                h.add(new VarInsnNode(Opcodes.ALOAD,0));h.add(new VarInsnNode(Opcodes.ILOAD,1));h.add(new VarInsnNode(Opcodes.ALOAD,2));
                h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockInventorySlotMutation","(Ljava/lang/Object;ILjava/lang/Object;)Z",false));
                h.add(new JumpInsnNode(Opcodes.IFEQ,c));h.add(new InsnNode(Opcodes.RETURN));h.add(c);
                method.instructions.insert(h);return true;
            }
            if(((m.equals("m_7407_")||m.equals("removeItem"))&&d.equals("(II)Lnet/minecraft/world/item/ItemStack;"))
                    ||((m.equals("m_8016_")||m.equals("removeItemNoUpdate"))&&d.equals("(I)Lnet/minecraft/world/item/ItemStack;"))){
                if(!transcenHas(method,"blockInventorySlotMutation")){
                    InsnList h=new InsnList();LabelNode c=new LabelNode();
                    h.add(new VarInsnNode(Opcodes.ALOAD,0));h.add(new VarInsnNode(Opcodes.ILOAD,1));h.add(new InsnNode(Opcodes.ACONST_NULL));
                    h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockInventorySlotMutation","(Ljava/lang/Object;ILjava/lang/Object;)Z",false));
                    h.add(new JumpInsnNode(Opcodes.IFEQ,c));
                    h.add(new FieldInsnNode(Opcodes.GETSTATIC,"net/minecraft/world/item/ItemStack","f_41583_","Lnet/minecraft/world/item/ItemStack;"));
                    h.add(new InsnNode(Opcodes.ARETURN));h.add(c);
                    method.instructions.insert(h);return true;
                }
            }
            return false;
        }
        if(owner.equals("net/minecraft/network/syncher/SynchedEntityData")){
            if(((m.equals("m_135381_")||m.equals("set"))&&d.equals("(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;)V"))
                    ||((m.equals("m_276349_")||m.equals("set"))&&d.equals("(Lnet/minecraft/network/syncher/EntityDataAccessor;Ljava/lang/Object;Z)V"))){
                if(!transcenHas(method,"blockSynchedDataSet")){
                    InsnList h=new InsnList();LabelNode c=new LabelNode();
                    h.add(new VarInsnNode(Opcodes.ALOAD,0));h.add(new VarInsnNode(Opcodes.ALOAD,1));h.add(new VarInsnNode(Opcodes.ALOAD,2));
                    h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockSynchedDataSet","(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)Z",false));
                    h.add(new JumpInsnNode(Opcodes.IFEQ,c));h.add(new InsnNode(Opcodes.RETURN));h.add(c);
                    method.instructions.insert(h);return true;
                }
            }
            return false;
        }
        if(owner.equals("net/minecraft/server/network/ServerGamePacketListenerImpl")){
            if((m.equals("m_9942_")||m.equals("disconnect"))&&d.equals("(Lnet/minecraft/network/chat/Component;)V")&&!transcenHas(method,"blockDisconnect")){
                InsnList h=new InsnList();LabelNode c=new LabelNode();
                h.add(new VarInsnNode(Opcodes.ALOAD,0));
                h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockDisconnect","(Ljava/lang/Object;)Z",false));
                h.add(new JumpInsnNode(Opcodes.IFEQ,c));h.add(new InsnNode(Opcodes.RETURN));h.add(c);
                method.instructions.insert(h);return true;
            }
            return false;
        }
        if(owner.equals("net/minecraft/server/level/ChunkMap")){
            if((m.equals("m_140331_")||m.equals("removeEntity"))&&d.equals("(Lnet/minecraft/world/entity/Entity;)V")&&!transcenHas(method,"blockUntrack")){
                InsnList h=new InsnList();LabelNode c=new LabelNode();
                h.add(new VarInsnNode(Opcodes.ALOAD,1));
                h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockUntrack","(Ljava/lang/Object;)Z",false));
                h.add(new JumpInsnNode(Opcodes.IFEQ,c));h.add(new InsnNode(Opcodes.RETURN));h.add(c);
                method.instructions.insert(h);return true;
            }
            return false;
        }
        if(owner.equals("net/minecraft/world/level/entity/PersistentEntitySectionManager$Callback")
                ||owner.equals("net/minecraft/world/level/entity/TransientEntitySectionManager$Callback")){
            if((m.equals("m_142472_")||m.equals("onRemove"))&&d.equals("(Lnet/minecraft/world/entity/Entity$RemovalReason;)V")&&!transcenHas(method,"blockCallbackRemove")){
                InsnList h=new InsnList();LabelNode c=new LabelNode();
                h.add(new VarInsnNode(Opcodes.ALOAD,0));h.add(new VarInsnNode(Opcodes.ALOAD,1));
                h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockCallbackRemove","(Ljava/lang/Object;Ljava/lang/Object;)Z",false));
                h.add(new JumpInsnNode(Opcodes.IFEQ,c));h.add(new InsnNode(Opcodes.RETURN));h.add(c);
                method.instructions.insert(h);return true;
            }
            return false;
        }
        if(owner.equals("net/minecraft/client/Minecraft")){
            if((m.equals("m_91152_")||m.equals("setScreen"))&&d.equals("(Lnet/minecraft/client/gui/screens/Screen;)V")&&!transcenHas(method,"blockSetScreen")){
                InsnList h=new InsnList();LabelNode c=new LabelNode();
                h.add(new VarInsnNode(Opcodes.ALOAD,0));h.add(new VarInsnNode(Opcodes.ALOAD,1));
                h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockSetScreen","(Ljava/lang/Object;Ljava/lang/Object;)Z",false));
                h.add(new JumpInsnNode(Opcodes.IFEQ,c));h.add(new InsnNode(Opcodes.RETURN));h.add(c);
                method.instructions.insert(h);return true;
            }
            if((m.equals("m_91118_")||m.equals("setCameraEntity"))&&d.equals("(Lnet/minecraft/world/entity/Entity;)V")&&!transcenHas(method,"blockSetCameraEntity")){
                InsnList h=new InsnList();LabelNode c=new LabelNode();
                h.add(new VarInsnNode(Opcodes.ALOAD,0));h.add(new VarInsnNode(Opcodes.ALOAD,1));
                h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockSetCameraEntity","(Ljava/lang/Object;Ljava/lang/Object;)Z",false));
                h.add(new JumpInsnNode(Opcodes.IFEQ,c));h.add(new InsnNode(Opcodes.RETURN));h.add(c);
                method.instructions.insert(h);return true;
            }
            if((m.equals("m_91398_")||m.equals("tick"))&&d.equals("()V")&&!transcenHas(method,"pulseFromClientTick")){
                method.instructions.insert(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"pulseFromClientTick","()V",false));
                return true;
            }
            return false;
        }
        if(owner.equals("net/minecraft/client/renderer/GameRenderer")){
            if((m.equals("m_109117_")||m.equals("bobHurt"))&&d.equals("(Lcom/mojang/blaze3d/vertex/PoseStack;F)V")&&!transcenHas(method,"blockHurtCameraBob")){
                InsnList h=new InsnList();LabelNode c=new LabelNode();
                h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"blockHurtCameraBob","()Z",false));
                h.add(new JumpInsnNode(Opcodes.IFEQ,c));h.add(new InsnNode(Opcodes.RETURN));h.add(c);
                method.instructions.insert(h);return true;
            }
            if((m.equals("m_109141_")||m.equals("getFov"))&&d.equals("(Lnet/minecraft/client/Camera;FZ)D")&&!transcenHas(method,"sanitizeFov")){
                boolean hit=false;
                for(AbstractInsnNode insn:method.instructions.toArray()){
                    if(insn.getOpcode()==Opcodes.DRETURN){
                        method.instructions.insertBefore(insn,new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"sanitizeFov","(D)D",false));
                        hit=true;
                    }
                }
                return hit;
            }
            return false;
        }
        if(owner.equals("net/minecraftforge/eventbus/EventBus")&&m.equals("post")
                &&d.equals("(Lnet/minecraftforge/eventbus/api/Event;Lnet/minecraftforge/eventbus/api/IEventBusInvokeDispatcher;)Z")
                &&!transcenHas(method,"resolveEventBusReturn")){
            boolean hit=false;
            for(AbstractInsnNode insn:method.instructions.toArray()){
                if(insn.getOpcode()==Opcodes.IRETURN){
                    InsnList h=new InsnList();
                    h.add(new VarInsnNode(Opcodes.ALOAD,1));
                    h.add(new InsnNode(Opcodes.SWAP));
                    h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,"resolveEventBusReturn","(Ljava/lang/Object;Z)Z",false));
                    method.instructions.insertBefore(insn,h);
                    hit=true;
                }
            }
            return hit;
        }
        return false;
    }
    private static void insertBoolReturnIfTrue(MethodNode method,String guardMethod,boolean retVal){
        InsnList h=new InsnList();LabelNode c=new LabelNode();
        h.add(new VarInsnNode(Opcodes.ALOAD,0));
        h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,guardMethod,"(Ljava/lang/Object;)Z",false));
        h.add(new JumpInsnNode(Opcodes.IFEQ,c));
        h.add(new InsnNode(retVal?Opcodes.ICONST_1:Opcodes.ICONST_0));
        h.add(new InsnNode(Opcodes.IRETURN));
        h.add(c);
        method.instructions.insert(h);
    }
    private static boolean wrapFloatReturn(MethodNode method,String guardMethod){
        boolean hit=false;
        for(AbstractInsnNode insn:method.instructions.toArray()){
            if(insn.getOpcode()==Opcodes.FRETURN){
                InsnList h=new InsnList();
                h.add(new VarInsnNode(Opcodes.ALOAD,0));
                h.add(new InsnNode(Opcodes.SWAP));
                h.add(new MethodInsnNode(Opcodes.INVOKESTATIC,SRP_GUARD,guardMethod,"(Ljava/lang/Object;F)F",false));
                method.instructions.insertBefore(insn,h);
                hit=true;
            }
        }
        return hit;
    }
    private static boolean transcenExecutionMetadata(MethodNode method){
        boolean changed=false;
        for(AbstractInsnNode instruction:method.instructions.toArray()){
            if(!(instruction instanceof MethodInsnNode))continue;
            MethodInsnNode call=(MethodInsnNode)instruction;
            if(call.getOpcode()!=Opcodes.INVOKEVIRTUAL||!call.owner.equals("net/minecraft/world/entity/Entity"))continue;
            if((call.name.equals("m_20148_")||call.name.equals("getUUID"))&&call.desc.equals("()Ljava/util/UUID;")){
                method.instructions.set(call,new MethodInsnNode(Opcodes.INVOKESTATIC,"transcen/reinforced/ReinforcedLayer",
                        "transcenExecutionUuid","(Ljava/lang/Object;)Ljava/util/UUID;",false));
                changed=true;
            }else if((call.name.equals("m_20182_")||call.name.equals("position"))&&call.desc.equals("()Lnet/minecraft/world/phys/Vec3;")){
                MethodInsnNode raw=new MethodInsnNode(Opcodes.INVOKESTATIC,"transcen/reinforced/ReinforcedLayer",
                        "transcenExecutionPosition","(Ljava/lang/Object;)Ljava/lang/Object;",false);
                method.instructions.set(call,raw);
                method.instructions.insert(raw,new TypeInsnNode(Opcodes.CHECKCAST,"net/minecraft/world/phys/Vec3"));
                changed=true;
            }
        }
        return changed;
    }
    private static Object transcenFrame(Type type){switch(type.getSort()){case Type.BOOLEAN:case Type.BYTE:case Type.CHAR:case Type.SHORT:case Type.INT:return Opcodes.INTEGER;case Type.FLOAT:return Opcodes.FLOAT;case Type.LONG:return Opcodes.LONG;case Type.DOUBLE:return Opcodes.DOUBLE;case Type.ARRAY:return type.getDescriptor();default:return type.getInternalName();}}

    private static final class TranscenTree {
        final String owner,inputDigest;final MethodNode method;final int base;
        final boolean plainFinalValue,supportsDynamicCalls;
        final Map<AbstractInsnNode,TranscenRewriteAnalysis.State> states;
        TranscenTree(String owner,MethodNode method,boolean plainFinalValue,boolean supportsDynamicCalls,
                     Map<AbstractInsnNode,TranscenRewriteAnalysis.State> states,String inputDigest){
            this.owner=owner;this.method=method;this.base=method.maxLocals;this.inputDigest=inputDigest;
            this.plainFinalValue=plainFinalValue;this.supportsDynamicCalls=supportsDynamicCalls;this.states=states;
        }
        boolean transform(){
            boolean changed=false;
            AbstractInsnNode[] originalInstructions=method.instructions.toArray();
            for(int originalIndex=0;originalIndex<originalInstructions.length;originalIndex++){
                AbstractInsnNode instruction=originalInstructions[originalIndex];
                InsnList replacement=null;
                TranscenRewriteAnalysis.State state=states.get(instruction);
                try {
                    if(instruction instanceof FieldInsnNode)replacement=field((FieldInsnNode)instruction,state);
                    else if(instruction instanceof MethodInsnNode)replacement=call((MethodInsnNode)instruction,state);
                }catch(RuntimeException invalid){throw TranscenRewriteAnalysis.failure(owner,method,originalIndex,instruction.getOpcode(),"tree-guard-generation",inputDigest,invalid);}
                if(replacement==null)continue;
                method.instructions.insertBefore(instruction,replacement);method.instructions.remove(instruction);changed=true;
            }
            return changed;
        }
        private InsnList field(FieldInsnNode field,TranscenRewriteAnalysis.State state){
            if(state!=null&&state.uninitializedThis())return null;
            int opcode=field.getOpcode();Type type=Type.getType(field.desc);
            InsnList out=new InsnList();
            if(opcode==Opcodes.GETFIELD&&TranscenArmor.transcenStorageFieldName(field.name)
                    &&type.getSort()==Type.OBJECT){
                op(out,Opcodes.DUP);original(out,field);ldc(out,field.name);
                invoke(out,Opcodes.INVOKESTATIC,"transcen/reinforced/TranscenCells","transcenReadStore",
                        "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Object;",false);
                out.add(new TypeInsnNode(Opcodes.CHECKCAST,type.getInternalName()));return out;
            }
            if(opcode==Opcodes.PUTSTATIC&&!field.owner.equals(owner)
                    &&(field.owner.startsWith("com/example/transcenmod/")||field.owner.startsWith("transcen/reinforced/"))){
                ldc(out,Type.getObjectType(owner));invoke(out,Opcodes.INVOKESTATIC,LAYER,"transcenOwnWrite","(Ljava/lang/Class;)Z",false);
                LabelNode allow=new LabelNode(),done=new LabelNode();jump(out,Opcodes.IFNE,allow);
                op(out,type.getSize()==2?Opcodes.POP2:Opcodes.POP);jump(out,Opcodes.GOTO,done);
                out.add(allow);original(out,field);out.add(done);return out;
            }
            if(opcode!=Opcodes.PUTFIELD||state==null||!state.reachable())return null;

            if(state.uninitializedStackValue(1))return null;
            if(!TranscenArmor.transcenProtectedFieldName(field.name)){
                if(plainFinalValue&&field.owner.equals(owner)&&type.getSort()>=Type.BOOLEAN&&type.getSort()<=Type.DOUBLE)return null;

                boolean wide=type.getSize()==2;
                if(wide){op(out,Opcodes.DUP2_X1);op(out,Opcodes.POP2);op(out,Opcodes.DUP_X2);}
                else{op(out,Opcodes.DUP2);op(out,Opcodes.POP);}
                ldc(out,Type.getObjectType(owner));invoke(out,Opcodes.INVOKESTATIC,TRANSCEN_ARMOR,"transcenStorageWrite","(Ljava/lang/Object;Ljava/lang/Class;)Z",false);
                LabelNode resume=new LabelNode(),done=new LabelNode();jump(out,Opcodes.IFEQ,resume);
                op(out,Opcodes.POP2);if(wide)op(out,Opcodes.POP);jump(out,Opcodes.GOTO,done);
                out.add(resume);original(out,field);out.add(done);return out;
            }
            int value=base+1;method.maxLocals=Math.max(method.maxLocals,value+type.getSize());
            variable(out,type.getOpcode(Opcodes.ISTORE),value);variable(out,Opcodes.ASTORE,base);
            variable(out,Opcodes.ALOAD,base);ldc(out,field.name);variable(out,type.getOpcode(Opcodes.ILOAD),value);
            box(out,type);ldc(out,Type.getObjectType(owner));
            invoke(out,Opcodes.INVOKESTATIC,TRANSCEN_ARMOR,"transcenFieldFrom","(Ljava/lang/Object;Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Class;)Z",false);
            LabelNode resume=new LabelNode(),done=new LabelNode();jump(out,Opcodes.IFEQ,resume);jump(out,Opcodes.GOTO,done);
            out.add(resume);variable(out,Opcodes.ALOAD,base);variable(out,type.getOpcode(Opcodes.ILOAD),value);original(out,field);out.add(done);return out;
        }
        private InsnList call(MethodInsnNode call,TranscenRewriteAnalysis.State state){
            int opcode=call.getOpcode();boolean unsafe=call.owner.equals("sun/misc/Unsafe")||call.owner.equals("jdk/internal/misc/Unsafe");
            if(unsafe&&transcen.reinforced.reinforce2.RuntimeConfiguration.noUnsafe())return null;
            boolean limitedUnsafe=unsafe&&transcen.reinforced.reinforce2.RuntimeConfiguration.limitedUnsafe();
            if(limitedUnsafe&&!transcen.reinforced.reinforce2.UnsafeSelection.selected(call.name,call.desc))return null;
            InsnList out=new InsnList();boolean guardedUnsafe=unsafe&&!limitedUnsafe&&!call.name.startsWith("<");

            if(guardedUnsafe){
                if(supportsDynamicCalls)out.add(new InvokeDynamicInsnNode("unsafeOrigin","()V",new Handle(Opcodes.H_INVOKESTATIC,
                        "transcen/reinforced/reinforce2/UnsafeEntryPolicy","linkSite",
                        "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;",false)));
                else invoke(out,Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/UnsafeEntryPolicy","requireAuthorizedAccess","()V",false);
            }
            if(state!=null&&state.uninitializedThis())return originalOrNull(out,call,guardedUnsafe);
            Type[] args=Type.getArgumentTypes(call.desc);Type returned=Type.getReturnType(call.desc);
            boolean reachable=state!=null&&state.reachable();
            if(call.name.equals("clone")&&args.length==0&&opcode!=Opcodes.INVOKESTATIC
                    &&(returned.getSort()==Type.OBJECT||returned.getSort()==Type.ARRAY)&&reachable){
                op(out,Opcodes.DUP);original(out,call);
                invoke(out,Opcodes.INVOKESTATIC,LAYER,"transcenClone","(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",false);
                out.add(new TypeInsnNode(Opcodes.CHECKCAST,returned.getInternalName()));return out;
            }
            boolean match=limitedUnsafe||TRANSCEN_CALLS.contains(call.name)
                    ||unsafe&&(call.name.startsWith("put")||call.name.startsWith("compareAnd")||call.name.startsWith("getAnd"))
                    ||call.owner.equals("java/lang/invoke/VarHandle")&&(call.name.startsWith("set")||call.name.startsWith("compareAnd")||call.name.startsWith("getAnd"));
            if(!match||opcode==Opcodes.INVOKESTATIC||opcode==Opcodes.INVOKESPECIAL||!reachable)return originalOrNull(out,call,guardedUnsafe);
            if(supportsDynamicCalls&&returned.getSort()>=Type.BOOLEAN&&returned.getSort()<=Type.DOUBLE
                    &&(call.name.equals("get")||call.name.equals("getOrDefault"))){
                Type[] parameters=new Type[args.length+1];parameters[0]=Type.getObjectType(call.owner);System.arraycopy(args,0,parameters,1,args.length);
                out.add(new InvokeDynamicInsnNode(call.name,Type.getMethodDescriptor(returned,parameters),TRANSCEN_COMPACT_READ));return out;
            }
            int[] slots=new int[args.length];int next=base+1;
            for(int i=0;i<args.length;i++){slots[i]=next;next+=args[i].getSize();}
            method.maxLocals=Math.max(method.maxLocals,next);
            for(int i=args.length-1;i>=0;i--)variable(out,args[i].getOpcode(Opcodes.ISTORE),slots[i]);variable(out,Opcodes.ASTORE,base);
            LabelNode resume=new LabelNode(),after=new LabelNode();
            variable(out,Opcodes.ALOAD,base);ldc(out,call.name);
            invoke(out,Opcodes.INVOKESTATIC,TRANSCEN_LENS,"transcenInterested","(Ljava/lang/Object;Ljava/lang/String;)Z",false);jump(out,Opcodes.IFEQ,resume);
            variable(out,Opcodes.ALOAD,base);ldc(out,call.name);ldc(out,call.desc);ldc(out,args.length);out.add(new TypeInsnNode(Opcodes.ANEWARRAY,"java/lang/Object"));
            for(int i=0;i<args.length;i++){op(out,Opcodes.DUP);ldc(out,i);variable(out,args[i].getOpcode(Opcodes.ILOAD),slots[i]);box(out,args[i]);op(out,Opcodes.AASTORE);}
            invoke(out,Opcodes.INVOKESTATIC,TRANSCEN_LENS,"transcenBefore","(Ljava/lang/Object;Ljava/lang/String;Ljava/lang/String;[Ljava/lang/Object;)Z",false);
            jump(out,Opcodes.IFEQ,resume);invoke(out,Opcodes.INVOKESTATIC,TRANSCEN_LENS,"transcenResult","()Ljava/lang/Object;",false);unbox(out,returned);jump(out,Opcodes.GOTO,after);
            out.add(resume);variable(out,Opcodes.ALOAD,base);for(int i=0;i<args.length;i++)variable(out,args[i].getOpcode(Opcodes.ILOAD),slots[i]);original(out,call);
            if(call.name.equals("next")&&args.length==0&&(returned.getSort()==Type.OBJECT||returned.getSort()==Type.ARRAY)){
                variable(out,Opcodes.ALOAD,base);op(out,Opcodes.SWAP);invoke(out,Opcodes.INVOKESTATIC,TRANSCEN_LENS,"transcenNext","(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",false);
                out.add(new TypeInsnNode(Opcodes.CHECKCAST,returned.getInternalName()));
            }
            out.add(after);return out;
        }
        private static InsnList originalOrNull(InsnList out,AbstractInsnNode instruction,boolean changed){if(!changed)return null;original(out,instruction);return out;}
        private static void original(InsnList out,AbstractInsnNode instruction){out.add(instruction.clone(new IdentityHashMap<LabelNode,LabelNode>()));}
        private static void op(InsnList out,int opcode){out.add(new InsnNode(opcode));}
        private static void variable(InsnList out,int opcode,int slot){out.add(new VarInsnNode(opcode,slot));}
        private static void ldc(InsnList out,Object value){out.add(new LdcInsnNode(value));}
        private static void jump(InsnList out,int opcode,LabelNode label){out.add(new JumpInsnNode(opcode,label));}
        private static void invoke(InsnList out,int opcode,String owner,String name,String descriptor,boolean itf){out.add(new MethodInsnNode(opcode,owner,name,descriptor,itf));}
        private static void box(InsnList out,Type type){
            String wrapper=null;switch(type.getSort()){
                case Type.BOOLEAN:wrapper="java/lang/Boolean";break;case Type.BYTE:wrapper="java/lang/Byte";break;
                case Type.CHAR:wrapper="java/lang/Character";break;case Type.SHORT:wrapper="java/lang/Short";break;
                case Type.INT:wrapper="java/lang/Integer";break;case Type.LONG:wrapper="java/lang/Long";break;
                case Type.FLOAT:wrapper="java/lang/Float";break;case Type.DOUBLE:wrapper="java/lang/Double";break;default:return;
            }
            invoke(out,Opcodes.INVOKESTATIC,wrapper,"valueOf","("+type.getDescriptor()+")L"+wrapper+";",false);
        }
        private static void unbox(InsnList out,Type type){
            if(type.getSort()==Type.VOID){op(out,Opcodes.POP);return;}
            if(type.getSort()==Type.OBJECT||type.getSort()==Type.ARRAY){out.add(new TypeInsnNode(Opcodes.CHECKCAST,type.getInternalName()));return;}
            String wrapper=type.getSort()==Type.BOOLEAN?"java/lang/Boolean":type.getSort()==Type.CHAR?"java/lang/Character":"java/lang/Number";
            out.add(new TypeInsnNode(Opcodes.CHECKCAST,wrapper));
            String name=type.getSort()==Type.BOOLEAN?"booleanValue":type.getSort()==Type.CHAR?"charValue":type.getClassName()+"Value";
            invoke(out,Opcodes.INVOKEVIRTUAL,wrapper,name,"()"+type.getDescriptor(),false);
        }
    }
}
