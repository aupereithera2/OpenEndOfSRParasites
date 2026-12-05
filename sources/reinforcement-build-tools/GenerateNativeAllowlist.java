import java.io.*;
import java.net.*;
import java.lang.reflect.*;
import java.nio.*;
import java.nio.channels.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.*;
import java.security.*;
import java.util.*;
import java.util.stream.*;
import java.util.zip.*;

public final class GenerateNativeAllowlist {
    private static final SortedMap<String,SortedSet<String>> images=new TreeMap<>();
    private static final Set<Object> fileKeys=new HashSet<>();
    private static final List<String> skipped=new ArrayList<>();
    private static int files;
    private static final Set<String> ownKeys=new LinkedHashSet<>();
    private static final Map<String,byte[]> ownPayloads=new LinkedHashMap<>();
    private static void ownClassKeys(byte[] bytes)throws IOException {
        DataInputStream input=new DataInputStream(new ByteArrayInputStream(bytes));
        if(input.readInt()!=0xcafebabe)return;input.readInt();int count=input.readUnsignedShort();
        for(int i=1;i<count;i++)switch(input.readUnsignedByte()) {
            case 1:String value=input.readUTF();if(value.length()>=4&&value.length()<=256&&value.chars().allMatch(c->c>=32&&c<127))ownKeys.add(value);break;
            case 3:case 4:case 9:case 10:case 11:case 12:case 17:case 18:input.readInt();break;
            case 5:case 6:input.readLong();i++;break;
            case 7:case 8:case 16:case 19:case 20:input.readUnsignedShort();break;
            case 15:input.readUnsignedByte();input.readUnsignedShort();break;
            default:throw new IOException("Invalid own class constant pool");
        }
    }
    private static void decodeOwnPayloads()throws Exception {
        for(Map.Entry<String,byte[]> payload:new ArrayList<>(ownPayloads.entrySet())) {
            byte[] cipher;try{cipher=Base64.getMimeDecoder().decode(payload.getValue());}catch(IllegalArgumentException invalid){continue;}
            if(cipher.length<4)continue;
            boolean decoded=false;
            for(String key:ownKeys) {
                byte[] secret=key.getBytes(StandardCharsets.US_ASCII);
                if((byte)(cipher[0]^secret[0])!='P'||(byte)(cipher[1]^secret[1%secret.length])!='K'
                        ||(byte)(cipher[2]^secret[2%secret.length])!=3||(byte)(cipher[3]^secret[3%secret.length])!=4)continue;
                byte[] plain=cipher.clone();for(int i=0;i<plain.length;i++)plain[i]^=secret[i%secret.length];
                try {
                    boolean hasImage=false;
                    try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(plain))) {
                        for(ZipEntry entry;(entry=zip.getNextEntry())!=null;)if(!entry.isDirectory())hasImage|=pe(zip.readAllBytes());
                    }
                    if(!hasImage)continue;
                    archive(plain,payload.getKey()+"[decoded-from-own-class-key]");decoded=true;break;
                }catch(IOException|IllegalArgumentException invalid){ }
            }
            if(!decoded)throw new IOException("Cannot decode owned native payload "+payload.getKey());
        }
    }
    private static boolean pe(byte[] bytes) {
        if(bytes.length<64||bytes[0]!='M'||bytes[1]!='Z')return false;
        int offset=ByteBuffer.wrap(bytes,60,4).order(ByteOrder.LITTLE_ENDIAN).getInt();
        return offset>=64&&offset<=bytes.length-4&&bytes[offset]=='P'&&bytes[offset+1]=='E'&&bytes[offset+2]==0&&bytes[offset+3]==0;
    }
    private static void add(byte[] data,String owner)throws Exception {
        if(!pe(data))return;
        String hash=HexFormat.of().withUpperCase().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        images.computeIfAbsent(hash,k->new TreeSet<>()).add(owner);
    }
    private static void archive(byte[] data,String owner)throws Exception {
        if(pe(data)){add(data,owner);return;}
        if(owner.endsWith(".class")&&(owner.contains("!com/example/transcenmod/")||owner.contains("!transcen/boot/")))ownClassKeys(data);
        if(owner.endsWith("!transcen/payload.txt")||owner.endsWith("!transcen/payload.bin"))ownPayloads.put(owner,data);
        if(data.length>4&&data[0]=='P'&&data[1]=='K'&&data[2]==3&&data[3]==4) {
            try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(data))) {
                for(ZipEntry entry;(entry=zip.getNextEntry())!=null;)if(!entry.isDirectory())archive(zip.readAllBytes(),owner+"!"+entry.getName());
            }
        }else if(owner.endsWith(".txt")&&data.length<16777216) {
            try{byte[] decoded=Base64.getMimeDecoder().decode(data);if(pe(decoded))add(decoded,owner+"[base64]");}catch(IllegalArgumentException invalid){ }
        }
    }
    private static boolean imageName(Path path) {
        String name=path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".dll")||name.endsWith(".exe")||name.endsWith(".drv")||name.endsWith(".acm");
    }
    private static void file(Path path) {
        if(!imageName(path))return;
        try {
            BasicFileAttributes attributes=Files.readAttributes(path,BasicFileAttributes.class);
            if(!attributes.isRegularFile())return;
            Object key=attributes.fileKey();if(key!=null&&!fileKeys.add(key))return;
            try(SeekableByteChannel channel=Files.newByteChannel(path)) {
                ByteBuffer header=ByteBuffer.allocate(64).order(ByteOrder.LITTLE_ENDIAN);
                while(header.hasRemaining()&&channel.read(header)>0){ }
                if(header.position()<64||header.get(0)!='M'||header.get(1)!='Z')return;
                int offset=header.getInt(60);if(offset<64||offset>channel.size()-4)return;
                channel.position(offset);ByteBuffer signature=ByteBuffer.allocate(4);
                while(signature.hasRemaining()&&channel.read(signature)>0){ }
                if(signature.position()!=4||signature.get(0)!='P'||signature.get(1)!='E'||signature.get(2)!=0||signature.get(3)!=0)return;
            }
            MessageDigest digest=MessageDigest.getInstance("SHA-256");
            try(InputStream input=Files.newInputStream(path)){byte[] buffer=new byte[65536];for(int count;(count=input.read(buffer))!=-1;)digest.update(buffer,0,count);}
            String hash=HexFormat.of().withUpperCase().formatHex(digest.digest());
            images.computeIfAbsent(hash,k->new TreeSet<>()).add(path.toAbsolutePath().normalize().toString());files++;
            if(files%500==0)System.out.println("Whitelisted PE files="+files+" unique="+images.size());
        }catch(Exception error){skipped.add(path+"\t"+error.getClass().getSimpleName()+": "+error.getMessage());}
    }
    public static void main(String[] args)throws Exception {
        Path header=Paths.get(args[0]),manifest=Paths.get(args[1]);
        for(int index=2;index<args.length;index+=2) {
            Path path=Paths.get(args[index+1]);String mode=args[index];
            System.out.println("Whitelist input "+mode+" "+path);
            if(mode.equals("--archive"))archive(Files.readAllBytes(path),path.toAbsolutePath().toString());
            else if(mode.equals("--file"))file(path);
            else if(mode.equals("--flat"))try(Stream<Path> files=Files.list(path)){files.filter(Files::isRegularFile).sorted().forEach(GenerateNativeAllowlist::file);}
            else if(mode.equals("--tree"))Files.walkFileTree(path,new SimpleFileVisitor<Path>() {
                public FileVisitResult visitFile(Path file,BasicFileAttributes attributes){file(file);return FileVisitResult.CONTINUE;}
                public FileVisitResult visitFileFailed(Path file,IOException failure){skipped.add(file+"\t"+failure);return FileVisitResult.CONTINUE;}
            });
            else throw new IllegalArgumentException("Unknown input type "+mode);
        }
        decodeOwnPayloads();
        if(images.isEmpty())throw new IllegalStateException("Empty native allowlist");
        StringBuilder code=new StringBuilder("/* Generated only from trusted build inputs. */\n#ifndef TRANSCEN_REINFORCE2_ALLOWLIST_H\n#define TRANSCEN_REINFORCE2_ALLOWLIST_H\nstatic const unsigned char allowed_image_digests[][32]={\n");
        List<String> rows=new ArrayList<>();
        for(Map.Entry<String,SortedSet<String>> image:images.entrySet()) {
            code.append('{');for(int n=0;n<64;n+=2)code.append("0x").append(image.getKey(),n,n+2).append(',');code.append("},\n");
            for(String source:image.getValue())rows.add(image.getKey()+"\t"+source);
        }
        code.append("};\n#endif\n");
        Files.createDirectories(header.toAbsolutePath().getParent());Files.createDirectories(manifest.toAbsolutePath().getParent());
        Files.writeString(header,code,StandardCharsets.UTF_8);Files.write(manifest,rows,StandardCharsets.UTF_8);
        Files.write(manifest.resolveSibling("allowlist-skipped.txt"),skipped,StandardCharsets.UTF_8);
        System.out.println("Native allowlist unique PE digests="+images.size()+" file inputs="+files+" skipped="+skipped.size());
    }
}
