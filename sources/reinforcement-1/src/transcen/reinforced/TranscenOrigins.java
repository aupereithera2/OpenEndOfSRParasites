package transcen.reinforced;

import java.io.*;
import java.lang.module.ResolvedModule;
import java.net.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;

public final class TranscenOrigins {
    private static final Set<String> TRANSCEN_LIBRARIES=new HashSet<String>(Arrays.asList(TranscenOriginsData.LIBRARIES));
    private static final Set<String> TRANSCEN_OWN=new HashSet<String>(Arrays.asList(TranscenOriginsData.OWN));
    private static final Map<String,Boolean> TRANSCEN_ARCHIVES=new ConcurrentHashMap<String,Boolean>();
    private static final Map<String,Boolean> TRANSCEN_TRUSTED_SOURCES=new ConcurrentHashMap<String,Boolean>();
    private static final Map<String,String> TRANSCEN_HASHES=new ConcurrentHashMap<String,String>();
    private static final Map<String,Set<String>> TRANSCEN_ENTRIES=new ConcurrentHashMap<String,Set<String>>();
    private static final ConcurrentMap<Path,ZipFile> TRANSCEN_BASELINE_ARCHIVES=new ConcurrentHashMap<Path,ZipFile>();
    private static final ConcurrentMap<String,byte[]> TRANSCEN_JDK_METADATA=new ConcurrentHashMap<String,byte[]>();
    private static final Map<ClassLoader,ConcurrentMap<String,java.lang.ref.SoftReference<byte[]>>> TRANSCEN_METADATA_CACHE=
            Collections.synchronizedMap(new WeakHashMap<ClassLoader,ConcurrentMap<String,java.lang.ref.SoftReference<byte[]>>>());
    private static final java.util.concurrent.atomic.AtomicInteger TRANSCEN_LAYER_EPOCH=new java.util.concurrent.atomic.AtomicInteger(1);
    private static volatile PackageIndex transcenPackageIndex;
    private static final class ModuleRef{
        final Module module;
        final ResolvedModule resolved;
        ModuleRef(Module module,ResolvedModule resolved){this.module=module;this.resolved=resolved;}
    }
    private static final class PackageIndex{
        final int epoch;
        final Map<String,List<ModuleRef>> byPackage;
        PackageIndex(int epoch,Map<String,List<ModuleRef>> byPackage){this.epoch=epoch;this.byPackage=byPackage;}
    }
    private static final ClassLoader TRANSCEN_PLATFORM=transcenPlatform();
    private static final Set<ClassLoader> TRANSCEN_LOADERS=Collections.newSetFromMap(new IdentityHashMap<ClassLoader,Boolean>());
    private static final Set<ClassLoader> TRANSCEN_AGENT_LOADERS=Collections.newSetFromMap(new IdentityHashMap<ClassLoader,Boolean>());
    private static volatile Set<ModuleLayer> transcenLibraryLayers=Collections.emptySet();
    private static volatile Set<ModuleLayer> transcenServiceLayers=Collections.emptySet();
    private static volatile Module transcenMinecraftModule;
    private static volatile List<Path> transcenMinecraftArchives=Collections.emptyList();
    private static volatile Class<?> transcenBody,transcenBoot;
    private static volatile String transcenBodyDigest;
    private static final Set<Class<?>> TRANSCEN_HIDDEN=Collections.newSetFromMap(new IdentityHashMap<Class<?>,Boolean>());
    private static final TranscenCallers TRANSCEN_CALLERS=new TranscenCallers();
    private static final java.util.concurrent.atomic.AtomicInteger TRANSCEN_DENIED_CONTROL=new java.util.concurrent.atomic.AtomicInteger();
    private static volatile ClassValue<Boolean> TRANSCEN_FOREIGN=transcenCache();
    private static volatile ClassValue<Boolean> TRANSCEN_SERVICE_TRUST=transcenServiceCache();
    private static ClassValue<Boolean> transcenServiceCache(){return new ClassValue<Boolean>(){
        protected Boolean computeValue(Class<?> type){return transcenTrustedServiceUncached(type);}
    };}
    private static ClassValue<Boolean> transcenCache(){return new ClassValue<Boolean>(){
        protected Boolean computeValue(Class<?> type){return !transcenTrusted(type);}
    };}
    private TranscenOrigins(){}
    private static void transcenLoaders(Class<?> anchor){synchronized(TRANSCEN_LOADERS){for(ClassLoader loader=anchor.getClassLoader();loader!=null;loader=loader.getParent())TRANSCEN_LOADERS.add(loader);}}
    static void transcenAuthority(Class<?> body){
        transcenBody=body;
        transcenLoaders(body);
        ModuleLayer root=body.getModule().getLayer();
        transcenLibraryLayers=transcenLayerParents(root);
        if(root!=null){
            Module minecraft=root.findModule("minecraft").orElse(null);
            if(minecraft!=null){
                transcenMinecraftArchives=transcenUnionArchives(minecraft);
                transcenMinecraftModule=minecraft;
            }
        }
        transcenResetOrigins();
    }
    private static Set<ModuleLayer> transcenLayerParents(ModuleLayer root){
        Set<ModuleLayer> layers=Collections.newSetFromMap(new IdentityHashMap<ModuleLayer,Boolean>());
        if(root!=null){
            Deque<ModuleLayer> pending=new ArrayDeque<ModuleLayer>();
            pending.add(root);
            while(!pending.isEmpty()){
                ModuleLayer layer=pending.removeFirst();
                if(layers.add(layer))pending.addAll(layer.parents());
            }
        }
        return Collections.unmodifiableSet(layers);
    }
    private static void transcenResetOrigins(){
        TRANSCEN_LAYER_EPOCH.incrementAndGet();
        transcenPackageIndex=null;
        TRANSCEN_VERIFIED_LOADERS.clear();
        TranscenOwnRepair.transcenResetDelegates();
        TRANSCEN_FOREIGN=transcenCache();
        TRANSCEN_SERVICE_TRUST=transcenServiceCache();
        transcen.reinforced.reinforce2.UnsafeEntryPolicy.originsChanged();
        transcen.reinforced.reinforce2.NativeGate.originsChanged();
    }
    static int transcenLayerEpoch(){return TRANSCEN_LAYER_EPOCH.get();}
    public static void transcenBootLight(Class<?> boot){if(transcenBoot!=null&&transcenBoot!=boot)throw new IllegalStateException("Boot identity changed");transcenBoot=boot;transcenBodyDigest=transcenExpectedBody(boot);transcenLoaders(boot);transcenServiceLayers=transcenLayerParents(boot.getModule().getLayer());transcenResetOrigins();}
    public static void transcenBoot(Class<?> boot){transcenBootLight(boot);transcen.reinforced.reinforce2.StartupIntegrity.install(boot);}
    private static String transcenExpectedBody(Class<?> boot){
        try(InputStream input=boot.getResourceAsStream("/transcen/body.sha256")){
            if(input==null)throw new IOException("Body digest missing");
            byte[] digest=new byte[32];
            new DataInputStream(input).readFully(digest);
            if(input.read()!=-1)throw new IOException("Invalid body digest");
            StringBuilder hex=new StringBuilder(64);
            for(byte value:digest)hex.append(Character.forDigit((value&255)>>>4,16))
                    .append(Character.forDigit(value&15,16));
            return hex.toString();
        }catch(IOException failure){throw new IllegalStateException("Own body identity unavailable",failure);}
    }
    private static String transcenSource(Class<?> type){try{ProtectionDomain domain=type.getProtectionDomain();return domain!=null&&domain.getCodeSource()!=null&&domain.getCodeSource().getLocation()!=null?domain.getCodeSource().getLocation().toExternalForm():null;}catch(SecurityException denied){return null;}}
    public static Path transcenSourceArchive(Class<?> type){return type==null?null:transcenArchive(transcenSource(type));}
    private static PackageIndex transcenIndex(){
        int epoch=TRANSCEN_LAYER_EPOCH.get();
        PackageIndex current=transcenPackageIndex;
        if(current!=null&&current.epoch==epoch)return current;
        Set<ModuleLayer> layers=Collections.newSetFromMap(new IdentityHashMap<ModuleLayer,Boolean>());
        layers.addAll(transcenServiceLayers);layers.addAll(transcenLibraryLayers);layers.add(ModuleLayer.boot());
        Class<?> boot=transcenBoot;if(boot!=null)layers.addAll(transcenLayerParents(boot.getModule().getLayer()));
        Map<String,List<ModuleRef>> map=new HashMap<String,List<ModuleRef>>();
        for(ModuleLayer layer:layers){
            for(Module module:layer.modules()){
                ResolvedModule resolved=layer.configuration().findModule(module.getName()).orElse(null);
                ModuleRef ref=new ModuleRef(module,resolved);
                for(String pkg:module.getPackages()){
                    List<ModuleRef> list=map.get(pkg);
                    if(list==null){list=new ArrayList<ModuleRef>(2);map.put(pkg,list);}
                    list.add(ref);
                }
            }
        }
        PackageIndex built=new PackageIndex(epoch,map);
        transcenPackageIndex=built;
        return built;
    }

