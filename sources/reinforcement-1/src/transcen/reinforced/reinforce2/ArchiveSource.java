package transcen.reinforced.reinforce2;

import java.net.URI;
import java.nio.file.*;
import java.util.Locale;

public final class ArchiveSource {
    private static final java.util.concurrent.ConcurrentHashMap<String, Path> PHYSICAL_CACHE =
            new java.util.concurrent.ConcurrentHashMap<String, Path>();
    private ArchiveSource() {}

    public static Path physical(Path path) {
        if(path==null)return null;
        try {
            FileSystem fs=path.getFileSystem();
            if(fs==FileSystems.getDefault())return archive(path);
            Class<?> type=fs.getClass();
            if(!type.getName().equals("cpw.mods.niofs.union.UnionFileSystem"))return null;
            if(!transcen.reinforced.TranscenOrigins.transcenTrustedService(type))return null;
            Object primary=type.getMethod("getPrimaryPath").invoke(fs);
            if(!(primary instanceof Path))return null;
            Path backing=(Path)primary;
            if(backing.getFileSystem()!=FileSystems.getDefault())return null;
            return archive(backing);
        }catch(ReflectiveOperationException|java.io.IOException|SecurityException failure){return null;}
    }

    public static Path physical(String source) {
        if(source==null||source.isEmpty())return null;
        Path cached=PHYSICAL_CACHE.get(source);
        if(cached!=null)return cached;
        Path resolved=physicalUncached(source);
        if(resolved!=null)PHYSICAL_CACHE.putIfAbsent(source,resolved);
        return resolved;
    }

    private static Path physicalUncached(String source) {
        try {
            if(source.regionMatches(true,0,"union:",0,6)) {
                try { return physical(Paths.get(new URI(source))); }
                catch(FileSystemNotFoundException|ProviderNotFoundException missingProvider) {

                }
            }

            if(source.matches("^[A-Za-z]:[\\\\/].*")||source.startsWith("\\\\"))
                return archive(Paths.get(source));
            String value=source;
            boolean wrapped=false,union=false;
            int wrappers=0;
            while(value.regionMatches(true,0,"jar:",0,4)||value.regionMatches(true,0,"union:",0,6)) {
                if(++wrappers>8)return null;
                boolean nextUnion=value.regionMatches(true,0,"union:",0,6);
                union|=nextUnion;wrapped=true;
                value=value.substring(nextUnion?6:4);
            }

            int boundary=wrapped?value.indexOf("!/"):-1;
            if(boundary>=0)value=value.substring(0,boundary);
            URI location=new URI(value);
            String scheme=location.getScheme();
            if(scheme!=null&&!scheme.equalsIgnoreCase("file"))return null;
            if(location.getRawQuery()!=null||location.getRawFragment()!=null)return null;
            String path=location.getPath();
            if(path==null||path.isEmpty())return null;
            if(union&&boundary>=0) {

                int marker=path.lastIndexOf('#');
                if(marker>=0&&digits(path,marker+1))path=path.substring(0,marker);
            }
            if(scheme!=null) {

                return archive(Paths.get(new URI("file",location.getAuthority(),path,null,null)));
            }
            String authority=location.getAuthority();
            if(authority!=null&&!authority.isEmpty())path="\\\\"+authority+path;
            else if(path.matches("^/[A-Za-z]:/.*"))path=path.substring(1);
            Path local=Paths.get(path);
            return local.isAbsolute()?archive(local):null;
        }catch(java.io.IOException|java.net.URISyntaxException|IllegalArgumentException|SecurityException unavailable){
            return null;
        }
    }

    private static boolean digits(String text,int start) {
        if(start==text.length())return false;
        for(int i=start;i<text.length();i++)if(text.charAt(i)<'0'||text.charAt(i)>'9')return false;
        return true;
    }
    private static Path archive(Path path)throws java.io.IOException {
        Path name=path.getFileName();
        if(name==null||!name.toString().toLowerCase(Locale.ROOT).endsWith(".jar")||!Files.isRegularFile(path))return null;
        return path.toRealPath();
    }
}
