package transcen.reinforced.reinforce2;

import java.io.IOException;
import java.lang.module.*;
import java.net.URI;
import java.nio.file.*;
import java.util.*;

public final class ModuleResolutionPolicy {
    private static final Map<Configuration,Map<String,Set<String>>> NORMALIZED =
            Collections.synchronizedMap(new WeakHashMap<Configuration,Map<String,Set<String>>>());
    private static final Map<Configuration,Map<String,String>> GAME_NAMES =
            Collections.synchronizedMap(new WeakHashMap<Configuration,Map<String,String>>());
    private static final Map<String,ModuleReference> PRIOR_MODULES =
            new java.util.concurrent.ConcurrentHashMap<String,ModuleReference>();
    private ModuleResolutionPolicy() {}

    public static Optional<Module> findModule(ModuleLayer layer,String name){
        Map<String,String> names=GAME_NAMES.get(layer.configuration());
        return layer.findModule(names==null?name:names.getOrDefault(name,name));
    }

    public static Configuration resolveAndBind(ModuleFinder before,List<Configuration> parents,
            ModuleFinder after,Collection<String> roots) {
        Set<ModuleReference> beforeRefs=before.findAll();
        Set<ModuleReference> afterRefs=after.findAll();
        OwnTargetPolicy.preflight(beforeRefs);
        OwnTargetPolicy.preflight(afterRefs);
        Map<String,ModuleReference> parentModules=new TreeMap<>();
        for(Configuration parent:parents)collect(parent,parentModules);
        Map<String,ModuleReference> priorSnapshot=new TreeMap<>(parentModules);
        for(Map.Entry<String,ModuleReference> e:PRIOR_MODULES.entrySet())priorSnapshot.putIfAbsent(e.getKey(),e.getValue());
        collectExistingLayers(priorSnapshot);
        Map<String,ModuleReference> beforeReplacements=new HashMap<>();
        Map<String,ModuleReference> afterReplacements=new HashMap<>();
        Map<String,Set<String>> excludedAliases=new HashMap<>();
        Map<String,String> gameNames=new HashMap<>();
        Set<String> occupied=new HashSet<>(priorSnapshot.keySet());
        for(ModuleReference reference:beforeRefs)occupied.add(reference.descriptor().name());
        for(ModuleReference reference:afterRefs)occupied.add(reference.descriptor().name());
        List<ModuleReference> orderedRefs=new ArrayList<>(beforeRefs.size()+afterRefs.size());
        orderedRefs.addAll(beforeRefs);
        orderedRefs.addAll(afterRefs);
        orderedRefs.sort(Comparator.comparing(ref->ref.descriptor().name()));
        Set<String> beforeNames=new HashSet<>();
        for(ModuleReference r:beforeRefs)beforeNames.add(r.descriptor().name());
        Set<String> normalizedNames=new HashSet<>();
        for(ModuleReference reference:orderedRefs){
            ModuleDescriptor origDesc=reference.descriptor();
            Path archive=archive(reference);
            if(archive!=null&&transcen.reinforced.TranscenOrigins.transcenProtectedArchive(archive.toString()))continue;
            Set<String> refPackages=origDesc.packages();
            Set<String> aliases=new HashSet<>();
            for(ModuleReference parent:priorSnapshot.values()){
                if(archive!=null&&archive.equals(archive(parent))){
                    aliases.add(parent.descriptor().name());
                }else if(!refPackages.isEmpty()&&exportsAnyPackage(parent.descriptor(),refPackages)){
                    aliases.add(parent.descriptor().name());
                }
            }
            for(ModuleReference sibling:orderedRefs){
                if(sibling==reference)continue;
                String sibName=sibling.descriptor().name();
                if(normalizedNames.contains(sibName))continue;
                if((archive!=null&&archive.equals(archive(sibling)))
                        ||(!refPackages.isEmpty()&&exportsAnyPackage(sibling.descriptor(),refPackages))){
                    if(sibName.compareTo(origDesc.name())<0){
                        aliases.add(sibName);
                    }
                }
            }
            if(aliases.isEmpty())continue;
            normalizedNames.add(origDesc.name());

            ModuleDescriptor original=origDesc;String gameName=original.name();
            if(aliases.contains(gameName)){
                int suffix=0;String candidate;
                do{candidate=original.name()+".game"+(suffix==0?"":Integer.toString(suffix));suffix++;}while(occupied.contains(candidate));
                gameName=candidate;occupied.add(gameName);gameNames.put(original.name(),gameName);
            }
            ModuleDescriptor.Builder builder=ModuleDescriptor.newOpenModule(gameName);
            builder.packages(original.packages());
            Set<String> required=new TreeSet<>();
            for(String service:original.uses()){
                builder.uses(service);
                requireServiceApi(service,parentModules,aliases,required);
            }
            for(ModuleDescriptor.Provides service:original.provides()){
                boolean duplicate=false;
                for(String alias:aliases){
                    ModuleReference aliasRef=parentModules.get(alias);
                    if(aliasRef!=null&&aliasRef.descriptor().provides().contains(service)){duplicate=true;break;}
                }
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
            if(beforeNames.contains(original.name()))beforeReplacements.put(original.name(),adapted);
            else afterReplacements.put(original.name(),adapted);
            excludedAliases.put(gameName,aliases);
            System.err.println("[reinforce2] Shared archive module resolved without duplicate exports: "
                    +original.name()+" game="+gameName+" aliases="+aliases);
        }
        if(beforeReplacements.isEmpty()&&afterReplacements.isEmpty()){
            try{
                Configuration resolved=Configuration.resolveAndBind(before,parents,after,roots);
                collect(resolved,PRIOR_MODULES);
                return resolved;
            }catch(ResolutionException ex){
                Set<String> afterNames=new TreeSet<>();
                for(ModuleReference r:afterRefs)afterNames.add(r.descriptor().name());
                System.err.println("[reinforce2] ModuleResolutionPolicy diagnostic: "+ex.getMessage()
                        +" before="+new TreeSet<>(beforeNames)+" after="+afterNames
                        +" parents="+parentModules.keySet()+" prior="+PRIOR_MODULES.keySet()+" roots="+roots);
                throw ex;
            }
        }
        ModuleFinder normalizedBefore=beforeReplacements.isEmpty()?before:wrapFinder(before,beforeRefs,beforeReplacements,gameNames);
        ModuleFinder normalizedAfter=afterReplacements.isEmpty()?after:wrapFinder(after,afterRefs,afterReplacements,gameNames);
        Set<String> actualRoots=new LinkedHashSet<>();
        for(String root:roots)actualRoots.add(gameNames.getOrDefault(root,root));
        Configuration resolved=Configuration.resolveAndBind(normalizedBefore,parents,normalizedAfter,actualRoots);
        collect(resolved,PRIOR_MODULES);
        NORMALIZED.put(resolved,excludedAliases);
        if(!gameNames.isEmpty())GAME_NAMES.put(resolved,Collections.unmodifiableMap(new HashMap<>(gameNames)));
        return resolved;
    }

    private static ModuleFinder wrapFinder(ModuleFinder delegate,Set<ModuleReference> originalRefs,
            Map<String,ModuleReference> replacements,Map<String,String> gameNames){
        return new ModuleFinder(){
            @Override public Optional<ModuleReference> find(String name){
                for(ModuleReference replacement:replacements.values())
                    if(replacement.descriptor().name().equals(name))return Optional.of(replacement);
                if(gameNames.containsKey(name))return Optional.empty();
                return delegate.find(name);
            }
            @Override public Set<ModuleReference> findAll(){
                Set<ModuleReference> result=new HashSet<>();
                for(ModuleReference reference:originalRefs)
                    result.add(replacements.getOrDefault(reference.descriptor().name(),reference));
                return result;
            }
        };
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

    private static void collectExistingLayers(Map<String,ModuleReference> target){
        try{
            ClassLoader cl=Thread.currentThread().getContextClassLoader();
            Class<?> launcher=Class.forName("cpw.mods.modlauncher.Launcher",false,cl);
            Object inst=launcher.getField("INSTANCE").get(null);
            if(inst==null)return;
            Object mgrObj=launcher.getMethod("findLayerManager").invoke(inst);
            if(!(mgrObj instanceof Optional)||!((Optional<?>)mgrObj).isPresent())return;
            Object mgr=((Optional<?>)mgrObj).get();
            Class<?> layerEnum=Class.forName("cpw.mods.modlauncher.api.IModuleLayerManager$Layer",false,
                    mgr.getClass().getClassLoader());
            java.lang.reflect.Method getLayer=mgr.getClass().getMethod("getLayer",layerEnum);
            for(Object constant:layerEnum.getEnumConstants()){
                Object layerObj=getLayer.invoke(mgr,constant);
                if(layerObj instanceof Optional&&((Optional<?>)layerObj).isPresent()){
                    ModuleLayer ml=(ModuleLayer)((Optional<?>)layerObj).get();
                    collect(ml.configuration(),target);
                }
            }
        }catch(Throwable ignored){}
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

    private static boolean exportsAnyPackage(ModuleDescriptor parent,Set<String> refPackages){
        if(parent.isAutomatic()){
            for(String pkg:parent.packages())if(refPackages.contains(pkg))return true;
            return false;
        }
        for(ModuleDescriptor.Exports export:parent.exports())
            if(export.targets().isEmpty()&&refPackages.contains(export.source()))return true;
        return false;
    }

    private static Path archive(ModuleReference reference){
        URI location=reference.location().orElse(null);
        if(location==null)return null;
        return ArchiveSource.physical(location.toString());
    }
}
