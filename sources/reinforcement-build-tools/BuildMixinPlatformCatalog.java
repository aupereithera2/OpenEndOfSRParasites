import java.nio.file.*;
import java.io.*;
import java.security.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;

public final class BuildMixinPlatformCatalog {
    public static void main(String[] args)throws Exception {
        var type=Class.forName("transcen.reinforced.TranscenOriginsData");
        var field=type.getDeclaredField("LIBRARIES");field.setAccessible(true);
        Set<String> allowed=new HashSet<>(Arrays.asList((String[])field.get(null)));
        Set<String> names=new TreeSet<>();int archives=0;
        try(var files=Files.walk(Path.of(args[0]))){
            for(Path file:files.filter(p->Files.isRegularFile(p)&&p.toString().endsWith(".jar")).sorted().toList()){
                String digest;try(InputStream input=Files.newInputStream(file)){MessageDigest sha=MessageDigest.getInstance("SHA-256");byte[] buffer=new byte[65536];for(int n;(n=input.read(buffer))!=-1;)sha.update(buffer,0,n);digest=HexFormat.of().formatHex(sha.digest());}
                if(!allowed.contains(digest))continue;
                try(ZipFile zip=new ZipFile(file.toFile())){zip.stream().map(ZipEntry::getName).filter(n->n.endsWith(".class")&&!n.startsWith("META-INF/")).forEach(n->names.add(n.substring(0,n.length()-6)));}
                archives++;
            }
        }
        for(String required:List.of("net/minecraft/client/Minecraft","net/minecraftforge/common/MinecraftForge","cpw/mods/modlauncher/Launcher"))if(!names.contains(required))throw new IllegalStateException("Pinned platform class missing: "+required);
        List<String> chunks=new ArrayList<>();StringBuilder chunk=new StringBuilder();
        for(String name:names){if(chunk.length()+name.length()+1>8000){chunks.add(chunk.toString());chunk.setLength(0);}chunk.append(name).append('\n');}
        if(chunk.length()>0)chunks.add(chunk.toString());
        String owner="transcen/reinforced/reinforce2/PlatformMixinTargetsData";
        ClassWriter writer=new ClassWriter(0);writer.visit(Opcodes.V1_8,Opcodes.ACC_FINAL|Opcodes.ACC_SUPER,owner,null,"java/lang/Object",null);
        MethodVisitor method=writer.visitMethod(Opcodes.ACC_STATIC,"chunks","()[Ljava/lang/String;",null,null);method.visitCode();method.visitLdcInsn(chunks.size());method.visitTypeInsn(Opcodes.ANEWARRAY,"java/lang/String");
        for(int i=0;i<chunks.size();i++){method.visitInsn(Opcodes.DUP);method.visitLdcInsn(i);method.visitLdcInsn(chunks.get(i));method.visitInsn(Opcodes.AASTORE);}
        method.visitInsn(Opcodes.ARETURN);method.visitMaxs(4,0);method.visitEnd();writer.visitEnd();
        Path output=Path.of(args[1]).resolve(owner+".class");Files.write(output,writer.toByteArray());
        System.out.println("Pinned platform Mixin target catalog: archives="+archives+" classes="+names.size()+" chunks="+chunks.size());
    }
}
