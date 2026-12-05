package transcen.reinforced.reinforce2;

import java.io.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.jar.Manifest;
import java.util.zip.ZipFile;
import transcen.reinforced.TranscenOrigins;

public final class MixinAdmissionPolicy {
    private static final Map<String,Boolean> CONFIGURATIONS=new ConcurrentHashMap<>();
    private static final Set<String> REPORTED=ConcurrentHashMap.newKeySet();
    private MixinAdmissionPolicy() {}

    static void inspect(Path archive)throws IOException {
        boolean trusted=TranscenOrigins.transcenProtectedArchive(archive.toString());
        Set<String> configs=new HashSet<>();
        try(ZipFile zip=new ZipFile(archive.toFile())) {
            java.util.zip.ZipEntry manifest=zip.getEntry("META-INF/MANIFEST.MF");
            if(manifest!=null)try(InputStream input=zip.getInputStream(manifest)) {
                String declared=new Manifest(input).getMainAttributes().getValue("MixinConfigs");
                if(declared!=null)for(String name:declared.split(","))if(!name.trim().isEmpty())configs.add(name.trim());
            }
            zip.stream().map(java.util.zip.ZipEntry::getName)
                    .filter(name -> name.endsWith(".mixins.json")).forEach(configs::add);
        }
        for(String config:configs)CONFIGURATIONS.merge(config,trusted,(previous,current)->previous&&current);
    }

    public static List<?> authorizedMixins(String config,List<?> declared) {
        if(Boolean.TRUE.equals(CONFIGURATIONS.get(config)))return declared;
        if(REPORTED.add(config))System.err.println("[reinforce2] Mixin configuration denied by source allowlist: "+config);
        return Collections.emptyList();
    }

    public static List<?> authorizedMixins(String config,List<?> declared,InputStream resolved) {
        try(InputStream input=resolved) {
            String expected=OwnMixinData.digest(config);
            if(expected!=null) {
                if(input==null)throw new SecurityException("Own Mixin resource missing: "+config);
                java.security.MessageDigest sha=java.security.MessageDigest.getInstance("SHA-256");
                byte[] buffer=new byte[8192];for(int n;(n=input.read(buffer))!=-1;)sha.update(buffer,0,n);
                StringBuilder actual=new StringBuilder();for(byte b:sha.digest())actual.append(String.format(java.util.Locale.ROOT,"%02x",b&255));
                if(!expected.equals(actual.toString()))throw new SecurityException("Own Mixin resource integrity mismatch: "+config);
                return declared;
            }
        }catch(IOException|java.security.NoSuchAlgorithmException failure){throw new IllegalStateException("Mixin resource verification failed: "+config,failure);}
        return authorizedMixins(config,declared);
    }
}
