package transcen.reinforced;

import java.io.*;
import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.RecordComponentNode;

public final class TranscenRecords {
    private static final Map<ClassLoader,Map<String,List<RecordComponentNode>>> TRANSCEN_IMAGES=new WeakHashMap<ClassLoader,Map<String,List<RecordComponentNode>>>();
    private TranscenRecords(){}
    private static synchronized List<RecordComponentNode> transcenSaved(ClassLoader loader,String name,List<RecordComponentNode> image){
        Map<String,List<RecordComponentNode>> images=TRANSCEN_IMAGES.get(loader);if(images==null){images=new HashMap<String,List<RecordComponentNode>>();TRANSCEN_IMAGES.put(loader,images);}
        List<RecordComponentNode> saved=images.get(name);if(saved==null&&image!=null){images.put(name,image);return image;}return saved;
    }
    public static byte[] transcenNormalize(ClassLoader loader,byte[] incoming){
        ClassReader reader=new ClassReader(incoming);if(!reader.getSuperName().equals("java/lang/Record"))return incoming;
        String name=reader.getClassName();TranscenSlice slice=transcenSlice(incoming,reader);List<RecordComponentNode> saved=transcenSaved(loader,name,null),current=null;
        try{if(slice.start>=0){transcenValidate(incoming,reader,slice);current=transcenRead(reader);}}
        catch(IndexOutOfBoundsException|IllegalArgumentException malformed){current=null;}
        if(current!=null&&(saved==null||transcenSame(saved,current))){transcenSaved(loader,name,current);return incoming;}
        if(saved==null){
            try{InputStream stream=loader==null?ClassLoader.getSystemResourceAsStream(name+".class"):loader.getResourceAsStream(name+".class");if(stream!=null){byte[] original;try{ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] buffer=new byte[8192];int n;while((n=stream.read(buffer))!=-1)out.write(buffer,0,n);original=out.toByteArray();}finally{stream.close();}ClassReader source=new ClassReader(original);TranscenSlice sourceSlice=transcenSlice(original,source);if(sourceSlice.start>=0){transcenValidate(original,source,sourceSlice);saved=transcenRead(source);transcenSaved(loader,name,saved);}}}
            catch(IOException failure){throw new IllegalStateException("Record metadata resource unavailable: "+name,failure);}
        }
        if(saved==null){if(slice.start<0)return incoming;throw new IllegalStateException("Malformed Record has no verified metadata image: "+name);}
        for(RecordComponentNode component:saved)if(component.attrs!=null&&!component.attrs.isEmpty())throw new IllegalStateException("Opaque Record component attributes cannot be relocated: "+name);
        ClassWriter pool=new ClassWriter(reader,0);pool.visit(reader.readUnsignedShort(6),reader.getAccess()|Opcodes.ACC_RECORD,name,null,reader.getSuperName(),null);
        for(RecordComponentNode component:saved)component.accept(pool);pool.visitEnd();byte[] skeleton=pool.toByteArray();ClassReader newPool=new ClassReader(skeleton);TranscenSlice record=transcenSlice(skeleton,newPool);
        if(record.start<0)throw new IllegalStateException("Record metadata emitter omitted Record attribute");
        ByteArrayOutputStream output=new ByteArrayOutputStream(incoming.length+skeleton.length);
        output.write(skeleton,0,newPool.header);byte[] body=Arrays.copyOfRange(incoming,reader.header,incoming.length);
        if(slice.start<0){int offset=slice.count-reader.header;int count=transcenU2(body,offset)+1;body[offset]=(byte)(count>>>8);body[offset+1]=(byte)count;output.write(body,0,body.length);output.write(skeleton,record.start,record.end-record.start);}
        else{output.write(incoming,reader.header,slice.start-reader.header);output.write(skeleton,record.start,record.end-record.start);output.write(incoming,slice.end,incoming.length-slice.end);}
        byte[] repaired=output.toByteArray();if(!transcenSame(saved,transcenRead(new ClassReader(repaired))))throw new IllegalStateException("Record repair changed component shape: "+name);
        System.err.println("[transcen-main] RECORD_METADATA_REPAIRED class="+name+" incoming methods preserved=true");return repaired;
    }
    private static List<RecordComponentNode> transcenRead(ClassReader reader){final List<RecordComponentNode> components=new ArrayList<RecordComponentNode>();reader.accept(new ClassVisitor(Opcodes.ASM9){public RecordComponentVisitor visitRecordComponent(String name,String desc,String signature){int type=Type.getType(desc).getSort();if(type==Type.VOID||type==Type.METHOD)throw new IllegalArgumentException("Invalid Record descriptor");RecordComponentNode node=new RecordComponentNode(name,desc,signature);components.add(node);return node;}},ClassReader.SKIP_CODE|ClassReader.SKIP_DEBUG|ClassReader.SKIP_FRAMES);return components;}
    private static boolean transcenSame(List<RecordComponentNode> a,List<RecordComponentNode> b){if(a.size()!=b.size())return false;for(int i=0;i<a.size();i++){RecordComponentNode x=a.get(i),y=b.get(i);if(!Objects.equals(x.name,y.name)||!Objects.equals(x.descriptor,y.descriptor)||!Objects.equals(x.signature,y.signature))return false;}return true;}
    private static final class TranscenSlice{final int start,end,count;TranscenSlice(int start,int end,int count){this.start=start;this.end=end;this.count=count;}}
    private static TranscenSlice transcenSlice(byte[] bytes,ClassReader reader){
        int at=reader.header+6;at=transcenAdvance(bytes,at,2+2*transcenU2(bytes,at));at=transcenMembers(bytes,at);at=transcenMembers(bytes,at);int countAt=at,count=transcenU2(bytes,at);at+=2;char[] chars=new char[reader.getMaxStringLength()];TranscenSlice found=new TranscenSlice(-1,-1,countAt);
        for(int i=0;i<count;i++){transcenAdvance(bytes,at,6);String name=reader.readUTF8(at,chars);int end=transcenAdvance(bytes,at+6,transcenLength(bytes,at+2));if(name.equals("Record")){if(found.start>=0)throw new IllegalArgumentException("Duplicate Record attribute");found=new TranscenSlice(at,end,countAt);}at=end;}
        if(at!=bytes.length)throw new IllegalArgumentException("Trailing class attributes");return found;
    }
    private static int transcenMembers(byte[] bytes,int at){int count=transcenU2(bytes,at);at+=2;for(int i=0;i<count;i++){transcenAdvance(bytes,at,8);int attrs=transcenU2(bytes,at+6);at+=8;for(int j=0;j<attrs;j++){transcenAdvance(bytes,at,6);at=transcenAdvance(bytes,at+6,transcenLength(bytes,at+2));}}return at;}
    private static void transcenValidate(byte[] bytes,ClassReader reader,TranscenSlice record){int at=record.start+6,count=transcenU2(bytes,at);at+=2;char[] chars=new char[reader.getMaxStringLength()];for(int i=0;i<count;i++){if(at+6>record.end)throw new IllegalArgumentException("Truncated component");if(reader.readUTF8(at,chars)==null||reader.readUTF8(at+2,chars)==null)throw new IllegalArgumentException("Bad component index");int attrs=transcenU2(bytes,at+4);at+=6;for(int j=0;j<attrs;j++){if(at+6>record.end||reader.readUTF8(at,chars)==null)throw new IllegalArgumentException("Bad component attribute");at=transcenAdvance(bytes,at+6,transcenLength(bytes,at+2));if(at>record.end)throw new IllegalArgumentException("Component exceeds Record");}}if(at!=record.end)throw new IllegalArgumentException("Trailing Record component data");}
    private static int transcenU2(byte[] bytes,int at){transcenAdvance(bytes,at,2);return (bytes[at]&255)<<8|bytes[at+1]&255;}
    private static int transcenLength(byte[] bytes,int at){transcenAdvance(bytes,at,4);long value=((long)(bytes[at]&255)<<24)|((long)(bytes[at+1]&255)<<16)|((long)(bytes[at+2]&255)<<8)|(bytes[at+3]&255);if(value>Integer.MAX_VALUE)throw new IllegalArgumentException("Oversized attribute");return (int)value;}
    private static int transcenAdvance(byte[] bytes,int at,int count){if(at<0||count<0||(long)at+count>bytes.length)throw new IllegalArgumentException("Attribute outside class image");return at+count;}
}
