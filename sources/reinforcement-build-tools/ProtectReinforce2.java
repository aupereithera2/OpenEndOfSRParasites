import java.nio.file.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

final class ProtectReinforce2 {
    static final String RUNTIME="transcen/reinforced-runtime.jar.txt";
    static final String PREFIX="transcen/reinforced/reinforce2/";
    static final String CORE_PREFIX="transcen/reinforced/";
    private static final Set<String> CORE_OBF_TOP=Set.of(
            "transcen/reinforced/Defense",
            "transcen/reinforced/RestartAgentOptions",
            "transcen/reinforced/TranscenRestartBridge",
            "transcen/reinforced/TranscenRestartRewrite",
            "transcen/reinforced/TranscenRestartSupervisor"
    );

    private static final Set<String> HOT_R2_SKIP_UMBRA_TOP=Set.of(
            "transcen/reinforced/reinforce2/OwnTargetSymbolsData",
            "transcen/reinforced/reinforce2/TargetedModCountermeasure",
            "transcen/reinforced/reinforce2/StartupCapabilityPolicy"
    );

    private static boolean isSelectedForUmbra(String entryName) {
        if (!entryName.endsWith(".class")) return false;
        if (entryName.startsWith(PREFIX)) {
            String internal = entryName.substring(0, entryName.length() - 6);
            int dollar = internal.indexOf('$');
            String top = dollar >= 0 ? internal.substring(0, dollar) : internal;
            return !HOT_R2_SKIP_UMBRA_TOP.contains(top);
        }
        if (entryName.startsWith(CORE_PREFIX) && !entryName.startsWith("transcen/reinforced/asm/")) {
            String internal = entryName.substring(0, entryName.length() - 6);
            int dollar = internal.indexOf('$');
            String top = dollar >= 0 ? internal.substring(0, dollar) : internal;
            return CORE_OBF_TOP.contains(top);
        }
        return false;
    }

    private static Map<String, String> buildDeterministicR2ClassMap(Map<String, byte[]> runtime) {
        TreeSet<String> tops = new TreeSet<>();
        TreeSet<String> inners = new TreeSet<>();
        for (String name : runtime.keySet()) {
            if (!name.startsWith(PREFIX) || !name.endsWith(".class")) continue;
            if (name.equals(PREFIX + "OwnTargetSymbolsData.class")) continue;
            String internal = name.substring(0, name.length() - 6);
            if (internal.contains("$")) inners.add(internal);
            else tops.add(internal);
        }
        Map<String, String> map = new LinkedHashMap<>();
        int kSeq = 0;
        for (String t : tops) map.put(t, PREFIX + "k" + (kSeq++));
        int rSeq = 0;
        for (String in : inners) map.put(in, PREFIX + "r" + (rSeq++));
        return map;
    }

    private static org.objectweb.asm.commons.SimpleRemapper buildStringAwareRemapper(Map<String, String> map) {
        return new org.objectweb.asm.commons.SimpleRemapper(map) {
            @Override public Object mapValue(Object value) {
                if (value instanceof String s) {
                    String mapped = map.get(s);
                    if (mapped != null) return mapped;
                    String slash = s.replace('.', '/');
                    mapped = map.get(slash);
                    if (mapped != null) return mapped.replace('/', '.');
                }
                return super.mapValue(value);
            }
        };
    }

    private static Map<String, String> loadUmbraMemberMap(Path mappingPath) throws java.io.IOException {
        Map<String, String> map = new LinkedHashMap<>();
        if (mappingPath == null || !Files.isRegularFile(mappingPath)) return map;
        String owner = null;
        for (String line : Files.readAllLines(mappingPath, java.nio.charset.StandardCharsets.UTF_8)) {
            if (line.startsWith("#") || line.trim().isEmpty()) continue;
            if (!Character.isWhitespace(line.charAt(0))) {
                int arrow = line.indexOf(" -> ");
                if (arrow > 0) owner = line.substring(0, arrow).trim();
                continue;
            }
            if (owner == null) continue;
            String trimmed = line.trim();
            int arrow = trimmed.indexOf(" -> ");
            if (arrow <= 0) continue;
            String member = trimmed.substring(0, arrow).trim();
            String renamed = trimmed.substring(arrow + 4).trim();
            int lparen = member.indexOf('(');
            if (lparen > 0) {
                map.put(owner + "." + member, renamed);
            } else {
                int colon = member.indexOf(':');
                String fieldName = colon > 0 ? member.substring(0, colon) : member;
                map.put(owner + "." + fieldName, renamed);
            }
        }
        return map;
    }

