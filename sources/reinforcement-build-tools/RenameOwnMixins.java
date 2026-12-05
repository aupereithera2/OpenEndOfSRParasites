import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import net.lingala.zip4j.io.inputstream.ZipInputStream;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;
import transcen.boot.reinforce2.BodyArchive;

public final class RenameOwnMixins {
 static final String PREFIX="com/example/transcenmod/mixin/",RUNTIME="transcen/reinforced-runtime.jar.txt";
 static Map<String,byte[]> body(Map<String,byte[]> outer)throws Exception {
  try(var zip=new ZipInputStream(new ByteArrayInputStream(outer.get("transcen/body.zip")),PackageBodyArchive.hexPassword(outer.get("transcen/body.sha256")))){
   if(zip.getNextEntry()==null)throw new IOException("Missing encrypted body");byte[] bytes=zip.readAllBytes();
   if(!MessageDigest.isEqual(MessageDigest.getInstance("SHA-256").digest(bytes),outer.get("transcen/body.sha256")))throw new SecurityException("Body hash mismatch");
   return TranscenPackage.read(bytes);
  }
 }
 static byte[] rewrite(byte[] bytes,Map<String,String> names,boolean stripDebug){
  ClassReader reader=new ClassReader(bytes);ClassWriter out=stripDebug?new ClassWriter(0):new ClassWriter(reader,0);
  Remapper map=new SimpleRemapper(names){public Object mapValue(Object value){
   if(value instanceof String text){String found=names.get(text);if(found!=null)return found;found=names.get(text.replace('.','/'));if(found!=null)return found.replace('/','.');}
   return super.mapValue(value);
  }};
  reader.accept(new ClassRemapper(out,map),stripDebug?ClassReader.SKIP_DEBUG:0);return out.toByteArray();
 }
 public static void main(String[] args)throws Exception {
  var outer=TranscenPackage.read(Files.readAllBytes(Path.of(args[0])));var before=body(outer);var runtime=TranscenPackage.read(outer.get(RUNTIME));
  TreeSet<String> declarations=new TreeSet<>();for(var e:before.entrySet())if(e.getKey().endsWith(".class"))declarations.add(new ClassReader(e.getValue()).getClassName());
  Map<String,String> names=new TreeMap<>();int token=0;
  for(String name:declarations)if(name.startsWith(PREFIX)){
   String shortName;do{shortName=PREFIX+"m"+Integer.toString(token++,36);}while(declarations.contains(shortName));names.put(name,shortName);
  }
  if(names.size()!=35)throw new IllegalStateException("Expected 35 own Mixin classes; observed "+names.size());

  for(var e:before.entrySet())if(e.getKey().endsWith(".dll")||e.getKey().endsWith(".dll.txt")){
   String binary=new String(e.getValue(),StandardCharsets.ISO_8859_1);
   for(String name:names.keySet())if(binary.contains(name)||binary.contains(name.replace('/','.')))throw new IllegalStateException("Native Mixin-name ABI found: "+e.getKey()+" -> "+name);
  }
  Map<String,byte[]> after=new LinkedHashMap<>();int configs=0,aliases=0;
  for(var e:before.entrySet()){
   String entry=e.getKey();byte[] bytes=e.getValue();
   if(entry.endsWith(".class")){
    String declared=new ClassReader(bytes).getClassName();boolean renamed=names.containsKey(declared);
    bytes=rewrite(bytes,names,renamed);
    if(renamed){String next=names.get(declared)+".class";if(!entry.equals(next))aliases++;entry=next;}
   }else if(entry.endsWith(".json")){
    String text=new String(bytes,StandardCharsets.UTF_8);
    for(var mapping:names.entrySet()){
     text=text.replace(mapping.getKey(),mapping.getValue()).replace(mapping.getKey().replace('/','.'),mapping.getValue().replace('/','.'));
     if(entry.endsWith(".mixins.json"))text=text.replace("\""+mapping.getKey().substring(PREFIX.length())+"\"","\""+mapping.getValue().substring(PREFIX.length())+"\"");
    }
    bytes=text.getBytes(StandardCharsets.UTF_8);if(entry.endsWith(".mixins.json"))configs++;
   }
   byte[] previous=after.putIfAbsent(entry,bytes);if(previous!=null&&!Arrays.equals(previous,bytes))throw new IllegalStateException("Class resource collision: "+entry);
  }
  if(configs==0)throw new IllegalStateException("No own Mixin configuration updated");
  var baseline=TranscenPackage.read(runtime.get("transcen/own-baseline.jar.txt"));
  for(var e:new ArrayList<>(baseline.entrySet()))if(e.getKey().endsWith(".class")&&new ClassReader(e.getValue()).getClassName().startsWith("com/example/transcenmod/"))baseline.remove(e.getKey());
  for(var e:after.entrySet())if(e.getKey().endsWith(".class"))baseline.put(e.getKey(),e.getValue());
  runtime.put("transcen/own-baseline.jar.txt",TranscenPackage.zip(baseline));
  for(var e:new ArrayList<>(runtime.entrySet()))if(e.getKey().endsWith(".class")&&!e.getKey().startsWith("transcen/reinforced/reinforce2/")&&!e.getKey().startsWith("transcen/reinforced/strings/")&&!e.getKey().startsWith("transcen/reinforced/asm/"))runtime.put(e.getKey(),rewrite(e.getValue(),names,false));
  byte[] packed=TranscenPackage.zip(after),digest=MessageDigest.getInstance("SHA-256").digest(packed);
  outer.put("transcen/body.zip",PackageBodyArchive.encrypt(packed,digest));outer.put("transcen/body.sha256",digest);outer.put(RUNTIME,TranscenPackage.zip(runtime));
  Files.write(Path.of(args[1]),TranscenPackage.zip(outer),StandardOpenOption.CREATE_NEW);
  List<String> lines=new ArrayList<>();names.forEach((a,b)->lines.add(a+"\t"+b));Files.write(Path.of(args[2]),lines,StandardCharsets.UTF_8,StandardOpenOption.CREATE_NEW);
  System.out.println("Own Mixin classes renamed="+names.size()+" configurations="+configs+" resource paths updated="+aliases+" baseline entries="+baseline.size());
 }
}