    public static byte[] transcenMetadata(ClassLoader loader,String internal)throws IOException{
        if(internal==null)return null;
        String resource=internal+".class";
        if(internal.startsWith("java/")||internal.startsWith("javax/")||internal.startsWith("jdk/")||internal.startsWith("sun/")){
            byte[] cached=TRANSCEN_JDK_METADATA.get(internal);
            if(cached!=null)return cached;
            try(InputStream input=ClassLoader.getSystemResourceAsStream(resource)){
                if(input!=null){
                    byte[] bytes=transcenBytes(input);
                    TRANSCEN_JDK_METADATA.putIfAbsent(internal,bytes);
                    return bytes;
                }
            }
        }
        ConcurrentMap<String,java.lang.ref.SoftReference<byte[]>> loaderCache=null;
        if(loader!=null){
            synchronized(TRANSCEN_METADATA_CACHE){
                loaderCache=TRANSCEN_METADATA_CACHE.get(loader);
                if(loaderCache==null){
                    loaderCache=new ConcurrentHashMap<String,java.lang.ref.SoftReference<byte[]>>();
                    TRANSCEN_METADATA_CACHE.put(loader,loaderCache);
                }
            }
            java.lang.ref.SoftReference<byte[]> ref=loaderCache.get(internal);
            if(ref!=null){
                byte[] cached=ref.get();
                if(cached!=null)return cached;
            }
        }
        try(InputStream input=loader==null?ClassLoader.getSystemResourceAsStream(resource):loader.getResourceAsStream(resource)){
            if(input!=null){
                byte[] bytes=transcenBytes(input);
                if(loaderCache!=null)loaderCache.put(internal,new java.lang.ref.SoftReference<byte[]>(bytes));
                return bytes;
            }
        }
        int slash=internal.lastIndexOf('/');String packageName=slash<0?"":internal.substring(0,slash).replace('/','.');
        List<ModuleRef> candidates=transcenIndex().byPackage.get(packageName);
        if(candidates!=null&&!candidates.isEmpty()){
            Set<ClassLoader> visible=Collections.newSetFromMap(new IdentityHashMap<ClassLoader,Boolean>());
            for(ClassLoader current=loader;current!=null;current=current.getParent())visible.add(current);
            visible.add(null);
            Set<Module> roots=null;
            for(int pass=0;pass<2;pass++){
                for(ModuleRef entry:candidates){
                    Module module=entry.module;
                    if(pass==0){
                        boolean readable=visible.contains(module.getClassLoader());
                        if(!readable){
                            if(roots==null){
                                roots=Collections.newSetFromMap(new IdentityHashMap<Module,Boolean>());
                                Set<ModuleLayer> layers=Collections.newSetFromMap(new IdentityHashMap<ModuleLayer,Boolean>());
                                layers.addAll(transcenServiceLayers);layers.addAll(transcenLibraryLayers);layers.add(ModuleLayer.boot());
                                Class<?> boot=transcenBoot;if(boot!=null)layers.addAll(transcenLayerParents(boot.getModule().getLayer()));
                                for(ModuleLayer layer:layers)for(Module m:layer.modules())
                                    if(visible.contains(m.getClassLoader()))roots.add(m);
                            }
                            for(Module root:roots)if(root.canRead(module)){readable=true;break;}
                        }
                        if(!readable)continue;
                    }
                    try(InputStream input=module.getResourceAsStream(resource)){
                        if(input!=null){
                            byte[] bytes=transcenBytes(input);
                            if(loaderCache!=null)loaderCache.put(internal,new java.lang.ref.SoftReference<byte[]>(bytes));
                            return bytes;
                        }
                    }
                    if(entry.resolved!=null)try(java.lang.module.ModuleReader reader=entry.resolved.reference().open()){
                        java.util.Optional<InputStream> input=reader.open(resource);
                        if(input.isPresent())try(InputStream stream=input.get()){
                            byte[] bytes=transcenBytes(stream);
                            if(loaderCache!=null)loaderCache.put(internal,new java.lang.ref.SoftReference<byte[]>(bytes));
                            return bytes;
                        }
                    }
                }
            }
        }
        Class<?> boot=transcenBoot;
        ClassLoader bootLoader=boot==null?null:boot.getClassLoader();
        if(bootLoader!=null&&bootLoader!=loader){
            try(InputStream input=bootLoader.getResourceAsStream(resource)){
                if(input!=null){
                    byte[] bytes=transcenBytes(input);
                    if(loaderCache!=null)loaderCache.put(internal,new java.lang.ref.SoftReference<byte[]>(bytes));
                    return bytes;
                }
            }
        }
        try(InputStream input=ClassLoader.getSystemResourceAsStream(resource)){
            if(input!=null){
                byte[] bytes=transcenBytes(input);
                if(loaderCache!=null)loaderCache.put(internal,new java.lang.ref.SoftReference<byte[]>(bytes));
                return bytes;
            }
        }
        return null;
    }
    public static Path transcenDomainArchive(ProtectionDomain domain){
        return domain==null||domain.getCodeSource()==null||domain.getCodeSource().getLocation()==null?null
                :transcenArchive(domain.getCodeSource().getLocation().toExternalForm());
    }
    public static boolean transcenProtectedArchive(String source){
        Path archive=transcenArchive(source);if(archive==null)return false;
        String digest=transcenDigest(archive);
        if(digest==null)return false;
        if(digest.equals(transcenBodyDigest)||digest.equals(TranscenOriginsData.AGENT)
                ||TRANSCEN_LIBRARIES.contains(digest))return true;
        Path boot=transcenSourceArchive(transcenBoot);
        return boot!=null&&digest.equals(transcenDigest(boot));
    }
    private static final Map<ClassLoader,Boolean> TRANSCEN_VERIFIED_LOADERS=
            Collections.synchronizedMap(new WeakHashMap<ClassLoader,Boolean>());
    private static boolean transcenVerifiedLoader(ClassLoader loader){
        if(loader==null||loader==TRANSCEN_PLATFORM)return true;
        Boolean cached=TRANSCEN_VERIFIED_LOADERS.get(loader);
        if(cached!=null)return cached.booleanValue();
        boolean ok=false;
        Class<?> lc=loader.getClass();
        if(transcenJdk(lc)){
            ok=true;
        }else{
            synchronized(TRANSCEN_LOADERS){if(TRANSCEN_LOADERS.contains(loader))ok=true;}
            if(!ok){
                Path lArchive=transcenSourceArchive(lc);
                if(lArchive!=null&&transcenKnownArchive(lArchive)&&transcenContains(lArchive,lc))ok=true;
            }
        }
        TRANSCEN_VERIFIED_LOADERS.put(loader,Boolean.valueOf(ok));
        return ok;
    }

