package transcen.reinforced.reinforce2;

import transcen.reinforced.ReinforcedLayer;
import java.util.concurrent.atomic.AtomicInteger;

public final class TransformLookupGate {
    private static final Callers CALLERS=new Callers();
    private static final AtomicInteger REPORTED=new AtomicInteger();
    private static final class Callers extends SecurityManager {
        Class<?>[] frames(){return getClassContext();}
    }
    private TransformLookupGate(){}
    public static void warm(){CALLERS.frames();ReinforcedLayer.reinforce2Loaded("java.lang.Object",TransformLookupGate.class.getClassLoader());}
    private static boolean inTransformer(){
        for(Class<?> type:CALLERS.frames())
            if(type.getClassLoader()==null&&type.getName().equals("sun.instrument.TransformerManager"))return true;
        return false;
    }
    public static Class<?> forName(String name,boolean initialize,ClassLoader loader)throws ClassNotFoundException {
        if(loader==null||!inTransformer())return Class.forName(name,initialize,loader);
        Class<?> found=ReinforcedLayer.reinforce2Loaded(name,loader);
        if(found!=null&&!initialize)return found;
        if(REPORTED.getAndIncrement()<20)
            System.err.println("[reinforce2] Prevented recursive transformer class lookup: "+name);
        throw new ClassNotFoundException("Recursive class definition during transformation: "+name);
    }
}
