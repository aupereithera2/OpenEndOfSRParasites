import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;
import org.objectweb.asm.tree.*;

public final class TranscenPackage {
    private static final String VERSION=System.getProperty("transcen.release.version","3.3final");
    private static final String RELEASE_NAME="v"+VERSION;

    private static void updateVersion(Map<String,byte[]> outer,Map<String,byte[]> inner){
        String manifest="META-INF/MANIFEST.MF";
        replaceMetadata(outer,manifest,"Implementation-Version: 114514.3",
                "Implementation-Version: "+VERSION+"\r\nAutomatic-Module-Name: transcenzombie.bootstrap.p144308");
        replaceMetadata(inner,manifest,"Implementation-Version: 114514.3","Implementation-Version: "+VERSION);
        replaceMetadata(inner,"META-INF/mods.toml","version=\"114514.3\"","version=\""+VERSION+"\"");
        replaceMetadata(inner,"META-INF/mods.toml","displayName=\"Transcen v114514\"","displayName=\"Transcen "+RELEASE_NAME+"\"");
    }

    private static void replaceMetadata(Map<String,byte[]> entries,String name,String previous,String next){
        String content=new String(entries.get(name),StandardCharsets.UTF_8);
        if(!content.contains(previous))throw new IllegalStateException("Unexpected version metadata in "+name);
        entries.put(name,content.replace(previous,next).getBytes(StandardCharsets.UTF_8));
    }
    static Map<String,byte[]> read(byte[] bytes)throws IOException{
        Map<String,byte[]> result=new LinkedHashMap<String,byte[]>();ZipInputStream in=new ZipInputStream(new ByteArrayInputStream(bytes));
        try{for(ZipEntry entry;(entry=in.getNextEntry())!=null;)result.put(entry.getName(),all(in));}finally{in.close();}return result;
    }
    static byte[] all(InputStream in)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int count;while((count=in.read(buffer))!=-1)out.write(buffer,0,count);return out.toByteArray();}
    static byte[] zip(Map<String,byte[]> entries)throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();ZipOutputStream out=new ZipOutputStream(bytes);
        try{
            byte[] manifest=entries.get("META-INF/MANIFEST.MF");
            if(manifest!=null){
                ZipEntry mf=new ZipEntry("META-INF/MANIFEST.MF");mf.setTime(0);out.putNextEntry(mf);out.write(manifest);out.closeEntry();
            }
            for(Map.Entry<String,byte[]> item:entries.entrySet()){
                if(manifest!=null&&"META-INF/MANIFEST.MF".equals(item.getKey()))continue;
                ZipEntry entry=new ZipEntry(item.getKey());entry.setTime(0);out.putNextEntry(entry);out.write(item.getValue());out.closeEntry();
            }
        }finally{out.close();}return bytes.toByteArray();
    }
    static byte[] shade(byte[] bytes){ClassReader reader=new ClassReader(bytes);ClassWriter writer=new ClassWriter(0);reader.accept(new ClassRemapper(writer,new Remapper(){public String map(String name){return name.startsWith("org/objectweb/asm/")?"transcen/reinforced/asm/"+name.substring(18):name;}}),0);return writer.toByteArray();}
    private static byte[] addOffscreenRender(byte[] bytes){
        String events="com/example/transcenmod/client/ClientEvents";
        String matrix="Lorg/joml/Matrix4f;";
        String zombie="Lcom/example/transcenmod/entity/TranscenZombie;";
        ClassReader reader=new ClassReader(bytes);
        ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
        boolean[] added={false,false,false};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int access,String name,String desc,String signature,String[] exceptions){
                MethodVisitor method=super.visitMethod(access,name,desc,signature,exceptions);
                if(!"renderOverlayBeforeSwap".equals(name)||!"()V".equals(desc))return method;
                return new MethodVisitor(Opcodes.ASM9,method){
                    private boolean refreshMesh=true;
                    @Override public void visitMethodInsn(int opcode,String owner,String name,String descriptor,boolean itf){
                        if(refreshMesh&&owner.equals("com/example/transcenmod/client/OverlayMeshCache")&&name.equals("hasMesh")){
                            refreshMesh=false;
                            added[1]=true;
                            super.visitInsn(Opcodes.ICONST_0);
                        }else if(owner.equals("com/mojang/blaze3d/vertex/PoseStack")&&name.equals("m_85837_")&&descriptor.equals("(DDD)V")){
                            added[2]=true;
                            super.visitVarInsn(Opcodes.ALOAD,1);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"com/example/transcenmod/client/TranscenBodyFrame",
                                    "place","(Lcom/mojang/blaze3d/vertex/PoseStack;DDD"+zombie+")V",false);
                        }else if(owner.equals("net/minecraft/client/Minecraft")&&name.equals("m_91296_")&&descriptor.equals("()F")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"com/example/transcenmod/client/TranscenBodyFrame",
                                    "partialTick","(Lnet/minecraft/client/Minecraft;)F",false);
                        }else if(owner.equals("com/example/transcenmod/entity/TranscenZombie")&&name.equals("m_146908_")&&descriptor.equals("()F")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"com/example/transcenmod/client/TranscenBodyFrame",
                                    "yaw","("+zombie+")F",false);
                        }else super.visitMethodInsn(opcode,owner,name,descriptor,itf);
                    }
                    @Override public void visitInsn(int opcode){
                        if(opcode==Opcodes.RETURN){
                            super.visitFieldInsn(Opcodes.GETSTATIC,events,"overlayFrame","Z");
                            super.visitFieldInsn(Opcodes.GETSTATIC,events,"overlayLatched","Z");
                            super.visitFieldInsn(Opcodes.GETSTATIC,events,"overlayProjection",matrix);
                            super.visitFieldInsn(Opcodes.GETSTATIC,events,"overlayPose",matrix);
                            super.visitFieldInsn(Opcodes.GETSTATIC,events,"cachedClientZombie",zombie);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"com/example/transcenmod/client/TranscenOffscreenOverlay",
                                    "frame","(ZZ"+matrix+matrix+zombie+")V",false);
                            added[0]=true;
                        }
                        super.visitInsn(opcode);
                    }
                };
            }
        },0);
        if(!added[0]||!added[1]||!added[2])throw new IllegalStateException("Body overlay render paths were not found");
        return writer.toByteArray();
    }

    private static byte[] alignWorldFrame(byte[] bytes){
        ClassReader reader=new ClassReader(bytes);
        ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
        boolean[] added={false};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int access,String name,String desc,String signature,String[] exceptions){
                MethodVisitor method=super.visitMethod(access,name,desc,signature,exceptions);
                if(!name.equals("transcenmod$captureOverlayFrame"))return method;
                return new MethodVisitor(Opcodes.ASM9,method){
                    @Override public void visitCode(){
                        super.visitCode();
                        super.visitVarInsn(Opcodes.ALOAD,1);
                        super.visitVarInsn(Opcodes.FLOAD,2);
                        super.visitVarInsn(Opcodes.ALOAD,6);
                        super.visitMethodInsn(Opcodes.INVOKESTATIC,"com/example/transcenmod/client/TranscenBodyFrame",
                                "capture","(Lcom/mojang/blaze3d/vertex/PoseStack;FLnet/minecraft/client/Camera;)V",false);
                        added[0]=true;
                    }
                };
            }
        },0);
        if(!added[0])throw new IllegalStateException("World render camera capture was not found");
        return writer.toByteArray();
    }

    private static byte[] refreshOverlayMesh(byte[] bytes){
        String cache="com/example/transcenmod/client/OverlayMeshCache";
        String frame="com/example/transcenmod/client/TranscenBodyFrame";
        String body="com/example/transcenmod/entity/TranscenZombie";
        ClassReader reader=new ClassReader(bytes);
        ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int access,String name,String desc,String signature,String[] exceptions){
                MethodVisitor method=super.visitMethod(access,name,desc,signature,exceptions);
                boolean capture=name.equals("capture");
                if(!capture&&!name.equals("render"))return method;
                return new MethodVisitor(Opcodes.ASM9,method){
                    @Override public void visitFieldInsn(int opcode,String owner,String field,String descriptor){
                        if(capture&&opcode==Opcodes.GETSTATIC&&owner.equals(cache)&&field.equals("captured")){
                            super.visitInsn(Opcodes.ICONST_0);
                        }else super.visitFieldInsn(opcode,owner,field,descriptor);
                    }
                    @Override public void visitInsn(int opcode){
                        if(capture&&opcode==Opcodes.FCONST_1){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,frame,"partialTick","()F",false);
                        }else super.visitInsn(opcode);
                    }
                    @Override public void visitMethodInsn(int opcode,String owner,String name,String descriptor,boolean itf){
                        if(owner.equals(body)&&name.equals("m_146908_")&&descriptor.equals("()F")){
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,frame,"yaw","(L"+body+";)F",false);
                        }else super.visitMethodInsn(opcode,owner,name,descriptor,itf);
                    }
                };
            }
        },0);
        return writer.toByteArray();
    }

    private static byte[] deferBodyWatch(byte[] bytes){
        String bridge="com/example/transcenmod/nativebridge/NativeAccess";
        ClassReader reader=new ClassReader(bytes);
        ClassWriter writer=new ClassWriter(reader,0);
        boolean[] added={false};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int access,String name,String desc,String signature,String[] exceptions){
                MethodVisitor method=super.visitMethod(access,name,desc,signature,exceptions);
                if(!name.equals("onAddedToWorld")||!desc.equals("()V"))return method;
                return new MethodVisitor(Opcodes.ASM9,method){
                    @Override public void visitMethodInsn(int opcode,String owner,String name,String desc,boolean itf){
                        if(opcode==Opcodes.INVOKESTATIC&&owner.equals(bridge)&&name.equals("watchKlass")&&desc.equals("(Ljava/lang/Object;)V")){
                            super.visitMethodInsn(opcode,"com/example/transcenmod/reinforced/ReinforcedEvents","watchBodyAfterLogin",desc,false);
                            added[0]=true;
                        }else super.visitMethodInsn(opcode,owner,name,desc,itf);
                    }
                };
            }
        },0);
        if(!added[0])throw new IllegalStateException("Body admission watch not found");
        return writer.toByteArray();
    }

    private static byte[] deferUntilIntegratedLogin(byte[] bytes,boolean allReturnSetter){
        String targetType=allReturnSetter?"(Z)V":"(Lnet/minecraft/server/level/ServerLevel;Ljava/util/List;)V";
        String events="com/example/transcenmod/reinforced/ReinforcedEvents";
        ClassReader reader=new ClassReader(bytes);
        ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
        Set<String> added=new HashSet<String>();
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int access,String name,String desc,String signature,String[] exceptions){
                boolean target=allReturnSetter?name.equals("set")
                        :name.equals("annihilateIllegalEntities")||name.equals("restoreMissingZombies");
                if(!target||!desc.equals(targetType))
                    return super.visitMethod(access,name,desc,signature,exceptions);
                MethodVisitor method=super.visitMethod(allReturnSetter?access|Opcodes.ACC_SYNCHRONIZED:access,
                        name,desc,signature,exceptions);
                return new MethodVisitor(Opcodes.ASM9,method){
                    @Override public void visitCode(){
                        super.visitCode();
                        Label proceed=new Label();
                        if(allReturnSetter){
                            super.visitVarInsn(Opcodes.ILOAD,0);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,events,"deferAllReturn","(Z)Z",false);
                        }else{
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,events,"awaitingIntegratedLogin","()Z",false);
                        }
                        super.visitJumpInsn(Opcodes.IFEQ,proceed);
                        super.visitInsn(Opcodes.RETURN);
                        super.visitLabel(proceed);
                        super.visitFrame(Opcodes.F_SAME,0,null,0,null);
                        added.add(name);
                    }
                };
            }
        },0);
        if(added.size()!=(allReturnSetter?1:2))
            throw new IllegalStateException("Integrated login guard targets missing: "+added);
        return writer.toByteArray();
    }
    private static byte[] windowBootstrap(byte[] bytes){
        String provider="transcen/boot/WindowProvider";
        ClassReader reader=new ClassReader(bytes);ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);
        boolean[] changed={false};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int access,String name,String desc,String signature,String[] exceptions){
                MethodVisitor visitor=super.visitMethod(access,name,desc,signature,exceptions);
                if("alignWorkingDirectory".equals(name)&&"(Ljava/nio/file/Path;)V".equals(desc))
                    return new MethodVisitor(Opcodes.ASM9,visitor){
                        @Override public void visitInsn(int opcode){
                            if(opcode==Opcodes.RETURN)super.visitMethodInsn(Opcodes.INVOKESTATIC,
                                    "transcen/boot/ReinforcedBoot","alignWorkingDirectory","()V",false);
                            super.visitInsn(opcode);
                        }
                    };
                if(!"<clinit>".equals(name))return visitor;
                return new MethodVisitor(Opcodes.ASM9,visitor){
                    @Override public void visitMethodInsn(int op,String owner,String member,String type,boolean itf){
                        if(op==Opcodes.INVOKESTATIC&&provider.equals(owner)&&"bootstrap".equals(member)&&"()V".equals(type)){
                            super.visitLdcInsn(Type.getObjectType(provider));
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/boot/ReinforcedBoot",
                                    "initializeProvider","(Ljava/lang/Class;)V",false);
                            changed[0]=true;
                        }else super.visitMethodInsn(op,owner,member,type,itf);
                    }
                };
            }
        },0);
        if(!changed[0])throw new IllegalStateException("Original window bootstrap call not found");
        return writer.toByteArray();
    }
    private static byte[] initializeDeathScreen(byte[] bytes){
        ClassReader reader=new ClassReader(bytes);
        ClassWriter writer=new ClassWriter(reader,0);
        final int[] replaced={0};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            public MethodVisitor visitMethod(int a,String n,String d,String s,String[] e){
                MethodVisitor method=super.visitMethod(a,n,d,s,e);
                if(!n.equals("showDeathScreenIfRequested"))return method;
                return new MethodVisitor(Opcodes.ASM9,method){
                    public void visitMethodInsn(int opcode,String owner,String name,String desc,boolean itf){
                        if(owner.equals("net/minecraft/client/gui/screens/DeathScreen")&&name.equals("m_6574_")
                                &&desc.equals("(Lnet/minecraft/client/Minecraft;II)V")){
                            name="m_6575_";
                            replaced[0]++;
                        }
                        super.visitMethodInsn(opcode,owner,name,desc,itf);
                    }
                };
            }
        },0);
        if(replaced[0]!=1)throw new IllegalStateException("Expected exactly one own death-screen initialization call");
        return writer.toByteArray();
    }
    static void authority(Path root)throws Exception{
        Map<String,byte[]> images=new LinkedHashMap<String,byte[]>();Path classes=root.resolve("classes");
        Map<String,byte[]> originalOuter=read(Files.readAllBytes(root.resolve("baseline/installed.jar")));for(Map.Entry<String,byte[]> entry:read(originalOuter.get("transcen/reinforced-runtime.jar.txt")).entrySet())if(entry.getKey().endsWith(".class"))images.put(entry.getKey().substring(0,entry.getKey().length()-6),entry.getValue());
        try(java.util.stream.Stream<Path> stream=Files.walk(classes.resolve("transcen/reinforced"))){Iterator<Path> iterator=stream.sorted().iterator();while(iterator.hasNext()){Path path=iterator.next();if(Files.isRegularFile(path)&&path.toString().endsWith(".class"))images.put(classes.relativize(path).toString().replace('\\','/').replaceAll("\\.class$",""),shade(Files.readAllBytes(path)));}}
        Map<String,byte[]> baseline=read(Files.readAllBytes(root.resolve("baseline/installed.jar")));for(Map.Entry<String,byte[]> entry:baseline.entrySet())if(entry.getKey().startsWith("transcen/boot/")&&entry.getKey().endsWith(".class"))images.put(entry.getKey().substring(0,entry.getKey().length()-6),entry.getValue());
        images.put("transcen/boot/ReinforcedBoot",Files.readAllBytes(classes.resolve("transcen/boot/ReinforcedBoot.class")));
        images.put("transcen/boot/RestartContinuation",Files.readAllBytes(classes.resolve("transcen/boot/RestartContinuation.class")));
        images.put("transcen/boot/ServiceModLocator",Files.readAllBytes(classes.resolve("transcen/boot/ServiceModLocator.class")));
        images.put("transcen/boot/WindowProvider",windowBootstrap(baseline.get("transcen/boot/WindowProvider.class")));
        writeAuthority(root.resolve("native/transcen_authority.h"), images);
    }
    static void writeAuthority(Path path, Map<String,byte[]> images)throws IOException{SealedAuthorityWriter.write(path,images);}
    public static void main(String[] args)throws Exception{
        if(args.length>1&&args[1].equals("--authority")){authority(Paths.get(args[0]));return;}
        final Path root=Paths.get(args[0]);Map<String,byte[]> outer=read(Files.readAllBytes(root.resolve("baseline/installed.jar")));
        Map<String,byte[]> inner=read(outer.get("payload-mod.jar.txt"));Map<String,byte[]> runtime=read(outer.get("transcen/reinforced-runtime.jar.txt"));
        updateVersion(outer,inner);
        ClassNode body=new ClassNode();new ClassReader(inner.get("com/example/transcenmod/entity/TranscenZombie.class")).accept(body,0);boolean health=false;
        for(MethodNode method:body.methods)if(method.name.equals("m_21223_")&&method.desc.equals("()F"))for(AbstractInsnNode instruction:method.instructions.toArray())if(instruction instanceof LdcInsnNode&&Float.valueOf(114514F).equals(((LdcInsnNode)instruction).cst))health=true;
        if(!health)throw new IllegalStateException("Installed body health contract differs from the verified 114514 baseline");
        ClassNode events=new ClassNode();new ClassReader(inner.get("com/example/transcenmod/event/TranscenEvents.class")).accept(events,ClassReader.SKIP_CODE);boolean counter=false;for(MethodNode method:events.methods)if(method.name.equals("annihilateIllegalEntities")&&method.desc.equals("(Lnet/minecraft/server/level/ServerLevel;Ljava/util/List;)V"))counter=true;if(!counter)throw new IllegalStateException("Installed elimination pipeline differs from matched source");
        Path classes=root.resolve("classes");
        outer.put("transcen/boot/WindowProvider.class",windowBootstrap(outer.get("transcen/boot/WindowProvider.class")));
        outer.put("transcen/boot/RestartContinuation.class",Files.readAllBytes(classes.resolve("transcen/boot/RestartContinuation.class")));
        outer.put("META-INF/services/cpw.mods.modlauncher.api.ITransformationService",
                "transcen.boot.RestartContinuation\n".getBytes(StandardCharsets.UTF_8));
        outer.put("transcen/boot/ServiceModLocator.class",Files.readAllBytes(classes.resolve("transcen/boot/ServiceModLocator.class")));
        outer.put("META-INF/services/net.minecraftforge.forgespi.locating.IModLocator",
                "transcen.boot.ServiceModLocator\n".getBytes(StandardCharsets.UTF_8));
        try(java.util.stream.Stream<Path> stream=Files.walk(classes.resolve("transcen/reinforced"))){Iterator<Path> iterator=stream.iterator();while(iterator.hasNext()){Path path=iterator.next();if(Files.isRegularFile(path)&&path.toString().endsWith(".class"))runtime.put(classes.relativize(path).toString().replace('\\','/'),shade(Files.readAllBytes(path)));}}
        outer.put("transcen/reinforced-runtime.jar.txt",zip(runtime));
        outer.put("transcen/reinforced-native.dll.txt",Files.readAllBytes(root.resolve("native/transcen_reinforced.dll")));
        outer.put("transcen/boot/ReinforcedBoot.class",Files.readAllBytes(classes.resolve("transcen/boot/ReinforcedBoot.class")));
        inner.put("com/example/transcenmod/reinforced/ReinforcedEvents.class",Files.readAllBytes(classes.resolve("com/example/transcenmod/reinforced/ReinforcedEvents.class")));
        String offscreen="com/example/transcenmod/client/TranscenOffscreenOverlay.class";
        String bodyFrame="com/example/transcenmod/client/TranscenBodyFrame.class";
        String clientEvents="com/example/transcenmod/client/ClientEvents.class";
        String levelMixin="com/example/transcenmod/mixin/LevelRendererMixin.class";
        String meshCache="com/example/transcenmod/client/OverlayMeshCache.class";
        inner.put(offscreen,Files.readAllBytes(classes.resolve(offscreen)));
        inner.put(bodyFrame,Files.readAllBytes(classes.resolve(bodyFrame)));
        inner.put(clientEvents,initializeDeathScreen(addOffscreenRender(inner.get(clientEvents))));
        inner.put(levelMixin,alignWorldFrame(inner.get(levelMixin)));
        inner.put(meshCache,refreshOverlayMesh(inner.get(meshCache)));
        String allReturn="com/example/transcenmod/allreturn/AllReturn.class";
        String serverEvents="com/example/transcenmod/event/TranscenEvents.class";
        inner.put(allReturn,deferUntilIntegratedLogin(inner.get(allReturn),true));
        inner.put(serverEvents,deferUntilIntegratedLogin(inner.get(serverEvents),false));
        String bodyClass="com/example/transcenmod/entity/TranscenZombie.class";
        inner.put(bodyClass,deferBodyWatch(inner.get(bodyClass)));
        inner.put("assets/transcenmod/native/offscreen-overlay.dll",Files.readAllBytes(root.resolve("native/offscreen-overlay.dll")));
        Map<String,byte[]> ownCode=new LinkedHashMap<String,byte[]>();for(Map.Entry<String,byte[]> entry:inner.entrySet())if(entry.getKey().endsWith(".class"))ownCode.put(entry.getKey(),entry.getValue());
        ownCode.putAll(read(inner.get("META-INF/allreturn_nativeagent.jar")));runtime.put("transcen/own-baseline.jar.txt",zip(ownCode));outer.put("transcen/reinforced-runtime.jar.txt",zip(runtime));
        outer.put("payload-mod.jar.txt",zip(inner));
        Files.createDirectories(root.resolve("release"));Files.write(root.resolve("release/transcenzombie-"+RELEASE_NAME+".jar"),zip(outer));
        System.out.println("Main-body package rebuilt from installed baseline.");
    }
}