    public static boolean transcenVerifiedArchiveClass(ClassLoader loader,ProtectionDomain domain,String internalName,byte[] bytes){
        if(internalName==null||bytes==null||domain==null)return false;
        if(!transcenVerifiedLoader(loader))return false;
        CodeSource cs=domain.getCodeSource();
        if(cs==null||cs.getLocation()==null)return false;
        String loc=cs.getLocation().toExternalForm();
        Boolean trusted=TRANSCEN_TRUSTED_SOURCES.get(loc);
        if(trusted==null){
            boolean ok=transcenProtectedArchive(loc);
            TRANSCEN_TRUSTED_SOURCES.put(loc,Boolean.valueOf(ok));
            trusted=Boolean.valueOf(ok);
        }
        if(!trusted.booleanValue())return false;
        Path archive=transcenArchive(loc);
        if(archive==null)return false;
        try{
            ZipFile zip=transcenBaselineArchive(archive);
            ZipEntry entry=zip.getEntry(internalName+".class");
            if(entry==null)return false;
            long expectedSize=entry.getSize();
            if(expectedSize>=0&&expectedSize!=bytes.length)return false;
            try(InputStream in=zip.getInputStream(entry)){
                return Arrays.equals(bytes,transcenBytes(in));
            }
        }catch(IOException failure){
            return false;
        }
    }

