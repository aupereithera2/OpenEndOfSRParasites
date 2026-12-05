package transcen.boot;

import java.io.*;
import java.lang.management.ManagementFactory;
import java.net.JarURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class TranscenJarLauncher {
    private static final String TARGET_MC = "1.20.1";
    private static final int MIN_FORGE_MAJOR = 47;
    private static final int MIN_FORGE_MINOR = 4;
    private static final int MIN_FORGE_PATCH = 11;
    private static final String CONFIG_FILE_44 = "transcen-config-4.4(\u653emods\u6587\u4ef6\u5939).txt";
    private static final String CONFIG_FILE_433 = "transcen-config-4.3.3(\u653emods\u6587\u4ef6\u5939).txt";
    private static final String CONFIG_FILE_43 = "transcen-config-4.3(\u653emods\u6587\u4ef6\u5939).txt";
    private static final String CONFIG_FILE = "transcen-config-4.2(\u653emods\u6587\u4ef6\u5939).txt";

    private TranscenJarLauncher() {}

    private static native String[] nativePrepareLaunch(String runtimeJarPath, int flags, byte[] digests, String[] paths);

    public static void main(String[] args) {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) return;
        try {
            Path jarPath = resolveOwnJar();
            if (jarPath == null) return;
            Path startDir = jarPath.getParent();
            if (startDir == null) return;

            LaunchTarget target = findNearestForgeUpward(jarPath, startDir);
            if (target == null) return;

            launch(jarPath, target);
        } catch (Throwable ignored) {

        }
    }

    private static Path resolveOwnJar() {
        try {
            URL loc = TranscenJarLauncher.class.getProtectionDomain().getCodeSource().getLocation();
            if (loc == null) return null;
            if ("jar".equalsIgnoreCase(loc.getProtocol())) {
                loc = ((JarURLConnection) loc.openConnection()).getJarFileURL();
            }
            Path p = Paths.get(loc.toURI()).toAbsolutePath().normalize();
            return Files.isRegularFile(p) ? p : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static final class ForgeVersion implements Comparable<ForgeVersion> {
        final int major, minor, patch;
        final String raw;
        ForgeVersion(int major, int minor, int patch, String raw) {
            this.major = major; this.minor = minor; this.patch = patch; this.raw = raw;
        }
        boolean isAtLeastMin() {
            if (major != MIN_FORGE_MAJOR) return major > MIN_FORGE_MAJOR;
            if (minor != MIN_FORGE_MINOR) return minor > MIN_FORGE_MINOR;
            return patch >= MIN_FORGE_PATCH;
        }
        @Override public int compareTo(ForgeVersion o) {
            int c = Integer.compare(major, o.major);
            if (c != 0) return c;
            c = Integer.compare(minor, o.minor);
            if (c != 0) return c;
            return Integer.compare(patch, o.patch);
        }
        static ForgeVersion parse(String s) {
            if (s == null) return null;
            String[] parts = s.trim().split("[.\\-+]");
            if (parts.length < 3) return null;
            try {
                return new ForgeVersion(Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), s.trim());
            } catch (NumberFormatException e) {
                return null;
            }
        }
    }

    private static final class LaunchTarget {
        final Path mcRoot;
        final Path versionDir;
        final Path versionJson;
        final String versionName;
        final ForgeVersion forgeVersion;
        final Map<String, Object> mergedJson;
        LaunchTarget(Path mcRoot, Path versionDir, Path versionJson, String versionName,
                     ForgeVersion forgeVersion, Map<String, Object> mergedJson) {
            this.mcRoot = mcRoot;
            this.versionDir = versionDir;
            this.versionJson = versionJson;
            this.versionName = versionName;
            this.forgeVersion = forgeVersion;
            this.mergedJson = mergedJson;
        }
    }

    private static LaunchTarget findNearestForgeUpward(Path jarPath, Path startDir) {
        Path jarDir = jarPath != null ? jarPath.getParent() : startDir;
        for (Path dir = startDir.toAbsolutePath().normalize(); dir != null; dir = dir.getParent()) {
            List<LaunchTarget> found = new ArrayList<>();

            Path parent = dir.getParent();
            if (parent != null && "versions".equalsIgnoreCase(String.valueOf(parent.getFileName()))) {
                Path mcRoot = parent.getParent();
                if (mcRoot != null && Files.isDirectory(mcRoot.resolve("libraries"))) {
                    LaunchTarget t = inspectVersionDir(mcRoot, dir);
                    if (t != null) found.add(t);
                }
            }

            if (found.isEmpty() && Files.isDirectory(dir.resolve("versions")) && Files.isDirectory(dir.resolve("libraries"))) {
                scanVersionsFolder(dir, dir.resolve("versions"), found);
            }

            Path dotMc = dir.resolve(".minecraft");
            if (found.isEmpty() && Files.isDirectory(dotMc.resolve("versions")) && Files.isDirectory(dotMc.resolve("libraries"))) {
                scanVersionsFolder(dotMc, dotMc.resolve("versions"), found);
            }

            if (!found.isEmpty()) {
                final Path normJarDir = jarDir == null ? null : jarDir.toAbsolutePath().normalize();
                found.sort((a, b) -> {
                    int sa = scoreCandidate(a, normJarDir);
                    int sb = scoreCandidate(b, normJarDir);
                    if (sa != sb) return Integer.compare(sb, sa);
                    return b.forgeVersion.compareTo(a.forgeVersion);
                });
                return found.get(0);
            }
        }
        return null;
    }

    private static int scoreCandidate(LaunchTarget t, Path normJarDir) {
        int score = 0;
        Path verMods = t.versionDir.resolve("mods").toAbsolutePath().normalize();
        Path rootMods = t.mcRoot.resolve("mods").toAbsolutePath().normalize();
        int hmclGameDirType = readHmclGameDirType(t.versionDir);
        if (normJarDir != null && normJarDir.equals(verMods)) {
            score += 1000;
        } else if (normJarDir != null && normJarDir.equals(rootMods)) {
            if (hmclGameDirType == 0) score += 500;
        }
        String name = String.valueOf(t.versionDir.getFileName()).toLowerCase(Locale.ROOT);

        if (name.matches("1\\.20\\.1[-_ ]*forge[-_ ]*[0-9.]+")) {
            score += 100;
        }
        return score;
    }

    private static int readHmclGameDirType(Path versionDir) {
        Path cfg = versionDir.resolve("hmclversion.cfg");
        if (!Files.isRegularFile(cfg)) return -1;
        try {
            String raw = Files.readString(cfg, StandardCharsets.UTF_8);
            int idx = raw.indexOf("\"gameDirType\"");
            if (idx < 0) return -1;
            int colon = raw.indexOf(':', idx);
            if (colon < 0) return -1;
            int p = colon + 1;
            while (p < raw.length() && Character.isWhitespace(raw.charAt(p))) p++;
            int start = p;
            while (p < raw.length() && (Character.isDigit(raw.charAt(p)) || raw.charAt(p) == '-')) p++;
            if (p > start) return Integer.parseInt(raw.substring(start, p));
        } catch (Throwable ignored) {}
        return -1;
    }

    private static void scanVersionsFolder(Path mcRoot, Path versionsDir, List<LaunchTarget> out) {
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(versionsDir)) {
            for (Path sub : stream) {
                if (Files.isDirectory(sub)) {
                    LaunchTarget t = inspectVersionDir(mcRoot, sub);
                    if (t != null) out.add(t);
                }
            }
        } catch (IOException ignored) {}
    }

    @SuppressWarnings("unchecked")
    private static LaunchTarget inspectVersionDir(Path mcRoot, Path versionDir) {
        String dirName = String.valueOf(versionDir.getFileName());
        Path jsonPath = versionDir.resolve(dirName + ".json");
        if (!Files.isRegularFile(jsonPath)) {
            jsonPath = null;
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(versionDir, "*.json")) {
                for (Path candidate : stream) {
                    if (Files.isRegularFile(candidate)) { jsonPath = candidate; break; }
                }
            } catch (IOException ignored) {}
        }
        if (jsonPath == null) return null;

        try {
            String raw = Files.readString(jsonPath, StandardCharsets.UTF_8);
            if (!raw.contains("1.20.1") || (!raw.contains("forge") && !raw.contains("Forge"))) return null;
            Object parsed = new JsonParser(raw).parseValue();
            if (!(parsed instanceof Map)) return null;
            Map<String, Object> root = (Map<String, Object>) parsed;

            Map<String, Object> merged = mergeInheritsFrom(mcRoot, root);
            String mcVer = extractGameArgValue(merged, "--fml.mcVersion");
            String forgeVerStr = extractGameArgValue(merged, "--fml.forgeVersion");

            if (mcVer == null && TARGET_MC.equals(asString(root.get("inheritsFrom")))) {
                mcVer = TARGET_MC;
            }
            if (forgeVerStr == null) {
                forgeVerStr = extractForgeVersionFromLibraries(merged);
            }
            if (!TARGET_MC.equals(mcVer) || forgeVerStr == null) return null;

            ForgeVersion fv = ForgeVersion.parse(forgeVerStr);
            if (fv == null || !fv.isAtLeastMin()) return null;

            String versionName = asString(root.get("id"));
            if (versionName == null || versionName.isEmpty()) versionName = dirName;
            return new LaunchTarget(mcRoot, versionDir, jsonPath, versionName, fv, merged);
        } catch (Throwable ignored) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> mergeInheritsFrom(Path mcRoot, Map<String, Object> child) throws IOException {
        String parentId = asString(child.get("inheritsFrom"));
        if (parentId == null || parentId.isEmpty()) return child;
        Path parentJsonPath = mcRoot.resolve("versions").resolve(parentId).resolve(parentId + ".json");
        if (!Files.isRegularFile(parentJsonPath)) return child;
        Object parsed = new JsonParser(Files.readString(parentJsonPath, StandardCharsets.UTF_8)).parseValue();
        if (!(parsed instanceof Map)) return child;
        Map<String, Object> parent = mergeInheritsFrom(mcRoot, (Map<String, Object>) parsed);

        Map<String, Object> merged = new LinkedHashMap<>(parent);
        for (Map.Entry<String, Object> e : child.entrySet()) {
            String k = e.getKey();
            if ("libraries".equals(k)) {
                List<Object> libs = new ArrayList<>();
                Object pLibs = parent.get("libraries");
                if (pLibs instanceof List) libs.addAll((List<Object>) pLibs);
                if (e.getValue() instanceof List) libs.addAll((List<Object>) e.getValue());
                merged.put("libraries", libs);
            } else if ("arguments".equals(k) && e.getValue() instanceof Map && parent.get("arguments") instanceof Map) {
                Map<String, Object> pArgs = (Map<String, Object>) parent.get("arguments");
                Map<String, Object> cArgs = (Map<String, Object>) e.getValue();
                Map<String, Object> mArgs = new LinkedHashMap<>(pArgs);
                for (String sub : new String[]{"jvm", "game"}) {
                    List<Object> combined = new ArrayList<>();
                    if (pArgs.get(sub) instanceof List) combined.addAll((List<Object>) pArgs.get(sub));
                    if (cArgs.get(sub) instanceof List) combined.addAll((List<Object>) cArgs.get(sub));
                    mArgs.put(sub, combined);
                }
                merged.put("arguments", mArgs);
            } else {
                merged.put(k, e.getValue());
            }
        }
        return merged;
    }

    @SuppressWarnings("unchecked")
    private static String extractGameArgValue(Map<String, Object> json, String flag) {
        Object argsObj = json.get("arguments");
        if (!(argsObj instanceof Map)) return null;
        Object gameObj = ((Map<String, Object>) argsObj).get("game");
        if (!(gameObj instanceof List)) return null;
        List<Object> list = (List<Object>) gameObj;
        for (int i = 0; i + 1 < list.size(); i++) {
            if (flag.equals(asString(list.get(i)))) {
                return asString(list.get(i + 1));
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static String extractForgeVersionFromLibraries(Map<String, Object> json) {
        Object libsObj = json.get("libraries");
        if (!(libsObj instanceof List)) return null;
        for (Object item : (List<Object>) libsObj) {
            if (!(item instanceof Map)) continue;
            String name = asString(((Map<String, Object>) item).get("name"));
            if (name == null) continue;
            if (name.startsWith("net.minecraftforge:fmlloader:1.20.1-") || name.startsWith("net.minecraftforge:forge:1.20.1-")) {
                String tail = name.substring(name.indexOf("1.20.1-") + 7);
                int colon = tail.indexOf(':');
                return colon >= 0 ? tail.substring(0, colon) : tail;
            }
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private static void launch(Path jarPath, LaunchTarget target) throws Exception {
        Path mcRoot = target.mcRoot;
        Path versionDir = target.versionDir;
        Path librariesDir = mcRoot.resolve("libraries").toAbsolutePath().normalize();
        Path assetsDir = mcRoot.resolve("assets").toAbsolutePath().normalize();
        Path gameDir = resolveGameDir(jarPath, mcRoot, versionDir);

        Path nativesDir = resolveNativesDir(versionDir, target.versionName);
        String assetIndex = resolveAssetIndex(target.mergedJson);
        String mainClass = asString(target.mergedJson.get("mainClass"));
        if (mainClass == null || mainClass.isEmpty()) {
            mainClass = "cpw.mods.bootstraplauncher.BootstrapLauncher";
        }

        String classpath = buildClasspath(target, librariesDir);
        String[] player = resolvePlayer(gameDir, mcRoot);

        Map<String, String> vars = new HashMap<>();
        vars.put("${natives_directory}", nativesDir.toString());
        vars.put("${launcher_name}", "Transcen");
        vars.put("${launcher_version}", "4.3");
        vars.put("${classpath}", classpath);
        vars.put("${library_directory}", librariesDir.toString());
        vars.put("${classpath_separator}", File.pathSeparator);
        vars.put("${version_name}", target.versionName);
        vars.put("${auth_player_name}", player[0]);
        vars.put("${game_directory}", gameDir.toString());
        vars.put("${assets_root}", assetsDir.toString());
        vars.put("${assets_index_name}", assetIndex);
        vars.put("${auth_uuid}", player[1]);
        vars.put("${auth_access_token}", "0");
        vars.put("${clientid}", "${clientid}");
        vars.put("${auth_xuid}", "${auth_xuid}");
        vars.put("${user_type}", "msa");
        vars.put("${version_type}", "Transcen");
        vars.put("${resolution_width}", "854");
        vars.put("${resolution_height}", "480");

        Path tempDir = Files.createTempDirectory("transcen-jar-agent-" + ProcessHandle.current().pid() + "-");
        Path dllPath = tempDir.resolve("transcen_reinforced.dll");
        Path runtimeJar = tempDir.resolve("transcen_runtime.jar");
        extractResource("/transcen/reinforced-native.dll.txt", dllPath);
        extractResource("/transcen/reinforced-runtime.jar.txt", runtimeJar);

        int cfgFlags = ReleaseConfiguration.flags();
        byte[] cfgDigests = ReleaseConfiguration.digests();
        String[] cfgPaths = ReleaseConfiguration.dllPaths();
        Path modsDir = gameDir.resolve("mods");
        if (Files.isDirectory(modsDir)) {
            Path modsCfg = modsDir.resolve(CONFIG_FILE_44);
            if (!Files.isRegularFile(modsCfg, LinkOption.NOFOLLOW_LINKS)) {
                modsCfg = modsDir.resolve(CONFIG_FILE_433);
            }
            if (!Files.isRegularFile(modsCfg, LinkOption.NOFOLLOW_LINKS)) {
                modsCfg = modsDir.resolve(CONFIG_FILE_43);
            }
            if (!Files.isRegularFile(modsCfg, LinkOption.NOFOLLOW_LINKS)) {
                modsCfg = modsDir.resolve(CONFIG_FILE);
            }
            if (Files.isRegularFile(modsCfg, LinkOption.NOFOLLOW_LINKS)) {
                try {
                    String text = Files.readString(modsCfg, StandardCharsets.UTF_8);
                    if (text.startsWith("\uFEFF")) text = text.substring(1);
                    ReleaseConfiguration parsed = ReleaseConfiguration.parse(text);
                    if (parsed != null) {
                        cfgFlags = parsed.rawFlags();
                        cfgDigests = parsed.rawDigests();
                        cfgPaths = parsed.rawDllPaths();
                    }
                } catch (Throwable ignored) {}
            } else {
                try {
                    Files.writeString(modsDir.resolve(CONFIG_FILE_44), ReleaseConfiguration.DEFAULT_CONFIG_TEXT,
                            StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
                } catch (Throwable ignored) {}
            }
        }

        System.load(dllPath.toAbsolutePath().toString());
        String[] spec = nativePrepareLaunch(runtimeJar.toAbsolutePath().toString(), cfgFlags, cfgDigests, cfgPaths);
        if (spec == null || spec.length < 3 || spec[0] == null || spec[1] == null || spec[2] == null) {
            cleanupTemp(tempDir);
            return;
        }
        String agentFlag = "-agentpath:" + spec[0] + "=" + spec[1];
        String restartProof = spec[2];

        String javaExe = resolveJavaExecutable(jarPath != null ? jarPath.getParent() : gameDir);
        List<String> jvmArgs = new ArrayList<>();
        jvmArgs.add("-XX:+UseG1GC");
        jvmArgs.add("-XX:-UseAdaptiveSizePolicy");
        jvmArgs.add("-XX:-OmitStackTraceInFastThrow");
        jvmArgs.add("-Dfml.ignoreInvalidMinecraftCertificates=true");
        jvmArgs.add("-Dfml.ignorePatchDiscrepancies=true");
        jvmArgs.add("-Xms512M");
        jvmArgs.add("-Xmx" + chooseMaxHeapMb() + "M");
        collectArguments(target.mergedJson, "jvm", vars, jvmArgs);

        jvmArgs.removeIf(a -> isForeignAgentOption(a) || isVerifyOption(a));

        List<String> gameArgs = new ArrayList<>();
        collectArguments(target.mergedJson, "game", vars, gameArgs);
        if (!gameArgs.contains("--width")) {
            gameArgs.add("--width"); gameArgs.add("854");
            gameArgs.add("--height"); gameArgs.add("480");
        }

        List<String> command = new ArrayList<>();
        command.add(javaExe);
        command.add(agentFlag);
        command.add("-noverify");
        command.addAll(jvmArgs);
        command.add(mainClass);
        command.addAll(gameArgs);

        Map<String, String> env = new LinkedHashMap<>(System.getenv());
        env.keySet().removeIf(k -> k.equalsIgnoreCase("JAVA_TOOL_OPTIONS")
                || k.equalsIgnoreCase("_JAVA_OPTIONS")
                || k.equalsIgnoreCase("JDK_JAVA_OPTIONS"));
        env.put("TRANSCEN_RESTART_STAGE", "game");
        env.put("TRANSCEN_RESTART_PROOF", restartProof);

        int approxLen = 0;
        for (String a : command) approxLen += a.length() + 3;
        if (approxLen > 30000) {
            StringBuilder jdkOpts = new StringBuilder();
            for (String a : jvmArgs) {
                if (jdkOpts.length() > 0) jdkOpts.append(' ');
                jdkOpts.append(quoteForJdkOptions(a));
            }
            env.put("JDK_JAVA_OPTIONS", jdkOpts.toString());
            command = new ArrayList<>();
            command.add(javaExe);
            command.add(agentFlag);
            command.add("-noverify");
            command.add(mainClass);
            command.addAll(gameArgs);
        }

        ProcessBuilder pb = new ProcessBuilder(command);
        pb.directory(gameDir.toFile());
        pb.environment().clear();
        pb.environment().putAll(env);
        if (System.console() != null) {
            pb.inheritIO();
        } else {
            pb.redirectOutput(ProcessBuilder.Redirect.DISCARD);
            pb.redirectError(ProcessBuilder.Redirect.DISCARD);
        }

        Process child = pb.start();
        try {
            child.waitFor();
        } finally {
            cleanupTemp(tempDir);
        }
    }

    private static boolean isForeignAgentOption(String arg) {
        if (arg == null) return false;
        String lower = arg.toLowerCase(Locale.ROOT);
        return lower.startsWith("-javaagent:") || lower.startsWith("-agentpath:")
                || lower.startsWith("-agentlib:") || lower.startsWith("-xrun");
    }

    private static boolean isVerifyOption(String arg) {
        return "-noverify".equals(arg) || (arg != null && arg.startsWith("-Xverify:"));
    }

    private static Path resolveGameDir(Path jarPath, Path mcRoot, Path versionDir) {
        Path normVer = versionDir.toAbsolutePath().normalize();
        Path normRoot = mcRoot.toAbsolutePath().normalize();
        Path jarDir = jarPath == null ? null : jarPath.getParent();
        if (jarDir != null) {
            Path normJarDir = jarDir.toAbsolutePath().normalize();
            if (normJarDir.equals(normVer.resolve("mods").normalize())) {
                return normVer;
            }
            if (normJarDir.equals(normRoot.resolve("mods").normalize())) {
                return normRoot;
            }
        }
        int hmclType = readHmclGameDirType(normVer);
        if (hmclType == 0) return normRoot;
        if (hmclType == 1) return normVer;
        return (Files.isDirectory(normVer.resolve("mods")) || Files.exists(normVer.resolve("options.txt")))
                ? normVer
                : normRoot;
    }

    private static Path resolveNativesDir(Path versionDir, String versionName) {
        Path p1 = versionDir.resolve(versionName + "-natives");
        if (Files.isDirectory(p1)) return p1.toAbsolutePath().normalize();
        Path p2 = versionDir.resolve("natives");
        if (Files.isDirectory(p2)) return p2.toAbsolutePath().normalize();
        try (DirectoryStream<Path> s = Files.newDirectoryStream(versionDir)) {
            for (Path sub : s) {
                if (Files.isDirectory(sub) && String.valueOf(sub.getFileName()).toLowerCase(Locale.ROOT).contains("native")) {
                    return sub.toAbsolutePath().normalize();
                }
            }
        } catch (IOException ignored) {}
        return p1.toAbsolutePath().normalize();
    }

    @SuppressWarnings("unchecked")
    private static String resolveAssetIndex(Map<String, Object> json) {
        Object ai = json.get("assetIndex");
        if (ai instanceof Map) {
            String id = asString(((Map<String, Object>) ai).get("id"));
            if (id != null && !id.isEmpty()) return id;
        }
        String assets = asString(json.get("assets"));
        return (assets != null && !assets.isEmpty()) ? assets : "5";
    }

    @SuppressWarnings("unchecked")
    private static String buildClasspath(LaunchTarget target, Path librariesDir) {
        LinkedHashSet<String> cp = new LinkedHashSet<>();
        Object libsObj = target.mergedJson.get("libraries");
        if (libsObj instanceof List) {
            for (Object item : (List<Object>) libsObj) {
                if (!(item instanceof Map)) continue;
                Map<String, Object> lib = (Map<String, Object>) item;
                if (!rulesAllowWindows(lib.get("rules"), false)) continue;
                String rel = null;
                Object dl = lib.get("downloads");
                if (dl instanceof Map) {
                    Object art = ((Map<String, Object>) dl).get("artifact");
                    if (art instanceof Map) rel = asString(((Map<String, Object>) art).get("path"));
                }
                if (rel == null) {
                    String coord = asString(lib.get("name"));
                    rel = mavenToPath(coord);
                }
                if (rel != null) {
                    Path p = librariesDir.resolve(rel.replace('/', File.separatorChar)).toAbsolutePath().normalize();
                    if (Files.isRegularFile(p)) cp.add(p.toString());
                }
            }
        }
        Path versionJar = target.versionDir.resolve(target.versionName + ".jar").toAbsolutePath().normalize();
        if (Files.isRegularFile(versionJar)) {
            cp.add(versionJar.toString());
        } else {
            String inherits = asString(target.mergedJson.get("inheritsFrom"));
            if (inherits != null && !inherits.isEmpty()) {
                Path parentJar = target.mcRoot.resolve("versions").resolve(inherits).resolve(inherits + ".jar").toAbsolutePath().normalize();
                if (Files.isRegularFile(parentJar)) cp.add(parentJar.toString());
            }
        }
        return String.join(File.pathSeparator, cp);
    }

    private static String mavenToPath(String coord) {
        if (coord == null) return null;
        String ext = "jar";
        int at = coord.indexOf('@');
        if (at >= 0) { ext = coord.substring(at + 1); coord = coord.substring(0, at); }
        String[] parts = coord.split(":");
        if (parts.length < 3) return null;
        String group = parts[0].replace('.', '/');
        String artifact = parts[1];
        String version = parts[2];
        String classifier = parts.length >= 4 && !parts[3].isEmpty() ? "-" + parts[3] : "";
        return group + "/" + artifact + "/" + version + "/" + artifact + "-" + version + classifier + "." + ext;
    }

    @SuppressWarnings("unchecked")
    private static void collectArguments(Map<String, Object> json, String key, Map<String, String> vars, List<String> out) {
        Object argsObj = json.get("arguments");
        if (!(argsObj instanceof Map)) return;
        Object listObj = ((Map<String, Object>) argsObj).get(key);
        if (!(listObj instanceof List)) return;
        for (Object entry : (List<Object>) listObj) {
            if (entry instanceof String) {
                out.add(expandVars((String) entry, vars));
            } else if (entry instanceof Map) {
                Map<String, Object> obj = (Map<String, Object>) entry;
                if (!rulesAllowWindows(obj.get("rules"), true)) continue;
                Object val = obj.get("value");
                if (val instanceof String) {
                    out.add(expandVars((String) val, vars));
                } else if (val instanceof List) {
                    for (Object v : (List<Object>) val) {
                        if (v instanceof String) out.add(expandVars((String) v, vars));
                    }
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static boolean rulesAllowWindows(Object rulesObj, boolean rejectFeatures) {
        if (!(rulesObj instanceof List)) return true;
        List<Object> rules = (List<Object>) rulesObj;
        if (rules.isEmpty()) return true;
        boolean allowed = false;
        boolean is64 = System.getProperty("os.arch", "amd64").contains("64");
        for (Object rObj : rules) {
            if (!(rObj instanceof Map)) continue;
            Map<String, Object> rule = (Map<String, Object>) rObj;
            String action = asString(rule.get("action"));
            boolean match = true;
            if (rule.containsKey("features")) {
                if (rejectFeatures) match = false;
            }
            Object osObj = rule.get("os");
            if (match && osObj instanceof Map) {
                Map<String, Object> os = (Map<String, Object>) osObj;
                String osName = asString(os.get("name"));
                if (osName != null && !"windows".equalsIgnoreCase(osName)) match = false;
                String arch = asString(os.get("arch"));
                if (arch != null && "x86".equalsIgnoreCase(arch) && is64) match = false;
            }
            if (match) {
                allowed = "allow".equalsIgnoreCase(action);
            }
        }
        return allowed;
    }

    private static String expandVars(String s, Map<String, String> vars) {
        if (s == null || s.indexOf('$') < 0) return s;
        String out = s;
        for (Map.Entry<String, String> e : vars.entrySet()) {
            if (out.contains(e.getKey())) {
                out = out.replace(e.getKey(), e.getValue());
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static String[] resolvePlayer(Path gameDir, Path mcRoot) {
        for (Path base : new Path[]{gameDir, mcRoot}) {
            Path cache = base.resolve("usercache.json");
            if (!Files.isRegularFile(cache)) continue;
            try {
                Object parsed = new JsonParser(Files.readString(cache, StandardCharsets.UTF_8)).parseValue();
                if (parsed instanceof List && !((List<?>) parsed).isEmpty()) {
                    Object first = ((List<?>) parsed).get(0);
                    if (first instanceof Map) {
                        String name = asString(((Map<String, Object>) first).get("name"));
                        String uuid = asString(((Map<String, Object>) first).get("uuid"));
                        if (name != null && !name.isEmpty() && uuid != null && !uuid.isEmpty()) {
                            return new String[]{name, uuid.replace("-", "")};
                        }
                    }
                }
            } catch (Throwable ignored) {}
        }
        String fallbackName = "Player";
        String offlineUuid = UUID.nameUUIDFromBytes(("OfflinePlayer:" + fallbackName).getBytes(StandardCharsets.UTF_8))
                .toString().replace("-", "");
        return new String[]{fallbackName, offlineUuid};
    }

    private static String resolveJavaExecutable(Path startDir) {
        try {
            String best = JarEntryTrampoline.findBestJava17Executable(startDir, System.console() == null);
            if (best != null && Files.isRegularFile(Paths.get(best))) {
                return best;
            }
        } catch (Throwable ignored) {}
        Optional<String> cur = ProcessHandle.current().info().command();
        if (cur.isPresent() && Files.isRegularFile(Paths.get(cur.get()))) {
            return cur.get();
        }
        Path bin = Paths.get(System.getProperty("java.home", "."), "bin");
        Path exe = System.console() != null ? bin.resolve("java.exe") : bin.resolve("javaw.exe");
        if (Files.isRegularFile(exe)) return exe.toAbsolutePath().toString();
        return bin.resolve("java.exe").toAbsolutePath().toString();
    }

    private static int chooseMaxHeapMb() {
        try {
            Object bean = ManagementFactory.getOperatingSystemMXBean();
            long bytes = ((Number) bean.getClass().getMethod("getTotalMemorySize").invoke(bean)).longValue();
            long mb = bytes / (1024L * 1024L);
            return (int) Math.max(2048L, Math.min(8192L, mb / 2L));
        } catch (Throwable ignored) {
            return 4096;
        }
    }

    private static String quoteForJdkOptions(String arg) {
        if (arg.isEmpty()) return "\"\"";
        boolean needsQuote = false;
        for (int i = 0; i < arg.length(); i++) {
            char c = arg.charAt(i);
            if (Character.isWhitespace(c) || c == '"' || c == '\'') { needsQuote = true; break; }
        }
        if (!needsQuote) return arg;
        return "\"" + arg.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    private static void extractResource(String resource, Path target) throws IOException {
        byte[] plain = transcen.boot.reinforce2.DynamicKeyVault.openBytes(TranscenJarLauncher.class, resource);
        Files.write(target, plain);
    }

    private static void cleanupTemp(Path dir) {
        try (DirectoryStream<Path> s = Files.newDirectoryStream(dir)) {
            for (Path p : s) { try { Files.deleteIfExists(p); } catch (Throwable ignored) {} }
        } catch (Throwable ignored) {}
        try { Files.deleteIfExists(dir); } catch (Throwable ignored) {}
    }

    private static String asString(Object o) {
        return o instanceof String ? (String) o : null;
    }

    private static final class JsonParser {
        private final String src;
        private int pos;
        JsonParser(String src) { this.src = src; }
        Object parseValue() {
            skipWs();
            if (pos >= src.length()) return null;
            char c = src.charAt(pos);
            if (c == '{') return parseObject();
            if (c == '[') return parseArray();
            if (c == '"') return parseString();
            if (c == 't' && src.startsWith("true", pos)) { pos += 4; return Boolean.TRUE; }
            if (c == 'f' && src.startsWith("false", pos)) { pos += 5; return Boolean.FALSE; }
            if (c == 'n' && src.startsWith("null", pos)) { pos += 4; return null; }
            return parseNumber();
        }
        private Map<String, Object> parseObject() {
            Map<String, Object> map = new LinkedHashMap<>();
            pos++;
            skipWs();
            if (pos < src.length() && src.charAt(pos) == '}') { pos++; return map; }
            while (pos < src.length()) {
                skipWs();
                String key = parseString();
                skipWs();
                if (pos >= src.length() || src.charAt(pos) != ':') break;
                pos++;
                Object val = parseValue();
                map.put(key, val);
                skipWs();
                if (pos < src.length() && src.charAt(pos) == ',') { pos++; continue; }
                if (pos < src.length() && src.charAt(pos) == '}') { pos++; break; }
                break;
            }
            return map;
        }
        private List<Object> parseArray() {
            List<Object> list = new ArrayList<>();
            pos++;
            skipWs();
            if (pos < src.length() && src.charAt(pos) == ']') { pos++; return list; }
            while (pos < src.length()) {
                list.add(parseValue());
                skipWs();
                if (pos < src.length() && src.charAt(pos) == ',') { pos++; continue; }
                if (pos < src.length() && src.charAt(pos) == ']') { pos++; break; }
                break;
            }
            return list;
        }
        private String parseString() {
            StringBuilder sb = new StringBuilder();
            if (pos < src.length() && src.charAt(pos) == '"') pos++;
            while (pos < src.length()) {
                char c = src.charAt(pos++);
                if (c == '"') break;
                if (c == '\\' && pos < src.length()) {
                    char e = src.charAt(pos++);
                    switch (e) {
                        case '"': sb.append('"'); break;
                        case '\\': sb.append('\\'); break;
                        case '/': sb.append('/'); break;
                        case 'b': sb.append('\b'); break;
                        case 'f': sb.append('\f'); break;
                        case 'n': sb.append('\n'); break;
                        case 'r': sb.append('\r'); break;
                        case 't': sb.append('\t'); break;
                        case 'u':
                            if (pos + 4 <= src.length()) {
                                sb.append((char) Integer.parseInt(src.substring(pos, pos + 4), 16));
                                pos += 4;
                            }
                            break;
                        default: sb.append(e); break;
                    }
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }
        private Object parseNumber() {
            int start = pos;
            while (pos < src.length()) {
                char c = src.charAt(pos);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') pos++;
                else break;
            }
            String num = src.substring(start, pos);
            if (num.isEmpty()) return 0;
            try { return num.contains(".") || num.contains("e") || num.contains("E") ? Double.valueOf(num) : Long.valueOf(num); }
            catch (NumberFormatException e) { return num; }
        }
        private void skipWs() {
            while (pos < src.length() && Character.isWhitespace(src.charAt(pos))) pos++;
        }
    }
}
