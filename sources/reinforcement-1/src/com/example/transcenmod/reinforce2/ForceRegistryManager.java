package com.example.transcenmod.reinforce2;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.FilePackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.event.AddPackFindersEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.loading.FMLPaths;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.IForgeRegistry;
import net.minecraftforge.registries.RegisterEvent;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.Type;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InvokeDynamicInsnNode;
import org.objectweb.asm.tree.LdcInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.TypeInsnNode;

public final class ForceRegistryManager {
    private static final String DEFERRED = "Lnet/minecraftforge/registries/DeferredRegister;";
    private static final Set<String> RESERVED_NAMESPACES = new HashSet<String>(
            java.util.Arrays.asList("minecraft", "forge", "realms", "transcenmod"));
    private static final List<Path> PACKS = new ArrayList<Path>();
    private static final Set<String> REGISTERED_ITEM_KEYS = new HashSet<String>();
    private static final Map<ResourceLocation, Boolean> PENDING_ITEMS = new LinkedHashMap<ResourceLocation, Boolean>();
    private static final Map<ResourceLocation, List<ResourceLocation>> PENDING_TABS = new LinkedHashMap<ResourceLocation, List<ResourceLocation>>();
    private static boolean installed;

    static final class Definition {
        String id;
        String implementation;
        String literal;
        boolean food;
    }

    static final class Metadata {
        String parent;
        final List<String> names = new ArrayList<String>();
        boolean food;
    }

    static final class Plan {
        String namespace;
        String field;
        String kind;
        final List<Definition> entries = new ArrayList<Definition>();
    }

    private ForceRegistryManager() {}

    public static synchronized void install(IEventBus modBus) {
        if (installed || modBus == null) return;
        installed = true;
        try {
            Path modsDir = FMLPaths.MODSDIR.get();
            Class<?> layer = Class.forName("transcen.reinforced.ReinforcedLayer", true, null);
            layer.getMethod("transcenScanMods", Path.class).invoke(null, modsDir);
            boolean forceAll = Boolean.TRUE.equals(layer.getMethod("transcenForceRegisterAll").invoke(null));
            @SuppressWarnings("unchecked")
            List<String> offendingPaths = (List<String>) layer.getMethod("transcenOffendingPaths").invoke(null);

            Set<Path> targets = new LinkedHashSet<Path>();
            if (offendingPaths != null) {
                for (String p : offendingPaths) {
                    Path path = Paths.get(p);
                    if (Files.isRegularFile(path)) targets.add(path);
                }
            }
            if (forceAll && Files.isDirectory(modsDir)) {
                List<Path> allJars = new ArrayList<Path>();
                try (DirectoryStream<Path> ds = Files.newDirectoryStream(modsDir, "*.jar")) {
                    for (Path jar : ds) {
                        if (Files.isRegularFile(jar)) allJars.add(jar);
                    }
                }
                Collections.sort(allJars);
                for (Path jar : allJars) {
                    if (!isOwnArchive(jar)) targets.add(jar);
                }
            }

            if (targets.isEmpty()) {
                System.err.println("[transcen-force-registry] No target mods queued (noForceRegistry=" + (!forceAll) + ")");
                return;
            }

            for (Path jar : targets) {
                try {
                    inspectAndRegister(jar, modBus);
                } catch (Throwable singleErr) {
                    System.err.println("[transcen-force-registry] Skipped jar=" + jar.getFileName() + ": " + singleErr);
                }
            }
            if (!PENDING_ITEMS.isEmpty() || !PENDING_TABS.isEmpty()) {
                modBus.addListener(EventPriority.LOWEST, false, RegisterEvent.class, ForceRegistryManager::onRegister);
            }
            if (!PACKS.isEmpty()) {
                modBus.addListener(EventPriority.NORMAL, false, AddPackFindersEvent.class, ForceRegistryManager::packFinders);
            }
        } catch (Throwable failure) {
            System.err.println("[transcen-force-registry] Installation warning: " + failure);
        }
    }

