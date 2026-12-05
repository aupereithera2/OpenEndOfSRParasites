import java.nio.file.*;
import java.net.*;
import java.io.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
class InspectSky {
 public static void main(String[] args)throws Exception {
  try(var loader=new URLClassLoader(new URL[]{Path.of(args[0]).toUri().toURL()},null)) {
   var type=loader.loadClass("transcen.boot.reinforce2.BodyArchive");
   try(var input=(InputStream)type.getMethod("open",Class.class,String.class).invoke(null,type,"/transcen/body.zip");var zip=new ZipInputStream(input)) {
    for(ZipEntry e;(e=zip.getNextEntry())!=null;) {
     if(!e.getName().endsWith(".class"))continue;
     byte[] bytes=zip.readAllBytes();var c=new ClassNode();new ClassReader(bytes).accept(c,0);
     if(e.getName().contains("LevelRendererMixin")||e.getName().contains("GuiRenderMixin")) {
      System.out.println("CLASS "+c.name);
      for(var m:c.methods){System.out.println("METHOD "+m.name+m.desc);for(var i:m.instructions)if(i instanceof MethodInsnNode call)System.out.println("  CALL "+call.owner+"."+call.name+call.desc);else if(i instanceof FieldInsnNode f)System.out.println("  FIELD "+f.owner+"."+f.name+f.desc);}
     }
    }
   }
  }
 }
}
