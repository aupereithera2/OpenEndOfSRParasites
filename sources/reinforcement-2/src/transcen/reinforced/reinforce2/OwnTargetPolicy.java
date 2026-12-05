package transcen.reinforced.reinforce2;

import java.io.*;
import java.lang.module.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import java.nio.file.*;
import java.net.URI;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

public final class OwnTargetPolicy {
    public static final String CONTAINER = "net/minecraftforge/fml/javafmlmod/FMLModContainer";
    private static final String MOD = "Lnet/minecraftforge/fml/common/Mod;";
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/Mixin;";
    private static final String OWNER = "transcen/reinforced/reinforce2/OwnTargetPolicy";
    private static final ConcurrentMap<String,FutureTask<Result>> RESULTS = new ConcurrentHashMap<>();
    private static final AtomicInteger SCANS = new AtomicInteger();
    private static final int MAX_CLASS = 16 * 1024 * 1024;
    private static final int MAX_EVIDENCE = 32;
    private OwnTargetPolicy() {}

    private static final class Symbols {
        final Map<String,Set<String>> members = new HashMap<>();
        Symbols() {
            for (String chunk : OwnTargetSymbolsData.chunks()) {
                for (String line : chunk.split("\n")) {
                    int separator = line.indexOf('\t');
                    if (separator < 1) throw new IllegalStateException("Invalid own target catalog");
                    members.computeIfAbsent(line.substring(0, separator), k -> new HashSet<>())
                            .add(line.substring(separator + 1));
                }
            }
            if (members.isEmpty()) throw new IllegalStateException("Empty own target catalog");
        }
    }
    private static final class Catalog { static final Symbols VALUE = new Symbols(); }

    private static final class Result {
        final String source;
        final Map<String,String> mains;
        final List<String> evidence;
        final long classes, nanos;
        Result(String source, Map<String,String> mains, List<String> evidence, long classes, long nanos) {
            this.source=source; this.mains=Collections.unmodifiableMap(mains);
            this.evidence=Collections.unmodifiableList(evidence); this.classes=classes; this.nanos=nanos;
        }
        void check(String main) {
            if (evidence.isEmpty()) return;

            throw new SecurityException("[reinforce2] Main class blocked before loading: source=" + source
                    + " main=" + main + " mod=" + mains.getOrDefault(main, "<module-owner>")
                    + " evidence=" + evidence);
        }
    }

    public static void preflight(Collection<ModuleReference> references) {
        for (ModuleReference reference : references) result(reference);
    }

    public static Class<?> loadMain(Module module, String main) {
        if (module == null || module.getLayer() == null) throw new SecurityException("Unattributed mod module");
        ModuleReference reference = module.getLayer().configuration().findModule(module.getName())
                .orElseThrow(() -> new SecurityException("Missing mod module reference")).reference();
        if(physical(identity(reference))==null)throw new SecurityException("Mod main has no verifiable archive source");
        result(reference).check(main);
        return Class.forName(module, main);
    }

    private static String identity(ModuleReference reference) {

        String source=reference.location().orElseThrow(() -> new SecurityException("Missing mod source")).toString();
        try {
            String decoded=java.net.URLDecoder.decode(source,"UTF-8");
            int end=decoded.toLowerCase(Locale.ROOT).indexOf(".jar");
            if(end>=0) {
                decoded=decoded.substring(0,end+4);
                while(decoded.startsWith("jar:")||decoded.startsWith("union:"))decoded=decoded.substring(decoded.indexOf(':')+1);
                java.nio.file.Path path=decoded.startsWith("file:")
                        ?java.nio.file.Paths.get(new java.net.URI(decoded.replace(" ","%20")))
                        :java.nio.file.Paths.get(decoded.matches("^/[A-Za-z]:/.*")?decoded.substring(1):decoded);
                return path.toRealPath().toString();
            }
        } catch(Exception unavailable) {   }
        return source;
    }