    private static void onRegister(RegisterEvent event) {
        if (ForgeRegistries.Keys.ITEMS.equals(event.getRegistryKey())) {
            IForgeRegistry<Item> registry = event.getForgeRegistry();
            if (registry == null) return;
            int registered = 0;
            for (Map.Entry<ResourceLocation, Boolean> entry : PENDING_ITEMS.entrySet()) {
                ResourceLocation rl = entry.getKey();
                if (registry.containsKey(rl)) continue;
                final boolean isFood = Boolean.TRUE.equals(entry.getValue());
                event.register(ForgeRegistries.Keys.ITEMS, rl, () -> {
                    Item.Properties props = new Item.Properties();
                    if (isFood) {
                        props.m_41489_(new FoodProperties.Builder().m_38760_(4).m_38758_(0.3F).m_38767_());
                    }
                    return new Item(props);
                });
                registered++;
            }
            if (registered > 0) {
                System.err.println("[transcen-force-registry] Registered " + registered + " missing passive item(s) at LOWEST priority");
            }
        } else if (Registries.f_279569_.equals(event.getRegistryKey())) {
            Registry<CreativeModeTab> registry = event.getVanillaRegistry();
            int registered = 0;
            for (Map.Entry<ResourceLocation, List<ResourceLocation>> entry : PENDING_TABS.entrySet()) {
                ResourceLocation tabRl = entry.getKey();
                if (registry != null && registry.m_7804_(tabRl)) continue;
                final List<ResourceLocation> itemIds = entry.getValue();
                final String ns = tabRl.m_135827_();
                final String tabId = tabRl.m_135815_();
                event.register(Registries.f_279569_, tabRl, () -> CreativeModeTab.builder()
                        .m_257941_(Component.m_237115_("itemGroup." + ns + "." + tabId))
                        .m_257737_(() -> {
                            for (ResourceLocation id : itemIds) {
                                Item item = ForgeRegistries.ITEMS.getValue(id);
                                if (item != null) return new ItemStack(item);
                            }
                            return ItemStack.f_41583_;
                        })
                        .m_257501_((params, output) -> {
                            for (ResourceLocation id : itemIds) {
                                Item item = ForgeRegistries.ITEMS.getValue(id);
                                if (item != null) output.m_246326_(item);
                            }
                        })
                        .m_257652_());
                registered++;
            }
            if (registered > 0) {
                System.err.println("[transcen-force-registry] Registered " + registered + " missing passive creative tab(s)");
            }
        }
    }