    public static boolean transcenFastStartupSkip(ClassLoader loader,String internalName,byte[] bytes,ProtectionDomain domain){
        if(internalName==null||domain==null||bytes==null)return false;
        if(!internalName.startsWith("net/lingala/zip4j/")
                &&!internalName.startsWith("org/apache/logging/")
                &&!internalName.startsWith("com/electronwill/nightconfig/")
                &&!internalName.startsWith("joptsimple/")
                &&!internalName.startsWith("org/lwjgl/")
                &&!internalName.startsWith("com/sun/jna/")
                &&!internalName.startsWith("net/minecrell/")
                &&!internalName.startsWith("org/jline/")
                &&!internalName.startsWith("org/slf4j/")
                &&!internalName.startsWith("org/objectweb/asm/")
                &&!internalName.startsWith("org/antlr/")
                &&!internalName.startsWith("com/typesafe/")
                &&!internalName.startsWith("cpw/mods/niofs/")
                &&!internalName.startsWith("cpw/mods/jarhandling/")
                &&!internalName.startsWith("net/minecraftforge/jarjar/")
                &&!internalName.startsWith("com/google/common/")
                &&!internalName.startsWith("com/google/gson/")
                &&!internalName.startsWith("org/apache/commons/")
                &&!internalName.startsWith("org/apache/maven/")
                &&!internalName.startsWith("com/mojang/logging/")
                &&!internalName.startsWith("com/mojang/datafixers/")
                &&!internalName.startsWith("com/mojang/serialization/")
                &&!internalName.startsWith("com/mojang/authlib/")
                &&!internalName.startsWith("com/mojang/brigadier/")
                &&!internalName.startsWith("com/mojang/text2speech/")
                &&!internalName.startsWith("com/mojang/blocklist/")
                &&!internalName.startsWith("com/mojang/patchy/")
                &&!internalName.startsWith("org/openjdk/nashorn/")
                &&!internalName.startsWith("io/netty/")
                &&!internalName.startsWith("oshi/")
                &&!internalName.startsWith("org/joml/")
                &&!internalName.startsWith("com/ibm/icu/")
                &&!internalName.startsWith("net/minecraftforge/fml/earlydisplay/")){
            return false;
        }
        return transcenVerifiedArchiveClass(loader,domain,internalName,bytes);
    }
    public static boolean transcenOwnName(ClassLoader loader,String name){return TRANSCEN_OWN.contains(name.replace('/','.'))&&transcenBody!=null&&transcenBody.getClassLoader()==loader;}
    public static boolean transcenOwn(Class<?> type){
        if(type==null)return false;
        if(type==transcenBody||type==transcenBoot)return true;
        synchronized(TRANSCEN_HIDDEN){if(TRANSCEN_HIDDEN.contains(type))return true;}
        if(type.getClassLoader()==null&&ReinforcedLayer.transcenNativeOwn(type))return true;
        if(TranscenOwnRepair.transcenSourceAttested(type)&&type.getClassLoader()!=null){
            Class<?> definingLoader=type.getClassLoader().getClass();
            if(transcenJdk(definingLoader)||transcenLibrary(definingLoader)||transcenVerifiedServiceLayer(definingLoader)
                    ||TranscenOwnRepair.transcenSourceAttested(definingLoader))return true;
        }
        if(TranscenOwnRepair.transcenOwnedHidden(type))return true;
        if(TranscenOwnRepair.transcenOwnWrapper(type))return true;
        if(transcenBodyDigest!=null&&type.getClassLoader()!=null
                &&(transcenJdk(type.getClassLoader().getClass())
                    ||transcenLibrary(type.getClassLoader().getClass())
                    ||transcenVerifiedServiceLayer(type.getClassLoader().getClass()))){
            Path bodyArchive=transcenArchive(transcenSource(type));
            if(bodyArchive!=null&&transcenBodyDigest.equals(transcenDigest(bodyArchive))
                    &&transcenContains(bodyArchive,type))return true;
        }
        if(!TRANSCEN_OWN.contains(type.getName()))return false;
        for(Class<?> anchor:new Class<?>[]{transcenBody,transcenBoot})if(anchor!=null&&anchor.getClassLoader()==type.getClassLoader()){
            String source=transcenSource(anchor);if(source!=null&&source.equals(transcenSource(type)))return true;
        }Path archive=transcenArchive(transcenSource(type));boolean bound;synchronized(TRANSCEN_AGENT_LOADERS){bound=TRANSCEN_AGENT_LOADERS.contains(type.getClassLoader());}return (bound||TranscenOwnRepair.transcenAttested(type))&&archive!=null&&TranscenOriginsData.AGENT.equals(transcenDigest(archive))&&transcenContains(archive,type);
    }
    private static Path transcenArchive(String source){
        return transcen.reinforced.reinforce2.ArchiveSource.physical(source);
    }
    private static boolean transcenLibrary(Class<?> type){
        return transcenLibraryArchive(type)!=null;
    }
    static byte[] transcenDefinitionSource(ProtectionDomain domain,String name){
        return transcenDefinitionSource(domain,name,false);
    }
    static byte[] transcenDefinitionBody(ProtectionDomain domain,String name){
        if(transcenBodyDigest==null||domain==null||domain.getCodeSource()==null
                ||domain.getCodeSource().getLocation()==null)return null;
        String location=domain.getCodeSource().getLocation().toExternalForm();

        String expectedName="/transcenzombie-generated-"+transcenBodyDigest.substring(0,16)+".jar";
        if(!location.contains(expectedName))return null;
        Path archive=transcenArchive(location);
        if(archive==null||!transcenBodyDigest.equals(transcenDigest(archive)))return null;
        return transcenDefinitionSource(domain,name);
    }
    static byte[] transcenDefinitionSource(ProtectionDomain domain,String name,boolean platform){
        if(domain==null||domain.getCodeSource()==null||domain.getCodeSource().getLocation()==null)return null;
        Path archive=transcenArchive(domain.getCodeSource().getLocation().toExternalForm());
        if(archive==null)return null;
        if(platform&&!transcenKnownArchive(archive))return null;
        try{
            ZipFile zip=transcenBaselineArchive(archive);
            ZipEntry entry=zip.getEntry(name);
            if(entry==null)return null;
            try(InputStream input=zip.getInputStream(entry)){return transcenBytes(input);}
        }catch(IOException failure){throw new IllegalStateException("Own definition source unreadable",failure);}
    }
    private static Path transcenLibraryArchive(Class<?> type){
        boolean knownLoader;
        synchronized(TRANSCEN_LOADERS){knownLoader=TRANSCEN_LOADERS.contains(type.getClassLoader());}
        String source=transcenSource(type);
        if(!knownLoader&&!transcenLayerOrigin(type,source)&&transcenBoot!=null)return null;
        if(type.getModule()==transcenMinecraftModule&&!transcenMinecraftArchives.isEmpty()&&transcenLayerOrigin(type,source)){
            for(Path archive:transcenMinecraftArchives)
                if(transcenContains(archive,type))return transcenKnownArchive(archive)?archive:null;
            return null;
        }
        Path path=transcenArchive(source);
        return path!=null&&transcenKnownArchive(path)&&transcenContains(path,type)?path:null;
    }
    private static boolean transcenKnownArchive(Path path){
        String key=path.toString();
        Boolean known=TRANSCEN_ARCHIVES.get(key);
        if(known==null){known=TRANSCEN_LIBRARIES.contains(transcenDigest(path));TRANSCEN_ARCHIVES.put(key,known);}
        return known;
    }
    private static List<Path> transcenUnionArchives(Module minecraft){
        ResolvedModule resolved=minecraft.getLayer().configuration().findModule(minecraft.getName()).orElse(null);
        if(resolved==null)return Collections.emptyList();
        URI location=resolved.reference().location().orElse(null);
        if(location==null||!"union".equals(location.getScheme()))return Collections.emptyList();
        try{
            FileSystem filesystem=Paths.get(location).getFileSystem();
            if(!filesystem.getClass().getName().equals("cpw.mods.niofs.union.UnionFileSystem")
                    ||!(transcenLibrary(filesystem.getClass())||transcenVerifiedServiceLayer(filesystem.getClass())))
                throw new IllegalStateException("Unverified Forge union filesystem");
            Object paths=ReinforcedLayer.transcenGet(filesystem,"basepaths");
            if(!(paths instanceof List))throw new IllegalStateException("Forge union archive order unavailable");
            List<Path> archives=new ArrayList<Path>();
            for(Object entry:(List<?>)paths){
                Path path=((Path)entry).toRealPath();
                if(!Files.isRegularFile(path)||!transcenKnownArchive(path))
                    throw new IllegalStateException("Unverified Minecraft union archive "+path);
                archives.add(path);
            }
            return Collections.unmodifiableList(archives);
        }catch(IOException failure){throw new IllegalStateException("Minecraft union archives unavailable",failure);}
    }
    private static boolean transcenLayerOrigin(Class<?> type,String source){
        return transcenLayerOrigin(type,source,transcenLibraryLayers);
    }
    private static boolean transcenLayerOrigin(Class<?> type,String source,Set<ModuleLayer> layers){
        if(source==null)return false;

        Module module=type.getModule();
        ModuleLayer layer=module.getLayer();
        if(layer==null||!layers.contains(layer)||layer.findLoader(module.getName())!=type.getClassLoader())return false;
        ResolvedModule resolved=layer.configuration().findModule(module.getName()).orElse(null);
        if(resolved==null)return false;
        URI location=resolved.reference().location().orElse(null);
        if(location==null)return false;
        try{return location.equals(new URI(source));}
        catch(URISyntaxException invalid){return false;}
    }
    private static ClassLoader transcenPlatform(){try{return (ClassLoader)ClassLoader.class.getMethod("getPlatformClassLoader").invoke(null);}catch(ReflectiveOperationException unavailable){return null;}}
    private static boolean transcenContains(Path path,Class<?> type){String key=path.toString();Set<String> entries=TRANSCEN_ENTRIES.get(key);if(entries==null){Set<String> names=new HashSet<String>();try{ZipFile zip=new ZipFile(path.toFile());try{Enumeration<? extends ZipEntry> all=zip.entries();while(all.hasMoreElements()){String name=all.nextElement().getName();if(name.endsWith(".class"))names.add(name);}}finally{zip.close();}}catch(IOException failure){return false;}entries=Collections.unmodifiableSet(names);TRANSCEN_ENTRIES.put(key,entries);}return entries.contains(type.getName().replace('.','/')+".class");}
    private static String transcenDigest(Path path){String key=path.toString(),known=TRANSCEN_HASHES.get(key);if(known!=null)return known;
        try {
            known=ReinforcedLayer.transcenArchiveDigest(path.toAbsolutePath().toString());
            if(known!=null){TRANSCEN_HASHES.put(key,known);return known;}
        } catch(UnsatisfiedLinkError unavailable) {

        }
        try{MessageDigest digest=MessageDigest.getInstance("SHA-256");InputStream in=Files.newInputStream(path);try{byte[] buffer=new byte[65536];for(int n;(n=in.read(buffer))!=-1;)digest.update(buffer,0,n);}finally{in.close();}StringBuilder hash=new StringBuilder();for(byte b:digest.digest())hash.append(String.format(Locale.ROOT,"%02x",b&255));known=hash.toString();}catch(Exception unavailable){known="unverified";}
        TRANSCEN_HASHES.put(key,known);return known;
    }
    private static boolean transcenTrusted(Class<?> type){
        if(transcenOwn(type))return true;
        if(TranscenOwnRepair.transcenTrustedHidden(type)||TranscenOwnRepair.transcenFramework(type))return true;
        if(transcenJdk(type))return true;
        return transcenLibrary(type);
    }
    public static boolean transcenJdk(Class<?> type){
        if(type.getClassLoader()==null||type.getClassLoader()==TRANSCEN_PLATFORM){URL resource=type.getResource('/'+type.getName().replace('.','/')+".class");if(resource!=null&&resource.getProtocol().equals("jrt"))return true;}
        return false;
    }
    public static boolean transcenForeign(Class<?> type){return type!=null&&TRANSCEN_FOREIGN.get(type);}
    public static boolean transcenTrustedService(Class<?> type){
        return type!=null&&TRANSCEN_SERVICE_TRUST.get(type);
    }
    public static boolean transcenOwnAuthority(Class<?> type){
        if(type==null)return false;
        try{return ReinforcedLayer.transcenNativeOwnAuthority(type);}
        catch(UnsatisfiedLinkError unavailable){return false;}
    }
    public static boolean transcenEarlyTrustedProvider(Class<?> type){
        if(type==null)return false;
        if(transcenOwnAuthority(type)||transcenOwn(type)||transcenJdk(type))return true;
        if(!transcenVerifiedLoader(type.getClassLoader()))return false;
        Path archive=transcenSourceArchive(type);
        return archive!=null&&transcenKnownArchive(archive)&&transcenContains(archive,type);
    }
    private static boolean transcenTrustedServiceUncached(Class<?> type){
        if(type==null)return false;
        if(transcenOwn(type)||transcenLibrary(type))return true;
        return transcenVerifiedServiceLayer(type);
    }
    private static boolean transcenVerifiedServiceLayer(Class<?> type){
        String source=transcenSource(type);
        if(!transcenLayerOrigin(type,source,transcenServiceLayers))return false;
        Path archive=transcenArchive(source);
        return archive!=null&&transcenKnownArchive(archive)&&transcenContains(archive,type);
    }
    public static synchronized void reinforce2RegisterLayer(ModuleLayer layer){
        if(!transcenControl())throw new SecurityException("Unverified module-layer registration");
        Set<ModuleLayer> layers=Collections.newSetFromMap(new IdentityHashMap<ModuleLayer,Boolean>());
        layers.addAll(transcenServiceLayers);
        layers.addAll(transcenLayerParents(layer));
        transcenServiceLayers=Collections.unmodifiableSet(layers);
        Module minecraft=layer.findModule("minecraft").orElse(null);
        if(minecraft!=null&&minecraft.getLayer()==layer){
            transcenMinecraftArchives=transcenUnionArchives(minecraft);
            transcenMinecraftModule=minecraft;
        }
        TRANSCEN_LAYER_EPOCH.incrementAndGet();
        transcenPackageIndex=null;
        TRANSCEN_SERVICE_TRUST=transcenServiceCache();
        transcen.reinforced.reinforce2.UnsafeEntryPolicy.originsChanged();
        transcen.reinforced.reinforce2.NativeGate.originsChanged();
    }
    public static byte[] transcenPlatformInput(String name,byte[] incoming){
        String internal=name.replace('.','/');
        if(!internal.startsWith("net/minecraft/")||internal.contains(".."))return incoming;
        if(transcenMinecraftArchives.isEmpty())throw new IllegalStateException("Minecraft input baseline not registered");
        String entry=internal+".class";
        for(Path archive:transcenMinecraftArchives){
            try{
                ZipFile zip=transcenBaselineArchive(archive);
                ZipEntry resource=zip.getEntry(entry);
                if(resource==null)continue;
                try(InputStream input=zip.getInputStream(resource)){return transcenBytes(input);}
            }catch(IOException failure){throw new IllegalStateException("Verified platform input unavailable: "+name,failure);}
        }
        return incoming;
    }
    public static boolean transcenControl(){boolean sawLayer=false,sawNonLayer=false;for(Class<?> caller:TRANSCEN_CALLERS.transcenClasses()){
        if(caller==TranscenCallers.class||caller==TranscenOrigins.class)continue;
        if(caller==ReinforcedLayer.class){sawLayer=true;continue;}
        sawNonLayer=true;
        if(caller.getName().equals("com.example.transcenmod.allreturn.AllReturn")&&transcenOwn(caller))continue;
        if(transcenOwn(caller))return true;
        if(transcenForeign(caller)){
            if(TRANSCEN_DENIED_CONTROL.getAndIncrement()<12){
                System.err.println("[reinforce2] Control denied caller="+caller.getName()+" loader="+caller.getClassLoader()+" module="+caller.getModule()+" source="+transcenSource(caller));
                for(Class<?> frame:TRANSCEN_CALLERS.transcenClasses())System.err.println("[reinforce2] Control frame="+frame.getName());
            }
            return false;
        }
    }return sawLayer&&!sawNonLayer;}
    public static boolean transcenDeathOverlayControl(boolean active){
        if(!transcenControl())return false;
        return active||reinforce2TrustedOperation();
    }
    public static boolean transcenRestartControl(){
        for(Class<?> caller:TRANSCEN_CALLERS.transcenClasses()){
            if(caller==TranscenCallers.class||caller==TranscenOrigins.class||caller==ReinforcedLayer.class)continue;
            if(!transcenOwn(caller))return false;
            return caller==TranscenRestartBridge.class||caller==TranscenRestartSupervisor.class;
        }
        return false;
    }
    public static boolean transcenBootCaller(){
        for(Class<?> caller:TRANSCEN_CALLERS.transcenClasses()){
            if(caller==TranscenCallers.class||caller==TranscenOrigins.class
                    ||caller==ReinforcedLayer.class||caller==TranscenRestartBridge.class)continue;
            if(caller==transcenBoot)return true;
            if(transcenOwn(caller))return true;
            if(transcenForeign(caller))return false;
        }
        return false;
    }

