package transcen.reinforced;

import java.io.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.AnalyzerAdapter;
import org.objectweb.asm.tree.*;

public final class TranscenRewrite {
    private static final String TRANSCEN_LENS="transcen/reinforced/TranscenLens";
    private static final String TRANSCEN_ARMOR="transcen/reinforced/TranscenArmor";
    private static final String TRANSCEN_FINAL="transcen/reinforced/TranscenFinality";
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
        "removeIf","removeAll","retainAll","set","setValue","next","invoke","invokeExact","invokeWithArguments","setBoolean","setByte","setShort","setChar","setInt","setLong","setFloat","setDouble",
        "remove","setRemoved","discard","kill","die","m_142687_","m_142467_","m_146870_","m_6074_","m_6667_"));
    private TranscenRewrite(){}
    static boolean transcenCandidate(String name){
        return !"module-info".equals(name);
    }
    public static byte[] transcenTransform(ClassLoader loader,byte[] bytes){
        ClassReader reader=new ClassReader(bytes);String owner=reader.getClassName();if(!transcenCandidate(owner))return null;
        ClassNode node=new ClassNode();reader.accept(node,ClassReader.EXPAND_FRAMES);boolean changed=false;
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
            if(owner.equals("net/minecraft/server/MinecraftServer")
                    &&(method.name.equals("tickChildren")||method.name.equals("m_5703_"))
                    &&method.desc.equals("(Ljava/util/function/BooleanSupplier;)V")&&!transcenHas(method,"transcenSweepBeforeTick")){
                method.instructions.insert(new MethodInsnNode(Opcodes.INVOKESTATIC,"transcen/reinforced/ReinforcedLayer",
                        "transcenSweepBeforeTick","()V",false));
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
                if(method.desc.equals("()F")&&(method.name.equals("getHealth")||method.name.equals("getMaxHealth")||method.name.equals("m_21223_")||method.name.equals("m_21233_"))){decision="transcenHealth";returnOp=Opcodes.FRETURN;}
                if(method.desc.equals("()Z")&&(method.name.equals("isAlive")||method.name.equals("m_6084_")))decision="transcenAlive";
                if(method.desc.equals("()Z")&&(method.name.equals("isDeadOrDying")||method.name.equals("m_21224_")))decision="transcenDying";
                if(method.desc.equals("()Z")&&(method.name.equals("isRemoved")||method.name.equals("m_213877_")))decision="transcenRemoved";
                if(decision!=null&&!transcenHas(method,decision)){
                    InsnList hook=new InsnList();LabelNode resume=new LabelNode();hook.add(new VarInsnNode(Opcodes.ALOAD,0));hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,TRANSCEN_FINAL,"transcenDecided","(Ljava/lang/Object;)Z",false));hook.add(new JumpInsnNode(Opcodes.IFEQ,resume));hook.add(new VarInsnNode(Opcodes.ALOAD,0));hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,TRANSCEN_FINAL,decision,returnOp==Opcodes.FRETURN?"(Ljava/lang/Object;)F":"(Ljava/lang/Object;)Z",false));hook.add(new InsnNode(returnOp));hook.add(resume);hook.add(new FrameNode(Opcodes.F_NEW,1,new Object[]{owner},0,new Object[0]));method.instructions.insert(hook);changed=true;
                }
            }
            if(own)continue;
            if(!method.name.startsWith("<")&&(!owner.startsWith("net/minecraft/")||owner.equals("net/minecraft/client/renderer/entity/EntityRenderDispatcher"))&&Type.getReturnType(method.desc).getSort()==Type.VOID&&!transcenHas(method,"transcenStopped")){
                List<Integer> args=new ArrayList<Integer>();int slot=0;if((method.access&Opcodes.ACC_STATIC)==0){args.add(0);slot=1;}
                List<Object> initial=new ArrayList<Object>();if((method.access&Opcodes.ACC_STATIC)==0)initial.add(owner);
                for(Type arg:Type.getArgumentTypes(method.desc)){if(arg.getSort()==Type.OBJECT||arg.getSort()==Type.ARRAY)args.add(slot);initial.add(transcenFrame(arg));slot+=arg.getSize();}
                InsnList hook=new InsnList();for(Integer argument:args){LabelNode resume=new LabelNode();hook.add(new VarInsnNode(Opcodes.ALOAD,argument));hook.add(new MethodInsnNode(Opcodes.INVOKESTATIC,TRANSCEN_FINAL,"transcenStopped","(Ljava/lang/Object;)Z",false));hook.add(new JumpInsnNode(Opcodes.IFEQ,resume));hook.add(new InsnNode(Opcodes.RETURN));hook.add(resume);hook.add(new FrameNode(Opcodes.F_NEW,initial.size(),initial.toArray(),0,new Object[0]));}if(!args.isEmpty()){method.instructions.insert(hook);changed=true;}
            }
            MethodNode output=new MethodNode(method.access,method.name,method.desc,method.signature,method.exceptions.toArray(new String[0]));
            TranscenAdapter adapter=new TranscenAdapter(owner,method,output,plainFinalValue,supportsDynamicCalls);method.accept(adapter);if(adapter.transcenChanged){node.methods.set(index,output);changed=true;}
        }
        if(!changed)return null;
        if(!frameMethods.isEmpty())TranscenReceiverFrames.rebuild(loader,reader,node,frameMethods);

        for(MethodNode method:node.methods){FrameNode pending=null;for(AbstractInsnNode instruction:method.instructions.toArray()){if(instruction instanceof FrameNode){if(pending!=null)method.instructions.remove(pending);pending=(FrameNode)instruction;}else if(instruction.getOpcode()>=0)pending=null;}}
        ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);node.accept(writer);return writer.toByteArray();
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
    private static final class TranscenAdapter extends AnalyzerAdapter {
        final int transcenBase;final boolean plainFinalValue,supportsDynamicCalls;boolean transcenChanged,transcenConstructing;
        final String transcenOwner;
        TranscenAdapter(String owner,MethodNode method,MethodVisitor output,boolean plainFinalValue,boolean supportsDynamicCalls){
            super(Opcodes.ASM9,owner,method.access,method.name,method.desc,output);
            transcenOwner=owner;
            transcenBase=method.maxLocals;
            this.plainFinalValue=plainFinalValue;
            this.supportsDynamicCalls=supportsDynamicCalls;
            transcenConstructing=method.name.equals("<init>");
        }
        private void transcenBox(Type type){String owner=null;switch(type.getSort()){case Type.BOOLEAN:owner="java/lang/Boolean";break;case Type.BYTE:owner="java/lang/Byte";break;case Type.CHAR:owner="java/lang/Character";break;case Type.SHORT:owner="java/lang/Short";break;case Type.INT:owner="java/lang/Integer";break;case Type.LONG:owner="java/lang/Long";break;case Type.FLOAT:owner="java/lang/Float";break;case Type.DOUBLE:owner="java/lang/Double";break;default:return;}super.visitMethodInsn(Opcodes.INVOKESTATIC,owner,"valueOf","("+type.getDescriptor()+")L"+owner+";",false);}
        private void transcenUnbox(Type type){if(type.getSort()==Type.VOID){super.visitInsn(Opcodes.POP);return;}if(type.getSort()==Type.OBJECT||type.getSort()==Type.ARRAY){super.visitTypeInsn(Opcodes.CHECKCAST,type.getInternalName());return;}String owner=type.getSort()==Type.BOOLEAN?"java/lang/Boolean":type.getSort()==Type.CHAR?"java/lang/Character":"java/lang/Number";super.visitTypeInsn(Opcodes.CHECKCAST,owner);String name=type.getSort()==Type.BOOLEAN?"booleanValue":type.getSort()==Type.CHAR?"charValue":type.getClassName()+"Value";super.visitMethodInsn(Opcodes.INVOKEVIRTUAL,owner,name,"()"+type.getDescriptor(),false);}
        private Object[] transcenLocals(){List<Object> result=new ArrayList<Object>();for(int i=0;i<locals.size();i++){Object value=locals.get(i);result.add(value);if(value==Opcodes.LONG||value==Opcodes.DOUBLE)i++;}return result.toArray();}
        private Object[] transcenStack(){List<Object> result=new ArrayList<Object>();for(int i=0;i<stack.size();i++){Object value=stack.get(i);result.add(value);if(value==Opcodes.LONG||value==Opcodes.DOUBLE)i++;}return result.toArray();}
        private void transcenFrame(Label label,Object[] local,Object[] operands){super.visitLabel(label);super.visitFrame(Opcodes.F_NEW,local.length,local,operands.length,operands);}
        public void visitFieldInsn(int opcode,String owner,String name,String desc){
            if(transcenConstructing&&locals!=null&&!locals.isEmpty()&&locals.get(0)==Opcodes.UNINITIALIZED_THIS){super.visitFieldInsn(opcode,owner,name,desc);return;}
            if(opcode==Opcodes.GETFIELD&&TranscenArmor.transcenStorageFieldName(name)
                    &&Type.getType(desc).getSort()==Type.OBJECT){
                super.visitInsn(Opcodes.DUP);
                super.visitFieldInsn(opcode,owner,name,desc);
                super.visitLdcInsn(name);
                super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/TranscenCells","transcenReadStore",
                        "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/String;)Ljava/lang/Object;",false);
                super.visitTypeInsn(Opcodes.CHECKCAST,Type.getType(desc).getInternalName());
                transcenChanged=true;
                return;
            }
            if(opcode==Opcodes.PUTSTATIC&&!owner.equals(transcenOwner)&&(owner.startsWith("com/example/transcenmod/")||owner.startsWith("transcen/reinforced/"))){
                super.visitLdcInsn(Type.getObjectType(transcenOwner));super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/ReinforcedLayer","transcenOwnWrite","(Ljava/lang/Class;)Z",false);Label allow=new Label(),done=new Label();super.visitJumpInsn(Opcodes.IFNE,allow);Object[] local=transcenLocals(),operands=transcenStack();super.visitInsn(Type.getType(desc).getSize()==2?Opcodes.POP2:Opcodes.POP);Object[] after=transcenStack();super.visitJumpInsn(Opcodes.GOTO,done);transcenFrame(allow,local,operands);super.visitFieldInsn(opcode,owner,name,desc);transcenFrame(done,local,after);transcenChanged=true;return;
            }
            if(opcode!=Opcodes.PUTFIELD||locals==null){super.visitFieldInsn(opcode,owner,name,desc);return;}
            Type type=Type.getType(desc);
            if(!TranscenArmor.transcenProtectedFieldName(name)){
                if(plainFinalValue&&owner.equals(transcenOwner)&&type.getSort()>=Type.BOOLEAN&&type.getSort()<=Type.DOUBLE){
                    super.visitFieldInsn(opcode,owner,name,desc);
                    return;
                }
                transcenStorageFieldWrite(owner,name,desc,type.getSize()==2);
                return;
            }
            int value=transcenBase+1;super.visitVarInsn(type.getOpcode(Opcodes.ISTORE),value);super.visitVarInsn(Opcodes.ASTORE,transcenBase);
            super.visitVarInsn(Opcodes.ALOAD,transcenBase);super.visitLdcInsn(name);super.visitVarInsn(type.getOpcode(Opcodes.ILOAD),value);transcenBox(type);super.visitLdcInsn(Type.getObjectType(transcenOwner));super.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_ARMOR,"transcenFieldFrom","(Ljava/lang/Object;Ljava/lang/String;Ljava/lang/Object;Ljava/lang/Class;)Z",false);
            Label resume=new Label(),after=new Label();super.visitJumpInsn(Opcodes.IFEQ,resume);Object[] local=transcenLocals(),operands=transcenStack();super.visitJumpInsn(Opcodes.GOTO,after);transcenFrame(resume,local,operands);super.visitVarInsn(Opcodes.ALOAD,transcenBase);super.visitVarInsn(type.getOpcode(Opcodes.ILOAD),value);super.visitFieldInsn(opcode,owner,name,desc);transcenFrame(after,local,operands);transcenChanged=true;
        }
        private void transcenStorageFieldWrite(String owner,String name,String desc,boolean wide){

            if(wide){
                super.visitInsn(Opcodes.DUP2_X1);
                super.visitInsn(Opcodes.POP2);
                super.visitInsn(Opcodes.DUP_X2);
            }else{
                super.visitInsn(Opcodes.DUP2);
                super.visitInsn(Opcodes.POP);
            }
            super.visitLdcInsn(Type.getObjectType(transcenOwner));
            super.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_ARMOR,"transcenStorageWrite","(Ljava/lang/Object;Ljava/lang/Class;)Z",false);
            Label resume=new Label(),done=new Label();
            super.visitJumpInsn(Opcodes.IFEQ,resume);
            Object[] local=transcenLocals(),operands=transcenStack();
            super.visitInsn(Opcodes.POP2);
            if(wide)super.visitInsn(Opcodes.POP);
            Object[] after=transcenStack();
            super.visitJumpInsn(Opcodes.GOTO,done);
            transcenFrame(resume,local,operands);
            super.visitFieldInsn(Opcodes.PUTFIELD,owner,name,desc);
            transcenFrame(done,local,after);
            transcenChanged=true;
        }
        public void visitMethodInsn(int opcode,String owner,String name,String desc,boolean itf){
            if((owner.equals("sun/misc/Unsafe")||owner.equals("jdk/internal/misc/Unsafe"))
                    &&!name.startsWith("<")){
                if(supportsDynamicCalls)super.visitInvokeDynamicInsn("unsafeOrigin","()V",
                        new Handle(Opcodes.H_INVOKESTATIC,"transcen/reinforced/reinforce2/UnsafeEntryPolicy","linkSite",
                                "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;",false));
                else super.visitMethodInsn(Opcodes.INVOKESTATIC,
                        "transcen/reinforced/reinforce2/UnsafeEntryPolicy",
                        "requireAuthorizedAccess","()V",false);
                transcenChanged=true;
            }
            if(transcenConstructing&&locals!=null&&!locals.isEmpty()&&locals.get(0)==Opcodes.UNINITIALIZED_THIS){super.visitMethodInsn(opcode,owner,name,desc,itf);return;}
            Type cloneResult=Type.getReturnType(desc);
            if(name.equals("clone")&&Type.getArgumentTypes(desc).length==0&&opcode!=Opcodes.INVOKESTATIC&&(cloneResult.getSort()==Type.OBJECT||cloneResult.getSort()==Type.ARRAY)&&locals!=null){super.visitInsn(Opcodes.DUP);super.visitMethodInsn(opcode,owner,name,desc,itf);super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/ReinforcedLayer","transcenClone","(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",false);super.visitTypeInsn(Opcodes.CHECKCAST,cloneResult.getInternalName());transcenChanged=true;return;}
            boolean match=TRANSCEN_CALLS.contains(name)||(owner.equals("sun/misc/Unsafe")||owner.equals("jdk/internal/misc/Unsafe"))&&(name.startsWith("put")||name.startsWith("compareAnd")||name.startsWith("getAnd"))||owner.equals("java/lang/invoke/VarHandle")&&(name.startsWith("set")||name.startsWith("compareAnd")||name.startsWith("getAnd"));
            if(!match||opcode==Opcodes.INVOKESTATIC||opcode==Opcodes.INVOKESPECIAL||locals==null){super.visitMethodInsn(opcode,owner,name,desc,itf);return;}
            Type[] args=Type.getArgumentTypes(desc);
            Type returned=Type.getReturnType(desc);
            if(supportsDynamicCalls&&returned.getSort()>=Type.BOOLEAN&&returned.getSort()<=Type.DOUBLE
                    &&(name.equals("get")||name.equals("getOrDefault"))){
                Type[] parameters=new Type[args.length+1];
                parameters[0]=Type.getObjectType(owner);
                System.arraycopy(args,0,parameters,1,args.length);
                super.visitInvokeDynamicInsn(name,Type.getMethodDescriptor(returned,parameters),TRANSCEN_COMPACT_READ);
                transcenChanged=true;
                return;
            }
            int[] slots=new int[args.length];int next=transcenBase+1;
            for(int i=0;i<args.length;i++){slots[i]=next;next+=args[i].getSize();}
            for(int i=args.length-1;i>=0;i--)super.visitVarInsn(args[i].getOpcode(Opcodes.ISTORE),slots[i]);super.visitVarInsn(Opcodes.ASTORE,transcenBase);
            Label resume=new Label(),after=new Label();Object[] local=transcenLocals(),operands=transcenStack();
            super.visitVarInsn(Opcodes.ALOAD,transcenBase);super.visitLdcInsn(name);super.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LENS,"transcenInterested","(Ljava/lang/Object;Ljava/lang/String;)Z",false);super.visitJumpInsn(Opcodes.IFEQ,resume);
            super.visitVarInsn(Opcodes.ALOAD,transcenBase);super.visitLdcInsn(name);super.visitLdcInsn(desc);super.visitLdcInsn(args.length);super.visitTypeInsn(Opcodes.ANEWARRAY,"java/lang/Object");
            for(int i=0;i<args.length;i++){super.visitInsn(Opcodes.DUP);super.visitLdcInsn(i);super.visitVarInsn(args[i].getOpcode(Opcodes.ILOAD),slots[i]);transcenBox(args[i]);super.visitInsn(Opcodes.AASTORE);}
            super.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LENS,"transcenBefore","(Ljava/lang/Object;Ljava/lang/String;Ljava/lang/String;[Ljava/lang/Object;)Z",false);
            super.visitJumpInsn(Opcodes.IFEQ,resume);
            super.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LENS,"transcenResult","()Ljava/lang/Object;",false);transcenUnbox(returned);Object[] resultStack=transcenStack();super.visitJumpInsn(Opcodes.GOTO,after);
            transcenFrame(resume,local,operands);super.visitVarInsn(Opcodes.ALOAD,transcenBase);for(int i=0;i<args.length;i++)super.visitVarInsn(args[i].getOpcode(Opcodes.ILOAD),slots[i]);super.visitMethodInsn(opcode,owner,name,desc,itf);
            if(name.equals("next")&&args.length==0&&(returned.getSort()==Type.OBJECT||returned.getSort()==Type.ARRAY)){
                super.visitVarInsn(Opcodes.ALOAD,transcenBase);super.visitInsn(Opcodes.SWAP);super.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LENS,"transcenNext","(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",false);super.visitTypeInsn(Opcodes.CHECKCAST,returned.getInternalName());
            }
            transcenFrame(after,local,resultStack);transcenChanged=true;
        }
    }
}