    private static Result result(ModuleReference reference) {
        String source=identity(reference);
        FutureTask<Result> task=new FutureTask<>(() -> scan(reference,source));
        FutureTask<Result> existing=RESULTS.putIfAbsent(source,task);
        if(existing==null)task.run();else task=existing;
        try { return task.get(); }
        catch(InterruptedException failure) {Thread.currentThread().interrupt();throw new IllegalStateException("Mod scan interrupted",failure);}
        catch(ExecutionException failure) {throw new IllegalStateException("Mod scan failed: "+source,failure.getCause());}
    }

    private static Result scan(ModuleReference reference,String source) throws Exception {
        long started=System.nanoTime(),count=0;
        Map<String,String> mains=new TreeMap<>(); List<String> evidence=new ArrayList<>();
        StartupCapabilityPolicy.Graph capabilities=new StartupCapabilityPolicy.Graph();
        Path file=physical(source);
        if(file==null)return new Result(source,mains,evidence,0,System.nanoTime()-started);

        try(ModuleReader reader=new ArchiveReader(file)) {
            MixinAdmissionPolicy.inspect(file);

            if(!reader.find("META-INF/mods.toml").isPresent())return new Result(source,mains,evidence,0,System.nanoTime()-started);

            if(transcen.reinforced.TranscenOrigins.transcenProtectedArchive(source))
                return new Result(source,mains,evidence,0,System.nanoTime()-started);
            SCANS.incrementAndGet();
            Symbols symbols=Catalog.VALUE;
            try(Stream<String> entries=reader.list()) {
                Iterator<String> names=entries.filter(n -> n.endsWith(".class")&&!n.startsWith("META-INF/versions/")).iterator();
                while(names.hasNext()) {
                    String entry=names.next();
                    try(InputStream input=reader.open(entry).orElseThrow(() -> new IOException("Missing entry "+entry))) {
                        byte[] bytes=bounded(input); count++;
                        ClassNode type=new ClassNode();
                        new ClassReader(bytes).accept(type,ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
                        capabilities.inspect(type);
                        annotations(type.visibleAnnotations,type,mains,evidence,symbols);
                        annotations(type.invisibleAnnotations,type,mains,evidence,symbols);
                        if(evidence.size()<MAX_EVIDENCE)for(MethodNode method:type.methods)analyze(type,method,symbols,evidence);
                    }
                }
            }
        }
        StartupCapabilityPolicy.register(file.toString(),capabilities);
        Result result=new Result(source,mains,evidence,count,System.nanoTime()-started);
        System.err.println("[reinforce2] Startup target scan: source="+source+" mains="+mains
                +" classes="+count+" elapsedMs="+(result.nanos/1_000_000L)+" evidence="+evidence);
        return result;
    }

    private static Path physical(String source) {
        try {
            Path path=source.startsWith("file:")?Paths.get(URI.create(source)):Paths.get(source);
            return Files.isRegularFile(path)?path.toRealPath():null;
        }catch(Exception unavailable){return null;}
    }
    private static final class ArchiveReader implements ModuleReader {
        final ZipFile zip; final URI source;
        ArchiveReader(Path path)throws IOException{zip=new ZipFile(path.toFile());source=path.toUri();}
        @Override public Optional<URI> find(String name){return zip.getEntry(name)==null?Optional.empty():Optional.of(source);}
        @Override public Optional<InputStream> open(String name)throws IOException{
            ZipEntry entry=zip.getEntry(name);return entry==null?Optional.empty():Optional.of(zip.getInputStream(entry));
        }
        @Override public Stream<String> list(){return zip.stream().map(ZipEntry::getName);}
        @Override public void close()throws IOException{zip.close();}
    }

    private static byte[] bounded(InputStream input) throws IOException {
        ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];
        for(int n;(n=input.read(buffer))!=-1;) {
            if(out.size()>MAX_CLASS-n)throw new IOException("Mod class exceeds scan limit");
            out.write(buffer,0,n);
        }
        return out.toByteArray();
    }

