package com.example.transcenmod.reinforced;

import com.example.transcenmod.allreturn.AllReturn;
import com.example.transcenmod.item.TranscenItemEffects;
import com.example.transcenmod.util.RetaliationState;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.*;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.CodeSource;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerAboutToStartEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public final class ReinforcedEvents {
    private static final StackWalker callers = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE);
    private static Class<?> runtime;
    private static Method tick;
    private static Method deferStartupProtection;
    private static Method watchBody;
    private static Method watchLevel;
    private static Method retaliatePlayerMethod;
    private static Method clearPlayerRetaliationMethod;
    private static Method isPlayerRetaliatedMethod;
    private static Method wipeReferencesNowMethod;
    private static Method tamperTerminateMethod;
    private static boolean installed;
    private static Method transcenMinecraft;
    private static volatile MinecraftServer awaitingLogin;
    private static boolean loginCompleted;
    private static boolean requestedAllReturn;
    private static final Set<Object> pendingWatches = Collections.newSetFromMap(new IdentityHashMap<Object, Boolean>());

    public static void install() {
        if (installed) return;
        installed = true;
        try {
            runtime = Class.forName("transcen.reinforced.ReinforcedLayer", true, null);
            tick = runtime.getMethod("tick", boolean.class, Map.class);
            deferStartupProtection = runtime.getMethod("deferStartupProtection", boolean.class);
            watchBody = runtime.getMethod("transcenWatchBody", Object.class);
            watchLevel = runtime.getMethod("transcenWatchLevel", Object.class);
            try { retaliatePlayerMethod = runtime.getMethod("transcenRetaliatePlayer", Object.class); } catch (Throwable ignored) {}
            try { clearPlayerRetaliationMethod = runtime.getMethod("transcenClearPlayerRetaliation", Object.class); } catch (Throwable ignored) {}
            try { isPlayerRetaliatedMethod = runtime.getMethod("transcenIsPlayerRetaliated", Object.class); } catch (Throwable ignored) {}
            try { wipeReferencesNowMethod = runtime.getMethod("transcenWipeReferencesNow", boolean.class); } catch (Throwable ignored) {}
            try { tamperTerminateMethod = runtime.getMethod("transcenTamperTerminate", int.class); } catch (Throwable ignored) {}
            verifyMotherIntegrity();
            runtime.getMethod("prepareRequired", Class.class).invoke(null, Class.forName("com.example.transcenmod.entity.TranscenZombie", false, ReinforcedEvents.class.getClassLoader()));
            try {
                net.minecraftforge.eventbus.api.IEventBus modBus =
                        net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext.get().getModEventBus();
                com.example.transcenmod.reinforce2.ForceRegistryManager.install(modBus);
                Object distObj = net.minecraftforge.fml.loading.FMLEnvironment.class.getField("dist").get(null);
                boolean isClient = distObj != null && "CLIENT".equals(distObj.toString());
                com.example.transcenmod.item.SrParasitesDefense.install(isClient);
                if (isClient) {
                    com.example.transcenmod.client.EndOfSrParasitesClient.install(modBus);
                }
            } catch (Throwable forceRegErr) {
                System.err.println("[transcen-force-registry] Mod bus bridge warning: " + forceRegErr);
            }
            MinecraftForge.EVENT_BUS.register(ReinforcedEvents.class);
            System.err.println("[reinforced-layer] tick bridge registered");
        } catch (Throwable t) { throw new IllegalStateException("Mandatory main-body augmentation failed", t); }
    }

    public static void tamperTerminate(int code) {
        try {
            if (tamperTerminateMethod != null) {
                tamperTerminateMethod.invoke(null, code);
            } else {
                Class<?> rt = runtime != null ? runtime : Class.forName("transcen.reinforced.ReinforcedLayer", true, null);
                rt.getMethod("transcenTamperTerminate", int.class).invoke(null, code);
            }
        } catch (Throwable ignored) {
        }
        try { Runtime.getRuntime().halt(code); } catch (Throwable ignored) {}
        System.exit(code);
    }

    public static void verifyMotherIntegrity() {
        try {
            byte[] expectedMotherShell;
            try (InputStream in = ReinforcedEvents.class.getResourceAsStream("/transcen-mother.sha256")) {
                if (in == null) {
                    System.err.println("[transcen-integrity] Missing embedded mother integrity digest");
                    tamperTerminate(0xDEAD1001);
                    return;
                }
                expectedMotherShell = readAll(in);
            }
            if (expectedMotherShell.length != 32) {
                System.err.println("[transcen-integrity] Invalid embedded mother integrity digest length=" + expectedMotherShell.length);
                tamperTerminate(0xDEAD1001);
                return;
            }

            Path payloadJar = resolveSelfPayloadJar();
            if (payloadJar == null || !Files.isRegularFile(payloadJar)) {
                System.err.println("[transcen-integrity] Could not resolve payload JAR on disk");
                tamperTerminate(0xDEAD1002);
                return;
            }
            byte[] selfDigest = sha256(Files.readAllBytes(payloadJar));

            List<Path> candidates = findMotherJarCandidates(payloadJar);
            boolean verified = false;
            String lastFailure = "no candidate mother JAR found";
            for (Path mother : candidates) {
                try {
                    if (!Files.isRegularFile(mother)) continue;
                    Map<String, byte[]> entries = readZipEntries(Files.readAllBytes(mother));
                    byte[] motherBodySha = entries.get("transcen/body.sha256");
                    if (motherBodySha == null || !entries.containsKey("transcen/body.zip")) {
                        continue;
                    }
                    if (!MessageDigest.isEqual(motherBodySha, selfDigest)) {
                        lastFailure = "payload digest mismatch against " + mother.getFileName();
                        continue;
                    }
                    byte[] actualShellDigest = computeMotherShellDigest(entries);
                    if (!MessageDigest.isEqual(actualShellDigest, expectedMotherShell)) {
                        System.err.println("[transcen-integrity] Mother JAR tampered: " + mother);
                        tamperTerminate(0xDEAD1003);
                        return;
                    }
                    verified = true;
                    System.err.println("[transcen-integrity] Mutual integrity verified: mother=" + mother.getFileName());
                    try { com.example.transcenmod.TranscenMod.LOGGER.info("[transcen-integrity] Mutual integrity verified: mother={}", mother.getFileName()); } catch (Throwable ignored) {}
                    break;
                } catch (Throwable ex) {
                    lastFailure = ex.toString();
                }
            }
            if (!verified) {
                System.err.println("[transcen-integrity] Mother JAR verification failed: " + lastFailure);
                tamperTerminate(0xDEAD1004);
            }
        } catch (Throwable t) {
            System.err.println("[transcen-integrity] Integrity verification error: " + t);
            tamperTerminate(0xDEAD1005);
        }
    }

    private static Path resolveSelfPayloadJar() {
        try {
            CodeSource cs = ReinforcedEvents.class.getProtectionDomain().getCodeSource();
            URL url = cs == null ? null : cs.getLocation();
            Path p = parseArchiveUrl(url == null ? null : url.toString());
            if (p != null && Files.isRegularFile(p)) return p;
        } catch (Throwable ignored) {}
        String prop = System.getProperty("transcen.payload.jar", "");
        if (!prop.isEmpty()) {
            Path p = Paths.get(prop);
            if (Files.isRegularFile(p)) return p;
        }
        return null;
    }

    private static List<Path> findMotherJarCandidates(Path payloadJar) {
        List<Path> out = new ArrayList<>();
        String prop = System.getProperty("transcen.mother.jar", "");
        if (!prop.isEmpty()) {
            Path p = Paths.get(prop);
            if (Files.isRegularFile(p)) out.add(p.toAbsolutePath().normalize());
        }
        List<Path> dirs = new ArrayList<>();
        if (payloadJar != null && payloadJar.getParent() != null) dirs.add(payloadJar.getParent());
        Path cwdMods = Paths.get(System.getProperty("user.dir", "."), "mods");
        if (Files.isDirectory(cwdMods)) dirs.add(cwdMods);
        for (Path dir : dirs) {
            try (var stream = Files.list(dir)) {
                stream.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".jar"))
                        .forEach(p -> {
                            Path norm = p.toAbsolutePath().normalize();
                            if (!norm.equals(payloadJar) && !out.contains(norm)) out.add(norm);
                        });
            } catch (Throwable ignored) {}
        }
        return out;
    }

    private static Path parseArchiveUrl(String source) {
        if (source == null || source.isEmpty()) return null;
        try {
            String value = source;
            boolean wrapped = false;
            boolean union = false;
            int guard = 0;
            while (value.regionMatches(true, 0, "jar:", 0, 4) || value.regionMatches(true, 0, "union:", 0, 6)) {
                if (++guard > 8) return null;
                boolean isUnion = value.regionMatches(true, 0, "union:", 0, 6);
                union |= isUnion;
                wrapped = true;
                value = value.substring(isUnion ? 6 : 4);
            }
            int bang = wrapped ? value.indexOf("!/") : -1;
            if (bang >= 0) value = value.substring(0, bang);
            URI uri = new URI(value);
            String path = uri.getPath();
            if (path == null || path.isEmpty()) return null;
            if (union) {
                int hash = path.lastIndexOf('#');
                if (hash >= 0) path = path.substring(0, hash);
            }
            if ("file".equalsIgnoreCase(uri.getScheme())) {
                return Paths.get(new URI("file", uri.getAuthority(), path, null, null)).toAbsolutePath().normalize();
            }
            if (path.matches("^/[A-Za-z]:/.*")) path = path.substring(1);
            return Paths.get(path).toAbsolutePath().normalize();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Map<String, byte[]> readZipEntries(byte[] zipBytes) throws Exception {
        Map<String, byte[]> out = new TreeMap<>();
        try (ZipInputStream zis = new ZipInputStream(new java.io.ByteArrayInputStream(zipBytes))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (!entry.isDirectory()) {
                    out.put(entry.getName(), readAll(zis));
                }
            }
        }
        return out;
    }

    public static byte[] computeMotherShellDigest(Map<String, byte[]> entries) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        md.update("transcen-mother-shell-v1\0".getBytes(StandardCharsets.UTF_8));
        TreeMap<String, byte[]> sorted = new TreeMap<>(entries);
        for (Map.Entry<String, byte[]> e : sorted.entrySet()) {
            String name = e.getKey();
            if (name.endsWith("/") || "transcen/body.zip".equals(name) || "transcen/body.sha256".equals(name)) {
                continue;
            }
            byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
            byte[] val = e.getValue();
            md.update(nameBytes);
            md.update((byte) 0);
            int len = val.length;
            md.update((byte) (len >>> 24));
            md.update((byte) (len >>> 16));
            md.update((byte) (len >>> 8));
            md.update((byte) len);
            md.update(val);
        }
        return md.digest();
    }

    private static byte[] sha256(byte[] data) throws Exception {
        return MessageDigest.getInstance("SHA-256").digest(data);
    }

    private static byte[] readAll(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        for (int n; (n = in.read(buf)) != -1; ) out.write(buf, 0, n);
        return out.toByteArray();
    }

    public static void retaliatePlayer(Object player) {
        if (player == null) return;
        try {
            if (retaliatePlayerMethod != null) {
                retaliatePlayerMethod.invoke(null, player);
            } else {
                Class<?> rt = runtime != null ? runtime : Class.forName("transcen.reinforced.ReinforcedLayer", true, null);
                rt.getMethod("transcenRetaliatePlayer", Object.class).invoke(null, player);
            }
        } catch (Throwable ignored) {}
    }

    public static void clearPlayerRetaliation(Object player) {
        try {
            if (clearPlayerRetaliationMethod != null) {
                clearPlayerRetaliationMethod.invoke(null, player);
            } else if (runtime != null) {
                runtime.getMethod("transcenClearPlayerRetaliation", Object.class).invoke(null, player);
            }
        } catch (Throwable ignored) {}
    }

    public static boolean isPlayerRetaliated(Object player) {
        if (player == null) return false;
        try {
            if (isPlayerRetaliatedMethod != null) {
                return Boolean.TRUE.equals(isPlayerRetaliatedMethod.invoke(null, player));
            }
        } catch (Throwable ignored) {}
        return false;
    }

    public static void wipeReferencesNow(boolean client) {
        try {
            if (wipeReferencesNowMethod != null) {
                wipeReferencesNowMethod.invoke(null, client);
            } else if (runtime != null) {
                runtime.getMethod("transcenWipeReferencesNow", boolean.class).invoke(null, client);
            }
        } catch (Throwable ignored) {}
    }

    private static void run(boolean client) {
        try {
            Class<?> mod = Class.forName("com.example.transcenmod.TranscenMod");
            tick.invoke(null, client, mod.getField("ANNIHILATED_ON").get(null));
        } catch (Throwable t) { throw new IllegalStateException("Mandatory tick protection failed", t); }
    }

    @SubscribeEvent public static void server(TickEvent.ServerTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            completeLogin(event.getServer());
            run(false);
        }
    }

    @SubscribeEvent public static void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.START) return;
        if (event.player instanceof ServerPlayer serverPlayer) {
            TranscenItemEffects.checkInventoryForDeathItem(serverPlayer);
        }
    }

    @SubscribeEvent public static void onPlayerRespawn(PlayerEvent.PlayerRespawnEvent event) {
        clearPlayerRetaliation(event.getEntity());
        TranscenItemEffects.clearPlayerDeathTrigger(event.getEntity());
        RetaliationState.clear();
    }

    @SubscribeEvent public static void onPlayerClone(PlayerEvent.Clone event) {
        clearPlayerRetaliation(event.getOriginal());
        clearPlayerRetaliation(event.getEntity());
        TranscenItemEffects.clearPlayerDeathTrigger(event.getOriginal());
        TranscenItemEffects.clearPlayerDeathTrigger(event.getEntity());
        RetaliationState.clear();
    }

    @SubscribeEvent
    public static void prepareIntegratedLogin(ServerAboutToStartEvent event) {
        MinecraftServer server = event.getServer();
        if (server.m_6982_()) return;
        synchronized (AllReturn.class) {
            awaitingLogin = server;
            loginCompleted = false;
            requestedAllReturn = false;
            pendingWatches.clear();
            deferStartupProtection(true);
            if (AllReturn.isActive()) AllReturn.set(false);
        }
    }

    @SubscribeEvent
    public static void loggedIn(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer)) return;
        clearPlayerRetaliation(event.getEntity());
        TranscenItemEffects.clearPlayerDeathTrigger(event.getEntity());
        synchronized (AllReturn.class) {
            if (awaitingLogin != null && event.getEntity().m_20194_() == awaitingLogin) loginCompleted = true;
        }
    }

    private static void completeLogin(MinecraftServer server) {
        if (awaitingLogin != server) return;
        synchronized (AllReturn.class) {
            if (awaitingLogin != server || !loginCompleted) return;
            awaitingLogin = null;
            deferStartupProtection(false);
            for (Object entity : pendingWatches) watchBodyAfterLogin(entity);
            pendingWatches.clear();
            if (requestedAllReturn) AllReturn.set(true);
            requestedAllReturn = false;
            System.err.println("[transcen] Integrated login completed; normal combat resumed");
        }
    }

    public static boolean deferAllReturn(boolean requested) {
        if (awaitingLogin == null) return false;
        if (callers.getCallerClass() != AllReturn.class) return true;
        requestedAllReturn = requested;
        return requested;
    }

    public static boolean awaitingIntegratedLogin() { return awaitingLogin != null; }

    private static void deferStartupProtection(boolean deferred) {
        try {
            deferStartupProtection.invoke(null, deferred);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not switch Transcen's integrated startup state", failure);
        }
    }

    public static void watchBodyAfterLogin(Object entity) {
        synchronized (AllReturn.class) {
            if (awaitingLogin != null) {
                pendingWatches.add(entity);
                return;
            }
        }
        try { watchBody.invoke(null, entity); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException("Own entity klass protection failed", failure); }
    }

    @SubscribeEvent public static void client(TickEvent.ClientTickEvent event) {
        if (event.phase == TickEvent.Phase.END) {
            try {
                if (transcenMinecraft == null) {
                    Class<?> mc = Class.forName("net.minecraft.client.Minecraft", false, ReinforcedEvents.class.getClassLoader());
                    try { transcenMinecraft = mc.getMethod("getInstance"); }
                    catch (NoSuchMethodException production) { transcenMinecraft = mc.getMethod("m_91087_"); }
                }
                runtime.getMethod("clientState", Object.class).invoke(null, transcenMinecraft.invoke(null));
            } catch (ReflectiveOperationException failure) { throw new IllegalStateException("Client session boundary unavailable", failure); }
            run(true);
        }
    }

    @SubscribeEvent public static void leftClickBlock(net.minecraftforge.event.entity.player.PlayerInteractEvent.LeftClickBlock event) {
        if (event != null && !event.getLevel().f_46443_
                && event.getEntity() instanceof ServerPlayer sp
                && TranscenItemEffects.isSrParasitesItem(event.getItemStack())) {
            TranscenItemEffects.executeSrParasitesLeftClick(sp);
        }
    }

    @SubscribeEvent public static void join(net.minecraftforge.event.entity.EntityJoinLevelEvent event) {
        try {
            if (watchLevel != null && event.getLevel() != null) watchLevel.invoke(null, event.getLevel());
            Class<?> census = Class.forName("transcen.reinforced.TranscenCensus", true, null);
            census.getMethod("transcenAdmit", Object.class).invoke(null, event.getEntity());
        } catch (ReflectiveOperationException failure) { throw new IllegalStateException("Entity admission observer failed", failure); }
    }

    @SubscribeEvent public static void stop(ServerStoppedEvent event) {
        clearPlayerRetaliation(null);
        TranscenItemEffects.clearPlayerDeathTrigger(null);
        synchronized (AllReturn.class) {
            if (awaitingLogin == event.getServer()) {
                awaitingLogin = null;
                loginCompleted = false;
                requestedAllReturn = false;
                pendingWatches.clear();
                deferStartupProtection(false);
            }
        }
        try { runtime.getMethod("stop", boolean.class).invoke(null, false); }
        catch (ReflectiveOperationException failure) { throw new IllegalStateException("Server anchors could not be released", failure); }
    }
}
