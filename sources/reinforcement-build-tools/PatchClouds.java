import java.nio.file.*;
import java.net.*;
import java.io.*;
import java.security.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
class PatchClouds {
 public static void main(String[] args)throws Exception {
  var outer=TranscenPackage.read(Files.readAllBytes(Path.of(args[0])));
  byte[] bodyBytes;
  try(var loader=new URLClassLoader(new URL[]{Path.of(args[0]).toUri().toURL()},null)) {
   var type=loader.loadClass("transcen.boot.reinforce2.BodyArchive");
   try(var in=(InputStream)type.getMethod("open",Class.class,String.class).invoke(null,type,"/transcen/body.zip")){bodyBytes=in.readAllBytes();}
  }
  var body=TranscenPackage.read(bodyBytes);String key="com/example/transcenmod/mixin/LevelRendererMixin.class";
  var c=new ClassNode();new ClassReader(body.get(key)).accept(c,0);
  String name="transcenmod$hideCloudsForColoredSky";
  if(c.methods.stream().anyMatch(m->m.name.equals(name)))throw new IllegalStateException("Already patched");
  var m=new MethodNode(Opcodes.ACC_PRIVATE,name,"(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfo;)V",null,null);
  var inject=m.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;",true);
  var methods=inject.visitArray("method");methods.visit(null,"m_253054_(Lcom/mojang/blaze3d/vertex/PoseStack;Lorg/joml/Matrix4f;FDDD)V");methods.visitEnd();
  var at=inject.visitArray("at");var head=at.visitAnnotation(null,"Lorg/spongepowered/asm/mixin/injection/At;");head.visit("value","HEAD");head.visitEnd();at.visitEnd();inject.visit("cancellable",true);inject.visit("remap",false);inject.visit("require",1);inject.visitEnd();
  m.visitCode();Label cancel=new Label(),done=new Label();
  String boss="com/example/transcenmod/client/bar/o";
  var bossImage=new ClassNode();new ClassReader(body.get(boss+".class")).accept(bossImage,ClassReader.SKIP_CODE);
  if(!bossImage.name.equals(boss)||bossImage.methods.stream().noneMatch(method->method.name.equals("eC")&&method.desc.equals("()Z")))throw new IllegalStateException("Current boss-bar ABI mismatch");
  m.visitMethodInsn(Opcodes.INVOKESTATIC,boss,"eC","()Z",false);m.visitJumpInsn(Opcodes.IFNE,cancel);
  m.visitMethodInsn(Opcodes.INVOKESTATIC,"com/example/transcenmod/allreturn/AllReturn","isActive","()Z",false);m.visitJumpInsn(Opcodes.IFEQ,done);
  m.visitLabel(cancel);m.visitVarInsn(Opcodes.ALOAD,1);m.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"org/spongepowered/asm/mixin/injection/callback/CallbackInfo","cancel","()V",false);
  m.visitLabel(done);m.visitInsn(Opcodes.RETURN);m.visitMaxs(1,2);m.visitEnd();c.methods.add(m);
  var writer=new ClassWriter(ClassWriter.COMPUTE_FRAMES|ClassWriter.COMPUTE_MAXS);c.accept(writer);byte[] changed=writer.toByteArray();body.put(key,changed);
  var runtime=TranscenPackage.read(outer.get("transcen/reinforced-runtime.jar.txt"));
  var baseline=TranscenPackage.read(runtime.get("transcen/own-baseline.jar.txt"));
  if(!java.util.Arrays.equals(baseline.get(key),TranscenPackage.read(bodyBytes).get(key)))throw new IllegalStateException("Mixin baseline drift");
  baseline.put(key,changed);runtime.put("transcen/own-baseline.jar.txt",TranscenPackage.zip(baseline));outer.put("transcen/reinforced-runtime.jar.txt",TranscenPackage.zip(runtime));
  byte[] packed=TranscenPackage.zip(body),digest=MessageDigest.getInstance("SHA-256").digest(packed);
  outer.put("transcen/body.zip",PackageBodyArchive.encrypt(packed,digest));outer.put("transcen/body.sha256",digest);
  Files.write(Path.of(args[1]),TranscenPackage.zip(outer),StandardOpenOption.CREATE_NEW);
  System.out.println("Changed only LevelRendererMixin and its own baseline; cloud cancellation condition=existing boss bar visible OR AllReturn active; require=1");
 }
}