    private static void annotations(List<AnnotationNode> list,ClassNode type,Map<String,String> mains,
            List<String> evidence,Symbols symbols) {
        if(list==null)return;
        for(AnnotationNode annotation:list) {
            if(annotation.values==null)continue;
            for(int i=0;i<annotation.values.size();i+=2) {
                String key=(String)annotation.values.get(i);Object value=annotation.values.get(i+1);
                if(annotation.desc.equals(MOD)&&key.equals("value")&&value instanceof String)
                    mains.put(type.name.replace('/','.'),(String)value);
                if(annotation.desc.equals(MIXIN)&&(key.equals("value")||key.equals("targets")))
                    mixin(value,type.name,symbols,evidence);
            }
        }
    }
    private static void mixin(Object value,String owner,Symbols symbols,List<String> evidence) {
        if(value instanceof List<?>) {for(Object item:(List<?>)value)mixin(item,owner,symbols,evidence);return;}
        String target=value instanceof Type?((Type)value).getInternalName()
                :value instanceof String?((String)value).replace('.','/'):null;
        if(target!=null&&symbols.members.containsKey(target))add(evidence,owner+" @Mixin -> "+target);
    }
    private static void add(List<String> evidence,String item) {
        if(evidence.size()<MAX_EVIDENCE&&!evidence.contains(item))evidence.add(item);
    }

    private static void analyze(ClassNode owner,MethodNode method,Symbols symbols,List<String> evidence) throws AnalyzerException {
        if(evidence.size()>=MAX_EVIDENCE||method.instructions.size()==0)return;
        boolean candidate=false,targetLiteral=false;
        for(AbstractInsnNode node:method.instructions) {
            if(node instanceof MethodInsnNode) {
                MethodInsnNode call=(MethodInsnNode)node;
                if(lookup(call)||member(call)||call.owner.equals("java/lang/invoke/MethodHandles$Lookup"))candidate=true;
            } else if(node instanceof LdcInsnNode) {
                Object value=((LdcInsnNode)node).cst;
                if(value instanceof String&&symbols.members.containsKey(((String)value).replace('.','/')))targetLiteral=true;
                if(value instanceof Type&&((Type)value).getSort()==Type.OBJECT
                        &&symbols.members.containsKey(((Type)value).getInternalName()))targetLiteral=true;
            }
        }
        if(!candidate||!targetLiteral)return;
        if((long)method.instructions.size()*(method.maxLocals+method.maxStack+1)>2_000_000L)
            throw new AnalyzerException(null,"Targeted method exceeds startup analysis budget: "+owner.name+"."+method.name);
        SourceInterpreter interpreter=new SourceInterpreter(Opcodes.ASM9){
            @Override public SourceValue copyOperation(AbstractInsnNode node,SourceValue value){return value;}
        };
        Frame<SourceValue>[] frames=new Analyzer<SourceValue>(interpreter).analyze(owner.name,method);
        int index=0;
        for(AbstractInsnNode node:method.instructions) {
            Frame<SourceValue> frame=frames[index];
            if(frame!=null&&node instanceof MethodInsnNode) {
                MethodInsnNode call=(MethodInsnNode)node;String target=null,detail=null;
                if(lookup(call)) {
                    int argument=call.desc.startsWith("(Ljava/lang/Module;")?1:0;
                    target=constant(argument(frame,call,argument),symbols);
                    if(target!=null)detail="reflection class lookup";
                } else if(member(call)) {
                    SourceValue receiver=frame.getStack(frame.getStackSize()-Type.getArgumentTypes(call.desc).length-1);
                    target=classValue(receiver,frames,method,symbols,new HashSet<AbstractInsnNode>(),0);
                    String name=string(argument(frame,call,0));
                    if(target!=null&&name!=null&&symbols.members.get(target).contains(name))detail="reflection member "+name;
                } else if(call.owner.equals("java/lang/invoke/MethodHandles$Lookup")
                        &&call.name.startsWith("find")&&call.desc.startsWith("(Ljava/lang/Class;Ljava/lang/String;")) {
                    target=classValue(argument(frame,call,0),frames,method,symbols,new HashSet<AbstractInsnNode>(),0);
                    String name=string(argument(frame,call,1));
                    if(target!=null&&name!=null&&symbols.members.get(target).contains(name))detail="method-handle member "+name;
                }
                if(detail!=null)add(evidence,owner.name+"."+method.name+method.desc+" instruction="+index+" "+detail+" -> "+target);
            }
            index++;
        }
    }
    private static boolean lookup(MethodInsnNode call) {
        return call.getOpcode()==Opcodes.INVOKESTATIC&&call.owner.equals("java/lang/Class")&&call.name.equals("forName")
                ||call.name.equals("loadClass")&&(call.owner.equals("java/lang/ClassLoader")||call.owner.equals("java/net/URLClassLoader"));
    }
    private static boolean member(MethodInsnNode call) {
        return call.owner.equals("java/lang/Class")&&(call.name.equals("getDeclaredField")||call.name.equals("getField")
                ||call.name.equals("getDeclaredMethod")||call.name.equals("getMethod"));
    }
    private static SourceValue argument(Frame<SourceValue> frame,MethodInsnNode call,int argument) {
        return frame.getStack(frame.getStackSize()-Type.getArgumentTypes(call.desc).length+argument);
    }
    private static String string(SourceValue value) {
        if(value==null||value.insns.size()!=1)return null;
        AbstractInsnNode node=value.insns.iterator().next();
        return node instanceof LdcInsnNode&&((LdcInsnNode)node).cst instanceof String?(String)((LdcInsnNode)node).cst:null;
    }
    private static String constant(SourceValue value,Symbols symbols) {
        String name=string(value);if(name==null)return null;name=name.replace('.','/');
        return symbols.members.containsKey(name)?name:null;
    }
    private static String classValue(SourceValue value,Frame<SourceValue>[] frames,MethodNode method,
            Symbols symbols,Set<AbstractInsnNode> seen,int depth) {
        if(value==null||value.insns.size()!=1||depth>8)return null;
        AbstractInsnNode node=value.insns.iterator().next();if(!seen.add(node))return null;
        if(node instanceof LdcInsnNode&&((LdcInsnNode)node).cst instanceof Type) {
            Type type=(Type)((LdcInsnNode)node).cst;
            if(type.getSort()!=Type.OBJECT)return null;
            return symbols.members.containsKey(type.getInternalName())?type.getInternalName():null;
        }
        if(node instanceof MethodInsnNode&&lookup((MethodInsnNode)node)) {
            MethodInsnNode call=(MethodInsnNode)node;Frame<SourceValue> frame=frames[method.instructions.indexOf(node)];
            return frame==null?null:constant(argument(frame,call,call.desc.startsWith("(Ljava/lang/Module;")?1:0),symbols);
        }
        return null;
    }

