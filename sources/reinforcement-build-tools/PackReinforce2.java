import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Arrays;
import java.util.Set;

final class PackReinforce2 {
    public static void main(String[] args) throws Exception {
        var outer = TranscenPackage.read(Files.readAllBytes(Path.of(args[0])));
        var runtime = TranscenPackage.read(outer.get("transcen/reinforced-runtime.jar.txt"));
        if (!outer.containsKey("transcen/body.zip") || outer.containsKey("payload-mod.jar.txt"))
            throw new IllegalArgumentException("Full encrypted release required");

        runtime.keySet().removeIf(name -> name.startsWith("transcen/reinforced/reinforce2/")
                || name.startsWith("transcen/reinforced/strings/"));
        var owners = Set.of("transcen/reinforced/ReinforcedLayer", "transcen/reinforced/TranscenOrigins",
                "transcen/reinforced/TranscenOwnRepair", "transcen/reinforced/TranscenLens",
                "transcen/reinforced/RestartAgentOptions", "transcen/reinforced/TranscenRestartBridge",
                "transcen/reinforced/TranscenRestartSupervisor",
                "transcen/reinforced/TranscenArmor", "transcen/reinforced/TranscenRewrite",
                "transcen/reinforced/reinforce2/StartupIntegrity",
                "transcen/reinforced/reinforce2/TransformLookupGate",
                "transcen/reinforced/reinforce2/ServiceTransformPolicy",
                "transcen/reinforced/reinforce2/OwnTargetPolicy",
                "transcen/reinforced/reinforce2/ArchiveSource",
                "transcen/reinforced/reinforce2/ExitPolicy",
                "transcen/reinforced/reinforce2/PlatformMixinTargetsData",
                "transcen/reinforced/reinforce2/StartupCapabilityPolicy",
                "transcen/reinforced/reinforce2/MixinAdmissionPolicy",
                "transcen/reinforced/reinforce2/OwnMixinData",
                "transcen/reinforced/reinforce2/ThreadStartPolicy",
                "transcen/reinforced/reinforce2/UnsafeEntryPolicy",
                "transcen/reinforced/reinforce2/ModuleResolutionPolicy",
                "transcen/reinforced/TranscenReturn", "transcen/reinforced/reinforce2/NativeGate",
                "transcen/reinforced/reinforce2/NativeLoadRewrite");
        var extraOwners=new java.util.HashSet<String>(owners);
        extraOwners.add("transcen/reinforced/reinforce2/CoremodAdmissionPolicy");
        extraOwners.add("transcen/reinforced/reinforce2/NativeStartupContinuation");
        extraOwners.add("transcen/reinforced/reinforce2/NativeStepRewrite");
        extraOwners.add("transcen/reinforced/reinforce2/NativeReferencePolicy");
        extraOwners.add("transcen/reinforced/reinforce2/ForgeFailurePolicy");
        extraOwners.add("transcen/reinforced/TranscenReceiverFrames");
        extraOwners.add("transcen/reinforced/TranscenRewriteAnalysis");
        extraOwners.add("transcen/reinforced/TranscenKlass");
        extraOwners.add("transcen/reinforced/reinforce2/InstrumentationTransformPolicy");
        extraOwners.add("transcen/reinforced/reinforce2/ProcessStartPolicy");
        extraOwners.add("transcen/reinforced/reinforce2/RuntimeConfiguration");
        extraOwners.add("transcen/reinforced/reinforce2/UnsafeSelection");
        extraOwners.add("transcen/reinforced/TranscenArrayDefense");
        extraOwners.add("transcen/reinforced/TranscenOriginsData");
        extraOwners.add("transcen/reinforced/Defense");
        extraOwners.add("transcen/reinforced/TranscenDeferred");
        extraOwners.add("transcen/reinforced/reinforce2/NeutralReturn");
        extraOwners.add("transcen/reinforced/reinforce2/TargetedModCountermeasure");
        extraOwners.add("transcen/reinforced/TranscenCells");
        extraOwners.add("transcen/reinforced/TranscenCensus");
        extraOwners.add("transcen/reinforced/TranscenCommandViews");
        extraOwners.add("transcen/reinforced/TranscenFinality");
        extraOwners.add("transcen/reinforced/TranscenIdentityMap");
        extraOwners.add("transcen/reinforced/TranscenRecords");
        extraOwners.add("transcen/reinforced/TranscenRestartRewrite");
        extraOwners.add("transcen/reinforced/SrParasitesGuard");
        var found = new java.util.HashSet<String>();
        Path classes = Path.of(args[1]);
        String locator = "transcen/boot/ServiceModLocator.class";
        if (!outer.containsKey(locator)) throw new IllegalStateException("Forge window mod locator missing");
        for(String boot:java.util.List.of("ServiceModLocator","ReinforcedBoot","RestartContinuation","ReleaseConfiguration","TranscenJarLauncher","JarEntryTrampoline")){
            String prefix="transcen/boot/"+boot;
            outer.keySet().removeIf(k->k.equals(prefix+".class")||k.startsWith(prefix+"$"));
            try(var stream=Files.list(classes.resolve("transcen/boot"))){
                for(var file:stream.filter(p->p.toString().endsWith(".class")).sorted().toList()){
                    String entry="transcen/boot/"+file.getFileName().toString();
                    if(entry.equals(prefix+".class")||entry.startsWith(prefix+"$"))outer.put(entry,Files.readAllBytes(file));
                }
            }
        }
        Path bootR2 = classes.resolve("transcen/boot/reinforce2");
        if (Files.isDirectory(bootR2)) {
            outer.keySet().removeIf(k -> k.startsWith("transcen/boot/reinforce2/") && k.endsWith(".class"));
            try (var stream = Files.list(bootR2)) {
                for (var file : stream.filter(p -> p.toString().endsWith(".class")).sorted().toList()) {
                    outer.put("transcen/boot/reinforce2/" + file.getFileName().toString(), Files.readAllBytes(file));
                }
            }
        }
        String spiPath = "META-INF/services/net.minecraftforge.fml.loading.ImmediateWindowProvider";
        String providerEntry = outer.containsKey(spiPath)
                ? new String(outer.get(spiPath), java.nio.charset.StandardCharsets.UTF_8).trim().replace('.', '/') + ".class"
                : "transcen/boot/WindowProvider.class";
        if (!outer.containsKey(providerEntry)) throw new IllegalStateException("IWP provider class missing: " + providerEntry);
        outer.put(providerEntry, hardenWindowProviderIntegrity(decryptOnlyProvider(outer.get(providerEntry))));
        if (outer.containsKey("transcen/boot/NativeAccess.class")) {
            outer.put("transcen/boot/NativeAccess.class", skipLegacyNativeWhenReinforced(outer.get("transcen/boot/NativeAccess.class")));
        }
        if(args.length>4&&!args[4].isEmpty())renameMetadata(outer,runtime,args[4]);
        updateAndWeaveBody(outer,runtime,classes);
        fixBodyLambdaSrgNames(outer,runtime);
        rebuildOwnBaseline(outer,runtime);
        runtime.keySet().removeIf(entry -> {
            if (!entry.endsWith(".class")) return false;
            String n = entry.substring(0, entry.length() - 6);
            int d = n.indexOf('$');
            return extraOwners.contains(d < 0 ? n : n.substring(0, d));
        });
        try (var stream = Files.walk(classes.resolve("transcen/reinforced"))) {
            for (var file : stream.filter(p -> p.toString().endsWith(".class")).sorted().toList()) {
                String entry = classes.relativize(file).toString().replace('\\', '/');
                String name = entry.substring(0, entry.length() - 6);
                int nested = name.indexOf('$');
                String owner = nested < 0 ? name : name.substring(0, nested);
                if (extraOwners.contains(owner)) {
                    runtime.put(entry, TranscenPackage.shade(Files.readAllBytes(file)));
                    found.add(owner);
                }
            }
        }
        if (!found.equals(extraOwners)) throw new IllegalStateException("Protection classes missing");
        var analysis = TranscenPackage.read(Files.readAllBytes(Path.of(args[3])));
        for(var entry:analysis.entrySet())
            if(entry.getKey().startsWith("org/objectweb/asm/tree/analysis/")&&entry.getKey().endsWith(".class"))
                runtime.put(entry.getKey().replace("org/objectweb/asm/","transcen/reinforced/asm/"),TranscenPackage.shade(entry.getValue()));
        renameIwpBucketZero(outer,runtime);
        var catalogImages=new java.util.TreeMap<String,byte[]>();
        catalogImages.putAll(TranscenPackage.read(runtime.get("transcen/own-baseline.jar.txt")));
        try(var zip=new net.lingala.zip4j.io.inputstream.ZipInputStream(
                new java.io.ByteArrayInputStream(outer.get("transcen/body.zip")),
                PackageBodyArchive.hexPassword(outer.get("transcen/body.sha256")))) {
            if(zip.getNextEntry()==null)throw new IllegalStateException("Missing body entry");
            byte[] body=zip.readAllBytes();
            if(!java.security.MessageDigest.isEqual(java.security.MessageDigest.getInstance("SHA-256").digest(body),outer.get("transcen/body.sha256")))
                throw new IllegalStateException("Body catalog identity mismatch");
            var bodyEntries=TranscenPackage.read(body);
            catalogImages.putAll(bodyEntries);
            var ownConfigs=new java.util.TreeMap<String,String>();
            for(var entry:bodyEntries.entrySet())if(entry.getKey().endsWith(".mixins.json"))
                ownConfigs.put(entry.getKey(),java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(entry.getValue())));
            if(ownConfigs.isEmpty())throw new IllegalStateException("Own Mixin configurations missing");
            String owner="transcen/reinforced/reinforce2/OwnMixinData";
            var cw=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_FRAMES|org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
            cw.visit(52,org.objectweb.asm.Opcodes.ACC_FINAL|org.objectweb.asm.Opcodes.ACC_SUPER,owner,null,"java/lang/Object",null);
            var mv=cw.visitMethod(org.objectweb.asm.Opcodes.ACC_STATIC,"digest","(Ljava/lang/String;)Ljava/lang/String;",null,null);mv.visitCode();
            for(var entry:ownConfigs.entrySet()) {
                var next=new org.objectweb.asm.Label();mv.visitLdcInsn(entry.getKey());mv.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD,0);
                mv.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,"java/lang/String","equals","(Ljava/lang/Object;)Z",false);
                mv.visitJumpInsn(org.objectweb.asm.Opcodes.IFEQ,next);mv.visitLdcInsn(entry.getValue());mv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);mv.visitLabel(next);
            }
            mv.visitInsn(org.objectweb.asm.Opcodes.ACONST_NULL);mv.visitInsn(org.objectweb.asm.Opcodes.ARETURN);mv.visitMaxs(0,0);mv.visitEnd();cw.visitEnd();runtime.put(owner+".class",cw.toByteArray());
        }
        runtime.forEach((name,bytes)->{if(name.startsWith("transcen/reinforced/")&&!name.startsWith("transcen/reinforced/asm/"))catalogImages.put(name,bytes);});
        outer.forEach((name,bytes)->{if(name.startsWith("transcen/boot/"))catalogImages.put(name,bytes);});
        var symbols=new java.util.TreeSet<String>();
        for(var entry:catalogImages.entrySet())if(entry.getKey().endsWith(".class")) {
            new org.objectweb.asm.ClassReader(entry.getValue()).accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9) {
                String owner;
                @Override public void visit(int version,int access,String name,String signature,String parent,String[] interfaces){owner=name;symbols.add(owner+"\t");}
                @Override public org.objectweb.asm.MethodVisitor visitMethod(int access,String name,String desc,String signature,String[] exceptions){symbols.add(owner+"\t"+name);return null;}
                @Override public org.objectweb.asm.FieldVisitor visitField(int access,String name,String desc,String signature,Object value){symbols.add(owner+"\t"+name);return null;}
            },org.objectweb.asm.ClassReader.SKIP_CODE|org.objectweb.asm.ClassReader.SKIP_DEBUG|org.objectweb.asm.ClassReader.SKIP_FRAMES);
        }
        runtime.remove("transcen/own-target-symbols.txt");
        String symbolsClass="transcen/reinforced/reinforce2/OwnTargetSymbolsData";
        runtime.put(symbolsClass+".class",packSymbols(symbolsClass,symbols));
        outer.put("transcen/reinforced-runtime.jar.txt", TranscenPackage.zip(runtime));
        ensureMainClassManifest(outer);
        Files.write(Path.of(args[2]), TranscenPackage.zip(outer), StandardOpenOption.CREATE_NEW);
        System.out.println("Updated reinforce2 classes; IWP module name, body ZIP and body digest preserved");
    }

    private static byte[] obfuscateCoreModJs(String src) {

        int retIdx = src.lastIndexOf("return {");
        int endIdx = src.lastIndexOf("};");
        if (retIdx > 0 && endIdx > retIdx) {
            String body = src.substring(retIdx + "return {".length(), endIdx);
            StringBuilder mapInit = new StringBuilder("var _o={};");
            for (String rawLine : body.split("\\r?\\n")) {
                String line = rawLine.trim();
                if (line.isEmpty()) continue;
                if (line.endsWith(",")) line = line.substring(0, line.length() - 1).trim();
                int colon = line.indexOf(':');
                if (colon <= 0) throw new IllegalStateException("Unexpected coremod entry: " + line);
                String key = line.substring(0, colon).trim();
                String expr = line.substring(colon + 1).trim();
                mapInit.append("_o[").append(key).append("]=").append(expr).append(";");
            }
            mapInit.append("return _o;");
            src = src.substring(0, retIdx) + mapInit + src.substring(endIdx + 2);
        }

        java.util.List<String> pool = new java.util.ArrayList<>();
        java.util.Map<String, Integer> poolIdx = new java.util.HashMap<>();
        StringBuilder replaced = new StringBuilder(src.length());
        for (int i = 0; i < src.length(); i++) {
            char c = src.charAt(i);
            if (c == '"') {
                StringBuilder lit = new StringBuilder();
                i++;
                while (i < src.length()) {
                    char ch = src.charAt(i);
                    if (ch == '\\' && i + 1 < src.length()) {
                        char nx = src.charAt(++i);
                        if (nx == 'n') lit.append('\n');
                        else if (nx == 'r') lit.append('\r');
                        else if (nx == 't') lit.append('\t');
                        else lit.append(nx);
                    } else if (ch == '"') {
                        break;
                    } else {
                        lit.append(ch);
                    }
                    i++;
                }
                String val = lit.toString();
                Integer idx = poolIdx.get(val);
                if (idx == null) {
                    idx = Integer.valueOf(pool.size());
                    pool.add(val);
                    poolIdx.put(val, idx);
                }
                replaced.append("_d(").append(idx.intValue()).append(')');
            } else {
                replaced.append(c);
            }
        }
        String code = replaced.toString();

        String[] idents = new String[] {
                "ASMAPI", "Opcodes", "InsnList", "InsnNode", "VarInsnNode", "JumpInsnNode", "LabelNode", "FrameNode",
                "BANS_OWNER", "findModJar", "loadAgentEarly", "prependGuard", "makeObjectGuard",
                "makeSectionKeyGuard", "makeClientEntityRemovalGuard", "methodNode", "loadInsnsFn",
                "helperName", "helperDesc", "returnMode", "continueLabel", "targetClass", "varIndex",
                "ENT", "LIV", "CAP", "LOOKUP", "SEC_STORE", "SEC", "TICK_LIST", "CIMM",
                "PESM_CB", "PESM", "TESM_CB", "TESM", "SRV_CB", "CLI_CB", "CLI_LVL", "SCC", "CMAP", "TRACKED",
                "candidate", "command", "parts", "dirs", "mods", "list", "loader", "self", "patch", "insns",
                "node", "File", "System", "zip", "jar", "failure", "ignored"
        };
        for (int k = 0; k < idents.length; k++) {
            code = code.replaceAll("(?<![A-Za-z0-9_$.])" + java.util.regex.Pattern.quote(idents[k]) + "(?![A-Za-z0-9_$])", "_v" + k);
        }

        StringBuilder min = new StringBuilder(code.length());
        boolean prevSpace = false;
        for (int i = 0; i < code.length(); i++) {
            char c = code.charAt(i);
            if (c == '\r' || c == '\n' || c == '\t' || c == ' ') {
                if (!prevSpace && min.length() > 0) {
                    min.append(' ');
                    prevSpace = true;
                }
            } else {
                min.append(c);
                prevSpace = false;
            }
        }

        StringBuilder out = new StringBuilder();
        out.append("var _t=[");
        for (int idx = 0; idx < pool.size(); idx++) {
            if (idx > 0) out.append(',');
            out.append('[');
            String s = pool.get(idx);
            for (int j = 0; j < s.length(); j++) {
                if (j > 0) out.append(',');
                int key = 90 ^ ((idx * 37 + j * 13) & 255);
                out.append(s.charAt(j) ^ key);
            }
            out.append(']');
        }
        out.append("];function _d(i){var a=_t[i],s=\"\",j,k;for(j=0;j<a.length;j++){k=(90^((i*37+j*13)&255));s+=String.fromCharCode(a[j]^k);}return s;}");
        out.append(min);
        String finalJs = out.toString();
        if (finalJs.contains("//") || finalJs.contains("/*")) {
            throw new IllegalStateException("Obfuscated coremod JS contains forbidden comment token");
        }
        System.out.println("Obfuscated coremods/transcen_core.js: encryptedStrings=" + pool.size() + " size=" + finalJs.length());
        return finalJs.getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static void updateAndWeaveBody(java.util.Map<String,byte[]> outer,java.util.Map<String,byte[]> runtime,Path classes)throws Exception{
        byte[] oldDigest=outer.get("transcen/body.sha256"),body;
        try(var zip=new net.lingala.zip4j.io.inputstream.ZipInputStream(
                new java.io.ByteArrayInputStream(outer.get("transcen/body.zip")),
                PackageBodyArchive.hexPassword(oldDigest))){
            if(zip.getNextEntry()==null)throw new IllegalStateException("Missing encrypted body");
            body=zip.readAllBytes();
        }
        if(!java.security.MessageDigest.isEqual(java.security.MessageDigest.getInstance("SHA-256").digest(body),oldDigest))
            throw new SecurityException("Body digest mismatch before body weave");
        var inner=TranscenPackage.read(body);
        var baseline=TranscenPackage.read(runtime.get("transcen/own-baseline.jar.txt"));

        Path coreJsOverride=Path.of(System.getProperty("transcen.coremod.js",""));
        if(!System.getProperty("transcen.coremod.js","").isEmpty()&&Files.isRegularFile(coreJsOverride)){
            byte[] jsBytes=obfuscateCoreModJs(Files.readString(coreJsOverride,java.nio.charset.StandardCharsets.UTF_8));
            inner.put("coremods/transcen_core.js",jsBytes);
            baseline.put("coremods/transcen_core.js",jsBytes);
        }
        Path innerResDir=Path.of(System.getProperty("transcen.inner.resources",""));
        if(!System.getProperty("transcen.inner.resources","").isEmpty()&&Files.isDirectory(innerResDir)){
            for(String rel:java.util.List.of(
                    "assets/transcenmod/textures/entity/transcenzombie.png",
                    "assets/transcenmod/textures/entity/transcenzombie_eyes.png",
                    "assets/transcenmod/textures/item/transcen_clearer.png",
                    "assets/transcenmod/textures/item/transcen_clearer.png.mcmeta",
                    "assets/transcenmod/textures/item/end_of_srparasites.png",
                    "assets/transcenmod/textures/item/srp_save_voxels.png",
                    "assets/transcenmod/textures/item/bw_glint.png",
                    "assets/transcenmod/models/item/transcen_clearer.json",
                    "assets/transcenmod/models/item/end_of_srparasites.json",
                    "assets/transcenmod/shaders/core/end_of_srparasites.vsh",
                    "assets/transcenmod/shaders/core/end_of_srparasites.fsh",
                    "assets/transcenmod/shaders/core/end_of_srparasites.json",
                    "assets/transcenmod/shaders/core/end_of_srparasites_tooltip.vsh",
                    "assets/transcenmod/shaders/core/end_of_srparasites_tooltip.fsh",
                    "assets/transcenmod/shaders/core/end_of_srparasites_tooltip.json",
                    "assets/transcenmod/sounds.json",
                    "assets/transcenmod/sounds/item/tv_static.ogg",
                    "assets/transcenmod/lang/en_us.json",
                    "assets/transcenmod/lang/zh_cn.json")){
                Path asset=innerResDir.resolve(rel);
                if(!Files.isRegularFile(asset))throw new IllegalStateException("Missing inner resource: "+asset);
                inner.put(rel,Files.readAllBytes(asset));
            }
        }
        Path modClasses=classes.resolve("com/example/transcenmod");
        if(Files.isDirectory(modClasses)){
            var refreshOwners=java.util.Set.of(
                    "com/example/transcenmod/client/EndOfSrParasitesClient",
                    "com/example/transcenmod/client/EndOfSrParasitesRenderer",
                    "com/example/transcenmod/client/EndOfSrParasitesTooltipOverlay",
                    "com/example/transcenmod/client/SrParasitesAsyncSwordRenderer",
                    "com/example/transcenmod/client/OverlayMeshCache",
                    "com/example/transcenmod/client/TranscenBodyFrame",
                    "com/example/transcenmod/client/TranscenClearerClientExtensions",
                    "com/example/transcenmod/client/TranscenD3D",
                    "com/example/transcenmod/client/TranscenOffscreenOverlay",
                    "com/example/transcenmod/client/TranscenProjection",
                    "com/example/transcenmod/client/TranscenUiAccess",
                    "com/example/transcenmod/client/TranscenZombieRenderer",
                    "com/example/transcenmod/item/DeathItem",
                    "com/example/transcenmod/item/EndOfSrParasitesItem",
                    "com/example/transcenmod/item/EndOfSrParasitesName",
                    "com/example/transcenmod/item/SrParasitesDefense",
                    "com/example/transcenmod/item/TranscenClearerItem",
                    "com/example/transcenmod/item/TranscenItemEffects",
                    "com/example/transcenmod/network/ClearerPulsePacket",
                    "com/example/transcenmod/network/SrParasitesLeftClickPacket",
                    "com/example/transcenmod/reinforce2/ForceRegistryManager",
                    "com/example/transcenmod/reinforced/ReinforcedEvents"
            );
            inner.keySet().removeIf(k->{
                if(!k.endsWith(".class"))return false;
                String n=k.substring(0,k.length()-6);
                int d=n.indexOf('$');
                return refreshOwners.contains(d<0?n:n.substring(0,d));
            });
            baseline.keySet().removeIf(k->{
                if(!k.endsWith(".class"))return false;
                String n=k.substring(0,k.length()-6);
                int d=n.indexOf('$');
                return refreshOwners.contains(d<0?n:n.substring(0,d));
            });
            try(var stream=Files.walk(modClasses)){
                for(var file:stream.filter(p->p.toString().endsWith(".class")).sorted().toList()){
                    String entry=classes.relativize(file).toString().replace('\\','/');
                    String n=entry.substring(0,entry.length()-6);
                    int d=n.indexOf('$');
                    if(!refreshOwners.contains(d<0?n:n.substring(0,d)))continue;
                    byte[] clsBytes=Files.readAllBytes(file);
                    if(entry.equals("com/example/transcenmod/reinforced/ReinforcedEvents.class")){
                        clsBytes=optionalAugmentationBridge(clsBytes);
                    }
                    inner.put(entry,clsBytes);
                    baseline.put(entry,clsBytes);
                }
            }
        }

        String modKey="com/example/transcenmod/TranscenMod.class";
        byte[] modBytes=weaveTranscenModInstall(inner.get(modKey));
        inner.put(modKey,modBytes);baseline.put(modKey,modBytes);

        String clientKey="com/example/transcenmod/client/ClientEvents.class";
        byte[] clientBytes=decoupleRenderFromAllReturn(patchClientEventsSyncAndClearer(syncClientTickEyeClock(weaveClientWarningsAndCursor(weaveDeathScreenInit(weaveOffscreenRender(inner.get(clientKey)))))),5);
        inner.put(clientKey,clientBytes);baseline.put(clientKey,clientBytes);

        String bossBarKey="com/example/transcenmod/client/bar/TranscenBossBar.class";
        byte[] bossBarBytes=decoupleRenderFromAllReturn(inner.get(bossBarKey),1);
        inner.put(bossBarKey,bossBarBytes);baseline.put(bossBarKey,bossBarBytes);

        String levelMixinKey=inner.containsKey("com/example/transcenmod/mixin/mh.class")
                ?"com/example/transcenmod/mixin/mh.class"
                :"com/example/transcenmod/mixin/LevelRendererMixin.class";
        byte[] levelMixinBytes=patchDrainLeakedPoseStack(patchHideCloudsForSky(weaveAlignWorldFrame(inner.get(levelMixinKey))));
        inner.put(levelMixinKey,levelMixinBytes);baseline.put(levelMixinKey,levelMixinBytes);

        String meshKey="com/example/transcenmod/client/OverlayMeshCache.class";
        byte[] meshBytes=weaveRefreshOverlayMesh(inner.get(meshKey));
        inner.put(meshKey,meshBytes);baseline.put(meshKey,meshBytes);

        String allReturnKey="com/example/transcenmod/allreturn/AllReturn.class";
        byte[] allReturnBytes=weaveDeferUntilIntegratedLogin(inner.get(allReturnKey),true);
        inner.put(allReturnKey,allReturnBytes);baseline.put(allReturnKey,allReturnBytes);

        String eventsKey="com/example/transcenmod/event/TranscenEvents.class";
        byte[] eventsBytes=patchTranscenEventsRetaliation(weaveDeferUntilIntegratedLogin(inner.get(eventsKey),false));
        inner.put(eventsKey,eventsBytes);baseline.put(eventsKey,eventsBytes);

        String zombieKey="com/example/transcenmod/entity/TranscenZombie.class";
        byte[] zombieBytes=weaveTranscenZombie(inner.get(zombieKey));
        inner.put(zombieKey,zombieBytes);baseline.put(zombieKey,zombieBytes);

        String deathPktKey="com/example/transcenmod/network/DeathScreenPacket.class";
        byte[] deathPktBytes=patchDeathScreenPacket(inner.get(deathPktKey));
        inner.put(deathPktKey,deathPktBytes);baseline.put(deathPktKey,deathPktBytes);

        String nativeKey="com/example/transcenmod/nativebridge/NativeAccess.class";
        byte[] nativeBytes=patchLegacyNativeAccessAncientCode(inner.get(nativeKey),true);
        inner.put(nativeKey,nativeBytes);baseline.put(nativeKey,nativeBytes);

        byte[] packed=TranscenPackage.zip(inner);
        byte[] newDigest=java.security.MessageDigest.getInstance("SHA-256").digest(packed);
        outer.put("transcen/body.zip",PackageBodyArchive.encrypt(packed,newDigest));
        outer.put("transcen/body.sha256",newDigest);
        runtime.put("transcen/own-baseline.jar.txt",TranscenPackage.zip(baseline));
        System.out.println("Woven body.zip (ReinforcedEvents, Offscreen/D3D/UIAccess, TranscenZombie passive/no-fireball, NativeAccess cascade) newBodySha256="
                +java.util.HexFormat.of().formatHex(newDigest));
    }

    private static byte[] weaveTranscenModInstall(byte[] bytes){
        String effects="com/example/transcenmod/item/TranscenItemEffects";
        var node=new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(bytes).accept(node,0);
        for(var m:node.methods){
            if("<init>".equals(m.name)&&"()V".equals(m.desc)){
                boolean hasInstall=false,hasExtraItems=false;
                for(var ins:m.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c){
                        if(c.owner.equals("com/example/transcenmod/reinforced/ReinforcedEvents")&&c.name.equals("install"))hasInstall=true;
                        if(c.owner.equals(effects)&&c.name.equals("registerExtraItems"))hasExtraItems=true;
                    }
                }
                if(!hasExtraItems){
                    for(var ins:m.instructions.toArray()){
                        if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                                &&c.getOpcode()==org.objectweb.asm.Opcodes.INVOKESPECIAL
                                &&c.owner.equals("java/lang/Object")&&c.name.equals("<init>")){
                            m.instructions.insert(ins,new org.objectweb.asm.tree.MethodInsnNode(
                                    org.objectweb.asm.Opcodes.INVOKESTATIC,effects,"registerExtraItems","()V",false));
                            break;
                        }
                    }
                }
                if(!hasInstall){
                    for(var ins:m.instructions.toArray()){
                        if(ins.getOpcode()==org.objectweb.asm.Opcodes.RETURN){
                            m.instructions.insertBefore(ins,new org.objectweb.asm.tree.MethodInsnNode(
                                    org.objectweb.asm.Opcodes.INVOKESTATIC,
                                    "com/example/transcenmod/reinforced/ReinforcedEvents","install","()V",false));
                        }
                    }
                }
            }else if("setup".equals(m.name)&&"(Lnet/minecraftforge/fml/event/lifecycle/FMLCommonSetupEvent;)V".equals(m.desc)){
                boolean hasPkt=false;
                for(var ins:m.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                            &&c.owner.equals(effects)&&c.name.equals("registerExtraPackets")){hasPkt=true;break;}
                }
                if(!hasPkt){
                    for(var ins:m.instructions.toArray()){
                        if(ins.getOpcode()==org.objectweb.asm.Opcodes.RETURN){
                            m.instructions.insertBefore(ins,new org.objectweb.asm.tree.MethodInsnNode(
                                    org.objectweb.asm.Opcodes.INVOKESTATIC,effects,"registerExtraPackets","()V",false));
                        }
                    }
                }
            }else if("lambda$static$4".equals(m.name)
                    &&"(Lnet/minecraft/world/item/CreativeModeTab$ItemDisplayParameters;Lnet/minecraft/world/item/CreativeModeTab$Output;)V".equals(m.desc)){
                boolean hasTab=false;
                for(var ins:m.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                            &&c.owner.equals(effects)&&c.name.equals("populateCreativeTab")){hasTab=true;break;}
                }
                if(!hasTab){
                    for(var ins:m.instructions.toArray()){
                        if(ins.getOpcode()==org.objectweb.asm.Opcodes.RETURN){
                            var add=new org.objectweb.asm.tree.InsnList();
                            add.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,1));
                            add.add(new org.objectweb.asm.tree.MethodInsnNode(
                                    org.objectweb.asm.Opcodes.INVOKESTATIC,effects,"populateCreativeTab",
                                    "(Lnet/minecraft/world/item/CreativeModeTab$Output;)V",false));
                            m.instructions.insertBefore(ins,add);
                        }
                    }
                }
            }
        }
        var cw=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        node.accept(cw);
        return cw.toByteArray();
    }

    private static byte[] weaveOffscreenRender(byte[] bytes){
        String events="com/example/transcenmod/client/ClientEvents";
        String matrix="Lorg/joml/Matrix4f;";
        String zombie="Lcom/example/transcenmod/entity/TranscenZombie;";
        var node=new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(bytes).accept(node,0);
        for(var m:node.methods){
            if(!"renderOverlayBeforeSwap".equals(m.name)||!"()V".equals(m.desc))continue;
            for(var ins:m.instructions.toArray()){
                if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                        &&c.owner.equals("com/example/transcenmod/client/TranscenOffscreenOverlay")
                        &&c.name.equals("frame"))return bytes;
            }
        }
        var reader=new org.objectweb.asm.ClassReader(bytes);
        var writer=new org.objectweb.asm.ClassWriter(reader,org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        boolean[] added={false,false,false};
        reader.accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9,writer){
            @Override public org.objectweb.asm.MethodVisitor visitMethod(int access,String name,String desc,String sig,String[] ex){
                var method=super.visitMethod(access,name,desc,sig,ex);
                if(!"renderOverlayBeforeSwap".equals(name)||!"()V".equals(desc))return method;
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9,method){
                    private boolean refreshMesh=true;
                    @Override public void visitMethodInsn(int opcode,String owner,String name,String descriptor,boolean itf){
                        if(refreshMesh&&owner.equals("com/example/transcenmod/client/OverlayMeshCache")&&name.equals("hasMesh")){
                            refreshMesh=false;
                            added[1]=true;
                            super.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
                        }else if(owner.equals("com/mojang/blaze3d/vertex/PoseStack")&&name.equals("m_85837_")&&descriptor.equals("(DDD)V")){
                            added[2]=true;
                            super.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD,1);
                            super.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,"com/example/transcenmod/client/TranscenBodyFrame",
                                    "place","(Lcom/mojang/blaze3d/vertex/PoseStack;DDD"+zombie+")V",false);
                        }else if(owner.equals("net/minecraft/client/Minecraft")&&name.equals("m_91296_")&&descriptor.equals("()F")){
                            super.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,"com/example/transcenmod/client/TranscenBodyFrame",
                                    "partialTick","(Lnet/minecraft/client/Minecraft;)F",false);
                        }else if(owner.equals("com/example/transcenmod/entity/TranscenZombie")&&name.equals("m_146908_")&&descriptor.equals("()F")){
                            super.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,"com/example/transcenmod/client/TranscenBodyFrame",
                                    "yaw","("+zombie+")F",false);
                        }else super.visitMethodInsn(opcode,owner,name,descriptor,itf);
                    }
                    @Override public void visitInsn(int opcode){
                        if(opcode==org.objectweb.asm.Opcodes.RETURN){
                            super.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC,events,"overlayFrame","Z");
                            super.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC,events,"overlayLatched","Z");
                            super.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC,events,"overlayProjection",matrix);
                            super.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC,events,"overlayPose",matrix);
                            super.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC,events,"cachedClientZombie",zombie);
                            super.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,"com/example/transcenmod/client/TranscenOffscreenOverlay",
                                    "frame","(ZZ"+matrix+matrix+zombie+")V",false);
                            added[0]=true;
                        }
                        super.visitInsn(opcode);
                    }
                };
            }
        },0);
        if(!added[0]||!added[1]||!added[2])throw new IllegalStateException("ClientEvents offscreen overlay weave targets missing");
        return writer.toByteArray();
    }

    private static byte[] weaveDeathScreenInit(byte[] bytes){
        var reader=new org.objectweb.asm.ClassReader(bytes);
        var writer=new org.objectweb.asm.ClassWriter(reader,0);
        reader.accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9,writer){
            @Override public org.objectweb.asm.MethodVisitor visitMethod(int a,String n,String d,String s,String[] e){
                var method=super.visitMethod(a,n,d,s,e);
                if(!"showDeathScreenIfRequested".equals(n))return method;
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9,method){
                    @Override public void visitMethodInsn(int opcode,String owner,String name,String desc,boolean itf){
                        if(owner.equals("net/minecraft/client/gui/screens/DeathScreen")&&name.equals("m_6574_")
                                &&desc.equals("(Lnet/minecraft/client/Minecraft;II)V"))name="m_6575_";
                        super.visitMethodInsn(opcode,owner,name,desc,itf);
                    }
                };
            }
        },0);
        return writer.toByteArray();
    }

    private static byte[] weaveClientWarningsAndCursor(byte[] bytes){
        final String ancientMsg="\u00a7ca very strange condition. please contact the author because it is truely weird and incredible so i wonder what has happened. thank you. Bilibili: AuperEithera Discord: @AuperEithera Telegram: @Mercury4096 Email: aupereitheraxh@outlook.com";
        final String fallbackMsg="\u00a7cTranscenZombie have to use Instrumentation as a fallback, it is not in its full power!";
        var node=new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(bytes).accept(node,org.objectweb.asm.ClassReader.EXPAND_FRAMES);
        for(var m:node.methods){
            if("warnFallbackOnce".equals(m.name)&&"()V".equals(m.desc)){
                m.instructions.clear();
                m.tryCatchBlocks.clear();
                if(m.localVariables!=null)m.localVariables.clear();
                var notWarned=new org.objectweb.asm.tree.LabelNode();
                var hasPlayer=new org.objectweb.asm.tree.LabelNode();
                var checkLive=new org.objectweb.asm.tree.LabelNode();
                var done=new org.objectweb.asm.tree.LabelNode();
                var ins=m.instructions;
                ins.add(new org.objectweb.asm.tree.FieldInsnNode(org.objectweb.asm.Opcodes.GETSTATIC,"com/example/transcenmod/client/ClientEvents","fallbackWarned","Z"));
                ins.add(new org.objectweb.asm.tree.JumpInsnNode(org.objectweb.asm.Opcodes.IFEQ,notWarned));
                ins.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.RETURN));
                ins.add(notWarned);
                ins.add(new org.objectweb.asm.tree.FrameNode(org.objectweb.asm.Opcodes.F_NEW,0,new Object[0],0,new Object[0]));
                ins.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,"net/minecraft/client/Minecraft","m_91087_","()Lnet/minecraft/client/Minecraft;",false));
                ins.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ASTORE,0));
                ins.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,0));
                ins.add(new org.objectweb.asm.tree.FieldInsnNode(org.objectweb.asm.Opcodes.GETFIELD,"net/minecraft/client/Minecraft","f_91074_","Lnet/minecraft/client/player/LocalPlayer;"));
                ins.add(new org.objectweb.asm.tree.JumpInsnNode(org.objectweb.asm.Opcodes.IFNONNULL,hasPlayer));
                ins.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.RETURN));
                ins.add(hasPlayer);
                ins.add(new org.objectweb.asm.tree.FrameNode(org.objectweb.asm.Opcodes.F_NEW,1,new Object[]{"net/minecraft/client/Minecraft"},0,new Object[0]));
                ins.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.ICONST_1));
                ins.add(new org.objectweb.asm.tree.FieldInsnNode(org.objectweb.asm.Opcodes.PUTSTATIC,"com/example/transcenmod/client/ClientEvents","fallbackWarned","Z"));
                ins.add(new org.objectweb.asm.tree.LdcInsnNode("transcenmod.native.ancientCode"));
                ins.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,"java/lang/Boolean","getBoolean","(Ljava/lang/String;)Z",false));
                ins.add(new org.objectweb.asm.tree.JumpInsnNode(org.objectweb.asm.Opcodes.IFEQ,checkLive));
                ins.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,0));
                ins.add(new org.objectweb.asm.tree.FieldInsnNode(org.objectweb.asm.Opcodes.GETFIELD,"net/minecraft/client/Minecraft","f_91074_","Lnet/minecraft/client/player/LocalPlayer;"));
                ins.add(new org.objectweb.asm.tree.LdcInsnNode(ancientMsg));
                ins.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,"net/minecraft/network/chat/Component","m_237113_","(Ljava/lang/String;)Lnet/minecraft/network/chat/MutableComponent;",true));
                ins.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,"net/minecraft/client/player/LocalPlayer","m_213846_","(Lnet/minecraft/network/chat/Component;)V",false));
                ins.add(new org.objectweb.asm.tree.JumpInsnNode(org.objectweb.asm.Opcodes.GOTO,done));
                ins.add(checkLive);
                ins.add(new org.objectweb.asm.tree.FrameNode(org.objectweb.asm.Opcodes.F_NEW,1,new Object[]{"net/minecraft/client/Minecraft"},0,new Object[0]));
                ins.add(new org.objectweb.asm.tree.LdcInsnNode("transcenmod.native.live"));
                ins.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,"java/lang/Boolean","getBoolean","(Ljava/lang/String;)Z",false));
                ins.add(new org.objectweb.asm.tree.JumpInsnNode(org.objectweb.asm.Opcodes.IFNE,done));
                ins.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,0));
                ins.add(new org.objectweb.asm.tree.FieldInsnNode(org.objectweb.asm.Opcodes.GETFIELD,"net/minecraft/client/Minecraft","f_91074_","Lnet/minecraft/client/player/LocalPlayer;"));
                ins.add(new org.objectweb.asm.tree.LdcInsnNode(fallbackMsg));
                ins.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,"net/minecraft/network/chat/Component","m_237113_","(Ljava/lang/String;)Lnet/minecraft/network/chat/MutableComponent;",true));
                ins.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,"net/minecraft/client/player/LocalPlayer","m_213846_","(Lnet/minecraft/network/chat/Component;)V",false));
                ins.add(done);
                ins.add(new org.objectweb.asm.tree.FrameNode(org.objectweb.asm.Opcodes.F_NEW,1,new Object[]{"net/minecraft/client/Minecraft"},0,new Object[0]));
                ins.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.RETURN));
            }else if("onScreenOpening".equals(m.name)&&"(Lnet/minecraft/client/gui/screens/Screen;)Z".equals(m.desc)){
                boolean already=false;
                for(var ins:m.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.MethodInsnNode call
                            &&call.owner.equals("com/example/transcenmod/client/TranscenUiAccess")
                            &&call.name.equals("shouldSuppressPauseScreen")){already=true;break;}
                }
                if(!already){
                    var allow=new org.objectweb.asm.tree.LabelNode();
                    var guard=new org.objectweb.asm.tree.InsnList();
                    guard.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,0));
                    guard.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,
                            "com/example/transcenmod/client/TranscenUiAccess","shouldSuppressPauseScreen",
                            "(Ljava/lang/Object;)Z",false));
                    guard.add(new org.objectweb.asm.tree.JumpInsnNode(org.objectweb.asm.Opcodes.IFEQ,allow));
                    guard.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.ICONST_1));
                    guard.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.IRETURN));
                    guard.add(allow);
                    guard.add(new org.objectweb.asm.tree.FrameNode(org.objectweb.asm.Opcodes.F_NEW,
                            1,new Object[]{"net/minecraft/client/gui/screens/Screen"},0,new Object[0]));
                    m.instructions.insert(guard);
                }
            }else if("releaseDeathCursor".equals(m.name)&&"(Lnet/minecraft/client/Minecraft;)V".equals(m.desc)){
                boolean already=false;
                for(var ins:m.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.LdcInsnNode ldc&&"transcenmod.native.ancientCode".equals(ldc.cst)){already=true;break;}
                }
                if(!already){
                    for(var ins:m.instructions.toArray()){
                        if(ins instanceof org.objectweb.asm.tree.LdcInsnNode ldc&&"transcenmod.native.live".equals(ldc.cst)
                                &&ins.getNext() instanceof org.objectweb.asm.tree.MethodInsnNode call
                                &&call.owner.equals("java/lang/Boolean")&&call.name.equals("getBoolean")){
                            var extra=new org.objectweb.asm.tree.InsnList();
                            extra.add(new org.objectweb.asm.tree.LdcInsnNode("transcenmod.native.ancientCode"));
                            extra.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,"java/lang/Boolean","getBoolean","(Ljava/lang/String;)Z",false));
                            extra.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.ICONST_1));
                            extra.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.IXOR));
                            extra.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.IAND));
                            m.instructions.insert(call,extra);
                            break;
                        }
                    }
                }
            }
        }
        var cw=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        node.accept(cw);
        return cw.toByteArray();
    }

    private static byte[] syncClientTickEyeClock(byte[] bytes){
        var node=new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(bytes).accept(node,0);
        boolean patched=false;
        for(var m:node.methods){
            if(!"clientTick".equals(m.name)||!"()V".equals(m.desc))continue;
            for(var ins:m.instructions.toArray()){
                if(ins instanceof org.objectweb.asm.tree.MethodInsnNode call
                        &&call.owner.equals("com/example/transcenmod/client/TranscenBodyFrame")
                        &&call.name.equals("noteClientTick"))return bytes;
            }
            for(var ins:m.instructions.toArray()){
                if(ins.getOpcode()==org.objectweb.asm.Opcodes.PUTSTATIC
                        &&ins instanceof org.objectweb.asm.tree.FieldInsnNode fi
                        &&fi.owner.equals("com/example/transcenmod/client/ClientEvents")
                        &&fi.name.equals("tickCount")
                        &&fi.desc.equals("I")){
                    var call=new org.objectweb.asm.tree.InsnList();
                    call.add(new org.objectweb.asm.tree.FieldInsnNode(org.objectweb.asm.Opcodes.GETSTATIC,
                            "com/example/transcenmod/client/ClientEvents","tickCount","I"));
                    call.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,
                            "com/example/transcenmod/client/TranscenBodyFrame","noteClientTick","(I)V",false));
                    m.instructions.insert(ins,call);
                    patched=true;
                    break;
                }
            }
        }
        if(!patched)throw new IllegalStateException("ClientEvents.clientTick tickCount hook target missing");
        var cw=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        node.accept(cw);
        return cw.toByteArray();
    }

    private static byte[] patchClientEventsSyncAndClearer(byte[] bytes){
        String events="com/example/transcenmod/client/ClientEvents";
        String zombie="Lcom/example/transcenmod/entity/TranscenZombie;";
        String frame="com/example/transcenmod/client/TranscenBodyFrame";
        var node=new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(bytes).accept(node,org.objectweb.asm.ClassReader.EXPAND_FRAMES);
        for(var m:node.methods){

            if(("deactivateRender".equals(m.name)||"onLoggingOut".equals(m.name))&&"()V".equals(m.desc)){
                boolean already=false;
                for(var ins:m.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                            &&c.owner.equals(frame)&&c.name.equals("onClientDeactivateRender")){already=true;break;}
                }
                if(!already){
                    for(var ins:m.instructions.toArray()){
                        if(ins.getOpcode()==org.objectweb.asm.Opcodes.RETURN){
                            var cleanup=new org.objectweb.asm.tree.InsnList();
                            cleanup.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.ACONST_NULL));
                            cleanup.add(new org.objectweb.asm.tree.FieldInsnNode(org.objectweb.asm.Opcodes.PUTSTATIC,events,"cachedClientZombie",zombie));
                            cleanup.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,frame,"onClientDeactivateRender","()V",false));
                            m.instructions.insertBefore(ins,cleanup);
                        }
                    }
                }
            }

            if("renderOverlayBeforeSwap".equals(m.name)&&"()V".equals(m.desc)){
                boolean already=false;
                for(var ins:m.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                            &&c.owner.equals(frame)&&c.name.equals("resolveLiveBody")){already=true;break;}
                }
                if(!already){
                    for(var ins:m.instructions.toArray()){
                        if(ins.getOpcode()==org.objectweb.asm.Opcodes.GETSTATIC
                                &&ins instanceof org.objectweb.asm.tree.FieldInsnNode fi
                                &&fi.owner.equals(events)&&fi.name.equals("cachedClientZombie")&&fi.desc.equals(zombie)
                                &&ins.getNext() instanceof org.objectweb.asm.tree.VarInsnNode store
                                &&store.getOpcode()==org.objectweb.asm.Opcodes.ASTORE&&store.var==1){
                            var resolve=new org.objectweb.asm.tree.InsnList();
                            resolve.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,0));
                            resolve.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.SWAP));
                            resolve.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,
                                    frame,"resolveLiveBody","(Lnet/minecraft/client/Minecraft;"+zombie+")"+zombie,false));
                            resolve.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.DUP));
                            resolve.add(new org.objectweb.asm.tree.FieldInsnNode(org.objectweb.asm.Opcodes.PUTSTATIC,events,"cachedClientZombie",zombie));
                            m.instructions.insert(ins,resolve);
                            break;
                        }
                    }
                }
            }

            if("restoreProtectedClientEntities".equals(m.name)&&"(Lnet/minecraft/client/Minecraft;)V".equals(m.desc)){
                boolean already=false;
                for(var ins:m.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                            &&c.owner.equals("com/example/transcenmod/entity/TranscenZombie")&&c.name.equals("isRetired")){already=true;break;}
                }
                if(!already){
                    for(var ins:m.instructions.toArray()){
                        if(ins.getOpcode()==org.objectweb.asm.Opcodes.GETSTATIC
                                &&ins instanceof org.objectweb.asm.tree.FieldInsnNode fi
                                &&fi.owner.equals(events)&&fi.name.equals("cachedClientZombie")&&fi.desc.equals(zombie)
                                &&ins.getNext() instanceof org.objectweb.asm.tree.VarInsnNode store
                                &&store.getOpcode()==org.objectweb.asm.Opcodes.ASTORE&&store.var==2){
                            var keep=new org.objectweb.asm.tree.LabelNode();
                            var filter=new org.objectweb.asm.tree.InsnList();
                            filter.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,2));
                            filter.add(new org.objectweb.asm.tree.JumpInsnNode(org.objectweb.asm.Opcodes.IFNULL,keep));
                            filter.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,2));
                            filter.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,
                                    "com/example/transcenmod/entity/TranscenZombie","isRetired","("+zombie+")Z",false));
                            filter.add(new org.objectweb.asm.tree.JumpInsnNode(org.objectweb.asm.Opcodes.IFEQ,keep));
                            filter.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.ACONST_NULL));
                            filter.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ASTORE,2));
                            filter.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.ACONST_NULL));
                            filter.add(new org.objectweb.asm.tree.FieldInsnNode(org.objectweb.asm.Opcodes.PUTSTATIC,events,"cachedClientZombie",zombie));
                            filter.add(keep);
                            filter.add(new org.objectweb.asm.tree.FrameNode(org.objectweb.asm.Opcodes.F_NEW,3,
                                    new Object[]{"net/minecraft/client/Minecraft",org.objectweb.asm.Opcodes.INTEGER,"com/example/transcenmod/entity/TranscenZombie"},
                                    0,new Object[0]));
                            m.instructions.insert(store,filter);
                            break;
                        }
                    }
                }
            }

            if("onAttackInput".equals(m.name)&&"()V".equals(m.desc)){
                boolean already=false;
                for(var ins:m.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                            &&c.owner.equals("com/example/transcenmod/item/TranscenItemEffects")
                            &&c.name.equals("requestClearerFromClient")){already=true;break;}
                }
                if(!already){
                    for(var ins:m.instructions.toArray()){
                        if(ins.getOpcode()==org.objectweb.asm.Opcodes.RETURN){
                            m.instructions.insertBefore(ins,new org.objectweb.asm.tree.MethodInsnNode(
                                    org.objectweb.asm.Opcodes.INVOKESTATIC,
                                    "com/example/transcenmod/item/TranscenItemEffects","requestClearerFromClient","()V",false));
                        }
                    }
                }
            }

            if("keepEggHolderHealthy".equals(m.name)&&"(Lnet/minecraft/world/entity/player/Player;)V".equals(m.desc)){
                insertRetaliationReturnGuard(m,"net/minecraft/world/entity/player/Player",false);
            }

            if("clientTick".equals(m.name)&&"()V".equals(m.desc)){
                boolean already=false;
                for(var ins:m.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                            &&c.owner.equals("com/example/transcenmod/item/TranscenItemEffects")
                            &&c.name.equals("syncZombieClientClear")){already=true;break;}
                }
                if(!already){
                    for(var ins:m.instructions.toArray()){
                        if(ins.getOpcode()==org.objectweb.asm.Opcodes.RETURN){
                            m.instructions.insertBefore(ins,new org.objectweb.asm.tree.MethodInsnNode(
                                    org.objectweb.asm.Opcodes.INVOKESTATIC,
                                    "com/example/transcenmod/item/TranscenItemEffects","syncZombieClientClear","()V",false));
                        }
                    }
                }
            }
        }
        var cw=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        node.accept(cw);
        return cw.toByteArray();
    }

    private static void insertRetaliationReturnGuard(org.objectweb.asm.tree.MethodNode m,String arg0Type,boolean returnFalse){
        for(var ins:m.instructions.toArray()){
            if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                    &&c.owner.equals("com/example/transcenmod/reinforced/ReinforcedEvents")
                    &&c.name.equals("isPlayerRetaliated"))return;
        }
        var proceed=new org.objectweb.asm.tree.LabelNode();
        var bail=new org.objectweb.asm.tree.LabelNode();
        var guard=new org.objectweb.asm.tree.InsnList();
        guard.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,
                "com/example/transcenmod/util/RetaliationState","isActive","()Z",false));
        guard.add(new org.objectweb.asm.tree.JumpInsnNode(org.objectweb.asm.Opcodes.IFNE,bail));
        guard.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,0));
        guard.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,
                "com/example/transcenmod/reinforced/ReinforcedEvents","isPlayerRetaliated","(Ljava/lang/Object;)Z",false));
        guard.add(new org.objectweb.asm.tree.JumpInsnNode(org.objectweb.asm.Opcodes.IFEQ,proceed));
        guard.add(bail);
        guard.add(new org.objectweb.asm.tree.FrameNode(org.objectweb.asm.Opcodes.F_NEW,1,new Object[]{arg0Type},0,new Object[0]));
        if(returnFalse){
            guard.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.ICONST_0));
            guard.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.IRETURN));
        }else{
            guard.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.RETURN));
        }
        guard.add(proceed);
        guard.add(new org.objectweb.asm.tree.FrameNode(org.objectweb.asm.Opcodes.F_NEW,1,new Object[]{arg0Type},0,new Object[0]));
        m.instructions.insert(guard);
    }

    private static byte[] patchTranscenEventsRetaliation(byte[] bytes){
        var node=new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(bytes).accept(node,org.objectweb.asm.ClassReader.EXPAND_FRAMES);
        for(var m:node.methods){
            if("keepEggHolderAlive".equals(m.name)&&"(Lnet/minecraft/world/entity/player/Player;)V".equals(m.desc)){
                insertRetaliationReturnGuard(m,"net/minecraft/world/entity/player/Player",false);
            }else if("onLivingDamage".equals(m.name)&&"(Lnet/minecraft/world/entity/LivingEntity;)V".equals(m.desc)){
                insertRetaliationReturnGuard(m,"net/minecraft/world/entity/LivingEntity",false);
            }else if(("cancelHurt".equals(m.name)||"cancelDeath".equals(m.name))
                    &&"(Lnet/minecraft/world/entity/LivingEntity;)Z".equals(m.desc)){
                insertRetaliationReturnGuard(m,"net/minecraft/world/entity/LivingEntity",true);
            }else if("sweep".equals(m.name)&&"(Lnet/minecraft/server/level/ServerLevel;)V".equals(m.desc)){
                boolean already=false;
                for(var ins:m.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                            &&c.owner.equals("com/example/transcenmod/item/TranscenItemEffects")
                            &&c.name.equals("onServerSweepSync")){already=true;break;}
                }
                if(!already){
                    var prefix=new org.objectweb.asm.tree.InsnList();
                    prefix.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,0));
                    prefix.add(new org.objectweb.asm.tree.MethodInsnNode(
                            org.objectweb.asm.Opcodes.INVOKESTATIC,
                            "com/example/transcenmod/item/TranscenItemEffects","onServerSweepSync",
                            "(Lnet/minecraft/server/level/ServerLevel;)V",false));
                    m.instructions.insert(prefix);
                }
            }
        }
        var cw=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        node.accept(cw);
        return cw.toByteArray();
    }

    private static byte[] patchDeathScreenPacket(byte[] bytes){
        var node=new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(bytes).accept(node,0);
        for(var m:node.methods){
            if(!"lambda$handle$0".equals(m.name)||!"()V".equals(m.desc))continue;
            boolean already=false;
            for(var ins:m.instructions.toArray()){
                if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                        &&c.owner.equals("com/example/transcenmod/item/TranscenItemEffects")
                        &&c.name.equals("onClientDeathScreenPacket")){already=true;break;}
            }
            if(!already){
                for(var ins:m.instructions.toArray()){
                    if(ins.getOpcode()==org.objectweb.asm.Opcodes.RETURN){
                        m.instructions.insertBefore(ins,new org.objectweb.asm.tree.MethodInsnNode(
                                org.objectweb.asm.Opcodes.INVOKESTATIC,
                                "com/example/transcenmod/item/TranscenItemEffects","onClientDeathScreenPacket","()V",false));
                    }
                }
            }
        }
        var cw=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        node.accept(cw);
        return cw.toByteArray();
    }

    private static byte[] weaveAlignWorldFrame(byte[] bytes){
        var node=new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(bytes).accept(node,0);
        for(var m:node.methods){
            if(!"transcenmod$captureOverlayFrame".equals(m.name))continue;
            for(var ins:m.instructions.toArray()){
                if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                        &&c.owner.equals("com/example/transcenmod/client/TranscenBodyFrame")
                        &&c.name.equals("capture"))return bytes;
            }
            var prefix=new org.objectweb.asm.tree.InsnList();
            prefix.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,1));
            prefix.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.FLOAD,2));
            prefix.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,6));
            prefix.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,
                    "com/example/transcenmod/client/TranscenBodyFrame",
                    "capture","(Lcom/mojang/blaze3d/vertex/PoseStack;FLnet/minecraft/client/Camera;)V",false));
            m.instructions.insert(prefix);
        }
        var cw=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        node.accept(cw);
        return cw.toByteArray();
    }

    private static byte[] decoupleRenderFromAllReturn(byte[] bytes,int minReplacements){
        var node=new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(bytes).accept(node,0);
        int replaced=0;
        for(var m:node.methods){
            for(var ins:m.instructions.toArray()){
                if(ins.getOpcode()==org.objectweb.asm.Opcodes.INVOKESTATIC
                        &&ins instanceof org.objectweb.asm.tree.MethodInsnNode call
                        &&"com/example/transcenmod/allreturn/AllReturn".equals(call.owner)
                        &&"isActive".equals(call.name)
                        &&"()Z".equals(call.desc)){
                    m.instructions.set(ins,new org.objectweb.asm.tree.FieldInsnNode(
                            org.objectweb.asm.Opcodes.GETSTATIC,
                            "com/example/transcenmod/TranscenMod",
                            "RENDER_ACTIVE",
                            "Z"));
                    replaced++;
                }
            }
        }
        if(replaced<minReplacements){
            throw new IllegalStateException("Expected at least "+minReplacements+" AllReturn.isActive calls in "+node.name+", found "+replaced);
        }
        var cw=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        node.accept(cw);
        return cw.toByteArray();
    }

    private static byte[] patchHideCloudsForSky(byte[] bytes){
        var node=new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(bytes).accept(node,0);
        String name="transcenmod$hideCloudsForColoredSky";
        for(var existing:node.methods){
            if(name.equals(existing.name))return bytes;
        }
        var m=new org.objectweb.asm.tree.MethodNode(
                org.objectweb.asm.Opcodes.ACC_PRIVATE,
                name,
                "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V",
                null,
                null);
        var inject=m.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;",true);
        var methods=inject.visitArray("method");
        methods.visit(null,"m_253054_(Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;FDDD)V");
        methods.visitEnd();
        var at=inject.visitArray("at");
        var head=at.visitAnnotation(null,"Lorg/spongepowered/asm/mixin/injection/At;");
        head.visit("value","HEAD");
        head.visitEnd();
        at.visitEnd();
        inject.visit("cancellable",Boolean.TRUE);
        inject.visit("remap",Boolean.FALSE);
        inject.visit("require",Integer.valueOf(1));
        inject.visitEnd();
        m.visitCode();
        var cancel=new org.objectweb.asm.Label();
        var done=new org.objectweb.asm.Label();
        m.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,
                "com/example/transcenmod/client/bar/TranscenBossBar","isVisible","()Z",false);
        m.visitJumpInsn(org.objectweb.asm.Opcodes.IFNE,cancel);
        m.visitFieldInsn(org.objectweb.asm.Opcodes.GETSTATIC,
                "com/example/transcenmod/TranscenMod","RENDER_ACTIVE","Z");
        m.visitJumpInsn(org.objectweb.asm.Opcodes.IFEQ,done);
        m.visitLabel(cancel);
        m.visitFrame(org.objectweb.asm.Opcodes.F_SAME,0,null,0,null);
        m.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD,1);
        m.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "org/spongepowered/asm/mixin/injection/callback/CallbackInfo","cancel","()V",false);
        m.visitLabel(done);
        m.visitFrame(org.objectweb.asm.Opcodes.F_SAME,0,null,0,null);
        m.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        m.visitMaxs(1,2);
        m.visitEnd();
        node.methods.add(m);
        var cw=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        node.accept(cw);
        return cw.toByteArray();
    }

    private static byte[] patchDrainLeakedPoseStack(byte[] bytes){
        var node=new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(bytes).accept(node,0);
        String name="transcenmod$drainLeakedPoseStack";
        for(var existing:node.methods){
            if(name.equals(existing.name))return bytes;
        }
        var m=new org.objectweb.asm.tree.MethodNode(
                org.objectweb.asm.Opcodes.ACC_PRIVATE,
                name,
                "(Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V",
                null,
                null);
        var inject=m.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;",true);
        var methods=inject.visitArray("method");
        methods.visit(null,"m_109588_(Lcom/mojang/blaze3d/vertex/PoseStack;)V");
        methods.visitEnd();
        var at=inject.visitArray("at");
        var head=at.visitAnnotation(null,"Lorg/spongepowered/asm/mixin/injection/At;");
        head.visit("value","HEAD");
        head.visitEnd();
        at.visitEnd();
        inject.visit("remap",Boolean.FALSE);
        inject.visit("require",Integer.valueOf(1));
        inject.visitEnd();
        m.visitCode();
        var loop=new org.objectweb.asm.Label();
        var done=new org.objectweb.asm.Label();
        m.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
        m.visitVarInsn(org.objectweb.asm.Opcodes.ISTORE,3);
        m.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD,1);
        m.visitJumpInsn(org.objectweb.asm.Opcodes.IFNULL,done);
        m.visitLabel(loop);
        m.visitFrame(org.objectweb.asm.Opcodes.F_APPEND,1,new Object[]{org.objectweb.asm.Opcodes.INTEGER},0,null);
        m.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD,1);
        m.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "com/mojang/blaze3d/vertex/PoseStack","m_85851_","()Z",false);
        m.visitJumpInsn(org.objectweb.asm.Opcodes.IFNE,done);
        m.visitVarInsn(org.objectweb.asm.Opcodes.ILOAD,3);
        m.visitIntInsn(org.objectweb.asm.Opcodes.BIPUSH,64);
        m.visitJumpInsn(org.objectweb.asm.Opcodes.IF_ICMPGE,done);
        m.visitVarInsn(org.objectweb.asm.Opcodes.ALOAD,1);
        m.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,
                "com/mojang/blaze3d/vertex/PoseStack","m_85849_","()V",false);
        m.visitIincInsn(3,1);
        m.visitJumpInsn(org.objectweb.asm.Opcodes.GOTO,loop);
        m.visitLabel(done);
        m.visitFrame(org.objectweb.asm.Opcodes.F_SAME,0,null,0,null);
        m.visitInsn(org.objectweb.asm.Opcodes.RETURN);
        m.visitMaxs(2,4);
        m.visitEnd();
        node.methods.add(m);
        var cw=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        node.accept(cw);
        return cw.toByteArray();
    }

    private static byte[] weaveRefreshOverlayMesh(byte[] bytes){
        String cache="com/example/transcenmod/client/OverlayMeshCache";
        String frame="com/example/transcenmod/client/TranscenBodyFrame";
        String body="com/example/transcenmod/entity/TranscenZombie";
        var check=new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(bytes).accept(check,0);
        for(var m:check.methods){
            if(!"capture".equals(m.name))continue;
            for(var ins:m.instructions.toArray()){
                if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c&&c.owner.equals(frame)&&c.name.equals("partialTick"))return bytes;
            }
        }
        var reader=new org.objectweb.asm.ClassReader(bytes);
        var writer=new org.objectweb.asm.ClassWriter(reader,org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        reader.accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9,writer){
            @Override public org.objectweb.asm.MethodVisitor visitMethod(int access,String name,String desc,String sig,String[] ex){
                var method=super.visitMethod(access,name,desc,sig,ex);
                boolean capture="capture".equals(name);
                if(!capture&&!"render".equals(name))return method;
                return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9,method){
                    @Override public void visitFieldInsn(int opcode,String owner,String field,String descriptor){
                        if(capture&&opcode==org.objectweb.asm.Opcodes.GETSTATIC&&owner.equals(cache)&&field.equals("captured")){
                            super.visitInsn(org.objectweb.asm.Opcodes.ICONST_0);
                        }else super.visitFieldInsn(opcode,owner,field,descriptor);
                    }
                    @Override public void visitInsn(int opcode){
                        if(capture&&opcode==org.objectweb.asm.Opcodes.FCONST_1){
                            super.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,frame,"partialTick","()F",false);
                        }else super.visitInsn(opcode);
                    }
                    @Override public void visitMethodInsn(int opcode,String owner,String name,String descriptor,boolean itf){
                        if(owner.equals(body)&&name.equals("m_146908_")&&descriptor.equals("()F")){
                            super.visitMethodInsn(org.objectweb.asm.Opcodes.INVOKESTATIC,frame,"yaw","(L"+body+";)F",false);
                        }else super.visitMethodInsn(opcode,owner,name,descriptor,itf);
                    }
                };
            }
        },0);
        return writer.toByteArray();
    }

    private static byte[] weaveDeferUntilIntegratedLogin(byte[] bytes,boolean allReturnSetter){
        String targetType=allReturnSetter?"(Z)V":"(Lnet/minecraft/server/level/ServerLevel;Ljava/util/List;)V";
        String events="com/example/transcenmod/reinforced/ReinforcedEvents";
        var node=new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(bytes).accept(node,org.objectweb.asm.ClassReader.EXPAND_FRAMES);
        int patched=0;
        for(var m:node.methods){
            boolean target=allReturnSetter?"set".equals(m.name)
                    :("annihilateIllegalEntities".equals(m.name)||"restoreMissingZombies".equals(m.name));
            if(!target||!targetType.equals(m.desc))continue;
            boolean already=false;
            for(var ins:m.instructions.toArray()){
                if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c&&c.owner.equals(events)){already=true;break;}
            }
            if(already)continue;
            if(allReturnSetter)m.access|=org.objectweb.asm.Opcodes.ACC_SYNCHRONIZED;
            var proceed=new org.objectweb.asm.tree.LabelNode();
            var guard=new org.objectweb.asm.tree.InsnList();
            if(allReturnSetter){
                guard.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ILOAD,0));
                guard.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,events,"deferAllReturn","(Z)Z",false));
            }else{
                guard.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,events,"awaitingIntegratedLogin","()Z",false));
            }
            guard.add(new org.objectweb.asm.tree.JumpInsnNode(org.objectweb.asm.Opcodes.IFEQ,proceed));
            guard.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.RETURN));
            guard.add(proceed);
            Object[] locals=allReturnSetter
                    ?new Object[]{org.objectweb.asm.Opcodes.INTEGER}
                    :new Object[]{"net/minecraft/server/level/ServerLevel","java/util/List"};
            guard.add(new org.objectweb.asm.tree.FrameNode(org.objectweb.asm.Opcodes.F_NEW,locals.length,locals,0,new Object[0]));
            m.instructions.insert(guard);
            patched++;
        }
        if(patched==0)return bytes;
        var cw=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        node.accept(cw);
        return cw.toByteArray();
    }

    private static byte[] weaveTranscenZombie(byte[] bytes){
        var node=new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(bytes).accept(node,org.objectweb.asm.ClassReader.EXPAND_FRAMES);
        boolean hasRegisterGoals=false,hasDoHurtTarget=false;
        for(var m:node.methods){
            if("m_8099_".equals(m.name)&&"()V".equals(m.desc))hasRegisterGoals=true;
            if("m_7327_".equals(m.name)&&"(Lnet/minecraft/world/entity/Entity;)Z".equals(m.desc))hasDoHurtTarget=true;

            if("lambda$throwFireballAtNearest$1".equals(m.name)&&"(Lnet/minecraft/world/entity/LivingEntity;)Z".equals(m.desc)){
                boolean excludesPlayer=false;
                for(var ins:m.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.TypeInsnNode t
                            &&t.getOpcode()==org.objectweb.asm.Opcodes.INSTANCEOF
                            &&"net/minecraft/world/entity/player/Player".equals(t.desc)){excludesPlayer=true;break;}
                }
                if(!excludesPlayer){
                    var notPlayer=new org.objectweb.asm.tree.LabelNode();
                    var guard=new org.objectweb.asm.tree.InsnList();
                    guard.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,1));
                    guard.add(new org.objectweb.asm.tree.TypeInsnNode(org.objectweb.asm.Opcodes.INSTANCEOF,"net/minecraft/world/entity/player/Player"));
                    guard.add(new org.objectweb.asm.tree.JumpInsnNode(org.objectweb.asm.Opcodes.IFEQ,notPlayer));
                    guard.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.ICONST_0));
                    guard.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.IRETURN));
                    guard.add(notPlayer);
                    guard.add(new org.objectweb.asm.tree.FrameNode(org.objectweb.asm.Opcodes.F_NEW,2,
                            new Object[]{"com/example/transcenmod/entity/TranscenZombie","net/minecraft/world/entity/LivingEntity"},0,new Object[0]));
                    m.instructions.insert(guard);
                }
            }

            if("reflectPlayerHit".equals(m.name)&&"(Lnet/minecraft/world/entity/player/Player;)Z".equals(m.desc)){
                boolean already=false;
                for(var ins:m.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                            &&c.owner.equals("com/example/transcenmod/reinforced/ReinforcedEvents")
                            &&c.name.equals("retaliatePlayer")){already=true;break;}
                }
                if(!already){
                    var prefix=new org.objectweb.asm.tree.InsnList();
                    prefix.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,
                            "com/example/transcenmod/util/RetaliationState","mark","()V",false));
                    prefix.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,1));
                    prefix.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,
                            "com/example/transcenmod/reinforced/ReinforcedEvents","retaliatePlayer","(Ljava/lang/Object;)V",false));
                    m.instructions.insert(prefix);
                }
            }

            if("activateDefenses".equals(m.name)&&"(Z)V".equals(m.desc)){
                boolean already=false;
                for(var ins:m.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                            &&c.owner.equals("com/example/transcenmod/reinforced/ReinforcedEvents")
                            &&c.name.equals("watchBodyAfterLogin")){already=true;break;}
                }
                if(!already){
                    for(var ins:m.instructions.toArray()){
                        if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                                &&c.owner.equals("com/example/transcenmod/nativebridge/NativeAccess")
                                &&c.name.equals("watchKlass")){
                            var extra=new org.objectweb.asm.tree.InsnList();
                            extra.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,0));
                            extra.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,
                                    "com/example/transcenmod/reinforced/ReinforcedEvents","watchBodyAfterLogin","(Ljava/lang/Object;)V",false));
                            m.instructions.insert(ins,extra);
                            break;
                        }
                    }
                }
            }
        }
        if(!hasRegisterGoals){
            var m=new org.objectweb.asm.tree.MethodNode(org.objectweb.asm.Opcodes.ACC_PROTECTED,"m_8099_","()V",null,null);
            var ins=m.instructions;
            ins.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,0));
            ins.add(new org.objectweb.asm.tree.FieldInsnNode(org.objectweb.asm.Opcodes.GETFIELD,"com/example/transcenmod/entity/TranscenZombie","f_21345_","Lnet/minecraft/world/entity/ai/goal/GoalSelector;"));
            ins.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.ICONST_0));
            ins.add(new org.objectweb.asm.tree.TypeInsnNode(org.objectweb.asm.Opcodes.NEW,"net/minecraft/world/entity/ai/goal/FloatGoal"));
            ins.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.DUP));
            ins.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,0));
            ins.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESPECIAL,"net/minecraft/world/entity/ai/goal/FloatGoal","<init>","(Lnet/minecraft/world/entity/Mob;)V",false));
            ins.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,"net/minecraft/world/entity/ai/goal/GoalSelector","m_25352_","(ILnet/minecraft/world/entity/ai/goal/Goal;)V",false));
            ins.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,0));
            ins.add(new org.objectweb.asm.tree.FieldInsnNode(org.objectweb.asm.Opcodes.GETFIELD,"com/example/transcenmod/entity/TranscenZombie","f_21345_","Lnet/minecraft/world/entity/ai/goal/GoalSelector;"));
            ins.add(new org.objectweb.asm.tree.IntInsnNode(org.objectweb.asm.Opcodes.BIPUSH,8));
            ins.add(new org.objectweb.asm.tree.TypeInsnNode(org.objectweb.asm.Opcodes.NEW,"net/minecraft/world/entity/ai/goal/RandomLookAroundGoal"));
            ins.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.DUP));
            ins.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,0));
            ins.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESPECIAL,"net/minecraft/world/entity/ai/goal/RandomLookAroundGoal","<init>","(Lnet/minecraft/world/entity/Mob;)V",false));
            ins.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKEVIRTUAL,"net/minecraft/world/entity/ai/goal/GoalSelector","m_25352_","(ILnet/minecraft/world/entity/ai/goal/Goal;)V",false));
            ins.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.RETURN));
            node.methods.add(m);
        }
        if(!hasDoHurtTarget){
            var m=new org.objectweb.asm.tree.MethodNode(org.objectweb.asm.Opcodes.ACC_PUBLIC,"m_7327_","(Lnet/minecraft/world/entity/Entity;)Z",null,null);
            var notPlayer=new org.objectweb.asm.tree.LabelNode();
            var ins=m.instructions;
            ins.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,1));
            ins.add(new org.objectweb.asm.tree.TypeInsnNode(org.objectweb.asm.Opcodes.INSTANCEOF,"net/minecraft/world/entity/player/Player"));
            ins.add(new org.objectweb.asm.tree.JumpInsnNode(org.objectweb.asm.Opcodes.IFEQ,notPlayer));
            ins.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.ICONST_0));
            ins.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.IRETURN));
            ins.add(notPlayer);
            ins.add(new org.objectweb.asm.tree.FrameNode(org.objectweb.asm.Opcodes.F_NEW,2,new Object[]{"com/example/transcenmod/entity/TranscenZombie","net/minecraft/world/entity/Entity"},0,new Object[0]));
            ins.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,0));
            ins.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,1));
            ins.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESPECIAL,"net/minecraft/world/entity/monster/Zombie","m_7327_","(Lnet/minecraft/world/entity/Entity;)Z",false));
            ins.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.IRETURN));
            node.methods.add(m);
        }
        var cw=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        node.accept(cw);
        return cw.toByteArray();
    }

    private static byte[] patchLegacyNativeAccessAncientCode(byte[] image,boolean bypassWatchShim){
        var node=new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(image).accept(node,org.objectweb.asm.ClassReader.EXPAND_FRAMES);
        boolean changed=false;
        for(var m:node.methods){
            if(!"init".equals(m.name)||!"()Z".equals(m.desc))continue;
            boolean alreadyAncient=false;
            for(var ins:m.instructions.toArray()){
                if(ins instanceof org.objectweb.asm.tree.LdcInsnNode ldc&&"transcenmod.native.ancientCode".equals(ldc.cst)){alreadyAncient=true;break;}
            }
            for(var ins:m.instructions.toArray()){
                if(bypassWatchShim&&ins instanceof org.objectweb.asm.tree.MethodInsnNode call
                        &&call.owner.endsWith("/WatchShim")&&call.name.equals("verifyLoaded")&&call.desc.equals("()Z")){
                    m.instructions.set(ins,new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.ICONST_1));
                    changed=true;
                }
                if(!alreadyAncient&&ins instanceof org.objectweb.asm.tree.LdcInsnNode ldc&&"transcenmod.native.live".equals(ldc.cst)){
                    var n1=ins.getNext();
                    var n2=n1==null?null:n1.getNext();
                    var n3=n2==null?null:n2.getNext();
                    if(n1 instanceof org.objectweb.asm.tree.LdcInsnNode v&&"true".equals(v.cst)
                            &&n2 instanceof org.objectweb.asm.tree.MethodInsnNode setProp
                            &&setProp.owner.equals("java/lang/System")&&setProp.name.equals("setProperty")
                            &&n3!=null&&n3.getOpcode()==org.objectweb.asm.Opcodes.POP){
                        var extra=new org.objectweb.asm.tree.InsnList();
                        extra.add(new org.objectweb.asm.tree.LdcInsnNode("transcenmod.native.ancientCode"));
                        extra.add(new org.objectweb.asm.tree.LdcInsnNode("true"));
                        extra.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,"java/lang/System","setProperty","(Ljava/lang/String;Ljava/lang/String;)Ljava/lang/String;",false));
                        extra.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.POP));
                        m.instructions.insert(n3,extra);
                        changed=true;
                    }
                }
                if(!alreadyAncient&&ins.getOpcode()==org.objectweb.asm.Opcodes.ICONST_0
                        &&ins.getNext()!=null&&ins.getNext().getOpcode()==org.objectweb.asm.Opcodes.IRETURN){
                    var clear=new org.objectweb.asm.tree.InsnList();
                    clear.add(new org.objectweb.asm.tree.LdcInsnNode("transcenmod.native.live"));
                    clear.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,"java/lang/System","clearProperty","(Ljava/lang/String;)Ljava/lang/String;",false));
                    clear.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.POP));
                    clear.add(new org.objectweb.asm.tree.LdcInsnNode("transcenmod.native.ancientCode"));
                    clear.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,"java/lang/System","clearProperty","(Ljava/lang/String;)Ljava/lang/String;",false));
                    clear.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.POP));
                    m.instructions.insertBefore(ins,clear);
                    changed=true;
                }
            }
        }
        if(!changed)return image;
        var cw=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        node.accept(cw);
        return cw.toByteArray();
    }

    private static void rebuildOwnBaseline(java.util.Map<String,byte[]> outer,java.util.Map<String,byte[]> runtime)throws Exception{
        byte[] digest=outer.get("transcen/body.sha256"),body;
        try(var zip=new net.lingala.zip4j.io.inputstream.ZipInputStream(
                new java.io.ByteArrayInputStream(outer.get("transcen/body.zip")),
                PackageBodyArchive.hexPassword(digest))){
            if(zip.getNextEntry()==null)throw new IllegalStateException("Missing encrypted body");
            body=zip.readAllBytes();
        }
        var inner=TranscenPackage.read(body);
        var baseline=new java.util.LinkedHashMap<String,byte[]>();
        for(var e:inner.entrySet()){
            if(e.getKey().endsWith(".class"))baseline.put(e.getKey(),e.getValue());
        }
        byte[] agentJar=inner.get("META-INF/allreturn_nativeagent.jar");
        if(agentJar==null)throw new IllegalStateException("Missing META-INF/allreturn_nativeagent.jar in body.zip");
        for(var e:TranscenPackage.read(agentJar).entrySet()){
            if(e.getKey().endsWith(".class"))baseline.put(e.getKey(),e.getValue());
        }
        for(var e:outer.entrySet()){
            if(e.getKey().startsWith("transcen/boot/")&&e.getKey().endsWith(".class"))baseline.put(e.getKey(),e.getValue());
        }
        if(!baseline.containsKey("com/example/transcenmod/entity/TranscenZombie.class")
                ||!baseline.containsKey("transcen/nativeagent/AllReturnTransformer.class"))
            throw new IllegalStateException("Rebuilt own-baseline is incomplete: size="+baseline.size());
        runtime.put("transcen/own-baseline.jar.txt",TranscenPackage.zip(baseline));
        System.out.println("Rebuilt complete own-baseline.jar.txt: classes="+baseline.size());
    }

    private static void fixBodyLambdaSrgNames(java.util.Map<String,byte[]> outer,java.util.Map<String,byte[]> runtime)throws Exception{
        var srgSam=java.util.Map.of(
                "net/minecraft/client/renderer/entity/EntityRendererProvider.create","m_174009_",
                "net/minecraft/world/item/CreativeModeTab$DisplayItemsGenerator.accept","m_257865_",
                "net/minecraft/world/entity/EntityType$EntityFactory.create","m_20721_",
                "net/minecraft/client/renderer/MultiBufferSource.getBuffer","m_6299_"
        );
        byte[] oldDigest=outer.get("transcen/body.sha256"),body;
        try(var zip=new net.lingala.zip4j.io.inputstream.ZipInputStream(
                new java.io.ByteArrayInputStream(outer.get("transcen/body.zip")),
                PackageBodyArchive.hexPassword(oldDigest))){
            if(zip.getNextEntry()==null)throw new IllegalStateException("Missing encrypted body");
            body=zip.readAllBytes();
        }
        if(!java.security.MessageDigest.isEqual(java.security.MessageDigest.getInstance("SHA-256").digest(body),oldDigest))
            throw new SecurityException("Body digest mismatch before lambda SRG fix");
        var inner=TranscenPackage.read(body);
        var baseline=TranscenPackage.read(runtime.get("transcen/own-baseline.jar.txt"));
        int patchedSites=0,patchedClasses=0;
        for(var entry:new java.util.ArrayList<>(inner.entrySet())){
            String key=entry.getKey();
            if(!key.endsWith(".class"))continue;
            byte[] original=entry.getValue();
            var cr=new org.objectweb.asm.ClassReader(original);
            var cw=new org.objectweb.asm.ClassWriter(cr,0);
            int[] changed={0};
            cr.accept(new org.objectweb.asm.ClassVisitor(org.objectweb.asm.Opcodes.ASM9,cw){
                @Override public org.objectweb.asm.MethodVisitor visitMethod(int access,String name,String desc,String sig,String[] ex){
                    return new org.objectweb.asm.MethodVisitor(org.objectweb.asm.Opcodes.ASM9,super.visitMethod(access,name,desc,sig,ex)){
                        @Override public void visitInvokeDynamicInsn(String indyName,String indyDesc,org.objectweb.asm.Handle bsm,Object... bsmArgs){
                            String mapped=indyName;
                            if("java/lang/invoke/LambdaMetafactory".equals(bsm.getOwner())){
                                org.objectweb.asm.Type ret=org.objectweb.asm.Type.getReturnType(indyDesc);
                                if(ret.getSort()==org.objectweb.asm.Type.OBJECT){
                                    String replacement=srgSam.get(ret.getInternalName()+"."+indyName);
                                    if(replacement!=null){mapped=replacement;changed[0]++;}
                                }
                            }
                            super.visitInvokeDynamicInsn(mapped,indyDesc,bsm,bsmArgs);
                        }
                    };
                }
            },0);
            if(changed[0]>0){
                byte[] updated=cw.toByteArray();
                inner.put(key,updated);
                baseline.put(key,updated);
                patchedClasses++;
                patchedSites+=changed[0];
            }
        }
        if(patchedSites==0)return;
        byte[] packed=TranscenPackage.zip(inner);
        byte[] newDigest=java.security.MessageDigest.getInstance("SHA-256").digest(packed);
        outer.put("transcen/body.zip",PackageBodyArchive.encrypt(packed,newDigest));
        outer.put("transcen/body.sha256",newDigest);
        runtime.put("transcen/own-baseline.jar.txt",TranscenPackage.zip(baseline));
        System.out.println("Fixed body.zip SRG lambda SAM names: classes="+patchedClasses+" sites="+patchedSites
                +" newBodySha256="+java.util.HexFormat.of().formatHex(newDigest));
    }

    private static void ensureMainClassManifest(java.util.Map<String,byte[]> outer) {
        String key = "META-INF/MANIFEST.MF";
        byte[] existing = outer.get(key);
        String text = existing == null
                ? "Manifest-Version: 1.0\r\n"
                : new String(existing, java.nio.charset.StandardCharsets.UTF_8);
        StringBuilder out = new StringBuilder();
        for (String line : text.split("\\r?\\n")) {
            if (line.isEmpty()) continue;
            if (line.regionMatches(true, 0, "Main-Class:", 0, 11)) continue;
            out.append(line).append("\r\n");
        }
        out.append("Main-Class: transcen.boot.JarEntryTrampoline\r\n\r\n");
        outer.put(key, out.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private static void renameIwpBucketZero(java.util.Map<String,byte[]> outer,java.util.Map<String,byte[]> runtime)throws Exception{
        String spi="META-INF/services/net.minecraftforge.fml.loading.ImmediateWindowProvider";
        String oldName=new String(outer.get(spi),java.nio.charset.StandardCharsets.UTF_8).trim();
        String newName="transcen.boot.WindowProviderA266585";
        int spread=newName.hashCode()^(newName.hashCode()>>>16);
        if((spread&65535)!=0)throw new IllegalStateException("IWP provider is not in bucket zero");
        String oldInternal=oldName.replace('.','/'),newInternal=newName.replace('.','/');
        if(oldName.equals(newName)){
            if(!outer.containsKey(newInternal+".class"))throw new IllegalStateException("IWP implementation archive missing: "+newInternal);
            System.out.printf("IWP provider already bucket zero: %s spread=%08X bucket16..65536=0%n",newName,spread);
            return;
        }
        var mapper=new org.objectweb.asm.commons.Remapper(){
            @Override public String map(String name){return name.equals(oldInternal)?newInternal:name;}
            @Override public Object mapValue(Object value){
                if(value instanceof String text){if(text.equals(oldName))return newName;if(text.equals(oldInternal))return newInternal;}
                return super.mapValue(value);
            }
        };
        var repair=TranscenPackage.read(runtime.get("transcen/own-baseline.jar.txt"));
        for(var archive:java.util.List.of(outer,runtime,repair)){
            var updates=new java.util.LinkedHashMap<String,byte[]>();
            for(var entry:archive.entrySet()){
                String name=entry.getKey();byte[] bytes=entry.getValue();
                if(name.endsWith(".class")){

                    String constants=new String(bytes,java.nio.charset.StandardCharsets.ISO_8859_1);
                    if(constants.contains(oldName)||constants.contains(oldInternal)){
                        var writer=new org.objectweb.asm.ClassWriter(0);
                        new org.objectweb.asm.ClassReader(bytes).accept(new org.objectweb.asm.commons.ClassRemapper(writer,mapper),0);bytes=writer.toByteArray();
                    }
                    if(name.equals(oldInternal+".class"))name=newInternal+".class";
                }
                updates.put(name,bytes);
            }
            archive.clear();archive.putAll(updates);
        }
        if(!outer.containsKey(newInternal+".class")||outer.containsKey(oldInternal+".class"))throw new IllegalStateException("IWP implementation archive rename failed");
        outer.put(spi,(newName+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
        runtime.put("transcen/own-baseline.jar.txt",TranscenPackage.zip(repair));
        System.out.printf("IWP provider renamed consistently: %s spread=%08X bucket16..65536=0%n",newName,spread);
    }

    private static void renameMetadata(java.util.Map<String,byte[]> outer,java.util.Map<String,byte[]> runtime,String version)throws Exception{
        if(!version.matches("v?[0-9]+\\.[0-9]+(?:\\.[0-9]+)?(?:-[A-Za-z0-9]+)?"))throw new IllegalArgumentException("Invalid explicit release version");
        String tomlVer=version.startsWith("v")?version.substring(1):version;
        String displayVer=version.startsWith("v")?version:("v"+version);
        byte[] oldDigest=outer.get("transcen/body.sha256"),body;
        try(var zip=new net.lingala.zip4j.io.inputstream.ZipInputStream(new java.io.ByteArrayInputStream(outer.get("transcen/body.zip")),PackageBodyArchive.hexPassword(oldDigest))){
            if(zip.getNextEntry()==null)throw new IllegalStateException("Missing encrypted body");body=zip.readAllBytes();
        }
        if(!java.security.MessageDigest.isEqual(java.security.MessageDigest.getInstance("SHA-256").digest(body),oldDigest))throw new SecurityException("Body identity before metadata change failed");
        var inner=TranscenPackage.read(body);String file="META-INF/mods.toml";
        String bridge="com/example/transcenmod/reinforced/ReinforcedEvents.class";
        inner.put(bridge,optionalAugmentationBridge(inner.get(bridge)));
        String metadata=new String(inner.get(file),java.nio.charset.StandardCharsets.UTF_8);
        if(!metadata.contains("modId=\"transcenmod\""))throw new IllegalStateException("Unexpected inner mod identity");
        String changed=metadata.replaceFirst("(?m)^version=\"[^\"]*\"","version=\""+tomlVer+"\"")
                .replaceFirst("(?m)^displayName=\"[^\"]*\"","displayName=\"transcenzombie-"+displayVer+"\"");
        if(!changed.contains("version=\""+tomlVer+"\"")||!changed.contains("displayName=\"transcenzombie-"+displayVer+"\""))throw new IllegalStateException("Inner version metadata not updated");
        inner.put(file,changed.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        for(var entries:java.util.List.of(inner,outer)){
            byte[] bytes=entries.get("META-INF/MANIFEST.MF");if(bytes==null)continue;
            String manifest=new String(bytes,java.nio.charset.StandardCharsets.UTF_8);
            manifest=manifest.replaceAll("(?m)^Implementation-Version: [^\\r\\n]*","Implementation-Version: "+version);
            entries.put("META-INF/MANIFEST.MF",manifest.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
        byte[] packed=TranscenPackage.zip(inner),digest=java.security.MessageDigest.getInstance("SHA-256").digest(packed);
        outer.put("transcen/body.zip",PackageBodyArchive.encrypt(packed,digest));outer.put("transcen/body.sha256",digest);
        var baseline=TranscenPackage.read(runtime.get("transcen/own-baseline.jar.txt"));
        baseline.put(file,inner.get(file));baseline.put("META-INF/MANIFEST.MF",inner.get("META-INF/MANIFEST.MF"));
        baseline.put(bridge,inner.get(bridge));
        runtime.put("transcen/own-baseline.jar.txt",TranscenPackage.zip(baseline));
        System.out.println("Inner/outer metadata renamed to "+version+"; only optional augmentation bridge adapted, all original combat/interception code preserved; body re-encrypted with AES-256");
    }

    private static byte[] decryptOnlyProvider(byte[] image){
        var type=new org.objectweb.asm.tree.ClassNode();new org.objectweb.asm.ClassReader(image).accept(type,org.objectweb.asm.ClassReader.EXPAND_FRAMES);int changed=0;
        for(var method:type.methods)if(method.name.equals("bootstrap")&&method.desc.equals("()V")){
            for(var ins:method.instructions.toArray()){
                if(ins instanceof org.objectweb.asm.tree.MethodInsnNode call&&call.owner.equals("transcen/boot/ReleaseConfiguration")&&call.name.equals("decryptOnly")){
                    return image;
                }
            }
            var end=new org.objectweb.asm.tree.LabelNode();int entries=0,returns=0;
            for(var ins:method.instructions.toArray()){
                if(ins instanceof org.objectweb.asm.tree.MethodInsnNode call&&call.owner.equals("transcen/boot/NativeAccess")&&call.name.equals("init")&&call.desc.equals("()Z")){
                    var gate=new org.objectweb.asm.tree.InsnList();gate.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,"transcen/boot/ReleaseConfiguration","decryptOnly","()Z",false));gate.add(new org.objectweb.asm.tree.JumpInsnNode(org.objectweb.asm.Opcodes.IFNE,end));method.instructions.insertBefore(ins,gate);entries++;
                }
                if(ins.getOpcode()==org.objectweb.asm.Opcodes.RETURN){var exit=new org.objectweb.asm.tree.InsnList();exit.add(end);exit.add(new org.objectweb.asm.tree.FrameNode(org.objectweb.asm.Opcodes.F_NEW,0,new Object[0],0,new Object[0]));method.instructions.insertBefore(ins,exit);returns++;}
            }
            if(entries!=1||returns!=1)throw new IllegalStateException("Outer decryption/native boundary changed");changed++;
        }
        if(changed!=1)throw new IllegalStateException("Outer decryption bootstrap missing");
        var writer=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);type.accept(writer);return writer.toByteArray();
    }

    private static byte[] hardenWindowProviderIntegrity(byte[] image){
        var type=new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(image).accept(type,org.objectweb.asm.ClassReader.EXPAND_FRAMES);
        boolean verifiedBootstrap=false,hardenedClinit=false,patchedFindMods=false;
        for(var method:type.methods){
            if("findModsDirectory".equals(method.name)&&"()Ljava/nio/file/Path;".equals(method.desc)){
                method.instructions.clear();
                method.tryCatchBlocks.clear();
                method.localVariables=null;
                method.instructions.add(new org.objectweb.asm.tree.LdcInsnNode(org.objectweb.asm.Type.getObjectType(type.name)));
                method.instructions.add(new org.objectweb.asm.tree.MethodInsnNode(
                        org.objectweb.asm.Opcodes.INVOKESTATIC,
                        "transcen/boot/ReinforcedBoot",
                        "resolveModsDirectory",
                        "(Ljava/lang/Class;)Ljava/nio/file/Path;",
                        false));
                method.instructions.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.ARETURN));
                patchedFindMods=true;
            }else if("bootstrap".equals(method.name)&&"()V".equals(method.desc)){
                boolean already=false;
                for(var ins:method.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                            &&c.owner.equals("transcen/boot/ReinforcedBoot")
                            &&c.name.equals("verifyExtractedPayload")){already=true;break;}
                }
                if(already){verifiedBootstrap=true;continue;}
                for(var ins:method.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                            &&c.name.equals("deleteStaleGenerated")
                            &&c.desc.equals("(Ljava/nio/file/Path;Ljava/nio/file/Path;)V")){
                        var check=new org.objectweb.asm.tree.InsnList();
                        check.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,4));
                        check.add(new org.objectweb.asm.tree.VarInsnNode(org.objectweb.asm.Opcodes.ALOAD,1));
                        check.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,
                                "transcen/boot/ReinforcedBoot","verifyExtractedPayload","(Ljava/nio/file/Path;[B)V",false));
                        method.instructions.insert(ins,check);
                        verifiedBootstrap=true;
                        break;
                    }
                }
            }else if("<clinit>".equals(method.name)&&"()V".equals(method.desc)){
                boolean already=false;
                for(var ins:method.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                            &&c.owner.equals("transcen/boot/ReinforcedBoot")
                            &&c.name.equals("tamperTerminate")){already=true;break;}
                }
                if(already){hardenedClinit=true;continue;}
                for(var ins:method.instructions.toArray()){
                    if(ins instanceof org.objectweb.asm.tree.MethodInsnNode c
                            &&c.owner.equals("java/lang/Throwable")
                            &&c.name.equals("printStackTrace")
                            &&c.desc.equals("(Ljava/io/PrintStream;)V")){
                        var kill=new org.objectweb.asm.tree.InsnList();
                        kill.add(new org.objectweb.asm.tree.LdcInsnNode(0xDEAD2002));
                        kill.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,
                                "transcen/boot/ReinforcedBoot","tamperTerminate","(I)V",false));
                        method.instructions.insert(ins,kill);
                        hardenedClinit=true;
                        break;
                    }
                }
            }
        }
        if(!verifiedBootstrap||!hardenedClinit||!patchedFindMods)
            throw new IllegalStateException("WindowProvider integrity hardening targets missing: bootstrap="+verifiedBootstrap+" clinit="+hardenedClinit+" findMods="+patchedFindMods);
        var writer=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        type.accept(writer);
        return writer.toByteArray();
    }

    private static byte[] skipLegacyNativeWhenReinforced(byte[] image){
        var type=new org.objectweb.asm.tree.ClassNode();
        new org.objectweb.asm.ClassReader(image).accept(type,org.objectweb.asm.ClassReader.EXPAND_FRAMES);
        int patched=0;
        for(var method:type.methods)if(method.name.equals("init")&&method.desc.equals("()Z")){
            for(var ins:method.instructions.toArray()){
                if(ins instanceof org.objectweb.asm.tree.MethodInsnNode call
                        &&call.owner.equals("transcen/boot/ReinforcedBoot")
                        &&call.name.equals("isInstalled"))return patchLegacyNativeAccessAncientCode(image,false);
            }
            var proceed=new org.objectweb.asm.tree.LabelNode();
            var guard=new org.objectweb.asm.tree.InsnList();
            guard.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,
                    "transcen/boot/ReinforcedBoot","isInstalled","()Z",false));
            guard.add(new org.objectweb.asm.tree.JumpInsnNode(org.objectweb.asm.Opcodes.IFEQ,proceed));
            guard.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.ICONST_1));
            guard.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.IRETURN));
            guard.add(proceed);
            guard.add(new org.objectweb.asm.tree.FrameNode(org.objectweb.asm.Opcodes.F_NEW,0,new Object[0],0,new Object[0]));
            method.instructions.insert(guard);
            patched++;
        }
        if(patched!=1)return patchLegacyNativeAccessAncientCode(image,false);
        var writer=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);
        type.accept(writer);
        return patchLegacyNativeAccessAncientCode(writer.toByteArray(),false);
    }

    private static byte[] optionalAugmentationBridge(byte[] image){
        var node=new org.objectweb.asm.tree.ClassNode();new org.objectweb.asm.ClassReader(image).accept(node,org.objectweb.asm.ClassReader.EXPAND_FRAMES);
        for(var m:node.methods){
            if(m.name.equals("install")&&m.desc.equals("()V")){
                for(var tc:m.tryCatchBlocks)if("java/lang/ClassNotFoundException".equals(tc.type))return image;
            }
        }
        var runtimeFields=node.fields.stream().filter(f->(f.access&org.objectweb.asm.Opcodes.ACC_STATIC)!=0&&f.desc.equals("Ljava/lang/Class;")).toList();
        if(runtimeFields.size()!=1)throw new IllegalStateException("Unexpected original augmentation bridge field layout");
        String runtime=runtimeFields.get(0).name;int guards=0;
        for(var m:node.methods){
            var entry=new org.objectweb.asm.tree.InsnList();var resume=new org.objectweb.asm.tree.LabelNode();
            if(m.name.equals("install")&&m.desc.equals("()V")){
                var begin=new org.objectweb.asm.tree.LabelNode();var end=new org.objectweb.asm.tree.LabelNode();var handler=new org.objectweb.asm.tree.LabelNode();
                entry.add(begin);entry.add(new org.objectweb.asm.tree.LdcInsnNode("transcen.reinforced.ReinforcedLayer"));entry.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.ICONST_0));entry.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.ACONST_NULL));
                entry.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,"java/lang/Class","forName","(Ljava/lang/String;ZLjava/lang/ClassLoader;)Ljava/lang/Class;",false));entry.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.POP));entry.add(end);entry.add(new org.objectweb.asm.tree.JumpInsnNode(org.objectweb.asm.Opcodes.GOTO,resume));
                entry.add(handler);entry.add(new org.objectweb.asm.tree.FrameNode(org.objectweb.asm.Opcodes.F_NEW,0,new Object[0],1,new Object[]{"java/lang/ClassNotFoundException"}));entry.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.POP));entry.add(new org.objectweb.asm.tree.MethodInsnNode(org.objectweb.asm.Opcodes.INVOKESTATIC,"com/example/transcenmod/reinforced/ReinforcedEvents","verifyMotherIntegrity","()V",false));entry.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.RETURN));
                m.tryCatchBlocks.add(0,new org.objectweb.asm.tree.TryCatchBlockNode(begin,end,handler,"java/lang/ClassNotFoundException"));guards++;
            }else if(m.name.equals("watchBodyAfterLogin")&&m.desc.equals("(Ljava/lang/Object;)V")){
                entry.add(new org.objectweb.asm.tree.FieldInsnNode(org.objectweb.asm.Opcodes.GETSTATIC,node.name,runtime,"Ljava/lang/Class;"));entry.add(new org.objectweb.asm.tree.JumpInsnNode(org.objectweb.asm.Opcodes.IFNONNULL,resume));entry.add(new org.objectweb.asm.tree.InsnNode(org.objectweb.asm.Opcodes.RETURN));guards++;
            }else continue;
            Object[] locals=m.desc.equals("()V")?new Object[0]:new Object[]{"java/lang/Object"};
            entry.add(resume);entry.add(new org.objectweb.asm.tree.FrameNode(org.objectweb.asm.Opcodes.F_NEW,locals.length,locals,0,new Object[0]));m.instructions.insert(entry);
        }
        if(guards!=2)throw new IllegalStateException("Original augmentation bridge entry ABI changed");
        var writer=new org.objectweb.asm.ClassWriter(org.objectweb.asm.ClassWriter.COMPUTE_MAXS);node.accept(writer);return writer.toByteArray();
    }

    private static byte[] packSymbols(String owner,Set<String> symbols) {
        var chunks=new java.util.ArrayList<String>();
        var chunk=new StringBuilder();

        for(String line:symbols) {
            if(line.length()>8000)throw new IllegalArgumentException("Oversized target symbol");
            if(chunk.length()+line.length()+1>8000){chunks.add(chunk.toString());chunk.setLength(0);}
            chunk.append(line).append('\n');
        }
        if(chunk.length()>0)chunks.add(chunk.toString());
        var writer=new org.objectweb.asm.ClassWriter(0);
        writer.visit(org.objectweb.asm.Opcodes.V1_8,org.objectweb.asm.Opcodes.ACC_FINAL|org.objectweb.asm.Opcodes.ACC_SUPER,
                owner,null,"java/lang/Object",null);
        var method=writer.visitMethod(org.objectweb.asm.Opcodes.ACC_STATIC,"chunks","()[Ljava/lang/String;",null,null);
        method.visitCode();
        method.visitLdcInsn(chunks.size());
        method.visitTypeInsn(org.objectweb.asm.Opcodes.ANEWARRAY,"java/lang/String");
        for(int index=0;index<chunks.size();index++) {
            method.visitInsn(org.objectweb.asm.Opcodes.DUP);
            method.visitLdcInsn(index);
            method.visitLdcInsn(chunks.get(index));
            method.visitInsn(org.objectweb.asm.Opcodes.AASTORE);
        }
        method.visitInsn(org.objectweb.asm.Opcodes.ARETURN);
        method.visitMaxs(4,0);
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }
}
