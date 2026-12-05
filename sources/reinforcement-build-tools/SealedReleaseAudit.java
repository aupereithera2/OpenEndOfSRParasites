import java.nio.file.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.util.*;
public final class SealedReleaseAudit {
 static Map<String,ClassNode> classes(Map<String,byte[]> entries){
  Map<String,ClassNode> result=new TreeMap<>();for(var e:entries.entrySet())if(e.getKey().endsWith(".class")){
   ClassNode n=new ClassNode();new ClassReader(e.getValue()).accept(n,ClassReader.SKIP_DEBUG);if(e.getKey().equals(n.name+".class"))result.put(n.name,n);
  }return result;
 }
 static String instructions(MethodNode method){var text=new Textifier();method.accept(new TraceMethodVisitor(text));var out=new java.io.StringWriter();text.print(new java.io.PrintWriter(out));return out.toString();}
 public static void main(String[] args)throws Exception {
  var before=TranscenPackage.read(Files.readAllBytes(Path.of(args[0])));var after=TranscenPackage.read(Files.readAllBytes(Path.of(args[1])));
  var old=classes(RenameOwnMixins.body(before));var now=classes(RenameOwnMixins.body(after));
  Map<String,String> names=new HashMap<>();for(String line:Files.readAllLines(Path.of(args[2]))){String[] p=line.split("\t");names.put(p[0],p[1]);}
  Remapper map=new SimpleRemapper(names){public Object mapValue(Object value){if(value instanceof String s){String n=names.get(s);if(n!=null)return n;n=names.get(s.replace('.','/'));if(n!=null)return n.replace('/','.');}return super.mapValue(value);}};
  int methods=0;
  if(old.size()!=now.size())throw new AssertionError("Body class count changed");
  for(var entry:old.entrySet()){
   ClassNode expected=new ClassNode();entry.getValue().accept(new ClassRemapper(expected,map));ClassNode actual=now.get(expected.name);
   if(actual==null||actual.access!=expected.access||actual.methods.size()!=expected.methods.size()||actual.fields.size()!=expected.fields.size())throw new AssertionError("Body schema changed: "+entry.getKey());
   for(var method:expected.methods){var target=actual.methods.stream().filter(m->m.name.equals(method.name)&&m.desc.equals(method.desc)).findFirst().orElseThrow();if(!instructions(method).equals(instructions(target)))throw new AssertionError("Body instruction change outside rename: "+entry.getKey()+"."+method.name);methods++;}
  }
  var runtime=TranscenPackage.read(after.get("transcen/reinforced-runtime.jar.txt"));
  String marker=new String(runtime.get("transcen/own-baseline.jar.txt"),java.nio.charset.StandardCharsets.US_ASCII);
  if(!marker.equals("sealed-native-authority-v1"))throw new AssertionError("Plaintext runtime repair archive still distributed");
  runtime.put("transcen/own-baseline.jar.txt",Files.readAllBytes(Path.of(args[3])));
  after.put("transcen/reinforced-runtime.jar.txt",TranscenPackage.zip(runtime));
  Files.write(Path.of(args[4]),TranscenPackage.zip(after),StandardOpenOption.CREATE_NEW);
  System.out.println("SEMANTIC_BODY_METHODS_VERIFIED="+methods+" OWN_MIXIN_CLASSES_RENAMED="+names.size()+" BODY_CLASSES="+now.size()+" RAW_RUNTIME_BASELINE_REMOVED=1");
  System.out.println("AUDIT_VIEW_ONLY="+Path.of(args[4]).toAbsolutePath());
 }
}
