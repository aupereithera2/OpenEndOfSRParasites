package transcen.reinforced.reinforce2;

import java.io.IOException;
import java.lang.module.*;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.file.*;
import java.util.*;

public final class ModuleResolutionPolicy {
    private static final Map<Configuration,Map<String,Set<String>>> NORMALIZED =
            Collections.synchronizedMap(new WeakHashMap<Configuration,Map<String,Set<String>>>());
    private ModuleResolutionPolicy() {}

    public static Configuration resolveAndBind(ModuleFinder before,List<Configuration> parents,
            ModuleFinder after,Collection<String> roots) {
        Set<ModuleReference> references=before.findAll();
        OwnTargetPolicy.preflight(references);
        Map<String,ModuleReference> parentModules=new TreeMap<>();
        for(Configuration parent:parents)collect(parent,parentModules);
        Map<String,ModuleReference> replacements=new HashMap<>();
        Map<String,Set<String>> excludedAliases=new HashMap<>();
        for(ModuleReference reference:references){
            if(!reference.descriptor().isAutomatic())continue;
            Path archive=archive(reference);
            if(archive==null)continue;
            Set<String> aliases=new HashSet<>();
            for(ModuleReference parent:parentModules.values())
                if(!parent.descriptor().name().equals(reference.descriptor().name())
                        &&archive.equals(archive(parent)))aliases.add(parent.descriptor().name());
            if(aliases.isEmpty())continue;

            ModuleDescriptor original=reference.descriptor();
            ModuleDescriptor.Builder builder=ModuleDescriptor.newOpenModule(original.name());
            builder.packages(original.packages());
            Set<String> required=new TreeSet<>();
            for(String service:original.uses()){
                builder.uses(service);
                requireServiceApi(service,parentModules,aliases,required);
            }
            for(ModuleDescriptor.Provides service:original.provides()){
                boolean duplicate=false;
                for(String alias:aliases)
                    if(parentModules.get(alias).descriptor().provides().contains(service)){duplicate=true;break;}
                if(duplicate)continue;
                builder.provides(service.service(),service.providers());
                requireServiceApi(service.service(),parentModules,aliases,required);
            }
            required.remove("java.base");
            for(String name:required)builder.requires(name);
            original.version().ifPresent(builder::version);
            original.mainClass().ifPresent(builder::mainClass);
            ModuleDescriptor descriptor=builder.build();
            ModuleReference adapted;
            if(reference.getClass().getName().equals("cpw.mods.cl.JarModuleFinder$JarModuleReference")){
                adapted=transcen.reinforced.ReinforcedLayer.reinforce2ModuleReference(reference,descriptor);
            }else{
                adapted=new ModuleReference(descriptor,reference.location().orElse(null)){
                    @Override public ModuleReader open() throws IOException {return reference.open();}
                };
            }
            replacements.put(original.name(),adapted);
            excludedAliases.put(original.name(),aliases);
            System.err.println("[reinforce2] Shared archive module resolved without duplicate exports: "
                    +original.name()+" aliases="+aliases);
        }
        if(replacements.isEmpty())return Configuration.resolveAndBind(before,parents,after,roots);
        ModuleFinder normalized=new ModuleFinder(){
            @Override public Optional<ModuleReference> find(String name){
                ModuleReference replacement=replacements.get(name);
                return replacement==null?before.find(name):Optional.of(replacement);
            }
            @Override public Set<ModuleReference> findAll(){
                Set<ModuleReference> result=new HashSet<>();
                for(ModuleReference reference:references)
                    result.add(replacements.getOrDefault(reference.descriptor().name(),reference));
                return result;
            }
        };
        Configuration resolved=Configuration.resolveAndBind(normalized,parents,after,roots);
        NORMALIZED.put(resolved,excludedAliases);
        return resolved;
    }

    public static ModuleLayer.Controller linkReadability(ModuleLayer.Controller controller){
        ModuleLayer layer=controller.layer();
        transcen.reinforced.TranscenOrigins.reinforce2RegisterLayer(layer);
        Map<String,Set<String>> normalized=NORMALIZED.get(layer.configuration());
        if(normalized==null)return controller;
        Set<Module> visible=new HashSet<>();
        collectModules(layer,visible);
        for(Map.Entry<String,Set<String>> entry:normalized.entrySet()){
            Module module=layer.findModule(entry.getKey()).orElseThrow(()->new IllegalStateException("Normalized module missing"));
            for(Module target:visible){
                if(target==module||entry.getValue().contains(target.getName()))continue;
                controller.addReads(module,target);
                for(String pkg:module.getPackages())controller.addExports(module,pkg,target);
            }
        }
        return controller;
    }

    private static void collectModules(ModuleLayer layer,Set<Module> modules){
        modules.addAll(layer.modules());
        for(ModuleLayer parent:layer.parents())collectModules(parent,modules);
    }

    private static void collect(Configuration configuration,Map<String,ModuleReference> modules){
        for(ResolvedModule module:configuration.modules())modules.putIfAbsent(module.name(),module.reference());
        for(Configuration parent:configuration.parents())collect(parent,modules);
    }

    private static void requireServiceApi(String service,Map<String,ModuleReference> parents,
            Set<String> aliases,Set<String> required){
        int split=service.lastIndexOf('.');
        if(split<0)return;
        String pkg=service.substring(0,split);
        for(ModuleReference reference:parents.values())
            if(!aliases.contains(reference.descriptor().name())&&reference.descriptor().packages().contains(pkg))
                required.add(reference.descriptor().name());
    }

    private static Path archive(ModuleReference reference){
        URI location=reference.location().orElse(null);
        if(location==null)return null;
        try{
            String path=URLDecoder.decode(location.toString(),"UTF-8");
            int end=path.toLowerCase(Locale.ROOT).indexOf(".jar");
            if(end<0)return null;
            path=path.substring(0,end+4);
            while(path.startsWith("union:")||path.startsWith("jar:"))path=path.substring(path.indexOf(':')+1);
            if(path.startsWith("file:"))return Paths.get(new URI(path.replace(" ","%20"))).toRealPath();
            if(path.matches("^/[A-Za-z]:/.*"))path=path.substring(1);
            return Paths.get(path).toRealPath();
        }catch(Exception unavailable){return null;}
    }
}
