package transcen.boot;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

public final class ReleaseConfiguration {
    static final String FILE_44="transcen-config-4.4(\u653emods\u6587\u4ef6\u5939).txt";
    static final String FILE_433="transcen-config-4.3.3(\u653emods\u6587\u4ef6\u5939).txt";
    private static final String FILE_43="transcen-config-4.3(\u653emods\u6587\u4ef6\u5939).txt";
    private static final String FILE="transcen-config-4.2(\u653emods\u6587\u4ef6\u5939).txt";
    static final String DEFAULT_CONFIG_TEXT =
            "enableAutoDLLsWhitelist=true\r\n"
            + "weakInterceptDLLs=false\r\n"
            + "noInterceptUnsafe=false\r\n"
            + "weakInterceptUnsafe=false\r\n"
            + "noKillTreads=false\r\n"
            + "noForceRegistry=true\r\n"
            + "DLLWhitelist=\"a,b,c,d,e,f,g\"\r\n"
            + "DLLPathWhitelist=\"C:\\example.dll,D:\\example.dll\"\r\n";
    private static final ReleaseConfiguration CURRENT=load();
    private final boolean decryptOnly;
    private final int flags;
    private final byte[] digests;
    private final String[] dllPaths;
    private ReleaseConfiguration(boolean decryptOnly,int flags,byte[] digests,String[] dllPaths){
        this.decryptOnly=decryptOnly;this.flags=flags;this.digests=digests.clone();this.dllPaths=dllPaths.clone();
    }
    private static ReleaseConfiguration defaults(){
        try{
            return parse(DEFAULT_CONFIG_TEXT);
        }catch(IOException impossible){
            return new ReleaseConfiguration(false,16,new byte[0],new String[]{"C:\\example.dll","D:\\example.dll"});
        }
    }
    public static boolean decryptOnly(){return CURRENT.decryptOnly;}
    static int flags(){return CURRENT.flags;}
    static byte[] digests(){return CURRENT.digests.clone();}
    static String[] dllPaths(){return CURRENT.dllPaths.clone();}
    int rawFlags(){return this.flags;}
    byte[] rawDigests(){return this.digests.clone();}
    String[] rawDllPaths(){return this.dllPaths.clone();}
    private static ReleaseConfiguration load(){
        try{
            URL outer=ReleaseConfiguration.class.getProtectionDomain().getCodeSource().getLocation();
            Path archive=archivePath(outer).toRealPath();
            if(!Files.isRegularFile(archive))return defaults();
            Path selected=null;
            Path fallback433=null;
            Path fallback43=null;
            Path fallback42=null;

            try(DirectoryStream<Path> entries=Files.newDirectoryStream(archive.getParent())){
                for(Path path:entries){
                    String fname=path.getFileName().toString();
                    if(fname.equals(FILE_44)){selected=path;break;}
                    if(fname.equals(FILE_433)){fallback433=path;}
                    if(fname.equals(FILE_43)){fallback43=path;}
                    if(fname.equals(FILE)){fallback42=path;}
                }
            }
            if(selected==null)selected=fallback433!=null?fallback433:(fallback43!=null?fallback43:fallback42);
            if(selected==null){
                Path dropped=archive.getParent().resolve(FILE_44);
                try{
                    Files.write(dropped,DEFAULT_CONFIG_TEXT.getBytes(StandardCharsets.UTF_8),
                            StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);
                    System.err.println("[transcen-config] Dropped default configuration to "+dropped.getFileName());
                }catch(Throwable ignored){}
                ReleaseConfiguration def=defaults();
                System.err.println("[transcen-config] Embedded default configuration active; autoDLLsWhitelist="+((def.flags&16)!=0)+" forceRegistry="+((def.flags&32)!=0)+" flags="+def.flags+" additionalSHA256="+def.digests.length/32+" additionalPaths="+def.dllPaths.length);
                return def;
            }
            if(!Files.isRegularFile(selected,LinkOption.NOFOLLOW_LINKS))throw new IOException("Configuration is not a regular sibling file");
            byte[] raw;
            try(InputStream in=Files.newInputStream(selected);ByteArrayOutputStream out=new ByteArrayOutputStream()){
                byte[] buffer=new byte[4096];int n;
                while((n=in.read(buffer))!=-1){if(out.size()+n>65536)throw new IOException("Configuration exceeds 64KiB");out.write(buffer,0,n);}
                raw=out.toByteArray();
            }
            String text=StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(raw)).toString();
            if(text.startsWith("\uFEFF"))text=text.substring(1);
            ReleaseConfiguration parsed=parse(text);
            System.err.println("[transcen-config] Sibling configuration loaded once; autoDLLsWhitelist="+((parsed.flags&16)!=0)+" forceRegistry="+((parsed.flags&32)!=0)+" flags="+parsed.flags+" additionalSHA256="+parsed.digests.length/32+" additionalPaths="+parsed.dllPaths.length);
            return parsed;
        }catch(Exception failure){
            System.err.println("[transcen-config] Configuration invalid or unreadable; full default protection retained: "+failure.getClass().getSimpleName());
            return defaults();
        }
    }
    private static Path archivePath(URL location)throws Exception{
        if(location.getProtocol().equals("jar"))return archivePath(((JarURLConnection)location.openConnection()).getJarFileURL());
        Path path=Paths.get(location.toURI());
        if(path.getFileSystem()!=FileSystems.getDefault()){
            Object fs=path.getFileSystem();
            if(!fs.getClass().getName().equals("cpw.mods.niofs.union.UnionFileSystem"))throw new IOException("Unknown outer archive filesystem");
            Object backing=fs.getClass().getMethod("getPrimaryPath").invoke(fs);
            if(!(backing instanceof Path))throw new IOException("Missing physical outer archive");
            path=(Path)backing;
        }
        if(path.getFileSystem()!=FileSystems.getDefault())throw new IOException("Outer archive has no local backing file");
        return path;
    }

    static ReleaseConfiguration parse(String text)throws IOException{
        Set<String> keys=new HashSet<>(Arrays.asList("enableAutoDLLsWhitelist","weakInterceptDLLs","noInterceptUnsafe","weakInterceptUnsafe","noKillTreads","noForceRegistry","DLLWhitelist","DLLwhitelist","DLLPathWhitelist"));
        Map<String,String> values=new HashMap<>();
        for(String raw:text.split("\\r?\\n")){
            String line=raw.trim();if(line.isEmpty()||line.startsWith("#"))continue;
            int equals=line.indexOf('=');if(equals<1)throw new IOException("Invalid configuration line");
            String key=line.substring(0,equals).trim(),value=line.substring(equals+1).trim();
            if(!keys.contains(key)||values.putIfAbsent(key,value)!=null)throw new IOException("Unknown or duplicate configuration key");
        }
        boolean autoDll=bool(values,"enableAutoDLLsWhitelist",false);
        boolean dll=bool(values,"weakInterceptDLLs",false),none=bool(values,"noInterceptUnsafe",false);
        boolean limited=none?false:bool(values,"weakInterceptUnsafe",false),threads=bool(values,"noKillTreads",false);
        boolean noForceRegistry=bool(values,"noForceRegistry",true);
        boolean forceRegistry=!noForceRegistry;
        int flags=(dll?1:0)|(none?2:0)|(limited?4:0)|(threads?8:0)|(autoDll?16:0)|(forceRegistry?32:0);
        Set<String> extra=new TreeSet<>();
        String whitelist=values.containsKey("DLLWhitelist")?values.get("DLLWhitelist"):values.get("DLLwhitelist");
        if(whitelist!=null){
            if(whitelist.length()<2||whitelist.charAt(0)!='"'||whitelist.charAt(whitelist.length()-1)!='"')throw new IOException("DLLWhitelist must be quoted");
            for(String item:whitelist.substring(1,whitelist.length()-1).split(",")){
                String digest=item.trim();if(digest.matches("[0-9a-fA-F]{64}"))extra.add(digest.toLowerCase(Locale.ROOT));
            }
        }
        Set<String> extraPaths=new LinkedHashSet<>();
        String pathList=values.get("DLLPathWhitelist");
        if(pathList!=null){
            if(pathList.length()<2||pathList.charAt(0)!='"'||pathList.charAt(pathList.length()-1)!='"')throw new IOException("DLLPathWhitelist must be quoted");
            for(String item:pathList.substring(1,pathList.length()-1).split(",")){
                String cleaned=item.trim();
                if(cleaned.length()>=2&&cleaned.charAt(0)=='"'&&cleaned.charAt(cleaned.length()-1)=='"')cleaned=cleaned.substring(1,cleaned.length()-1).trim();
                if(cleaned.isEmpty()||cleaned.indexOf('\0')>=0)continue;
                cleaned=cleaned.replace('/','\\');
                if(cleaned.length()<=1024&&extraPaths.size()<512)extraPaths.add(cleaned);
            }
        }
        byte[] bytes=new byte[extra.size()*32];int pos=0;
        for(String digest:extra)for(int i=0;i<64;i+=2)bytes[pos++]=(byte)((Character.digit(digest.charAt(i),16)<<4)|Character.digit(digest.charAt(i+1),16));
        return new ReleaseConfiguration(false,flags,bytes,extraPaths.toArray(new String[0]));
    }
    private static boolean bool(Map<String,String> values,String key,boolean defaultValue)throws IOException{
        String value=values.get(key);if(value==null)return defaultValue;
        if(value.equalsIgnoreCase("false"))return false;
        if(value.equalsIgnoreCase("true"))return true;
        throw new IOException("Boolean value must be true or false: "+key);
    }
}
