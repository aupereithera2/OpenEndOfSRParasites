import java.nio.file.*;
import java.util.*;

final class BuildOwnPatchAuthority {
    public static void main(String[] args)throws Exception {
        var outer=TranscenPackage.read(Files.readAllBytes(Path.of(args[0])));
        outer.remove("transcen/body.zip");
        var scan=GenerateNativeAllowlist.class.getDeclaredMethod("archive",byte[].class,String.class);
        scan.setAccessible(true);scan.invoke(null,TranscenPackage.zip(outer),"owned-release");
        var decode=GenerateNativeAllowlist.class.getDeclaredMethod("decodeOwnPayloads");
        decode.setAccessible(true);decode.invoke(null);
        var field=GenerateNativeAllowlist.class.getDeclaredField("images");field.setAccessible(true);
        @SuppressWarnings("unchecked") var images=(SortedMap<String,SortedSet<String>>)field.get(null);
        var digests=new TreeSet<String>();
        for(var image:images.entrySet())if(image.getValue().stream().anyMatch(s->s.endsWith("!guard.dll")))digests.add(image.getKey());
        if(digests.isEmpty())throw new IllegalStateException("Own legacy guard image identity unavailable");
        var text=new StringBuilder("/* Generated from authenticated own packaged native payload. */\nstatic const unsigned char own_patch_digests[][32]={\n");
        for(String hash:digests){text.append('{');for(int i=0;i<64;i+=2)text.append("0x").append(hash,i,i+2).append(',');text.append("},\n");}
        text.append("};\n");Files.writeString(Path.of(args[1]),text,StandardOpenOption.CREATE_NEW);
        System.out.println("Own native patch authority SHA256="+digests);
    }
}
