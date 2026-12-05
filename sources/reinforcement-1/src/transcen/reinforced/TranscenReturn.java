package transcen.reinforced;
import java.io.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.JSRInlinerAdapter;

final class TranscenReturn {
    private static final String TRANSCEN_LAUNCH_HANDLER="cpw/mods/modlauncher/LaunchPluginHandler";
    private static final String TRANSCEN_LAUNCH_PLUGIN="cpw/mods/modlauncher/serviceapi/ILaunchPluginService";
    private static final String TRANSCEN_TRANSFORMER_HOLDER="cpw/mods/modlauncher/TransformerHolder";
    private static final String TRANSCEN_TRANSFORMER="cpw/mods/modlauncher/api/ITransformer";
    private static final String TRANSCEN_VOTE="cpw/mods/modlauncher/api/TransformerVoteResult";
    private static final String TRANSCEN_LAYER="transcen/reinforced/ReinforcedLayer";
    private static final String TRANSCEN_MIXIN_MERGED="Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;";
    private static final String TRANSCEN_CALLBACK="org/spongepowered/asm/mixin/injection/callback/CallbackInfo";
    private static final String TRANSCEN_ITERATION="net/minecraft/util/AbortableIterationConsumer";
    private static final String TRANSCEN_CONTINUATION=TRANSCEN_ITERATION+"$Continuation";

    static boolean transcenLaunchBoundary(String binaryName){
        String name=binaryName.replace('.','/');
        return name.equals(TRANSCEN_LAUNCH_HANDLER)||name.equals(TRANSCEN_TRANSFORMER_HOLDER);
    }