    public static int scannedSources(){return SCANS.get();}

    public static byte[] weave(byte[] bytes) {
        ClassReader reader=new ClassReader(bytes);
        if(!reader.getClassName().equals(CONTAINER))throw new IllegalArgumentException("Unexpected main boundary");
        ClassWriter writer=new ClassWriter(reader,0);int[] calls={0},existing={0};
        reader.accept(new ClassVisitor(Opcodes.ASM9,writer) {
            @Override public MethodVisitor visitMethod(int access,String name,String descriptor,String signature,String[] exceptions) {
                MethodVisitor next=super.visitMethod(access,name,descriptor,signature,exceptions);
                if(!name.equals("<init>"))return next;
                return new MethodVisitor(Opcodes.ASM9,next) {
                    @Override public void visitMethodInsn(int opcode,String owner,String name,String desc,boolean itf) {
                        if(opcode==Opcodes.INVOKESTATIC&&owner.equals(OWNER)&&name.equals("loadMain")
                                &&desc.equals("(Ljava/lang/Module;Ljava/lang/String;)Ljava/lang/Class;"))existing[0]++;
                        if(opcode==Opcodes.INVOKESTATIC&&owner.equals("java/lang/Class")&&name.equals("forName")
                                &&desc.equals("(Ljava/lang/Module;Ljava/lang/String;)Ljava/lang/Class;")) {
                            calls[0]++;owner=OWNER;name="loadMain";
                        }
                        super.visitMethodInsn(opcode,owner,name,desc,itf);
                    }
                };
            }
        },0);
        if(calls[0]==0&&existing[0]==1)return bytes;
        if(calls[0]!=1||existing[0]!=0)throw new IllegalStateException("Forge main loading boundary changed: "+calls[0]);
        return writer.toByteArray();
    }
}
