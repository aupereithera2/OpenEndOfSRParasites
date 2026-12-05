package transcen.reinforced;

import java.util.*;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import org.objectweb.asm.tree.analysis.*;

final class TranscenRewriteAnalysis {
    private TranscenRewriteAnalysis() {}

    static final class State {
        private final Frame<BasicValue> frame;
        private final Uninitialized receiver;
        State(Frame<BasicValue> frame,Uninitialized receiver){this.frame=frame;this.receiver=receiver;}
        boolean reachable(){return frame!=null;}
        boolean uninitializedThis(){

            return frame!=null&&receiver!=null&&frame.getLocals()>0&&same(frame.getLocal(0),receiver);
        }
        boolean uninitializedStackValue(int valuesFromTop){
            if(frame==null)return false;
            int index=frame.getStackSize()-1-valuesFromTop;
            return index>=0&&frame.getStack(index) instanceof Uninitialized;
        }
    }

    static String inputDigest(byte[] input){
        try {
            byte[] digest=java.security.MessageDigest.getInstance("SHA-256").digest(input);
            StringBuilder text=new StringBuilder(64);
            for(byte value:digest)text.append(Character.forDigit((value>>>4)&15,16)).append(Character.forDigit(value&15,16));
            return text.toString();
        }catch(java.security.NoSuchAlgorithmException missing){throw new IllegalStateException("SHA-256 unavailable for rewrite input evidence",missing);}
    }
    static IllegalStateException failure(String owner,MethodNode method,AbstractInsnNode instruction,String phase,String digest,Throwable cause){
        int index=instruction==null?-1:method.instructions.indexOf(instruction);
        int opcode=instruction==null?-1:instruction.getOpcode();
        return failure(owner,method,index,opcode,phase,digest,cause);
    }
    static IllegalStateException failure(String owner,MethodNode method,int index,int opcode,String phase,String digest,Throwable cause){
        return new IllegalStateException("Rewrite failure: owner="+owner+" method="+method.name+method.desc
                +" instructionIndex="+index+" opcode="+opcode+" phase="+phase
                +" inputSha256="+digest+" instructionCount="+method.instructions.size(),cause);
    }

    static Map<AbstractInsnNode,State> analyze(String owner,MethodNode method,String digest){
        final TrackingInterpreter interpreter=new TrackingInterpreter(owner,method.name.equals("<init>"));
        Analyzer<BasicValue> analyzer=new Analyzer<BasicValue>(interpreter){
            @Override protected Frame<BasicValue> newFrame(int locals,int stack){return new TrackingFrame(locals,stack);}
            @Override protected Frame<BasicValue> newFrame(Frame<? extends BasicValue> original){return new TrackingFrame(original);}
        };
        try {
            Frame<BasicValue>[] frames=analyzer.analyzeAndComputeMaxs(owner,method);
            AbstractInsnNode[] instructions=method.instructions.toArray();
            Map<AbstractInsnNode,State> result=new IdentityHashMap<AbstractInsnNode,State>();
            for(int i=0;i<instructions.length;i++)result.put(instructions[i],new State(frames[i],interpreter.receiver));
            return result;
        }catch(AnalyzerException invalid){
            throw failure(owner,method,invalid.node,"post-prerewrite-complete-cfg",digest,invalid);
        }catch(RuntimeException invalid){
            throw failure(owner,method,null,"post-prerewrite-complete-cfg",digest,invalid);
        }
    }

    private static final class Uninitialized extends BasicValue {
        final Object allocation;
        Uninitialized(Type type,Object allocation){super(type);this.allocation=allocation;}
        @Override public boolean equals(Object other){return other instanceof Uninitialized&&allocation==((Uninitialized)other).allocation;}
        @Override public int hashCode(){return System.identityHashCode(allocation);}
    }
    private static boolean same(BasicValue value,Uninitialized token){return value instanceof Uninitialized&&((Uninitialized)value).allocation==token.allocation;}
    private static final class TrackingInterpreter extends BasicInterpreter {
        final Uninitialized receiver;
        final Map<AbstractInsnNode,Uninitialized> allocations=new IdentityHashMap<AbstractInsnNode,Uninitialized>();
        TrackingInterpreter(String owner,boolean constructor){super(Opcodes.ASM9);receiver=constructor?new Uninitialized(Type.getObjectType(owner),new Object()):null;}
        @Override public BasicValue newParameterValue(boolean instance,int local,Type type){
            if(instance&&local==0&&receiver!=null)return receiver;
            return super.newParameterValue(instance,local,type);
        }
        @Override public BasicValue newOperation(AbstractInsnNode instruction)throws AnalyzerException {
            if(instruction.getOpcode()==Opcodes.NEW){
                Uninitialized value=allocations.get(instruction);
                if(value==null){value=new Uninitialized(Type.getObjectType(((TypeInsnNode)instruction).desc),instruction);allocations.put(instruction,value);}
                return value;
            }
            return super.newOperation(instruction);
        }
        @Override public BasicValue merge(BasicValue first,BasicValue second){
            if(first instanceof Uninitialized||second instanceof Uninitialized){
                if(first instanceof Uninitialized&&second instanceof Uninitialized&&first.equals(second))return first;
                return BasicValue.UNINITIALIZED_VALUE;
            }
            return super.merge(first,second);
        }
    }
    private static final class TrackingFrame extends Frame<BasicValue> {
        TrackingFrame(int locals,int stack){super(locals,stack);}
        TrackingFrame(Frame<? extends BasicValue> original){super(original);}
        @Override public void execute(AbstractInsnNode instruction,Interpreter<BasicValue> interpreter)throws AnalyzerException {
            Uninitialized initialized=null;
            if(instruction.getOpcode()==Opcodes.INVOKESPECIAL&&instruction instanceof MethodInsnNode){
                MethodInsnNode call=(MethodInsnNode)instruction;
                if(call.name.equals("<init>")){

                    int receiverIndex=getStackSize()-Type.getArgumentTypes(call.desc).length-1;
                    if(receiverIndex>=0&&getStack(receiverIndex) instanceof Uninitialized)initialized=(Uninitialized)getStack(receiverIndex);
                }
            }
            super.execute(instruction,interpreter);
            if(initialized!=null){
                BasicValue value=interpreter.newValue(initialized.getType());
                for(int i=0;i<getLocals();i++)if(same(getLocal(i),initialized))setLocal(i,value);
                for(int i=0;i<getStackSize();i++)if(same(getStack(i),initialized))setStack(i,value);
            }
        }
    }
}
