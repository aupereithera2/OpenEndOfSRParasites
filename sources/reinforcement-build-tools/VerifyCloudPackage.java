import java.nio.file.*;import java.net.*;import java.io.*;import java.util.*;
class VerifyCloudPackage {
 static byte[] body(Path path)throws Exception {
  try(var loader=new URLClassLoader(new URL[]{path.toUri().toURL()},null)) {
   var type=loader.loadClass("transcen.boot.reinforce2.BodyArchive");
   try(var input=(InputStream)type.getMethod("open",Class.class,String.class).invoke(null,type,"/transcen/body.zip")){return input.readAllBytes();}
  }
 }
 public static void main(String[] args)throws Exception {
  Path before=Path.of(args[0]),after=Path.of(args[1]);
  var a=TranscenPackage.read(body(before));var b=TranscenPackage.read(body(after));
  if(!a.keySet().equals(b.keySet()))throw new IllegalStateException("Body entries changed");
  var changed=new TreeSet<String>();for(String key:a.keySet())if(!Arrays.equals(a.get(key),b.get(key)))changed.add(key);
  if(!changed.equals(Set.of("com/example/transcenmod/mixin/LevelRendererMixin.class")))throw new IllegalStateException("Unexpected body changes: "+changed);
  System.out.println("BODY_CHANGED_ONLY="+changed);
  var ao=TranscenPackage.read(Files.readAllBytes(before));var bo=TranscenPackage.read(Files.readAllBytes(after));
  for(String key:ao.keySet())if(key.startsWith("META-INF/services/")||key.equals("META-INF/MANIFEST.MF"))if(!Arrays.equals(ao.get(key),bo.get(key)))throw new IllegalStateException("Service identity changed: "+key);
  if(bo.containsKey("payload-mod.jar.txt")||!bo.containsKey("transcen/body.zip"))throw new IllegalStateException("Encrypted body absent");
  var runtime=TranscenPackage.read(bo.get("transcen/reinforced-runtime.jar.txt"));var baseline=TranscenPackage.read(runtime.get("transcen/own-baseline.jar.txt"));
  String mixin="com/example/transcenmod/mixin/LevelRendererMixin.class";
  if(!Arrays.equals(b.get(mixin),baseline.get(mixin)))throw new IllegalStateException("Own Mixin repair baseline mismatch");
  System.out.println("OWN_MIXIN_BASELINE_MATCHES; SERVICES_PRESERVED; ENCRYPTED_MAIN_BODY_PRESERVED");
  if(runtime.keySet().stream().anyMatch(k->k.startsWith("transcen/reinforced/strings/")))throw new IllegalStateException("Stale strong runtime helpers in diagnostic build");
  System.out.println("DIAGNOSTIC_RUNTIME_NO_STALE_CRYPTO_HELPERS");
 }
}
