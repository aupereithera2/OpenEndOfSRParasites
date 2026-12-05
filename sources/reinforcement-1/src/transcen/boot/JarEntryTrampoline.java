package transcen.boot;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.net.JarURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class JarEntryTrampoline {
    private static final Pattern JAVA_DIR_JSON = Pattern.compile("\"javaDir\"\\s*:\\s*\"([^\"]+)\"");
    private static final Pattern JAVA_EXE_PATH = Pattern.compile("([A-Za-z]:[\\\\/][^\\r\\n\"'<>|*?;]+?[\\\\/]bin[\\\\/]javaw?\\.exe)", Pattern.CASE_INSENSITIVE);
    private static final Pattern VERSION_QUOTED = Pattern.compile("JAVA_VERSION\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern IMPLEMENTOR_QUOTED = Pattern.compile("IMPLEMENTOR\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern OS_ARCH_QUOTED = Pattern.compile("OS_ARCH\\s*=\\s*\"([^\"]+)\"");
    private static final Pattern VERSION_STDERR = Pattern.compile("version\\s+\"([^\"]+)\"");
    private static final Pattern REG_PATH_VAL = Pattern.compile("REG_(?:SZ|EXPAND_SZ)\\s+([A-Za-z]:\\\\[^\\r\\n]+)");

    private static final int SCORE_JAVA17 = 10000;
    private static final int SCORE_JDK = 1000;
    private static final int SCORE_ORACLE = 500;
    private static final int SCORE_17_0_8 = 250;
    private static final int SCORE_IDEAL = SCORE_JAVA17 + SCORE_JDK + SCORE_ORACLE + SCORE_17_0_8;

    private JarEntryTrampoline() {
    }

    public static void main(String[] args) {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")) {
            return;
        }
        int major = parseMajorVersion(System.getProperty("java.specification.version",
                System.getProperty("java.version", "1.8")));
        if (major >= 17) {
            TranscenJarLauncher.main(args);
            return;
        }
        try {
            Path selfJar = resolveSelfJar();
            if (selfJar == null) {
                return;
            }
            boolean hasConsole = System.console() != null;
            String java17 = findBestJava17Executable(selfJar.getParent(), !hasConsole);
            if (java17 == null) {
                return;
            }
            List<String> cmd = new ArrayList<String>();
            cmd.add(java17);
            cmd.add("-jar");
            cmd.add(selfJar.toString());
            if (args != null) {
                for (int i = 0; i < args.length; i++) {
                    cmd.add(args[i]);
                }
            }
            ProcessBuilder pb = new ProcessBuilder(cmd);
            if (selfJar.getParent() != null) {
                pb.directory(selfJar.getParent().toFile());
            }
            if (hasConsole) {
                pb.inheritIO();
                Process p = pb.start();
                p.waitFor();
            } else {
                pb.start();
            }
        } catch (Throwable ignored) {
        }
    }

    public static String findBestJava17Executable(Path startDir, boolean preferJavaw) {
        Set<Path> homes = new LinkedHashSet<Path>();

        for (Path dir = startDir; dir != null; dir = dir.getParent()) {
            collectFromLauncherDir(dir, homes);
            Path dotMc = dir.resolve(".minecraft");
            if (Files.isDirectory(dotMc)) {
                collectFromLauncherDir(dotMc, homes);
            }
        }

        addJavaHome(homes, System.getProperty("java.home"));
        addJavaHome(homes, System.getenv("JAVA17_HOME"));
        addJavaHome(homes, System.getenv("JDK_HOME"));
        addJavaHome(homes, System.getenv("JAVA_HOME"));
        addJavaHome(homes, System.getenv("JRE_HOME"));
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            String[] parts = pathEnv.split(Pattern.quote(File.pathSeparator));
            for (int i = 0; i < parts.length; i++) {
                if (parts[i] != null && !parts[i].trim().isEmpty()) {
                    addJavaFromBinOrHome(homes, Paths.get(parts[i].trim()));
                }
            }
        }

        collectFromRegistry(homes);

        String userHome = System.getProperty("user.home", "");
        if (!userHome.isEmpty()) {
            scanJdkRoot(Paths.get(userHome, ".jdks"), homes, 3);
            scanJdkRoot(Paths.get(userHome, ".gradle", "jdks"), homes, 3);
            scanJdkRoot(Paths.get(userHome, "scoop", "apps"), homes, 3);
        }
        String appData = System.getenv("APPDATA");
        if (appData != null && !appData.isEmpty()) {
            scanJdkRoot(Paths.get(appData, ".minecraft", "runtime"), homes, 4);
            collectFromLauncherDir(Paths.get(appData, ".hmcl"), homes);
            collectFromLauncherDir(Paths.get(appData, "HMCL"), homes);
            collectFromLauncherDir(Paths.get(appData, "PCL"), homes);
            collectFromLauncherDir(Paths.get(appData, "PrismLauncher"), homes);
        }
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isEmpty()) {
            scanJdkRoot(Paths.get(localAppData, "Programs"), homes, 3);
            scanJdkRoot(Paths.get(localAppData, "Packages",
                    "Microsoft.4297127D64EC6_8wekyb3d8bbwe", "LocalCache", "Local", "runtime"), homes, 4);
        }

        File[] roots = File.listRoots();
        if (roots != null) {
            String[] commonSubdirs = new String[] {
                    "Program Files\\Java",
                    "Program Files\\Oracle",
                    "Program Files\\Eclipse Adoptium",
                    "Program Files\\AdoptOpenJDK",
                    "Program Files\\Microsoft",
                    "Program Files\\Zulu",
                    "Program Files\\BellSoft",
                    "Program Files\\Amazon Corretto",
                    "Program Files\\OpenJDK",
                    "Program Files\\Semeru",
                    "Program Files\\SapMachine",
                    "Program Files\\Common Files\\Oracle\\Java",
                    "Program Files (x86)\\Java",
                    "Java",
                    "JDK",
                    "JVM",
                    "Environment",
                    "Env",
                    "Dev",
                    "Tools",
                    "Soft",
                    "Software",
                    "Program",
                    "Programs",
                    "Games",
                    "Game",
                    "Minecraft",
                    "MC"
            };
            for (int r = 0; r < roots.length; r++) {
                Path rootPath = roots[r].toPath();
                if (!isUsableDrive(rootPath)) {
                    continue;
                }
                for (int s = 0; s < commonSubdirs.length; s++) {
                    scanJdkRoot(rootPath.resolve(commonSubdirs[s]), homes, 3);
                }
                scanKeywordDirs(rootPath, homes, 2);
            }
        }

        String bestExe = null;
        int bestScore = -1;
        Set<Path> evaluated = new HashSet<Path>();
        for (Path home : homes) {
            Path canonical = canonicalPath(home);
            if (!evaluated.add(canonical)) {
                continue;
            }
            Path exe = pickExecutable(canonical, preferJavaw);
            if (exe == null) {
                continue;
            }
            int score = scoreJavaHome(canonical, exe);
            if (score > bestScore) {
                bestScore = score;
                bestExe = exe.toAbsolutePath().normalize().toString();
            }
        }

        if (bestScore < SCORE_IDEAL && roots != null) {
            Set<Path> extraHomes = new LinkedHashSet<Path>();
            long deadline = System.currentTimeMillis() + (bestScore >= SCORE_JAVA17 ? 1800L : 4500L);
            int[] visited = new int[] { 0 };
            for (int r = 0; r < roots.length && System.currentTimeMillis() < deadline; r++) {
                Path rootPath = roots[r].toPath();
                if (!isUsableDrive(rootPath)) {
                    continue;
                }
                bfsScanDrive(rootPath, extraHomes, 4, 20000, visited, deadline);
            }
            for (Path home : extraHomes) {
                Path canonical = canonicalPath(home);
                if (!evaluated.add(canonical)) {
                    continue;
                }
                Path exe = pickExecutable(canonical, preferJavaw);
                if (exe == null) {
                    continue;
                }
                int score = scoreJavaHome(canonical, exe);
                if (score > bestScore) {
                    bestScore = score;
                    bestExe = exe.toAbsolutePath().normalize().toString();
                }
            }
        }

        return bestExe;
    }

    private static boolean isUsableDrive(Path root) {
        try {
            return root != null && Files.isDirectory(root) && Files.isReadable(root);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Path canonicalPath(Path p) {
        try {
            return p.toRealPath();
        } catch (Throwable ignored) {
            return p.toAbsolutePath().normalize();
        }
    }

    private static Path resolveSelfJar() {
        try {
            URL loc = JarEntryTrampoline.class.getProtectionDomain().getCodeSource().getLocation();
            if (loc == null) {
                return null;
            }
            if ("jar".equalsIgnoreCase(loc.getProtocol())) {
                loc = ((JarURLConnection) loc.openConnection()).getJarFileURL();
            }
            Path p = Paths.get(loc.toURI()).toAbsolutePath().normalize();
            return Files.isRegularFile(p) ? p : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static int parseMajorVersion(String raw) {
        if (raw == null || raw.isEmpty()) {
            return 0;
        }
        String s = raw.trim();
        if (s.startsWith("1.")) {
            s = s.substring(2);
        }
        int end = 0;
        while (end < s.length() && Character.isDigit(s.charAt(end))) {
            end++;
        }
        if (end == 0) {
            return 0;
        }
        try {
            return Integer.parseInt(s.substring(0, end));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static int parsePatchVersion(String fullVersion) {
        if (fullVersion == null || fullVersion.isEmpty()) {
            return 0;
        }
        String[] parts = fullVersion.trim().split("[._+\\-]");
        if (parts.length >= 3) {
            try {
                return Integer.parseInt(parts[2]);
            } catch (NumberFormatException ignored) {
            }
        }
        return 0;
    }

    private static boolean isVersion1708(String fullVersion) {
        if (fullVersion == null) {
            return false;
        }
        String v = fullVersion.trim();
        return v.equals("17.0.8")
                || v.startsWith("17.0.8.")
                || v.startsWith("17.0.8+")
                || v.startsWith("17.0.8_")
                || v.startsWith("17.0.8-");
    }

    private static boolean isOracleVendor(String text) {
        if (text == null || text.isEmpty()) {
            return false;
        }
        String lower = text.toLowerCase(Locale.ROOT);
        if (lower.contains("java(tm) se")) {
            return true;
        }
        if (!lower.contains("oracle")) {
            return false;
        }
        return !lower.contains("openjdk")
                && !lower.contains("adoptium")
                && !lower.contains("eclipse")
                && !lower.contains("azul")
                && !lower.contains("zulu")
                && !lower.contains("microsoft")
                && !lower.contains("amazon")
                && !lower.contains("corretto")
                && !lower.contains("bellsoft")
                && !lower.contains("liberica")
                && !lower.contains("graal")
                && !lower.contains("sap")
                && !lower.contains("semeru")
                && !lower.contains("ibm");
    }

    private static int scoreJavaHome(Path home, Path exe) {
        String fullVersion = null;
        String implementor = null;
        String osArch = null;

        Path releaseFile = home.resolve("release");
        if (Files.isRegularFile(releaseFile)) {
            try {
                String content = new String(Files.readAllBytes(releaseFile), StandardCharsets.UTF_8);
                Matcher mv = VERSION_QUOTED.matcher(content);
                if (mv.find()) {
                    fullVersion = mv.group(1);
                }
                Matcher mi = IMPLEMENTOR_QUOTED.matcher(content);
                if (mi.find()) {
                    implementor = mi.group(1);
                }
                Matcher ma = OS_ARCH_QUOTED.matcher(content);
                if (ma.find()) {
                    osArch = ma.group(1);
                }
            } catch (Throwable ignored) {
            }
        }

        if (osArch != null) {
            String archLower = osArch.toLowerCase(Locale.ROOT);
            if ((archLower.contains("86") && !archLower.contains("64"))
                    || archLower.contains("i386") || archLower.contains("i586") || archLower.contains("i686")) {
                return -1;
            }
        }

        boolean oracle = isOracleVendor(implementor);
        int major = parseMajorVersion(fullVersion);

        if (major <= 0) {
            Path javaCli = home.resolve("bin").resolve("java.exe");
            if (!Files.isRegularFile(javaCli)) {
                javaCli = exe;
            }
            try {
                ProcessBuilder pb = new ProcessBuilder(javaCli.toString(), "-version");
                pb.redirectErrorStream(true);
                Process p = pb.start();
                StringBuilder out = new StringBuilder();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        out.append(line).append('\n');
                        if (fullVersion == null) {
                            Matcher m = VERSION_STDERR.matcher(line);
                            if (m.find()) {
                                fullVersion = m.group(1);
                                major = parseMajorVersion(fullVersion);
                            }
                        }
                    }
                }
                p.waitFor();
                String text = out.toString();
                if (!oracle) {
                    oracle = isOracleVendor(text);
                }
                String lowerOut = text.toLowerCase(Locale.ROOT);
                if (lowerOut.contains("32-bit") && !lowerOut.contains("64-bit")) {
                    return -1;
                }
            } catch (Throwable ignored) {
            }
        }

        if (major < 17 || major > 21) {
            return -1;
        }

        boolean isJdk = Files.isRegularFile(home.resolve("bin").resolve("javac.exe"))
                || Files.isDirectory(home.resolve("jmods"))
                || Files.isDirectory(home.resolve("include"));

        int score = (major == 17) ? SCORE_JAVA17 : 1000;
        if (isJdk) {
            score += SCORE_JDK;
        }
        if (oracle) {
            score += SCORE_ORACLE;
        }
        if (major == 17 && isVersion1708(fullVersion)) {
            score += SCORE_17_0_8;
        }
        int patch = parsePatchVersion(fullVersion);
        if (patch > 0) {
            score += Math.min(patch, 200);
        }
        return score;
    }

    private static void collectFromRegistry(Set<Path> homes) {
        String[] keys = new String[] {
                "HKLM\\SOFTWARE\\JavaSoft\\JDK",
                "HKLM\\SOFTWARE\\JavaSoft\\Java Development Kit",
                "HKLM\\SOFTWARE\\JavaSoft\\Java Runtime Environment",
                "HKLM\\SOFTWARE\\Eclipse Adoptium\\JDK",
                "HKLM\\SOFTWARE\\AdoptOpenJDK\\JDK",
                "HKLM\\SOFTWARE\\Azul Systems\\Zulu",
                "HKLM\\SOFTWARE\\Microsoft\\JDK",
                "HKLM\\SOFTWARE\\BellSoft\\Liberica",
                "HKLM\\SOFTWARE\\Amazon\\Corretto",
                "HKCU\\SOFTWARE\\JavaSoft\\JDK"
        };
        for (int i = 0; i < keys.length; i++) {
            try {
                ProcessBuilder pb = new ProcessBuilder("reg", "query", keys[i], "/s");
                pb.redirectErrorStream(true);
                Process p = pb.start();
                try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        Matcher m = REG_PATH_VAL.matcher(line);
                        if (m.find()) {
                            String val = m.group(1).trim();
                            addJavaHome(homes, val);
                        }
                    }
                }
                p.waitFor();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void collectFromLauncherDir(Path dir, Set<Path> homes) {
        if (dir == null || !Files.isDirectory(dir)) {
            return;
        }
        readJavaPathsFromFile(dir.resolve("hmclversion.cfg"), homes);
        readJavaPathsFromFile(dir.resolve("hmcl.json"), homes);
        readJavaPathsFromFile(dir.resolve("Setup.ini"), homes);
        readJavaPathsFromFile(dir.resolve("instance.cfg"), homes);
        Path pclDir = dir.resolve("PCL");
        if (Files.isDirectory(pclDir)) {
            readJavaPathsFromFile(pclDir.resolve("Setup.ini"), homes);
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(pclDir, "Log*.txt")) {
                int seen = 0;
                for (Path p : ds) {
                    readJavaPathsFromFile(p, homes);
                    if (++seen >= 3) {
                        break;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        Path versionsDir = dir.resolve("versions");
        if (Files.isDirectory(versionsDir)) {
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(versionsDir)) {
                for (Path sub : ds) {
                    if (Files.isDirectory(sub)) {
                        readJavaPathsFromFile(sub.resolve("hmclversion.cfg"), homes);
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static void readJavaPathsFromFile(Path file, Set<Path> homes) {
        if (file == null || !Files.isRegularFile(file)) {
            return;
        }
        try {
            long size = Files.size(file);
            if (size <= 0L || size > 2L * 1024L * 1024L) {
                return;
            }
            byte[] data = Files.readAllBytes(file);
            String text = new String(data, StandardCharsets.UTF_8);
            Matcher m1 = JAVA_DIR_JSON.matcher(text);
            while (m1.find()) {
                String p = m1.group(1).replace("\\\\", "\\");
                addJavaFromExePath(homes, p);
            }
            Matcher m2 = JAVA_EXE_PATH.matcher(text);
            while (m2.find()) {
                addJavaFromExePath(homes, m2.group(1));
            }
        } catch (Throwable ignored) {
        }
    }

    private static void addJavaFromExePath(Set<Path> homes, String exeStr) {
        if (exeStr == null || exeStr.trim().isEmpty()) {
            return;
        }
        try {
            Path exe = Paths.get(exeStr.trim());
            Path bin = exe.getParent();
            if (bin != null && "bin".equalsIgnoreCase(String.valueOf(bin.getFileName())) && bin.getParent() != null) {
                homes.add(bin.getParent().toAbsolutePath().normalize());
            }
        } catch (Throwable ignored) {
        }
    }

    private static void addJavaHome(Set<Path> homes, String homeStr) {
        if (homeStr == null || homeStr.trim().isEmpty()) {
            return;
        }
        try {
            addJavaFromBinOrHome(homes, Paths.get(homeStr.trim()));
        } catch (Throwable ignored) {
        }
    }

    private static void addJavaFromBinOrHome(Set<Path> homes, Path p) {
        if (p == null || !Files.isDirectory(p)) {
            return;
        }
        if (Files.isRegularFile(p.resolve("java.exe")) || Files.isRegularFile(p.resolve("javaw.exe"))) {
            Path parent = p.getParent();
            if (parent != null) {
                homes.add(parent.toAbsolutePath().normalize());
            }
        } else if (Files.isRegularFile(p.resolve("bin").resolve("java.exe"))) {
            homes.add(p.toAbsolutePath().normalize());
        }
    }

    private static boolean isSkippedSystemDir(String lowerName) {
        return lowerName.equals("windows")
                || lowerName.equals("$recycle.bin")
                || lowerName.equals("system volume information")
                || lowerName.equals("perflogs")
                || lowerName.equals("recovery")
                || lowerName.equals("msocache")
                || lowerName.equals("winsxs")
                || lowerName.equals("node_modules")
                || lowerName.equals(".git")
                || lowerName.equals("appdata")
                || lowerName.equals("programdata")
                || lowerName.equals("config.msi");
    }

    private static boolean looksLikeJavaOrLauncherDir(String lowerName) {
        return lowerName.contains("java")
                || lowerName.contains("jdk")
                || lowerName.contains("jre")
                || lowerName.contains("jvm")
                || lowerName.contains("temurin")
                || lowerName.contains("adopt")
                || lowerName.contains("zulu")
                || lowerName.contains("corretto")
                || lowerName.contains("oracle")
                || lowerName.contains("openjdk")
                || lowerName.contains("liberica")
                || lowerName.contains("bellsoft")
                || lowerName.contains("graal")
                || lowerName.contains("semeru")
                || lowerName.contains("sapmachine")
                || lowerName.contains("minecraft")
                || lowerName.contains("pcl")
                || lowerName.contains("hmcl")
                || lowerName.contains("bakaxl")
                || lowerName.contains("prism")
                || lowerName.contains("multimc")
                || lowerName.contains("runtime");
    }

    private static void scanKeywordDirs(Path root, Set<Path> homes, int depth) {
        if (root == null || depth <= 0 || !Files.isDirectory(root)) {
            return;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(root)) {
            for (Path sub : ds) {
                if (!Files.isDirectory(sub) || Files.isSymbolicLink(sub)) {
                    continue;
                }
                String name = String.valueOf(sub.getFileName()).toLowerCase(Locale.ROOT);
                if (isSkippedSystemDir(name)) {
                    continue;
                }
                if (Files.isRegularFile(sub.resolve("bin").resolve("java.exe"))) {
                    homes.add(sub.toAbsolutePath().normalize());
                    continue;
                }
                if (looksLikeJavaOrLauncherDir(name)) {
                    scanJdkRoot(sub, homes, 3);
                } else if (depth > 1) {
                    scanKeywordDirs(sub, homes, depth - 1);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void bfsScanDrive(Path root, Set<Path> homes, int maxDepth, int maxDirs, int[] visited, long deadline) {
        ArrayDeque<Path> queue = new ArrayDeque<Path>();
        ArrayDeque<Integer> depths = new ArrayDeque<Integer>();
        queue.add(root);
        depths.add(Integer.valueOf(0));
        while (!queue.isEmpty() && visited[0] < maxDirs && System.currentTimeMillis() < deadline) {
            Path cur = queue.poll();
            int d = depths.poll().intValue();
            visited[0]++;
            if (d > 0 && Files.isRegularFile(cur.resolve("bin").resolve("java.exe"))) {
                homes.add(cur.toAbsolutePath().normalize());
                continue;
            }
            if (d >= maxDepth) {
                continue;
            }
            try (DirectoryStream<Path> ds = Files.newDirectoryStream(cur)) {
                for (Path sub : ds) {
                    if (visited[0] >= maxDirs || System.currentTimeMillis() >= deadline) {
                        break;
                    }
                    if (!Files.isDirectory(sub) || Files.isSymbolicLink(sub)) {
                        continue;
                    }
                    String name = String.valueOf(sub.getFileName()).toLowerCase(Locale.ROOT);
                    if (isSkippedSystemDir(name)) {
                        continue;
                    }
                    queue.add(sub);
                    depths.add(Integer.valueOf(d + 1));
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static void scanJdkRoot(Path root, Set<Path> homes, int depth) {
        if (root == null || depth < 0 || !Files.isDirectory(root)) {
            return;
        }
        if (Files.isRegularFile(root.resolve("bin").resolve("java.exe"))) {
            homes.add(root.toAbsolutePath().normalize());
            return;
        }
        if (depth == 0) {
            return;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(root)) {
            for (Path sub : ds) {
                if (Files.isDirectory(sub) && !Files.isSymbolicLink(sub)) {
                    scanJdkRoot(sub, homes, depth - 1);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static Path pickExecutable(Path home, boolean preferJavaw) {
        Path bin = home.resolve("bin");
        Path javaw = bin.resolve("javaw.exe");
        Path java = bin.resolve("java.exe");
        if (preferJavaw && Files.isRegularFile(javaw)) {
            return javaw;
        }
        if (Files.isRegularFile(java)) {
            return java;
        }
        return Files.isRegularFile(javaw) ? javaw : null;
    }
}
