package transcen.reinforced.reinforce2;

import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import transcen.reinforced.ReinforcedLayer;
import transcen.reinforced.TranscenOrigins;

public final class NativeGate {
    private static final Set<Path> REJECTED = ConcurrentHashMap.newKeySet();
    private static final Set<Class<?>> BOUND = ConcurrentHashMap.newKeySet();

    private NativeGate() {}
    public static void warm() {}

    public static void beforeLoad() {
        ReinforcedLayer.reinforce2ResetDeniedLoad();
    }

    public static boolean rejected(Class<?> owner, UnsatisfiedLinkError failure) {
        if (!ReinforcedLayer.reinforce2ConsumeDeniedLoad() || !TranscenOrigins.transcenForeign(owner))
            return false;
        Path archive = TranscenOrigins.transcenSourceArchive(owner);
        if (archive == null) return false;
        if (REJECTED.add(archive)) {
            System.err.println("[reinforce2] Native capability disabled for rejected archive: " + archive);
        }
        for (Class<?> type : ReinforcedLayer.reinforce2Classes()) {
            if (archive.equals(TranscenOrigins.transcenSourceArchive(type))) prepared(type);
        }
        return true;
    }

    public static void prepared(Class<?> type) {
        if (REJECTED.isEmpty() || !TranscenOrigins.transcenForeign(type)) return;
        Path archive = TranscenOrigins.transcenSourceArchive(type);
        if (archive == null || !REJECTED.contains(archive) || !BOUND.add(type)) return;
        int count = ReinforcedLayer.reinforce2DisableNative(type);
        if (count == -2) {
            BOUND.remove(type);
            return;
        }
        if (count < 0) {
            BOUND.remove(type);
            throw new IllegalStateException("Could not disable rejected native bindings: " + type.getName());
        }
        if (count != 0) System.err.println("[reinforce2] Native declarations disabled: "
                + type.getName() + " count=" + count);
    }
}
