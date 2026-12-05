package transcen.reinforced.reinforce2;

public final class RuntimeConfiguration {
    private static final int FLAGS=transcen.reinforced.ReinforcedLayer.nativeReleaseFlags();
    private RuntimeConfiguration(){}
    public static boolean weakDLL(){return (FLAGS&1)!=0;}
    public static boolean noUnsafe(){return (FLAGS&2)!=0;}
    public static boolean limitedUnsafe(){return (FLAGS&2)==0&&(FLAGS&4)!=0;}
    public static boolean allowThreads(){return (FLAGS&8)!=0;}
    public static boolean autoDllWhitelist(){return (FLAGS&16)!=0;}
    public static boolean forceRegistry(){return (FLAGS&32)!=0;}
}