    private static boolean isOwnArchive(Path jar) {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            return zip.getEntry("com/example/transcenmod/TranscenMod.class") != null
                    || zip.getEntry("transcen/boot/ReinforcedBoot.class") != null
                    || zip.getEntry("transcen/reinforced-runtime.jar.txt") != null;
        } catch (IOException ignored) {
            return true;
        }
    }

    public static List<Plan> scanJarPlans(Path jarPath) throws IOException {
        List<Plan> allPlans = new ArrayList<Plan>();
        Map<String, Metadata> metaMap = new HashMap<String, Metadata>();
        Map<String, byte[]> assets = new TreeMap<String, byte[]>();
        try (ZipFile zip = new ZipFile(jarPath.toFile())) {
            scanZip(zip, allPlans, metaMap, assets);
        }
        return allPlans;
    }

    private static void inspectAndRegister(Path jarPath, IEventBus modBus) throws IOException {
        List<Plan> allPlans = new ArrayList<Plan>();
        Map<String, Metadata> metaMap = new HashMap<String, Metadata>();
        Map<String, byte[]> assets = new TreeMap<String, byte[]>();
        try (ZipFile zip = new ZipFile(jarPath.toFile())) {
            scanZip(zip, allPlans, metaMap, assets);
        }
        if (allPlans.isEmpty()) return;

        boolean registeredAny = false;
        for (Plan plan : allPlans) {
            if (!"items".equals(plan.kind)) continue;
            if (RESERVED_NAMESPACES.contains(plan.namespace)) continue;

            for (Definition def : plan.entries) {
                String impl = def.implementation;
                int depth = 0;
                while (impl != null && depth++ < 16) {
                    Metadata md = metaMap.get(impl);
                    if (md == null) break;
                    def.food |= md.food;
                    impl = md.parent;
                }
            }

            normalizeResources(assets, plan, allPlans, metaMap);

            List<ResourceLocation> queuedForPlan = new ArrayList<ResourceLocation>();
            for (Definition def : plan.entries) {
                String key = plan.namespace + ":" + def.id;
                if (!REGISTERED_ITEM_KEYS.add(key)) continue;
                ResourceLocation rl = new ResourceLocation(plan.namespace, def.id);
                PENDING_ITEMS.put(rl, Boolean.valueOf(def.food));
                queuedForPlan.add(rl);
            }
            if (queuedForPlan.isEmpty()) continue;
            registeredAny = true;

            List<Definition> tabs = new ArrayList<Definition>();
            for (Plan p : allPlans) {
                if ("tabs".equals(p.kind) && plan.namespace.equals(p.namespace)) {
                    tabs.addAll(p.entries);
                }
            }
            if (tabs.isEmpty()) {
                Definition fallbackTab = new Definition();
                fallbackTab.id = plan.namespace;
                tabs.add(fallbackTab);
            }
            for (Definition tabDef : tabs) {
                ResourceLocation tabRl = new ResourceLocation(plan.namespace, tabDef.id);
                PENDING_TABS.putIfAbsent(tabRl, new ArrayList<ResourceLocation>(queuedForPlan));
            }
            System.err.println("[transcen-force-registry] Queued passive registration namespace=" + plan.namespace
                    + " items=" + queuedForPlan.size() + " tabs=" + tabs.size() + " source-code-executed=false");
        }

        if (!registeredAny) return;
        Path cacheDir = FMLPaths.GAMEDIR.get().resolve("transcen-reinforce2-cache");
        Files.createDirectories(cacheDir);
        Path packZip = cacheDir.resolve("passive-items-"
                + Integer.toHexString(jarPath.toAbsolutePath().toString().hashCode()) + ".zip");
        putUtf8(assets, "pack.mcmeta", "{\"pack\":{\"pack_format\":15,\"description\":\"Recovered passive item appearances\"}}");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(packZip))) {
            for (Map.Entry<String, byte[]> entry : assets.entrySet()) {
                zos.putNextEntry(new ZipEntry(entry.getKey()));
                zos.write(entry.getValue());
                zos.closeEntry();
            }
        }
        PACKS.add(packZip);
    }

    private static void scanZip(ZipFile zip, List<Plan> allPlans, Map<String, Metadata> metaMap,
                                Map<String, byte[]> assets) throws IOException {
        Map<String, Set<String>> assetItemsByNs = new LinkedHashMap<String, Set<String>>();
        Enumeration<? extends ZipEntry> entries = zip.entries();
        while (entries.hasMoreElements()) {
            ZipEntry entry = entries.nextElement();
            if (entry.isDirectory()) continue;
            String name = entry.getName();
            if (isSafeAsset(name)) {
                byte[] data = readEntry(zip, entry);
                assets.put(name, data);
                collectAssetItemId(name, assetItemsByNs);
            } else if (name.endsWith(".class") && !name.startsWith("META-INF/")) {
                ClassNode node = new ClassNode();
                try (InputStream in = zip.getInputStream(entry)) {
                    new ClassReader(in).accept(node, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
                } catch (Throwable ignored) {
                    continue;
                }
                allPlans.addAll(extractDeferredPlans(node));
                metaMap.put(node.name, extractMetadata(node));
            }
        }

        Map<String, Plan> existingItemPlans = new LinkedHashMap<String, Plan>();
        for (Plan p : allPlans) {
            if ("items".equals(p.kind)) existingItemPlans.put(p.namespace, p);
        }
        for (Map.Entry<String, Set<String>> e : assetItemsByNs.entrySet()) {
            String ns = e.getKey();
            if (RESERVED_NAMESPACES.contains(ns) || !ns.matches("[a-z0-9_.-]+")) continue;
            Plan plan = existingItemPlans.get(ns);
            Set<String> seen = new HashSet<String>();
            if (plan == null) {
                plan = new Plan();
                plan.namespace = ns;
                plan.kind = "items";
                plan.field = "ASSETS_SCAN";
                allPlans.add(plan);
                existingItemPlans.put(ns, plan);
            } else {
                for (Definition d : plan.entries) seen.add(d.id);
            }
            for (String itemId : e.getValue()) {
                if (itemId.matches("[a-z0-9_./-]+") && seen.add(itemId)) {
                    Definition d = new Definition();
                    d.id = itemId;
                    plan.entries.add(d);
                }
            }
        }
        allPlans.removeIf(p -> p.namespace == null || RESERVED_NAMESPACES.contains(p.namespace) || p.entries.isEmpty());
    }

    private static void collectAssetItemId(String entryName, Map<String, Set<String>> out) {

        if (!entryName.startsWith("assets/") || !entryName.endsWith(".json")) return;
        int nsEnd = entryName.indexOf('/', 7);
        if (nsEnd <= 7) return;
        String ns = entryName.substring(7, nsEnd);
        String prefix = "assets/" + ns + "/models/item/";
        if (!entryName.startsWith(prefix)) return;
        String id = entryName.substring(prefix.length(), entryName.length() - 5);
        if (id.isEmpty() || id.contains("/")) return;
        out.computeIfAbsent(ns, k -> new LinkedHashSet<String>()).add(id);
    }

    private static List<Plan> extractDeferredPlans(ClassNode node) {
        Map<String, Plan> byField = new LinkedHashMap<String, Plan>();
        for (FieldNode f : node.fields) {
            if ((f.access & Opcodes.ACC_STATIC) == 0 || f.signature == null || !DEFERRED.equals(f.desc)) continue;
            String kind = f.signature.contains("<Lnet/minecraft/world/item/Item;") ? "items"
                    : f.signature.contains("<Lnet/minecraft/world/item/CreativeModeTab;") ? "tabs" : null;
            if (kind == null) continue;
            Plan p = new Plan();
            p.field = f.name;
            p.kind = kind;
            byField.put(f.name, p);
        }
        if (byField.isEmpty()) return Collections.emptyList();

        Map<String, MethodNode> methodsByKey = new HashMap<String, MethodNode>();
        for (MethodNode m : node.methods) methodsByKey.put(m.name + m.desc, m);

        for (MethodNode m : node.methods) {
            if (!"<clinit>".equals(m.name)) continue;
            String lastString = null;
            Plan currentPlan = null;
            Definition currentDef = null;
            for (AbstractInsnNode insn : m.instructions.toArray()) {
                if (insn instanceof LdcInsnNode) {
                    Object cst = ((LdcInsnNode) insn).cst;
                    if (cst instanceof String) {
                        if (currentPlan == null) {
                            lastString = (String) cst;
                        } else if (currentDef == null) {
                            currentDef = new Definition();
                            currentDef.id = (String) cst;
                        }
                    } else if (cst instanceof Type && currentDef != null && ((Type) cst).getSort() == Type.OBJECT) {
                        currentDef.implementation = ((Type) cst).getInternalName();
                    }
                } else if (insn instanceof FieldInsnNode) {
                    FieldInsnNode fi = (FieldInsnNode) insn;
                    if (!node.name.equals(fi.owner) || !byField.containsKey(fi.name)) continue;
                    if (fi.getOpcode() == Opcodes.PUTSTATIC) {
                        byField.get(fi.name).namespace = lastString;
                        currentPlan = null;
                        currentDef = null;
                    } else if (fi.getOpcode() == Opcodes.GETSTATIC) {
                        currentPlan = byField.get(fi.name);
                        currentDef = null;
                    }
                } else if (insn instanceof InvokeDynamicInsnNode && currentDef != null) {
                    Object[] bsmArgs = ((InvokeDynamicInsnNode) insn).bsmArgs;
                    if (bsmArgs != null) {
                        for (Object arg : bsmArgs) {
                            if (arg instanceof org.objectweb.asm.Handle) {
                                org.objectweb.asm.Handle h = (org.objectweb.asm.Handle) arg;
                                if ("<init>".equals(h.getName())) {
                                    currentDef.implementation = h.getOwner();
                                }
                                MethodNode lambda = methodsByKey.get(h.getName() + h.getDesc());
                                if (lambda != null) {
                                    for (AbstractInsnNode li : lambda.instructions.toArray()) {
                                        if (li instanceof TypeInsnNode && li.getOpcode() == Opcodes.NEW) {
                                            currentDef.implementation = ((TypeInsnNode) li).desc;
                                        } else if (li instanceof LdcInsnNode && ((LdcInsnNode) li).cst instanceof String) {
                                            currentDef.literal = (String) ((LdcInsnNode) li).cst;
                                        }
                                    }
                                }
                            }
                        }
                    }
                } else if (insn instanceof MethodInsnNode) {
                    MethodInsnNode mi = (MethodInsnNode) insn;
                    if ("net/minecraftforge/registries/DeferredRegister".equals(mi.owner)
                            && "register".equals(mi.name)
                            && mi.desc.startsWith("(Ljava/lang/String;Ljava/util/function/Supplier;)")) {
                        if (currentPlan != null && currentDef != null && currentDef.id != null
                                && currentDef.id.matches("[a-z0-9_./-]+")) {
                            currentPlan.entries.add(currentDef);
                        }
                        currentPlan = null;
                        currentDef = null;
                    }
                }
            }
        }

        List<Plan> valid = new ArrayList<Plan>();
        for (Plan p : byField.values()) {
            if (p.namespace != null && p.namespace.matches("[a-z0-9_.-]+") && !p.entries.isEmpty()) {
                valid.add(p);
            }
        }
        return valid;
    }

    private static Metadata extractMetadata(ClassNode node) {
        Metadata md = new Metadata();
        md.parent = node.superName;
        for (MethodNode m : node.methods) {
            for (AbstractInsnNode insn : m.instructions.toArray()) {
                if (insn instanceof MethodInsnNode && ((MethodInsnNode) insn).desc.contains("Lnet/minecraft/world/food/FoodProperties;")) {
                    md.food = true;
                }
                if (m.desc.startsWith("(Lnet/minecraft/world/item/ItemStack;)L")
                        && insn instanceof LdcInsnNode && ((LdcInsnNode) insn).cst instanceof String) {
                    md.names.add((String) ((LdcInsnNode) insn).cst);
                }
            }
        }
        return md;
    }

    private static void normalizeResources(Map<String, byte[]> assets, Plan itemPlan,
                                           List<Plan> allPlans, Map<String, Metadata> metaMap) {
        String nsPrefix = "assets/" + itemPlan.namespace + "/";
        for (String path : new ArrayList<String>(assets.keySet())) {
            if (!path.startsWith(nsPrefix + "lang/") || !path.endsWith(".json")) continue;
            JsonObject lang = parseJson(assets.get(path));
            for (Definition def : itemPlan.entries) {
                String key = "item." + itemPlan.namespace + "." + def.id;
                if (lang.has(key)) continue;
                String resolved = null;
                String impl = def.implementation;
                int depth = 0;
                while (impl != null && resolved == null && depth++ < 16) {
                    Metadata md = metaMap.get(impl);
                    if (md == null) break;
                    for (String candidate : md.names) {
                        if (lang.has(candidate)) {
                            resolved = lang.get(candidate).getAsString();
                            break;
                        }
                    }
                    impl = md.parent;
                }
                String blockKey = "block." + itemPlan.namespace + "." + def.id;
                if (resolved == null && lang.has(blockKey)) {
                    resolved = lang.get(blockKey).getAsString();
                }
                if (resolved == null && def.literal != null && !def.literal.contains(":")) {
                    resolved = def.literal;
                }
                if (resolved == null) {
                    resolved = def.id.replace('_', ' ');
                }
                lang.addProperty(key, resolved);
            }
            for (Plan p : allPlans) {
                if (!"tabs".equals(p.kind) || !itemPlan.namespace.equals(p.namespace)) continue;
                for (Definition tab : p.entries) {
                    String tabKey = "itemGroup." + itemPlan.namespace + "." + tab.id;
                    if (!lang.has(tabKey)) {
                        lang.addProperty(tabKey, tab.id.replace('_', ' '));
                    }
                }
            }
            putUtf8(assets, path, lang.toString());
        }

        for (Definition def : itemPlan.entries) {
            String modelPath = nsPrefix + "models/item/" + def.id + ".json";
            JsonObject model = assets.containsKey(modelPath) ? parseJson(assets.get(modelPath)) : new JsonObject();
            boolean builtinEntity = model.has("parent")
                    && model.get("parent").getAsString().contains("builtin/entity");
            if (model.has("loader")) model.remove("loader");
            if (builtinEntity || !model.has("parent")) {
                String matchedTexture = findMatchingTexture(assets, nsPrefix, def.id);
                model = new JsonObject();
                model.addProperty("parent", "minecraft:item/generated");
                JsonObject textures = new JsonObject();
                if (matchedTexture != null) {
                    String normalizedTexPath = nsPrefix + "textures/reinforce2/" + def.id + ".png";
                    assets.put(normalizedTexPath, assets.get(matchedTexture));
                    textures.addProperty("layer0", itemPlan.namespace + ":reinforce2/" + def.id);
                } else {
                    textures.addProperty("layer0", "minecraft:item/paper");
                }
                model.add("textures", textures);
            }
            if (model.has("fluid")) {
                String fluid = model.get("fluid").getAsString();
                int colon = fluid.indexOf(':');
                String fluidName = colon >= 0 ? fluid.substring(colon + 1) : fluid;
                model = new JsonObject();
                model.addProperty("parent", "minecraft:item/generated");
                JsonObject textures = new JsonObject();
                textures.addProperty("layer0", "minecraft:item/" + fluidName + "_bucket");
                model.add("textures", textures);
            }
            putUtf8(assets, modelPath, model.toString());
        }
    }

    private static String findMatchingTexture(Map<String, byte[]> assets, String nsPrefix, String itemId) {
        String target = simple(itemId);
        for (String path : assets.keySet()) {
            if (!path.startsWith(nsPrefix) || !path.endsWith(".png")) continue;
            int slash = path.lastIndexOf('/');
            String base = path.substring(slash + 1, path.length() - 4);
            if (simple(base).equals(target)) return path;
        }
        return null;
    }

    private static String simple(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private static boolean isSafeAsset(String name) {
        if (!name.startsWith("assets/") || name.endsWith("/")) return false;
        if (name.contains("..") || name.contains("\\")) return false;
        String lower = name.toLowerCase(Locale.ROOT);
        return !lower.endsWith(".dll") && !lower.endsWith(".exe") && !lower.endsWith(".class");
    }

    private static byte[] readEntry(ZipFile zip, ZipEntry entry) throws IOException {
        try (InputStream in = zip.getInputStream(entry);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
            return out.toByteArray();
        }
    }

    private static JsonObject parseJson(byte[] bytes) {
        try {
            JsonElement el = JsonParser.parseString(new String(bytes, StandardCharsets.UTF_8));
            return el != null && el.isJsonObject() ? el.getAsJsonObject() : new JsonObject();
        } catch (Throwable ignored) {
            return new JsonObject();
        }
    }

    private static void putUtf8(Map<String, byte[]> map, String key, String content) {
        map.put(key, content.getBytes(StandardCharsets.UTF_8));
    }

    private static void packFinders(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.CLIENT_RESOURCES) return;
        for (Path packPath : PACKS) {
            event.addRepositorySource(consumer -> {
                String id = "transcen_force_registry_" + Integer.toHexString(packPath.toString().hashCode());
                Pack pack = Pack.m_245429_(
                        id,
                        Component.m_237113_("Transcen Proxy Registry Resources"),
                        true,
                        name -> new FilePackResources(name, packPath.toFile(), false),
                        PackType.CLIENT_RESOURCES,
                        Pack.Position.TOP,
                        PackSource.f_10527_
                );
                if (pack != null) consumer.accept(pack);
            });
        }
    }
}