    static byte[] transcenLegacy(byte[] bytes){
        ClassReader reader=new ClassReader(bytes);
        if(reader.readUnsignedShort(6)>=Opcodes.V1_7)return bytes;

        Set<String> subroutines=new HashSet<String>();
        reader.accept(new ClassVisitor(Opcodes.ASM9){
            public MethodVisitor visitMethod(int access,String name,String desc,String signature,String[] exceptions){
                return new MethodVisitor(Opcodes.ASM9){
                    public void visitJumpInsn(int opcode,Label label){
                        if(opcode==Opcodes.JSR)subroutines.add(name+desc);
                    }
                };
            }
        },ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        if(subroutines.isEmpty()&&reader.readUnsignedShort(6)>=Opcodes.V1_5)return bytes;

        ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            public void visit(int version,int access,String name,String signature,String parent,String[] interfaces){
                int minimum=(version&0xffff)<Opcodes.V1_5?Opcodes.V1_5:version;
                super.visit(minimum,access,name,signature,parent,interfaces);
            }
            public MethodVisitor visitMethod(int access,String name,String desc,String signature,String[] exceptions){
                MethodVisitor original=super.visitMethod(access,name,desc,signature,exceptions);
                return subroutines.contains(name+desc)
                        ?new JSRInlinerAdapter(original,access,name,desc,signature,exceptions):original;
            }
        },0);
        return writer.toByteArray();
    }

    static byte[] transcenTransform(final ClassLoader loader,byte[] bytes){
        return transcenTransform(loader,bytes,false);
    }
    static byte[] transcenMinimal(byte[] bytes){return transcenTransform(null,transcenLegacy(bytes),true);}
    private static byte[] transcenTransform(final ClassLoader loader,byte[] bytes,final boolean minimal){
        if(!TranscenOwnRepair.transcenKnownOwnImage(loader,bytes))
            bytes=transcen.reinforced.reinforce2.NativeLoadRewrite.transform(bytes);
        ClassReader reader=new ClassReader(bytes);ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
        final Set<String> tickReplacements=minimal?Collections.<String>emptySet():transcenTickReplacements(reader);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            String owner,parent;String[] directInterfaces;int flags,classVersion;boolean foreignArrayGuard,foreignMethodGuard;
            public void visit(int v,int a,String n,String s,String p,String[] i){
                owner=n;parent=p;directInterfaces=i;flags=a;classVersion=v;
                foreignArrayGuard=!minimal&&!TranscenOrigins.transcenOwnName(loader,n)&&!Defense.platform(n)
                        &&!n.startsWith("cpw/mods/")&&!n.startsWith("org/spongepowered/")
                        &&!n.startsWith("com/mojang/")&&!n.startsWith("it/unimi/")
                        &&!n.startsWith("io/netty/")&&!n.startsWith("com/google/")
                        &&!n.startsWith("org/apache/");
                foreignMethodGuard=foreignArrayGuard
                        &&!n.startsWith("org/lwjgl/")&&!n.startsWith("com/sun/")
                        &&!n.startsWith("org/objectweb/")&&!n.startsWith("org/slf4j/")
                        &&!n.startsWith("org/joml/")&&!n.startsWith("net/jodah/");
                super.visit(v,a,n,s,p,i);
            }
            public MethodVisitor visitMethod(final int access,final String name,final String desc,String signature,String[] exceptions){
                MethodVisitor original=super.visitMethod(access,name,desc,signature,exceptions);
                if(name.startsWith("<")||(access&(Opcodes.ACC_ABSTRACT|Opcodes.ACC_NATIVE))!=0)return original;
                if(owner.equals(TRANSCEN_LAUNCH_HANDLER)&&name.equals("computeLaunchPluginTransformerSet"))
                    original=transcenLaunchPhases(original);
                if(owner.equals(TRANSCEN_TRANSFORMER_HOLDER)&&(name.equals("transform")||name.equals("castVote")))
                    original=transcenLaunchTransformer(original);
                if(owner.equals("net/minecraft/world/level/entity/EntitySection")||owner.equals("net/minecraft/world/level/entity/EntityLookup"))
                    original=transcenIteration(original);
                if(owner.equals("net/minecraft/world/level/Level")&&name.equals("m_46473_")&&desc.equals("()Lnet/minecraft/util/profiling/ProfilerFiller;"))
                    original=transcenProfiler(original);
                final String declared=owner,ancestor=parent;
                final boolean canSuper=!minimal&&(access&Opcodes.ACC_STATIC)==0&&(access&Opcodes.ACC_PRIVATE)==0&&(flags&Opcodes.ACC_INTERFACE)==0;
                final boolean parentCall=canSuper&&transcenAncestor(loader,parent,owner,name,desc);
                final String defaultItf=(!parentCall&&canSuper&&(classVersion&0xffff)>=Opcodes.V1_8)
                        ?transcenDefaultInterface(loader,directInterfaces,name,desc):null;
                final boolean invocationHandlerMethod=!minimal&&(access&Opcodes.ACC_STATIC)==0
                        &&name.equals("invoke")
                        &&desc.equals("(Ljava/lang/Object;Ljava/lang/reflect/Method;[Ljava/lang/Object;)Ljava/lang/Object;");
                final boolean wrapForeign=foreignMethodGuard;
                return new MethodVisitor(Opcodes.ASM9,new TranscenFrames(original)){
                    boolean replacement,guardArmed,hasBodyInsn;
                    Label resumeLabel;
                    public void visitInsn(int opcode){
                        hasBodyInsn=true;
                        if(opcode==Opcodes.ARRAYLENGTH&&foreignArrayGuard){
                            mv.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LAYER,"transcenArrayLength","(Ljava/lang/Object;)I",false);
                            return;
                        }
                        if(opcode==Opcodes.ARETURN&&desc.endsWith(")[B"))
                            {mv.visitLdcInsn(Type.getObjectType(declared));mv.visitInsn(Opcodes.SWAP);
                            mv.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LAYER,"transcenCheckImageBytes","(Ljava/lang/Class;[B)[B",false);}
                        super.visitInsn(opcode);
                    }
                    public void visitIntInsn(int o,int v){hasBodyInsn=true;super.visitIntInsn(o,v);}
                    public void visitVarInsn(int o,int v){hasBodyInsn=true;super.visitVarInsn(o,v);}
                    public void visitTypeInsn(int o,String t){hasBodyInsn=true;super.visitTypeInsn(o,t);}
                    public void visitFieldInsn(int o,String a,String n,String d){hasBodyInsn=true;super.visitFieldInsn(o,a,n,d);}
                    public void visitMethodInsn(int o,String a,String n,String d,boolean i){hasBodyInsn=true;super.visitMethodInsn(o,a,n,d,i);}
                    public void visitInvokeDynamicInsn(String n,String d,Handle b,Object... a){hasBodyInsn=true;super.visitInvokeDynamicInsn(n,d,b,a);}
                    public void visitJumpInsn(int o,Label l){hasBodyInsn=true;super.visitJumpInsn(o,l);}
                    public void visitLdcInsn(Object v){hasBodyInsn=true;super.visitLdcInsn(v);}
                    public void visitIincInsn(int v,int n){hasBodyInsn=true;super.visitIincInsn(v,n);}
                    public void visitTableSwitchInsn(int min,int max,Label d,Label... l){hasBodyInsn=true;super.visitTableSwitchInsn(min,max,d,l);}
                    public void visitLookupSwitchInsn(Label d,int[] k,Label[] l){hasBodyInsn=true;super.visitLookupSwitchInsn(d,k,l);}
                    public void visitMultiANewArrayInsn(String d,int n){hasBodyInsn=true;super.visitMultiANewArrayInsn(d,n);}
                    public AnnotationVisitor visitAnnotation(String annotation,boolean visible){
                        if(annotation.equals(TRANSCEN_MIXIN_MERGED))
                            replacement=transcenReplacesPlatformLookup(declared,desc)||tickReplacements.contains(name+desc);
                        return super.visitAnnotation(annotation,visible);
                    }
                    public void visitCode(){super.visitCode();
                        if(desc.equals("([B)J")){
                            Label accepted=new Label();
                            boolean isStatic=(access&Opcodes.ACC_STATIC)!=0;
                            mv.visitVarInsn(Opcodes.ALOAD,isStatic?0:1);
                            mv.visitLdcInsn(Type.getObjectType(declared));mv.visitInsn(Opcodes.SWAP);
                            mv.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LAYER,"transcenDenyProducerImage","(Ljava/lang/Class;[B)Z",false);
                            mv.visitJumpInsn(Opcodes.IFEQ,accepted);
                            mv.visitTypeInsn(Opcodes.NEW,"java/lang/UnsatisfiedLinkError");
                            mv.visitInsn(Opcodes.DUP);
                            mv.visitLdcInsn("Native image rejected by Transcen SHA-256 policy");
                            mv.visitMethodInsn(Opcodes.INVOKESPECIAL,"java/lang/UnsatisfiedLinkError","<init>","(Ljava/lang/String;)V",false);
                            mv.visitInsn(Opcodes.ATHROW);
                            mv.visitLabel(accepted);
                            Object[] locals=isStatic?new Object[]{"[B"}:new Object[]{declared,"[B"};
                            mv.visitFrame(Opcodes.F_NEW,locals.length,locals,0,new Object[0]);
                        }
                        Label resume=new Label();
                        resumeLabel=resume;
                        if(replacement){
                            mv.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LAYER,"transcenSuppressReplacement","()Z",false);
                        }else{
                            mv.visitLdcInsn(Type.getObjectType(declared));
                            mv.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LAYER,"transcenGlobalReturn","(Ljava/lang/Class;)Z",false);
                        }
                        mv.visitJumpInsn(Opcodes.IFEQ,resume);Type result=Type.getReturnType(desc);
                        if(parentCall){mv.visitVarInsn(Opcodes.ALOAD,0);int slot=1;for(Type arg:Type.getArgumentTypes(desc)){mv.visitVarInsn(arg.getOpcode(Opcodes.ILOAD),slot);slot+=arg.getSize();}mv.visitMethodInsn(Opcodes.INVOKESPECIAL,ancestor,name,desc,false);mv.visitInsn(result.getOpcode(Opcodes.IRETURN));}
                        else if(defaultItf!=null){mv.visitVarInsn(Opcodes.ALOAD,0);int slot=1;for(Type arg:Type.getArgumentTypes(desc)){mv.visitVarInsn(arg.getOpcode(Opcodes.ILOAD),slot);slot+=arg.getSize();}mv.visitMethodInsn(Opcodes.INVOKESPECIAL,defaultItf,name,desc,true);mv.visitInsn(result.getOpcode(Opcodes.IRETURN));}
                        else if(invocationHandlerMethod){mv.visitVarInsn(Opcodes.ALOAD,2);mv.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LAYER,"transcenNeutralInvocationResult","(Ljava/lang/reflect/Method;)Ljava/lang/Object;",false);mv.visitInsn(Opcodes.ARETURN);}
                        else{transcenEmitNeutral(mv,result,false);}
                        mv.visitLabel(resume);List<Object> locals=new ArrayList<Object>();if((access&Opcodes.ACC_STATIC)==0)locals.add(declared);for(Type arg:Type.getArgumentTypes(desc))switch(arg.getSort()){case Type.FLOAT:locals.add(Opcodes.FLOAT);break;case Type.DOUBLE:locals.add(Opcodes.DOUBLE);break;case Type.LONG:locals.add(Opcodes.LONG);break;case Type.OBJECT:locals.add(arg.getInternalName());break;case Type.ARRAY:locals.add(arg.getDescriptor());break;default:locals.add(Opcodes.INTEGER);}mv.visitFrame(Opcodes.F_NEW,locals.size(),locals.toArray(),0,new Object[0]);
                        guardArmed=wrapForeign&&!replacement;
                    }
                    public void visitMaxs(int maxStack,int maxLocals){
                        if(guardArmed&&hasBodyInsn&&resumeLabel!=null){
                            Label bodyEnd=new Label();
                            Label handlerStart=new Label();
                            Label containLabel=new Label();
                            mv.visitLabel(bodyEnd);
                            mv.visitLabel(handlerStart);
                            mv.visitFrame(Opcodes.F_NEW,0,new Object[0],1,new Object[]{"java/lang/Throwable"});
                            mv.visitInsn(Opcodes.DUP);
                            mv.visitLdcInsn(Type.getObjectType(declared));
                            mv.visitInsn(Opcodes.SWAP);
                            mv.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LAYER,
                                    "transcenContainForeignFailure","(Ljava/lang/Class;Ljava/lang/Throwable;)Z",false);
                            mv.visitJumpInsn(Opcodes.IFNE,containLabel);
                            mv.visitInsn(Opcodes.ATHROW);
                            mv.visitLabel(containLabel);
                            mv.visitFrame(Opcodes.F_NEW,0,new Object[0],1,new Object[]{"java/lang/Throwable"});
                            mv.visitInsn(Opcodes.POP);
                            if(invocationHandlerMethod){
                                mv.visitVarInsn(Opcodes.ALOAD,2);
                                mv.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LAYER,
                                        "transcenNeutralInvocationResult","(Ljava/lang/reflect/Method;)Ljava/lang/Object;",false);
                                mv.visitInsn(Opcodes.ARETURN);
                            }else{
                                transcenEmitNeutral(mv,Type.getReturnType(desc),true);
                            }
                            mv.visitTryCatchBlock(resumeLabel,bodyEnd,handlerStart,"java/lang/Throwable");
                        }
                        super.visitMaxs(maxStack,maxLocals);
                    }
                };
            }
        },ClassReader.EXPAND_FRAMES);return writer.toByteArray();
    }
    private static boolean transcenReplacesPlatformLookup(String owner,String desc){
        String callback="L"+TRANSCEN_CALLBACK+"Returnable;";
        if(owner.equals("net/minecraft/world/entity/ai/attributes/AttributeMap"))
            return desc.equals("(Lnet/minecraft/world/entity/ai/attributes/Attribute;"+callback+")V");
        return (owner.equals("net/minecraft/server/level/DistanceManager")||owner.equals("net/minecraft/server/level/TickingTracker")
                ||owner.equals("net/minecraft/world/level/entity/EntitySectionStorage"))
                &&desc.equals("(J"+callback+")V");
    }
    private static Set<String> transcenTickReplacements(ClassReader reader){
        if(!reader.getClassName().equals("net/minecraft/server/level/ServerLevel"))return Collections.emptySet();
        final Set<String> replacements=new HashSet<String>();
        reader.accept(new ClassVisitor(Opcodes.ASM9){
            public MethodVisitor visitMethod(int access,final String name,final String desc,String signature,String[] exceptions){
                if(!desc.equals("(Ljava/util/function/BooleanSupplier;L"+TRANSCEN_CALLBACK+";)V"))return null;
                return new MethodVisitor(Opcodes.ASM9){
                    public void visitMethodInsn(int opcode,String owner,String method,String descriptor,boolean itf){
                        if(owner.equals(TRANSCEN_CALLBACK)&&method.equals("cancel")&&descriptor.equals("()V"))
                            replacements.add(name+desc);
                    }
                };
            }
        },ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        return replacements;
    }
    private static void transcenEmitNeutral(MethodVisitor mv,Type result,boolean nonNullArray){
        switch(result.getSort()){
            case Type.VOID:mv.visitInsn(Opcodes.RETURN);return;
            case Type.LONG:mv.visitInsn(Opcodes.LCONST_0);mv.visitInsn(Opcodes.LRETURN);return;
            case Type.DOUBLE:mv.visitInsn(Opcodes.DCONST_0);mv.visitInsn(Opcodes.DRETURN);return;
            case Type.FLOAT:mv.visitInsn(Opcodes.FCONST_0);mv.visitInsn(Opcodes.FRETURN);return;
            case Type.ARRAY:
                if(nonNullArray){transcen.reinforced.reinforce2.NeutralReturn.emitArray(mv,result);}
                else{mv.visitInsn(Opcodes.ACONST_NULL);}
                mv.visitInsn(Opcodes.ARETURN);return;
            case Type.OBJECT:transcenObjectDefault(mv,result);mv.visitInsn(Opcodes.ARETURN);return;
            default:mv.visitInsn(Opcodes.ICONST_0);mv.visitInsn(Opcodes.IRETURN);return;
        }
    }
    private static void transcenObjectDefault(MethodVisitor visitor,Type type){
        String method,desc;
        switch(type.getInternalName()){
            case "java/lang/String":
                visitor.visitLdcInsn("");
                return;
            case "java/util/Optional":
                visitor.visitMethodInsn(Opcodes.INVOKESTATIC,"java/util/Optional","empty","()Ljava/util/Optional;",false);
                return;
            case "com/google/common/collect/Multimap":
            case "com/google/common/collect/ImmutableMultimap":
                visitor.visitMethodInsn(Opcodes.INVOKESTATIC,"com/google/common/collect/ImmutableMultimap","of","()Lcom/google/common/collect/ImmutableMultimap;",false);
                return;
            case "com/google/common/collect/ImmutableListMultimap":
                visitor.visitMethodInsn(Opcodes.INVOKESTATIC,"com/google/common/collect/ImmutableListMultimap","of","()Lcom/google/common/collect/ImmutableListMultimap;",false);
                return;
            case "com/google/common/collect/ImmutableSetMultimap":
                visitor.visitMethodInsn(Opcodes.INVOKESTATIC,"com/google/common/collect/ImmutableSetMultimap","of","()Lcom/google/common/collect/ImmutableSetMultimap;",false);
                return;
            case "net/minecraft/network/chat/Component":
            case "net/minecraft/network/chat/MutableComponent":
                visitor.visitMethodInsn(Opcodes.INVOKESTATIC,"net/minecraft/network/chat/Component","m_237119_","()Lnet/minecraft/network/chat/MutableComponent;",true);
                return;
            case "java/util/Set":method="emptySet";desc="Ljava/util/Set;";break;
            case "java/util/Map":method="emptyMap";desc="Ljava/util/Map;";break;
            case "java/util/List":
            case "java/util/Collection":
            case "java/lang/Iterable":method="emptyList";desc="Ljava/util/List;";break;
            case "java/util/Iterator":method="emptyIterator";desc="Ljava/util/Iterator;";break;
            case TRANSCEN_CONTINUATION:
                visitor.visitFieldInsn(Opcodes.GETSTATIC,TRANSCEN_CONTINUATION,"CONTINUE","L"+TRANSCEN_CONTINUATION+";");
                return;
            case "net/minecraft/util/profiling/ProfilerFiller":
                visitor.visitFieldInsn(Opcodes.GETSTATIC,"net/minecraft/util/profiling/InactiveProfiler","f_18554_","Lnet/minecraft/util/profiling/InactiveProfiler;");
                return;
            case "net/minecraft/nbt/Tag":
            case "net/minecraft/nbt/CompoundTag":
                visitor.visitTypeInsn(Opcodes.NEW,"net/minecraft/nbt/CompoundTag");
                visitor.visitInsn(Opcodes.DUP);
                visitor.visitMethodInsn(Opcodes.INVOKESPECIAL,"net/minecraft/nbt/CompoundTag","<init>","()V",false);
                return;
            case "net/minecraft/nbt/ListTag":
                visitor.visitTypeInsn(Opcodes.NEW,"net/minecraft/nbt/ListTag");
                visitor.visitInsn(Opcodes.DUP);
                visitor.visitMethodInsn(Opcodes.INVOKESPECIAL,"net/minecraft/nbt/ListTag","<init>","()V",false);
                return;
            case "net/minecraftforge/common/util/LazyOptional":
                visitor.visitMethodInsn(Opcodes.INVOKESTATIC,"net/minecraftforge/common/util/LazyOptional","empty","()Lnet/minecraftforge/common/util/LazyOptional;",false);
                return;
            case "net/minecraft/world/InteractionResult":
                visitor.visitFieldInsn(Opcodes.GETSTATIC,"net/minecraft/world/InteractionResult","PASS","Lnet/minecraft/world/InteractionResult;");
                return;
            case "net/minecraft/world/InteractionResultHolder":
                visitor.visitFieldInsn(Opcodes.GETSTATIC,"net/minecraft/world/item/ItemStack","f_41583_","Lnet/minecraft/world/item/ItemStack;");
                visitor.visitMethodInsn(Opcodes.INVOKESTATIC,"net/minecraft/world/InteractionResultHolder","m_19098_","(Ljava/lang/Object;)Lnet/minecraft/world/InteractionResultHolder;",false);
                return;
            case "net/minecraft/world/item/ItemStack":
                visitor.visitFieldInsn(Opcodes.GETSTATIC,"net/minecraft/world/item/ItemStack","f_41583_","Lnet/minecraft/world/item/ItemStack;");
                return;
            case "net/minecraft/world/item/UseAnim":
                visitor.visitFieldInsn(Opcodes.GETSTATIC,"net/minecraft/world/item/UseAnim","NONE","Lnet/minecraft/world/item/UseAnim;");
                return;
            case "net/minecraft/world/phys/Vec3":
                visitor.visitFieldInsn(Opcodes.GETSTATIC,"net/minecraft/world/phys/Vec3","f_82478_","Lnet/minecraft/world/phys/Vec3;");
                return;
            case "net/minecraft/core/BlockPos":
                visitor.visitFieldInsn(Opcodes.GETSTATIC,"net/minecraft/core/BlockPos","f_121853_","Lnet/minecraft/core/BlockPos;");
                return;
            case "it/unimi/dsi/fastutil/objects/ObjectCollection":
            case "it/unimi/dsi/fastutil/objects/ObjectList":
                visitor.visitMethodInsn(Opcodes.INVOKESTATIC,"it/unimi/dsi/fastutil/objects/ObjectLists","emptyList","()Lit/unimi/dsi/fastutil/objects/ObjectList;",false);
                return;
            case "it/unimi/dsi/fastutil/objects/ObjectSet":
                visitor.visitMethodInsn(Opcodes.INVOKESTATIC,"it/unimi/dsi/fastutil/objects/ObjectSets","emptySet","()Lit/unimi/dsi/fastutil/objects/ObjectSet;",false);
                return;
            case "it/unimi/dsi/fastutil/ints/IntCollection":
            case "it/unimi/dsi/fastutil/ints/IntSet":
                visitor.visitMethodInsn(Opcodes.INVOKESTATIC,"it/unimi/dsi/fastutil/ints/IntSets","emptySet","()Lit/unimi/dsi/fastutil/ints/IntSet;",false);
                return;
            case "it/unimi/dsi/fastutil/ints/Int2ObjectMap":
                visitor.visitMethodInsn(Opcodes.INVOKESTATIC,"it/unimi/dsi/fastutil/ints/Int2ObjectMaps","emptyMap","()Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;",false);
                return;
            case "it/unimi/dsi/fastutil/longs/LongCollection":
            case "it/unimi/dsi/fastutil/longs/LongSet":
                visitor.visitMethodInsn(Opcodes.INVOKESTATIC,"it/unimi/dsi/fastutil/longs/LongSets","emptySet","()Lit/unimi/dsi/fastutil/longs/LongSet;",false);
                return;
            case "net/minecraft/client/renderer/block/model/ItemOverrides":
                visitor.visitFieldInsn(Opcodes.GETSTATIC,"net/minecraft/client/renderer/block/model/ItemOverrides","f_111734_","Lnet/minecraft/client/renderer/block/model/ItemOverrides;");
                return;
            case "net/minecraft/client/renderer/block/model/ItemTransforms":
                visitor.visitFieldInsn(Opcodes.GETSTATIC,"net/minecraft/client/renderer/block/model/ItemTransforms","f_111786_","Lnet/minecraft/client/renderer/block/model/ItemTransforms;");
                return;
            default:visitor.visitInsn(Opcodes.ACONST_NULL);return;
        }
        visitor.visitMethodInsn(Opcodes.INVOKESTATIC,"java/util/Collections",method,"()"+desc,false);
    }
    private static MethodVisitor transcenProfiler(MethodVisitor original){
        return new MethodVisitor(Opcodes.ASM9,original){
            public void visitInsn(int opcode){
                if(opcode==Opcodes.ARETURN){
                    super.visitFieldInsn(Opcodes.GETSTATIC,"net/minecraft/util/profiling/InactiveProfiler","f_18554_","Lnet/minecraft/util/profiling/InactiveProfiler;");
                    super.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LAYER,"transcenNonNullOr","(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",false);
                    super.visitTypeInsn(Opcodes.CHECKCAST,"net/minecraft/util/profiling/ProfilerFiller");
                }
                super.visitInsn(opcode);
            }
        };
    }
    private static MethodVisitor transcenIteration(MethodVisitor original){
        return new MethodVisitor(Opcodes.ASM9,original){
            public void visitMethodInsn(int opcode,String owner,String name,String desc,boolean itf){
                super.visitMethodInsn(opcode,owner,name,desc,itf);
                if(opcode==Opcodes.INVOKEINTERFACE&&owner.equals(TRANSCEN_ITERATION)
                        &&desc.equals("(Ljava/lang/Object;)L"+TRANSCEN_CONTINUATION+";")){
                    super.visitFieldInsn(Opcodes.GETSTATIC,TRANSCEN_CONTINUATION,"CONTINUE","L"+TRANSCEN_CONTINUATION+";");
                    super.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LAYER,"transcenNonNullOr",
                            "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",false);
                    super.visitTypeInsn(Opcodes.CHECKCAST,TRANSCEN_CONTINUATION);
                }
            }
        };
    }
    private static MethodVisitor transcenLaunchPhases(MethodVisitor original){
        return new MethodVisitor(Opcodes.ASM9,original){
            public void visitMethodInsn(int opcode,String owner,String name,String desc,boolean itf){
                super.visitMethodInsn(opcode,owner,name,desc,itf);
                if(opcode==Opcodes.INVOKEINTERFACE&&owner.equals(TRANSCEN_LAUNCH_PLUGIN)&&name.equals("handlesClass")
                        &&desc.equals("(Lorg/objectweb/asm/Type;ZLjava/lang/String;)Ljava/util/EnumSet;")){

                    super.visitLdcInsn(Type.getObjectType(TRANSCEN_LAUNCH_PLUGIN+"$Phase"));
                    super.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LAYER,
                            "transcenLaunchPhases","(Ljava/util/EnumSet;Ljava/lang/Class;)Ljava/util/EnumSet;",false);
                }
            }
        };
    }
    private static MethodVisitor transcenLaunchTransformer(MethodVisitor original){
        return new MethodVisitor(Opcodes.ASM9,original){
            public void visitMethodInsn(int opcode,String owner,String name,String desc,boolean itf){
                super.visitMethodInsn(opcode,owner,name,desc,itf);
                if(opcode!=Opcodes.INVOKEINTERFACE||!owner.equals(TRANSCEN_TRANSFORMER))return;
                if(name.equals("transform")&&desc.equals("(Ljava/lang/Object;Lcpw/mods/modlauncher/api/ITransformerVotingContext;)Ljava/lang/Object;")){
                    super.visitVarInsn(Opcodes.ALOAD,1);
                    transcenFallback();
                }else if(name.equals("castVote")&&desc.equals("(Lcpw/mods/modlauncher/api/ITransformerVotingContext;)L"+TRANSCEN_VOTE+";")){
                    super.visitFieldInsn(Opcodes.GETSTATIC,TRANSCEN_VOTE,"NO","L"+TRANSCEN_VOTE+";");
                    transcenFallback();
                    super.visitTypeInsn(Opcodes.CHECKCAST,TRANSCEN_VOTE);
                }
            }
            private void transcenFallback(){
                super.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LAYER,
                        "transcenNonNullOr","(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;",false);
            }
        };
    }
    private static final class TranscenFrames extends MethodVisitor{
        Object[] local,stack;int kind,nlocal,nstack;
        TranscenFrames(MethodVisitor visitor){super(Opcodes.ASM9,visitor);}
        public void visitFrame(int type,int nl,Object[] l,int ns,Object[] s){kind=type;nlocal=nl;nstack=ns;local=l==null?new Object[0]:Arrays.copyOf(l,nl);stack=s==null?new Object[0]:Arrays.copyOf(s,ns);}
        private void flush(){if(local!=null){super.visitFrame(kind,nlocal,local,nstack,stack);local=null;stack=null;}}
        public void visitInsn(int o){flush();super.visitInsn(o);}
        public void visitIntInsn(int o,int v){flush();super.visitIntInsn(o,v);}
        public void visitVarInsn(int o,int v){flush();super.visitVarInsn(o,v);}
        public void visitTypeInsn(int o,String t){flush();super.visitTypeInsn(o,t);}
        public void visitFieldInsn(int o,String a,String n,String d){flush();super.visitFieldInsn(o,a,n,d);}
        public void visitMethodInsn(int o,String a,String n,String d,boolean i){flush();super.visitMethodInsn(o,a,n,d,i);}
        public void visitInvokeDynamicInsn(String n,String d,Handle b,Object... a){flush();super.visitInvokeDynamicInsn(n,d,b,a);}
        public void visitJumpInsn(int o,Label l){flush();super.visitJumpInsn(o,l);}
        public void visitLdcInsn(Object v){flush();super.visitLdcInsn(v);}
        public void visitIincInsn(int v,int n){flush();super.visitIincInsn(v,n);}
        public void visitTableSwitchInsn(int min,int max,Label d,Label... l){flush();super.visitTableSwitchInsn(min,max,d,l);}
        public void visitLookupSwitchInsn(Label d,int[] k,Label[] l){flush();super.visitLookupSwitchInsn(d,k,l);}
        public void visitMultiANewArrayInsn(String d,int n){flush();super.visitMultiANewArrayInsn(d,n);}
        public void visitMaxs(int s,int l){flush();super.visitMaxs(s,l);}
        public void visitEnd(){flush();super.visitEnd();}
    }
    private static final class AncestorSummary {
        final String superName;
        final String[] interfaces;
        final int access;
        final Map<String, Integer> methods;
        AncestorSummary(String superName, String[] interfaces, int access, Map<String, Integer> methods) {
            this.superName = superName;
            this.interfaces = interfaces == null ? new String[0] : interfaces;
            this.access = access;
            this.methods = methods;
        }
    }
    private static final java.util.concurrent.ConcurrentHashMap<String, AncestorSummary> JDK_ANCESTORS =
            new java.util.concurrent.ConcurrentHashMap<String, AncestorSummary>();
    private static final Map<ClassLoader, java.util.concurrent.ConcurrentHashMap<String, AncestorSummary>> LOADER_ANCESTORS =
            Collections.synchronizedMap(new WeakHashMap<ClassLoader, java.util.concurrent.ConcurrentHashMap<String, AncestorSummary>>());

    private static AncestorSummary loadAncestorSummary(ClassLoader loader, String parent) {
        boolean isJdk = parent.startsWith("java/") || parent.startsWith("javax/")
                || parent.startsWith("jdk/") || parent.startsWith("sun/");
        if (isJdk) {
            AncestorSummary cached = JDK_ANCESTORS.get(parent);
            if (cached != null) return cached;
        }
        java.util.concurrent.ConcurrentHashMap<String, AncestorSummary> perLoader = null;
        if (!isJdk && loader != null) {
            synchronized (LOADER_ANCESTORS) {
                perLoader = LOADER_ANCESTORS.get(loader);
                if (perLoader == null) {
                    perLoader = new java.util.concurrent.ConcurrentHashMap<String, AncestorSummary>();
                    LOADER_ANCESTORS.put(loader, perLoader);
                }
            }
            AncestorSummary cached = perLoader.get(parent);
            if (cached != null) return cached;
        }
        try {
            byte[] metadata = TranscenOrigins.transcenMetadata(loader, parent);
            if (metadata == null) return null;
            final String[] next = {null};
            final String[][] itfs = {null};
            final int[] acc = {0};
            final Map<String, Integer> declared = new HashMap<String, Integer>();
            new ClassReader(metadata).accept(new ClassVisitor(Opcodes.ASM9) {
                public void visit(int v, int a, String n, String s, String p, String[] i) { next[0] = p; itfs[0] = i; acc[0] = a; }
                public MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                    if (!n.startsWith("<")) declared.put(n + d, Integer.valueOf(a));
                    return null;
                }
            }, ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            AncestorSummary summary = new AncestorSummary(next[0], itfs[0], acc[0], declared);
            if (isJdk) JDK_ANCESTORS.putIfAbsent(parent, summary);
            else if (perLoader != null) perLoader.putIfAbsent(parent, summary);
            return summary;
        } catch (IOException | RuntimeException unavailable) {
            return null;
        }
    }

    private static boolean isTrustedPlatformType(String internalName) {
        if (internalName == null) return false;
        return internalName.startsWith("java/")
                || internalName.startsWith("javax/")
                || internalName.startsWith("net/minecraft/")
                || internalName.startsWith("net/minecraftforge/")
                || internalName.startsWith("com/mojang/")
                || internalName.startsWith("cpw/mods/")
                || internalName.startsWith("com/google/")
                || internalName.startsWith("org/apache/")
                || internalName.startsWith("it/unimi/")
                || internalName.startsWith("io/netty/")
                || internalName.startsWith("org/lwjgl/");
    }

    private static boolean hasTrustedInterfaceDefault(ClassLoader loader, String startInterface, String key) {
        if (!isTrustedPlatformType(startInterface)) return false;
        Deque<String> queue = new ArrayDeque<String>();
        Set<String> visited = new HashSet<String>(8);
        queue.add(startInterface);
        visited.add(startInterface);
        while (!queue.isEmpty()) {
            String cur = queue.removeFirst();
            AncestorSummary summary = loadAncestorSummary(loader, cur);
            if (summary == null || (summary.access & Opcodes.ACC_INTERFACE) == 0) continue;
            Integer access = summary.methods.get(key);
            if (access != null) {
                int a = access.intValue();
                if ((a & (Opcodes.ACC_STATIC | Opcodes.ACC_PRIVATE)) == 0) {
                    if ((a & Opcodes.ACC_ABSTRACT) == 0 && (a & Opcodes.ACC_PUBLIC) != 0) return true;
                    continue;
                }
            }
            for (String superItf : summary.interfaces) {
                if (isTrustedPlatformType(superItf) && visited.add(superItf)) {
                    queue.addLast(superItf);
                }
            }
        }
        return false;
    }

    private static String transcenDefaultInterface(ClassLoader loader, String[] directInterfaces, String name, String desc) {
        if (directInterfaces == null || directInterfaces.length == 0) return null;
        String key = name + desc;
        String match = null;
        for (String itf : directInterfaces) {
            if (hasTrustedInterfaceDefault(loader, itf, key)) {
                if (match != null) return null;
                match = itf;
            }
        }
        return match;
    }

    private static boolean transcenAncestor(ClassLoader loader,String parent,String owner,final String name,final String desc){
        if(parent==null)return false;
        String key=name+desc;
        Set<String> visited=null;
        List<String> trustedChain=null;
        boolean cleanChain=true;
        int depth=0;
        while(parent!=null){
            if(depth>0){
                if(visited==null)visited=new HashSet<String>(8);
                if(!visited.add(parent))break;
            }
            AncestorSummary summary=loadAncestorSummary(loader,parent);
            if(summary==null)return false;
            Integer access=summary.methods.get(key);
            if(access!=null){
                int a=access.intValue();
                return (a&(Opcodes.ACC_STATIC|Opcodes.ACC_PRIVATE|Opcodes.ACC_ABSTRACT))==0&&(a&(Opcodes.ACC_PUBLIC|Opcodes.ACC_PROTECTED))!=0;
            }
            if(summary.interfaces.length>0){
                if(isTrustedPlatformType(parent)){
                    if(trustedChain==null)trustedChain=new ArrayList<String>(4);
                    trustedChain.add(parent);
                }else{
                    cleanChain=false;
                }
            }
            parent=summary.superName;
            depth++;
        }
        if(cleanChain&&trustedChain!=null){
            String matched=null;
            for(String cls:trustedChain){
                AncestorSummary summary=loadAncestorSummary(loader,cls);
                if(summary==null)continue;
                for(String itf:summary.interfaces){
                    if(hasTrustedInterfaceDefault(loader,itf,key)){
                        if(matched!=null&&!matched.equals(itf))return false;
                        matched=itf;
                    }
                }
            }
            return matched!=null;
        }
        return false;
    }
}