    private static boolean hasRuntimeMethod(Map<String, ClassNode> all, String owner, String name, String desc, Set<String> seen) {
        if (!seen.add(owner)) return false;
        ClassNode cn = all.get(owner);
        if (cn == null) return false;
        for (MethodNode m : cn.methods) {
            if (m.name.equals(name) && m.desc.equals(desc)) return true;
        }
        if (cn.superName != null) {
            if (all.containsKey(cn.superName)) {
                if (hasRuntimeMethod(all, cn.superName, name, desc, seen)) return true;
            } else if (!cn.superName.equals("java/lang/Object")
                    || name.equals("equals") || name.equals("hashCode") || name.equals("toString")
                    || name.equals("getClass") || name.equals("notify") || name.equals("notifyAll")
                    || name.equals("wait") || name.equals("clone")) {
                return true;
            }
        }
        if (cn.interfaces != null) {
            for (String itf : cn.interfaces) {
                if (all.containsKey(itf)) {
                    if (hasRuntimeMethod(all, itf, name, desc, seen)) return true;
                } else {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasRuntimeField(Map<String, ClassNode> all, String owner, String name, String desc, Set<String> seen) {
        if (!seen.add(owner)) return false;
        ClassNode cn = all.get(owner);
        if (cn == null) return false;
        for (FieldNode f : cn.fields) {
            if (f.name.equals(name) && f.desc.equals(desc)) return true;
        }
        if (cn.superName != null) {
            if (all.containsKey(cn.superName)) {
                if (hasRuntimeField(all, cn.superName, name, desc, seen)) return true;
            } else if (!cn.superName.equals("java/lang/Object")) {
                return true;
            }
        }
        if (cn.interfaces != null) {
            for (String itf : cn.interfaces) {
                if (all.containsKey(itf)) {
                    if (hasRuntimeField(all, itf, name, desc, seen)) return true;
                } else {
                    return true;
                }
            }
        }
        return false;
    }

    private static void verifyRuntimeLinks(Map<String, byte[]> newRuntime) {
        Map<String, ClassNode> all = new LinkedHashMap<>();
        for (var e : newRuntime.entrySet()) {
            if (!e.getKey().endsWith(".class")) continue;
            ClassNode cn = new ClassNode();
            new ClassReader(e.getValue()).accept(cn, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            all.put(cn.name, cn);
        }
        List<String> errors = new ArrayList<>();
        for (ClassNode cn : all.values()) {
            for (MethodNode mn : cn.methods) {
                for (AbstractInsnNode ins = mn.instructions.getFirst(); ins != null; ins = ins.getNext()) {
                    if (ins instanceof MethodInsnNode mi && all.containsKey(mi.owner)) {
                        if (!hasRuntimeMethod(all, mi.owner, mi.name, mi.desc, new HashSet<>())) {
                            errors.add("MISSING METHOD: " + cn.name + "." + mn.name + mn.desc + " -> " + mi.owner + "." + mi.name + mi.desc);
                        }
                    } else if (ins instanceof FieldInsnNode fi && all.containsKey(fi.owner)) {
                        if (!hasRuntimeField(all, fi.owner, fi.name, fi.desc, new HashSet<>())) {
                            errors.add("MISSING FIELD: " + cn.name + "." + mn.name + mn.desc + " -> " + fi.owner + "." + fi.name + ":" + fi.desc);
                        }
                    } else if (ins instanceof InvokeDynamicInsnNode idi) {
                        for (Object bsmArg : idi.bsmArgs) {
                            if (bsmArg instanceof Handle h && all.containsKey(h.getOwner())) {
                                if (!hasRuntimeMethod(all, h.getOwner(), h.getName(), h.getDesc(), new HashSet<>())) {
                                    errors.add("MISSING INDY HANDLE: " + cn.name + "." + mn.name + " -> " + h.getOwner() + "." + h.getName() + h.getDesc());
                                }
                            }
                        }
                    }
                }
            }
        }
        if (!errors.isEmpty()) {
            throw new IllegalStateException("Runtime bytecode link verification failed (" + errors.size() + " errors):\n  "
                    + String.join("\n  ", errors.subList(0, Math.min(20, errors.size()))));
        }
        System.out.println("Runtime link verification OK: classes=" + all.size() + " missingMethods=0 missingFields=0");
    }

    private static byte[] remapAndStripDebug(byte[] raw, org.objectweb.asm.commons.SimpleRemapper remapper, boolean stripDebug) {
        ClassWriter cw = new ClassWriter(0);
        ClassVisitor cv = new org.objectweb.asm.commons.ClassRemapper(cw, remapper);
        int flags = stripDebug ? ClassReader.SKIP_DEBUG : 0;
        new ClassReader(raw).accept(cv, flags);
        return cw.toByteArray();
    }

    public static void main(String[] args) throws Exception {
        var outer=TranscenPackage.read(Files.readAllBytes(Path.of(args[1])));
        var runtime=TranscenPackage.read(outer.get(RUNTIME));
        Map<String, String> r2ClassMap = buildDeterministicR2ClassMap(runtime);
        var r2Remapper = buildStringAwareRemapper(r2ClassMap);

        if(args[0].equals("extract")) {
            var selected=new TreeMap<String,byte[]>();
            var remappedLib=new TreeMap<String,byte[]>();
            for (var e : runtime.entrySet()) {
                String name = e.getKey();
                byte[] val = e.getValue();
                if (name.endsWith(".class") && !name.startsWith("transcen/reinforced/asm/")) {
                    String internal = name.substring(0, name.length() - 6);
                    String mappedName = r2Remapper.mapType(internal) + ".class";
                    byte[] mappedBytes = remapAndStripDebug(val, r2Remapper, false);
                    remappedLib.put(mappedName, mappedBytes);
                    if (isSelectedForUmbra(name)) {
                        selected.put(mappedName, mappedBytes);
                    }
                } else {
                    remappedLib.put(name, val);
                }
            }
            if(selected.isEmpty())throw new IllegalStateException("Missing reinforce2");
            Files.write(Path.of(args[2]),TranscenPackage.zip(selected),StandardOpenOption.CREATE_NEW);
            Files.write(Path.of(args[3]),TranscenPackage.zip(remappedLib),StandardOpenOption.CREATE_NEW);
            System.out.println("Selected runtime classes="+selected.size()+" (r2 classes renamed="+r2ClassMap.size()+")");
            return;
        }
        var transformed=TranscenPackage.read(Files.readAllBytes(Path.of(args[2])));
        String crypto=null,root=null;
        var nodes=new TreeMap<String,ClassNode>();
        for(var e:transformed.entrySet())if(e.getKey().endsWith(".class")) {
            var n=new ClassNode();new ClassReader(e.getValue()).accept(n,0);nodes.put(e.getKey(),n);
            for(var m:n.methods) {
                if(m.name.equals("nativeKeyRoot")&&m.desc.equals("([B)[B"))crypto=n.name;
                if(m.name.equals("nativeRoot")&&m.desc.equals("()[B"))root=n.name;
            }
        }
        if(root==null||crypto==null)throw new IllegalStateException("Missing deterministic root helpers");

        ClassNode r=nodes.get(root+".class");
        for(var m:r.methods)if(m.name.equals("nativeRoot")&&m.desc.equals("()[B")) {
            m.instructions.clear();m.tryCatchBlocks.clear();if(m.localVariables!=null)m.localVariables.clear();
            m.access&=~Opcodes.ACC_NATIVE;
            m.visitCode();m.visitLdcInsn("SHA-256");m.visitMethodInsn(Opcodes.INVOKESTATIC,"java/security/MessageDigest","getInstance","(Ljava/lang/String;)Ljava/security/MessageDigest;",false);
            m.visitInsn(Opcodes.DUP);
            byte[] pfx="umbra.flow.mask.v1".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            m.visitIntInsn(Opcodes.BIPUSH,pfx.length);m.visitIntInsn(Opcodes.NEWARRAY,Opcodes.T_BYTE);
            for(int i=0;i<pfx.length;i++){int mask=((i*73+0x5A)&255),delta=((i*29+11)&127),enc=((pfx[i]+delta)&255)^mask;
                m.visitInsn(Opcodes.DUP);m.visitIntInsn(Opcodes.BIPUSH,i);m.visitIntInsn(Opcodes.SIPUSH,enc);m.visitIntInsn(Opcodes.SIPUSH,mask);m.visitInsn(Opcodes.IXOR);
                m.visitIntInsn(Opcodes.SIPUSH,255);m.visitInsn(Opcodes.IAND);m.visitIntInsn(Opcodes.BIPUSH,delta);m.visitInsn(Opcodes.ISUB);m.visitInsn(Opcodes.I2B);m.visitInsn(Opcodes.BASTORE);}
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"java/security/MessageDigest","update","([B)V",false);
            m.visitIntInsn(Opcodes.BIPUSH,8);m.visitIntInsn(Opcodes.NEWARRAY,Opcodes.T_BYTE);
            for(int i=0;i<8;i++){int raw=(int)((3303L>>>(8*i))&255L),mask=((i*41+0xA7)&255);m.visitInsn(Opcodes.DUP);m.visitIntInsn(Opcodes.BIPUSH,i);m.visitIntInsn(Opcodes.SIPUSH,raw^mask);m.visitIntInsn(Opcodes.SIPUSH,mask);m.visitInsn(Opcodes.IXOR);m.visitInsn(Opcodes.I2B);m.visitInsn(Opcodes.BASTORE);}
            m.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"java/security/MessageDigest","digest","([B)[B",false);m.visitMethodInsn(Opcodes.INVOKESTATIC,crypto,"nativeKeyRoot","([B)[B",false);m.visitInsn(Opcodes.ARETURN);m.visitMaxs(8,0);m.visitEnd();
        }

        for(var n:nodes.values())for(var m:n.methods)for(var i:m.instructions)if(i instanceof FieldInsnNode f&&f.name.startsWith("z$x")) {
            var host=nodes.get(f.owner+".class");if(host!=null){host.access=(host.access&~(Opcodes.ACC_PRIVATE|Opcodes.ACC_PROTECTED))|Opcodes.ACC_PUBLIC;for(var field:host.fields)if(field.name.equals(f.name))field.access=(field.access&~(Opcodes.ACC_PRIVATE|Opcodes.ACC_PROTECTED))|Opcodes.ACC_PUBLIC;}
        }

        Map<String, String> memberMap = args.length > 4 ? loadUmbraMemberMap(Path.of(args[4])) : Map.of();
        org.objectweb.asm.commons.SimpleRemapper memberRemapper = memberMap.isEmpty()
                ? null : new org.objectweb.asm.commons.SimpleRemapper(memberMap);

        var newRuntime = new TreeMap<String, byte[]>();
        for (var e : runtime.entrySet()) {
            String name = e.getKey();
            if (isSelectedForUmbra(name)) continue;
            if (name.endsWith(".class") && !name.startsWith("transcen/reinforced/asm/")) {
                String internal = name.substring(0, name.length() - 6);
                String mappedName = r2Remapper.mapType(internal) + ".class";
                byte[] remapped = remapAndStripDebug(e.getValue(), r2Remapper, true);
                if (memberRemapper != null) {
                    remapped = remapAndStripDebug(remapped, memberRemapper, true);
                }
                newRuntime.put(mappedName, remapped);
            } else {
                newRuntime.put(name, e.getValue());
            }
        }
        int changed=0;
        for(var e:nodes.entrySet()) {
            var writer=new ClassWriter(0);e.getValue().accept(writer);byte[] image=writer.toByteArray();
            newRuntime.put(e.getValue().name+".class",image);
            changed++;
        }
        if(changed==0)throw new IllegalStateException("No runtime transformation");
        verifyRuntimeLinks(newRuntime);

        var symbols=new TreeSet<String>();String catalog=PREFIX+"OwnTargetSymbolsData.class";
        var previous=new ClassNode();new ClassReader(runtime.get(catalog)).accept(previous,0);
        for(var m:previous.methods)for(var i:m.instructions)if(i instanceof LdcInsnNode l&&l.cst instanceof String s)symbols.addAll(Arrays.asList(s.split("\n")));
        for(var e:newRuntime.entrySet())if(e.getKey().endsWith(".class")&&!e.getKey().startsWith("transcen/reinforced/asm/")) {
            var n=new ClassNode();new ClassReader(e.getValue()).accept(n,ClassReader.SKIP_CODE|ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);
            symbols.add(n.name+"\t");for(var m:n.methods)symbols.add(n.name+"\t"+m.name);for(var f:n.fields)symbols.add(n.name+"\t"+f.name);
        }
        var compressed=new java.io.ByteArrayOutputStream();try(var z=new java.util.zip.DeflaterOutputStream(compressed)){z.write((String.join("\n",symbols)+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));}
        String encoded=Base64.getEncoder().encodeToString(compressed.toByteArray());
        var cw=new ClassWriter(ClassWriter.COMPUTE_MAXS);cw.visit(Opcodes.V1_8,Opcodes.ACC_FINAL|Opcodes.ACC_SUPER,PREFIX+"OwnTargetSymbolsData",null,"java/lang/Object",null);
        var mv=cw.visitMethod(Opcodes.ACC_STATIC,"chunks","()[Ljava/lang/String;",null,null);mv.visitCode();
        mv.visitInsn(Opcodes.ICONST_1);mv.visitTypeInsn(Opcodes.ANEWARRAY,"java/lang/String");mv.visitInsn(Opcodes.DUP);mv.visitInsn(Opcodes.ICONST_0);
        mv.visitTypeInsn(Opcodes.NEW,"java/lang/String");mv.visitInsn(Opcodes.DUP);mv.visitTypeInsn(Opcodes.NEW,"java/util/zip/InflaterInputStream");mv.visitInsn(Opcodes.DUP);
        mv.visitTypeInsn(Opcodes.NEW,"java/io/ByteArrayInputStream");mv.visitInsn(Opcodes.DUP);mv.visitMethodInsn(Opcodes.INVOKESTATIC,"java/util/Base64","getDecoder","()Ljava/util/Base64$Decoder;",false);
        mv.visitTypeInsn(Opcodes.NEW,"java/lang/StringBuilder");mv.visitInsn(Opcodes.DUP);mv.visitMethodInsn(Opcodes.INVOKESPECIAL,"java/lang/StringBuilder","<init>","()V",false);
        for(int offset=0;offset<encoded.length();offset+=50000){mv.visitLdcInsn(encoded.substring(offset,Math.min(offset+50000,encoded.length())));mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"java/lang/StringBuilder","append","(Ljava/lang/String;)Ljava/lang/StringBuilder;",false);}
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"java/lang/StringBuilder","toString","()Ljava/lang/String;",false);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"java/util/Base64$Decoder","decode","(Ljava/lang/String;)[B",false);mv.visitMethodInsn(Opcodes.INVOKESPECIAL,"java/io/ByteArrayInputStream","<init>","([B)V",false);
        mv.visitMethodInsn(Opcodes.INVOKESPECIAL,"java/util/zip/InflaterInputStream","<init>","(Ljava/io/InputStream;)V",false);mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL,"java/io/InputStream","readAllBytes","()[B",false);
        mv.visitFieldInsn(Opcodes.GETSTATIC,"java/nio/charset/StandardCharsets","UTF_8","Ljava/nio/charset/Charset;");mv.visitMethodInsn(Opcodes.INVOKESPECIAL,"java/lang/String","<init>","([BLjava/nio/charset/Charset;)V",false);
        mv.visitInsn(Opcodes.AASTORE);mv.visitInsn(Opcodes.ARETURN);mv.visitMaxs(0,0);mv.visitEnd();cw.visitEnd();newRuntime.put(catalog,cw.toByteArray());
        outer.put(RUNTIME,TranscenPackage.zip(newRuntime));
        Files.write(Path.of(args[3]),TranscenPackage.zip(outer),StandardOpenOption.CREATE_NEW);
        System.out.println("Strong runtime classes obfuscated="+changed+"; r2 classes renamed="+r2ClassMap.size()+"; all debug info stripped; encrypted body preserved byte-for-byte");
    }
}
