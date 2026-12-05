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
            String owner,parent;int flags;
            public void visit(int v,int a,String n,String s,String p,String[] i){owner=n;parent=p;flags=a;super.visit(v,a,n,s,p,i);}
            public MethodVisitor visitMethod(final int access,final String name,final String desc,String signature,String[] exceptions){
                MethodVisitor original=super.visitMethod(access,name,desc,signature,exceptions);
                if(name.startsWith("<")||(access&(Opcodes.ACC_ABSTRACT|Opcodes.ACC_NATIVE))!=0)return original;
                if(owner.equals(TRANSCEN_LAUNCH_HANDLER)&&name.equals("computeLaunchPluginTransformerSet"))
                    original=transcenLaunchPhases(original);
                if(owner.equals(TRANSCEN_TRANSFORMER_HOLDER)&&(name.equals("transform")||name.equals("castVote")))
                    original=transcenLaunchTransformer(original);
                if(owner.equals("net/minecraft/world/level/entity/EntitySection")||owner.equals("net/minecraft/world/level/entity/EntityLookup"))
                    original=transcenIteration(original);
                final String declared=owner,ancestor=parent;final boolean parentCall=!minimal&&(access&Opcodes.ACC_STATIC)==0&&(flags&Opcodes.ACC_INTERFACE)==0&&transcenAncestor(loader,parent,owner,name,desc);
                return new MethodVisitor(Opcodes.ASM9,new TranscenFrames(original)){
                    boolean replacement;
                    public void visitInsn(int opcode){
                        if(opcode==Opcodes.ARETURN&&desc.equals("([BLjava/lang/String;)[B"))
                            mv.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LAYER,"transcenCheckImageBytes","([B)[B",false);
                        super.visitInsn(opcode);
                    }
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
                            mv.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LAYER,"transcenDenyImageBytes","([B)Z",false);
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
                        if(replacement){
                            mv.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LAYER,"transcenSuppressReplacement","()Z",false);
                        }else{
                            mv.visitLdcInsn(Type.getObjectType(declared));
                            mv.visitMethodInsn(Opcodes.INVOKESTATIC,TRANSCEN_LAYER,"transcenGlobalReturn","(Ljava/lang/Class;)Z",false);
                        }
                        mv.visitJumpInsn(Opcodes.IFEQ,resume);Type result=Type.getReturnType(desc);
                        if(parentCall){mv.visitVarInsn(Opcodes.ALOAD,0);int slot=1;for(Type arg:Type.getArgumentTypes(desc)){mv.visitVarInsn(arg.getOpcode(Opcodes.ILOAD),slot);slot+=arg.getSize();}mv.visitMethodInsn(Opcodes.INVOKESPECIAL,ancestor,name,desc,false);mv.visitInsn(result.getOpcode(Opcodes.IRETURN));}
                        else{switch(result.getSort()){case Type.VOID:mv.visitInsn(Opcodes.RETURN);break;case Type.LONG:mv.visitInsn(Opcodes.LCONST_0);mv.visitInsn(Opcodes.LRETURN);break;case Type.DOUBLE:mv.visitInsn(Opcodes.DCONST_0);mv.visitInsn(Opcodes.DRETURN);break;case Type.FLOAT:mv.visitInsn(Opcodes.FCONST_0);mv.visitInsn(Opcodes.FRETURN);break;case Type.ARRAY:mv.visitInsn(Opcodes.ACONST_NULL);mv.visitInsn(Opcodes.ARETURN);break;case Type.OBJECT:transcenObjectDefault(mv,result);mv.visitInsn(Opcodes.ARETURN);break;default:mv.visitInsn(Opcodes.ICONST_0);mv.visitInsn(Opcodes.IRETURN);}}
                        mv.visitLabel(resume);List<Object> locals=new ArrayList<Object>();if((access&Opcodes.ACC_STATIC)==0)locals.add(declared);for(Type arg:Type.getArgumentTypes(desc))switch(arg.getSort()){case Type.FLOAT:locals.add(Opcodes.FLOAT);break;case Type.DOUBLE:locals.add(Opcodes.DOUBLE);break;case Type.LONG:locals.add(Opcodes.LONG);break;case Type.OBJECT:locals.add(arg.getInternalName());break;case Type.ARRAY:locals.add(arg.getDescriptor());break;default:locals.add(Opcodes.INTEGER);}mv.visitFrame(Opcodes.F_NEW,locals.size(),locals.toArray(),0,new Object[0]);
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
    private static void transcenObjectDefault(MethodVisitor visitor,Type type){
        String method,desc;
        switch(type.getInternalName()){
            case "java/util/Set":method="emptySet";desc="Ljava/util/Set;";break;
            case "java/util/Map":method="emptyMap";desc="Ljava/util/Map;";break;
            case "java/util/List":
            case "java/util/Collection":
            case "java/lang/Iterable":method="emptyList";desc="Ljava/util/List;";break;
            case "java/util/Iterator":method="emptyIterator";desc="Ljava/util/Iterator;";break;
            case TRANSCEN_CONTINUATION:
                visitor.visitFieldInsn(Opcodes.GETSTATIC,TRANSCEN_CONTINUATION,"CONTINUE","L"+TRANSCEN_CONTINUATION+";");
                return;
            default:visitor.visitInsn(Opcodes.ACONST_NULL);return;
        }
        visitor.visitMethodInsn(Opcodes.INVOKESTATIC,"java/util/Collections",method,"()"+desc,false);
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
    private static boolean transcenAncestor(ClassLoader loader,String parent,String owner,final String name,final String desc){
        Set<String> visited=new HashSet<String>();while(parent!=null&&visited.add(parent))try{
            InputStream in=loader==null?ClassLoader.getSystemResourceAsStream(parent+".class"):loader.getResourceAsStream(parent+".class");if(in==null)return false;final int[] found={-1};final String[] next={null};
            try{new ClassReader(in).accept(new ClassVisitor(Opcodes.ASM9){public void visit(int v,int a,String n,String s,String p,String[] i){next[0]=p;}public MethodVisitor visitMethod(int a,String n,String d,String s,String[] e){if(n.equals(name)&&d.equals(desc))found[0]=a;return null;}},ClassReader.SKIP_CODE|ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);}finally{in.close();}
            if(found[0]>=0){int a=found[0];return (a&(Opcodes.ACC_STATIC|Opcodes.ACC_PRIVATE|Opcodes.ACC_ABSTRACT))==0&&(a&(Opcodes.ACC_PUBLIC|Opcodes.ACC_PROTECTED))!=0;}parent=next[0];
        }catch(IOException|RuntimeException unavailable){return false;}return false;
    }
}
