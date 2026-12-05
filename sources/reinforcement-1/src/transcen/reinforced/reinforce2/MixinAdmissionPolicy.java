package transcen.reinforced.reinforce2;
import java.io.*;
import java.net.URL;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.Manifest;
import java.util.zip.*;
import org.objectweb.asm.*;
import transcen.reinforced.TranscenOrigins;

public final class MixinAdmissionPolicy {
    private static final Map<String,Boolean> CONFIGURATIONS=new ConcurrentHashMap<>();
    private static final Map<String,Map<Path,Configuration>> SOURCES=new ConcurrentHashMap<>();
    private static final Map<String,Map<Path,Boolean>> OWNERS=new ConcurrentHashMap<>();
    private static final Set<String> PROTECTED=ConcurrentHashMap.newKeySet();
    private static final Set<String> REPORTED=ConcurrentHashMap.newKeySet();
    private static final Map<Path,String> ARCHIVES=new ConcurrentHashMap<>();
    private static final Set<Path> VERIFIED_ARCHIVES=ConcurrentHashMap.newKeySet();
    private static final Map<String,Set<String>> ADMITTED_TARGETS=new ConcurrentHashMap<>();
    private static final class OwnTargets {
        static final Set<String> NAMES=names();
        static Set<String> names(){
            Set<String> names=new HashSet<>();
            for(String chunk:OwnTargetSymbolsData.chunks())for(String line:chunk.split("\n")){
                int tab=line.indexOf('\t');if(tab>0)names.add(line.substring(0,tab));
            }
            int platform=0;
            for(String chunk:PlatformMixinTargetsData.chunks())for(String name:chunk.split("\n"))if(!name.isEmpty()){names.add(name);platform++;}
            if(platform==0)throw new IllegalStateException("Protected platform target catalog is missing");
            return Collections.unmodifiableSet(names);
        }
    }
    private static final class Configuration {
        final Path file;final String archiveHash,configHash;final Set<String> classes;
        final boolean trusted;
        volatile boolean validated;
        Configuration(Path file,String archiveHash,String configHash,Set<String> classes,boolean trusted){
            this.file=file;this.archiveHash=archiveHash;this.configHash=configHash;this.classes=classes;this.trusted=trusted;
        }
    }
    private MixinAdmissionPolicy() {}
    private static String hash(InputStream input)throws IOException {
        try{
            MessageDigest sha=MessageDigest.getInstance("SHA-256");byte[] buffer=new byte[16384];
            for(int n;(n=input.read(buffer))!=-1;)sha.update(buffer,0,n);
            StringBuilder hex=new StringBuilder();for(byte value:sha.digest())hex.append(String.format(Locale.ROOT,"%02x",value&255));
            return hex.toString();
        }catch(NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    static void inspect(Path archive)throws IOException {
        Path file=archive.toRealPath();boolean trusted=TranscenOrigins.transcenProtectedArchive(file.toString());
        Set<String> configs=new HashSet<>(),classes=new HashSet<>();
        try(ZipFile zip=new ZipFile(file.toFile())){
            boolean ordinary=zip.getEntry("META-INF/mods.toml")!=null&&!trusted;
            ZipEntry manifest=zip.getEntry("META-INF/MANIFEST.MF");
            if(manifest!=null)try(InputStream input=zip.getInputStream(manifest)){
                String declared=new Manifest(input).getMainAttributes().getValue("MixinConfigs");
                if(declared!=null)for(String name:declared.split(","))if(!name.trim().isEmpty())configs.add(name.trim());
            }
            Enumeration<? extends ZipEntry> entries=zip.entries();
            while(entries.hasMoreElements()){
                String entry=entries.nextElement().getName();
                if(entry.endsWith(".mixins.json"))configs.add(entry);
                if(entry.endsWith(".class")&&!entry.startsWith("META-INF/versions/")){
                    String name=entry.substring(0,entry.length()-6);classes.add(name);
                    OWNERS.computeIfAbsent(name,k->new ConcurrentHashMap<>()).put(file,ordinary);
                    if(trusted)PROTECTED.add(name);
                }
            }
            String archiveHash;try(InputStream input=Files.newInputStream(file)){archiveHash=hash(input);}
            ARCHIVES.put(file,archiveHash);
            if(configs.isEmpty())return;
            Set<String> catalog=Collections.unmodifiableSet(classes);
            for(String config:configs){
                ZipEntry resource=zip.getEntry(config);
                if(resource==null)throw new IOException("Declared Mixin configuration missing: "+file+"!"+config);
                String digest;try(InputStream input=zip.getInputStream(resource)){digest=hash(input);}
                CONFIGURATIONS.merge(config,trusted,(a,b)->a&&b);
                SOURCES.computeIfAbsent(config,k->new ConcurrentHashMap<>()).put(file,new Configuration(file,archiveHash,digest,catalog,trusted));
            }
        }
    }
    private static void report(String config,Object mixin,String reason){
        if(REPORTED.add(config+"|"+mixin+"|"+reason))System.err.println("[reinforce2] Mixin denied config="+config+" mixin="+mixin+" reason="+reason);
    }
    static String targetProblem(String name){
        if(OwnTargets.NAMES.contains(name)||PROTECTED.contains(name))return "protected-own-or-platform-target:"+name;
        URL resource=ClassLoader.getPlatformClassLoader().getResource(name+".class");
        if(resource!=null&&resource.getProtocol().equals("jrt"))return "protected-JVM-target:"+name;
        Map<Path,Boolean> owners=OWNERS.get(name);
        if(owners==null||owners.isEmpty())return "target-owner-unavailable:"+name;
        for(Map.Entry<Path,Boolean> owner:owners.entrySet())if(!owner.getValue())return "protected-or-non-mod-target:"+name+" source="+owner.getKey();
        return null;
    }
    private static Set<String> targets(byte[] bytes,String expected){
        Set<String> targets=new LinkedHashSet<>();boolean[] annotated={false};ClassReader reader=new ClassReader(bytes);
        if(!reader.getClassName().equals(expected))throw new SecurityException("Mixin class entry/name mismatch: "+expected);
        reader.accept(new ClassVisitor(Opcodes.ASM9){
            @Override public AnnotationVisitor visitAnnotation(String descriptor,boolean visible){
                if(!descriptor.equals("Lorg/spongepowered/asm/mixin/Mixin;"))return null;annotated[0]=true;
                return new AnnotationVisitor(Opcodes.ASM9){
                    @Override public AnnotationVisitor visitArray(String key){
                        if(!key.equals("value")&&!key.equals("targets"))return null;
                        return new AnnotationVisitor(Opcodes.ASM9){
                            @Override public void visit(String n,Object value){
                                if(value instanceof Type)targets.add(((Type)value).getInternalName());
                                else if(value instanceof String)targets.add(((String)value).replace('.','/'));
                            }
                        };
                    }
                };
            }
        },ClassReader.SKIP_CODE|ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        if(!annotated[0]||targets.isEmpty())throw new SecurityException("Mixin target annotation unavailable: "+expected);
        return targets;
    }
    public static void onConfigSelect(Object configObj,String config,InputStream resolved){
        String own=OwnMixinData.digest(config);
        try(InputStream input=resolved){
            if(own==null)return;
            if(input==null)throw new SecurityException("Own Mixin resource missing: "+config);
            String digest=hash(input);
            if(!own.equals(digest))throw new SecurityException("Own Mixin resource integrity mismatch: "+config);
            StartupIntegrity.pinOwnMixinConfig(configObj);
        }catch(IOException failure){
            if(own!=null)throw new IllegalStateException("Mixin resource verification failed: "+config,failure);
        }
    }
    public static List<?> authorizedMixins(String config,List<?> declared){
        if(Boolean.TRUE.equals(CONFIGURATIONS.get(config)))return declared;
        report(config,"<configuration>","resolved-resource-required");return Collections.emptyList();
    }
    public static List<?> authorizedMixins(String config,List<?> declared,InputStream resolved){return authorizedMixins(config,null,declared,resolved);}
    public static List<?> authorizedMixins(Object configObj,String config,String mixinPackage,List<?> declared,InputStream resolved){
        if(OwnMixinData.digest(config)!=null&&configObj!=null&&declared==null){
            onConfigSelect(configObj,config,resolved);
            return null;
        }
        List<?> result=authorizedMixins(config,mixinPackage,declared,resolved);
        if(OwnMixinData.digest(config)!=null&&configObj!=null)StartupIntegrity.pinOwnMixinConfig(configObj);
        return result;
    }
    public static List<?> authorizedMixins(String config,String mixinPackage,List<?> declared,InputStream resolved){

        if(declared==null){
            if(resolved!=null)try{resolved.close();}catch(IOException failure){throw new IllegalStateException("Unused Mixin resource close failed: "+config,failure);}
            return null;
        }
        String own=OwnMixinData.digest(config);
        String digest;
        try(InputStream input=resolved){
            if(input==null){if(own!=null)throw new SecurityException("Own Mixin resource missing: "+config);report(config,"<configuration>","resolved-resource-missing");return Collections.emptyList();}
            digest=hash(input);
        }catch(IOException failure){throw new IllegalStateException("Mixin resource verification failed: "+config,failure);}
        if(own!=null){if(!own.equals(digest))throw new SecurityException("Own Mixin resource integrity mismatch: "+config);return declared;}
        Map<Path,Configuration> candidates=SOURCES.get(config);Configuration selected=null;
        if(candidates!=null)for(Configuration candidate:candidates.values())if(candidate.configHash.equals(digest)){
            if(selected!=null){report(config,"<configuration>","ambiguous-configuration-origin");return Collections.emptyList();}selected=candidate;
        }
        if(selected==null){report(config,"<configuration>","unattested-configuration-bytes");return Collections.emptyList();}
        Configuration source=selected;
        synchronized(source){if(!source.validated){
            try(InputStream input=Files.newInputStream(source.file)){if(!source.archiveHash.equals(hash(input)))throw new SecurityException("Mixin archive changed after scan: "+source.file);}
            catch(IOException failure){throw new IllegalStateException("Mixin archive verification failed",failure);}source.validated=true;
        }}
        if(source.trusted)return declared;
        List<Object> allowed=new ArrayList<>();
        try(ZipFile zip=new ZipFile(source.file.toFile())){
            for(Object item:declared){
                if(!(item instanceof String)){report(config,item,"non-string-declaration");continue;}
                String relative=((String)item).replace('.','/'),name=null;
                if(mixinPackage!=null){String pkg=mixinPackage.replace('.','/');if(!pkg.endsWith("/"))pkg+="/";name=pkg+relative;}
                else for(String entry:source.classes)if(entry.equals(relative)||entry.endsWith("/"+relative)){if(name!=null){name=null;break;}name=entry;}
                Map<Path,Boolean> owners=name==null?null:OWNERS.get(name);
                if(name==null||!source.classes.contains(name)||owners==null||owners.size()!=1||!owners.containsKey(source.file)){
                    report(config,item,"missing-or-ambiguous-mixin-class source="+source.file);continue;
                }
                ZipEntry entry=zip.getEntry(name+".class");if(entry==null){report(config,item,"mixin-class-entry-missing");continue;}
                Set<String> targets;try(InputStream input=zip.getInputStream(entry)){targets=targets(input.readAllBytes(),name);}
                String problem=null;for(String target:targets){problem=targetProblem(target);if(problem!=null)break;}
                if(problem!=null){report(config,item,problem);continue;}allowed.add(item);
                for(String target:targets)ADMITTED_TARGETS.computeIfAbsent(target,k->ConcurrentHashMap.newKeySet()).add(name.replace('/','.'));
                if(REPORTED.add(config+"|allowed|"+item))System.err.println("[reinforce2] Mixin admitted config="+config+" mixin="+item+" targets="+targets+" source="+source.file);
            }
        }catch(IOException failure){throw new IllegalStateException("Mixin class verification failed: "+source.file,failure);}
        if(allowed.size()<declared.size())NativeGate.recordRestriction(source.file);
        return allowed.size()==declared.size()?declared:allowed;
    }

    private static boolean legacyDenied(String name,String reason){
        if(REPORTED.add("legacy-rejected|"+name+"|"+reason))System.err.println("[reinforce2] Legacy Mixin neutralization retained class="+name+" reason="+reason);
        return true;
    }
    public static boolean legacyShouldStrip(boolean marked,String name,ProtectionDomain domain,byte[] bytes){
        return legacyShouldStrip(marked,null,name,domain,bytes);
    }
    public static boolean legacyShouldStrip(boolean marked,ClassLoader loader,String name,ProtectionDomain domain,byte[] bytes){
        if(!marked)return false;
        Set<String> admitted=ADMITTED_TARGETS.get(name);
        if(admitted==null)return legacyDenied(name,"no-admitted-target-record");
        String problem=targetProblem(name);if(problem!=null)return legacyDenied(name,problem);
        URL location=domain==null||domain.getCodeSource()==null?null:domain.getCodeSource().getLocation();
        if(location==null){

            if(loader==null||!TranscenOrigins.transcenTrustedService(loader.getClass()))return legacyDenied(name,"missing-domain-and-unattested-loader");
            location=loader.getResource(name+".class");
            if(location==null)return legacyDenied(name,"attested-loader-resource-missing");
            if(REPORTED.add("legacy-loader-origin|"+name))System.err.println("[reinforce2] Legacy Agent missing domain resolved through attested loader class="+loader.getClass().getName()+" target="+name+" resource="+location);
        }
        Path source=ArchiveSource.physical(location.toString());
        Map<Path,Boolean> owners=OWNERS.get(name);
        if(source==null||owners==null||owners.size()!=1||!Boolean.TRUE.equals(owners.get(source)))return legacyDenied(name,"source-mismatch actual="+location+" physical="+source+" expected="+owners);
        String expected=ARCHIVES.get(source);if(expected==null)return legacyDenied(name,"missing-archive-digest");
        synchronized(VERIFIED_ARCHIVES){if(!VERIFIED_ARCHIVES.contains(source)){
            try(InputStream input=Files.newInputStream(source)){if(!expected.equals(hash(input)))throw new SecurityException("Mixin target archive changed after scan: "+source);}
            catch(IOException failure){throw new IllegalStateException("Mixin target archive verification failed",failure);}
            VERIFIED_ARCHIVES.add(source);
        }}
        boolean[] found={false},unverified={false};
        ClassReader reader=new ClassReader(bytes);
        if(!reader.getClassName().equals(name))return legacyDenied(name,"class-name-mismatch");
        reader.accept(new ClassVisitor(Opcodes.ASM9){
            @Override public AnnotationVisitor visitAnnotation(String descriptor,boolean visible){
                if(descriptor.equals("Lorg/spongepowered/asm/mixin/Mixin;"))unverified[0]=true;
                return null;
            }
            @Override public MethodVisitor visitMethod(int access,String method,String desc,String signature,String[] exceptions){
                return new MethodVisitor(Opcodes.ASM9){
                    @Override public AnnotationVisitor visitAnnotation(String descriptor,boolean visible){
                        if(!descriptor.equals("Lorg/spongepowered/asm/mixin/transformer/meta/MixinMerged;"))return null;
                        found[0]=true;
                        return new AnnotationVisitor(Opcodes.ASM9){
                            boolean verified;
                            @Override public void visit(String key,Object value){if(key.equals("mixin")&&value instanceof String&&admitted.contains(((String)value).replace('/','.')))verified=true;}
                            @Override public void visitEnd(){if(!verified)unverified[0]=true;}
                        };
                    }
                };
            }
        },ClassReader.SKIP_CODE|ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
        if(!found[0]||unverified[0])return legacyDenied(name,"merge-metadata-not-attested found="+found[0]+" unverified="+unverified[0]+" admitted="+admitted);
        if(REPORTED.add("legacy-preserved|"+name))System.err.println("[reinforce2] Admitted mod-target Mixin preserved from legacy Agent class="+name+" source="+source);
        return false;
    }

    public static byte[] weaveLegacyAgent(byte[] bytes){
        ClassReader reader=new ClassReader(bytes);
        final String agent="transcen/nativeagent/MixinKiller";
        if(!reader.getClassName().equals(agent))return null;
        ClassWriter writer=new ClassWriter(reader,ClassWriter.COMPUTE_MAXS);int[] sites={0};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer){
            @Override public MethodVisitor visitMethod(int access,String name,String desc,String signature,String[] exceptions){
                MethodVisitor next=super.visitMethod(access,name,desc,signature,exceptions);
                if(!name.equals("transform")||!desc.equals("(Ljava/lang/ClassLoader;Ljava/lang/String;Ljava/lang/Class;Ljava/security/ProtectionDomain;[B)[B"))return next;
                return new MethodVisitor(Opcodes.ASM9,next){
                    @Override public void visitMethodInsn(int opcode,String owner,String method,String descriptor,boolean itf){
                        super.visitMethodInsn(opcode,owner,method,descriptor,itf);
                        if(opcode==Opcodes.INVOKESTATIC&&owner.equals(agent)&&method.equals("hasMixinAnnotation")&&descriptor.equals("(Ltranscen/nativeagent/shaded/asm/tree/ClassNode;)Z")){
                            super.visitVarInsn(Opcodes.ALOAD,1);super.visitVarInsn(Opcodes.ALOAD,2);super.visitVarInsn(Opcodes.ALOAD,4);super.visitVarInsn(Opcodes.ALOAD,5);
                            super.visitMethodInsn(Opcodes.INVOKESTATIC,"transcen/reinforced/reinforce2/MixinAdmissionPolicy","legacyShouldStrip","(ZLjava/lang/ClassLoader;Ljava/lang/String;Ljava/security/ProtectionDomain;[B)Z",false);sites[0]++;
                        }
                    }
                };
            }
        },0);
        if(sites[0]!=1)throw new IllegalStateException("Legacy Mixin Agent boundary changed: sites="+sites[0]);
        System.err.println("[reinforce2] Legacy Mixin Agent coordinated with verified target admission");
        return writer.toByteArray();
    }
}
