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
    private static final Map<String,String> TRANSCEN_HASHES=new ConcurrentHashMap<String,String>();
    private static final Map<String,Set<String>> TRANSCEN_ENTRIES=new ConcurrentHashMap<String,Set<String>>();
    private static final ConcurrentMap<Path,ZipFile> TRANSCEN_BASELINE_ARCHIVES=new ConcurrentHashMap<Path,ZipFile>();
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
        TranscenOwnRepair.transcenResetDelegates();
        TRANSCEN_FOREIGN=transcenCache();
        TRANSCEN_SERVICE_TRUST=transcenServiceCache();
        transcen.reinforced.reinforce2.UnsafeEntryPolicy.originsChanged();
    }
    public static void transcenBoot(Class<?> boot){if(transcenBoot!=null&&transcenBoot!=boot)throw new IllegalStateException("Boot identity changed");transcenBoot=boot;transcenBodyDigest=transcenExpectedBody(boot);transcenLoaders(boot);transcenServiceLayers=transcenLayerParents(boot.getModule().getLayer());transcenResetOrigins();transcen.reinforced.reinforce2.StartupIntegrity.install(boot);}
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
    static boolean transcenOwnName(ClassLoader loader,String name){return TRANSCEN_OWN.contains(name.replace('/','.'))&&transcenBody!=null&&transcenBody.getClassLoader()==loader;}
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
        if(source==null)return null;
        try{
            String value=URLDecoder.decode(source,"UTF-8");int end=value.toLowerCase(Locale.ROOT).indexOf(".jar");if(end<0)return null;value=value.substring(0,end+4);
            while(value.startsWith("jar:")||value.startsWith("union:"))value=value.substring(value.indexOf(':')+1);
            if(value.startsWith("file:"))return Paths.get(new URI(value.replace(" ","%20"))).toRealPath();
            if(value.matches("^/[A-Za-z]:/.*"))value=value.substring(1);
            return Paths.get(value).toRealPath();
        }catch(Exception unavailable){return null;}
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
        if(!knownLoader&&!transcenLayerOrigin(type,source))return null;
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
        TRANSCEN_SERVICE_TRUST=transcenServiceCache();
        transcen.reinforced.reinforce2.UnsafeEntryPolicy.originsChanged();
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
    public static boolean transcenControl(){for(Class<?> caller:TRANSCEN_CALLERS.transcenClasses()){
        if(caller==TranscenCallers.class||caller==TranscenOrigins.class||caller==ReinforcedLayer.class)continue;
        if(caller.getName().equals("com.example.transcenmod.allreturn.AllReturn")&&transcenOwn(caller))continue;
        if(transcenOwn(caller))return true;
        if(transcenForeign(caller)){
            if(TRANSCEN_DENIED_CONTROL.getAndIncrement()<12){
                System.err.println("[reinforce2] Control denied caller="+caller.getName()+" loader="+caller.getClassLoader()+" module="+caller.getModule()+" source="+transcenSource(caller));
                for(Class<?> frame:TRANSCEN_CALLERS.transcenClasses())System.err.println("[reinforce2] Control frame="+frame.getName());
            }
            return false;
        }
    }return false;}

    public static boolean reinforce2TrustedOperation(){
        boolean found=false;
        for(Class<?> caller:TRANSCEN_CALLERS.transcenClasses()){
            if(caller==TranscenCallers.class||caller==TranscenOrigins.class||caller==ReinforcedLayer.class)continue;
            found=true;

            if(transcenForeign(caller)&&!transcenTrustedService(caller)
                    &&!TranscenOwnRepair.transcenNativeOperationLambda(caller)){
                if(TRANSCEN_DENIED_CONTROL.getAndIncrement()<24)System.err.println("[reinforce2] Native operation context denied class="+caller.getName()+" source="+transcenSource(caller));
                return false;
            }
        }
        return found;
    }
    static void transcenAdmitHidden(Class<?> type){if(!transcenControl())throw new SecurityException("Foreign hidden-class admission");synchronized(TRANSCEN_HIDDEN){TRANSCEN_HIDDEN.add(type);}}
    static void transcenBindAgent(Object transformer){if(transformer==null)return;if(!transcenControl())throw new SecurityException("Foreign agent binding");Class<?> type=transformer.getClass();Path archive=transcenArchive(transcenSource(type));if(!TRANSCEN_OWN.contains(type.getName())||archive==null||!TranscenOriginsData.AGENT.equals(transcenDigest(archive))||!transcenContains(archive,type))throw new IllegalStateException("Embedded agent identity mismatch");synchronized(TRANSCEN_AGENT_LOADERS){TRANSCEN_AGENT_LOADERS.add(type.getClassLoader());}transcenResetOrigins();}
    static boolean transcenAgentLoader(ClassLoader loader){synchronized(TRANSCEN_AGENT_LOADERS){return TRANSCEN_AGENT_LOADERS.contains(loader);}}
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