    public static boolean reinforce2TrustedOperation(){
        boolean found=false;
        for(Class<?> caller:TRANSCEN_CALLERS.transcenClasses()){
            if(caller==TranscenCallers.class||caller==TranscenOrigins.class||caller==ReinforcedLayer.class)continue;
            found=true;

            if(transcenForeign(caller)&&!transcenTrustedService(caller)
                    &&!TranscenOwnRepair.transcenNativeOperationLambda(caller)){
                Path hiddenArchive=caller.isHidden()?transcenSourceArchive(caller):null;
                if(hiddenArchive!=null&&transcenProtectedArchive(hiddenArchive.toString()))continue;
                if(TRANSCEN_DENIED_CONTROL.getAndIncrement()<24)System.err.println("[reinforce2] Native operation context denied class="+caller.getName()+" source="+transcenSource(caller));
                return false;
            }
        }
        return found;
    }
    static void transcenAdmitHidden(Class<?> type){if(!transcenControl())throw new SecurityException("Foreign hidden-class admission");synchronized(TRANSCEN_HIDDEN){TRANSCEN_HIDDEN.add(type);}}
    static void transcenBindAgent(Object transformer){if(transformer==null)return;if(!transcenControl())throw new SecurityException("Foreign agent binding");Class<?> type=transformer.getClass();Path archive=transcenArchive(transcenSource(type));if(!TRANSCEN_OWN.contains(type.getName())||archive==null||!TranscenOriginsData.AGENT.equals(transcenDigest(archive))||!transcenContains(archive,type))throw new IllegalStateException("Embedded agent identity mismatch");synchronized(TRANSCEN_AGENT_LOADERS){TRANSCEN_AGENT_LOADERS.add(type.getClassLoader());}transcenResetOrigins();}
    static boolean transcenAgentLoader(ClassLoader loader){synchronized(TRANSCEN_AGENT_LOADERS){return TRANSCEN_AGENT_LOADERS.contains(loader);}}
    public static boolean transcenOwnName(String dotName){return dotName!=null&&TRANSCEN_OWN.contains(dotName);}
    static Class<?>[] transcenDefinitionStack(){return TRANSCEN_CALLERS.transcenClasses();}
    static void transcenRefresh(Class<?> type){TRANSCEN_FOREIGN.remove(type);}
    static boolean transcenDefinitionOwner(Class<?>[] stack){for(Class<?> type:stack){if(type.getClassLoader()==null&&ReinforcedLayer.transcenNativeOwn(type))continue;if(transcenOwn(type))return true;if(transcenForeign(type))return false;}return false;}
    static boolean transcenDefinitionHost(Class<?>[] stack,Class<?> host){for(Class<?> type:stack){if(type.getClassLoader()==null&&ReinforcedLayer.transcenNativeOwn(type))continue;if(type==host&&!transcenForeign(host))return true;if(transcenOwn(type))return true;if(transcenForeign(type))return false;}return false;}
    static byte[] transcenBaseline(Class<?> type){
        String name=type.getName().replace('.','/')+".class";
        try{
            if(type.getClassLoader()==null||type.getClassLoader()==TRANSCEN_PLATFORM){
                URL resource=type.getResource('/'+name);
                if(resource!=null&&resource.getProtocol().equals("jrt"))
                    try(InputStream in=resource.openStream()){return transcenBytes(in);}
            }
            Path archive=transcenLibraryArchive(type);
            if(archive==null)return null;
            ZipFile zip=transcenBaselineArchive(archive);
            ZipEntry entry=zip.getEntry(name);
            if(entry==null)return null;
            try(InputStream in=zip.getInputStream(entry)){return transcenBytes(in);}
        }catch(IOException failure){throw new IllegalStateException("Trusted host baseline unreadable",failure);}
    }
    static byte[] transcenNativeOperationBaseline(Class<?> type){
        byte[] bytes=transcenBaseline(type);
        if(bytes!=null)return bytes;
        if(!transcenTrustedService(type))return null;
        return transcenDefinitionSource(type.getProtectionDomain(),type.getName().replace('.','/')+".class",true);
    }
    private static ZipFile transcenBaselineArchive(Path archive)throws IOException{
        ZipFile zip=TRANSCEN_BASELINE_ARCHIVES.get(archive);
        if(zip!=null)return zip;
        ZipFile opened=new ZipFile(archive.toFile());
        ZipFile previous=TRANSCEN_BASELINE_ARCHIVES.putIfAbsent(archive,opened);
        if(previous==null)return opened;
        opened.close();
        return previous;
    }
    private static byte[] transcenBytes(InputStream in)throws IOException{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];for(int n;(n=in.read(buffer))!=-1;)out.write(buffer,0,n);return out.toByteArray();}
    private static final class TranscenCallers extends SecurityManager{Class<?>[] transcenClasses(){return getClassContext();}}
}
