package com.example.transcenmod.item;

import java.util.concurrent.locks.LockSupport;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.TextColor;

public final class EndOfSrParasitesName {
    public static final String GLITCH_MARKER = "\u200B\u200D";
    public static final String GARBLED_CHARS =
            "\u2588\u2593\u2592\u2591#@%&?!$*+=~^<>[]/\\|0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ";
    public static final String TIBETAN_CURSE =
            "\u0F04\u0F05\u0F06\u0F08\u0F11\u0F12\u0F13\u0F14\u0F15\u0F16\u0F17\u0F1A\u0F1B\u0F1C"
                    + "\u0F40\u0F41\u0F42\u0F44\u0F45\u0F46\u0F47\u0F49\u0F4F\u0F50\u0F51\u0F53\u0F54\u0F55"
                    + "\u0F56\u0F58\u0F59\u0F5A\u0F5B\u0F5D\u0F5E\u0F5F\u0F60\u0F61\u0F62\u0F63\u0F64\u0F66\u0F67\u0F68";

    public static final String CN_TITLE = " \u5bc4 \u7fa4 \u7ec8 \u7109 ";
    public static final int[] CN_CHAR_INDICES = {1, 3, 5, 7};
    public static final String EN_TITLE = "END OF SRP";
    public static final int[] EN_LETTER_INDICES = {0, 1, 2, 4, 5, 7, 8, 9};

    public static final int COLOR_RED = 0xFFE61818;
    public static final int COLOR_YELLOW = 0xFFE2E260;

    public static final double GARBLE_HZ = 26.0D;

    private static final long GLOBAL_START_NANOS = System.nanoTime();
    private static final long WORKER_SLEEP_NANOS = 8_000_000L;

    private static volatile boolean workerStarted;
    private static volatile Frame liveNameFrame;
    private static volatile double liveNameSeconds;
    private static volatile Component liveNameComponent;

    private static volatile long tooltipHoverStartNanos;
    private static volatile Frame liveTooltipFrame;
    private static volatile double liveTooltipSeconds;

    static {
        double initT = 0.0D;
        Frame initFrame = computeFrame(initT, false);
        liveNameFrame = initFrame;
        liveNameSeconds = initT;
        liveNameComponent = buildComponentFromFrame(initFrame);
        liveTooltipFrame = computeFrame(0.0D, true);
        liveTooltipSeconds = 0.0D;
        ensureWorkerStarted();
    }

    private EndOfSrParasitesName() {
    }

    public static final class Frame {
        public final char[] chars;
        public final int[] colors;
        public final boolean[] isGarbled;
        public final boolean[] isChineseCursed;
        public final float shakeAmp;
        public final boolean globalGlitchBurst;
        public final long jitterStep;

        public Frame(char[] chars, int[] colors, boolean[] isGarbled, boolean[] isChineseCursed,
                float shakeAmp, boolean globalGlitchBurst, long jitterStep) {
            this.chars = chars;
            this.colors = colors;
            this.isGarbled = isGarbled;
            this.isChineseCursed = isChineseCursed;
            this.shakeAmp = shakeAmp;
            this.globalGlitchBurst = globalGlitchBurst;
            this.jitterStep = jitterStep;
        }
    }

    public static void ensureWorkerStarted() {
        if (workerStarted) {
            return;
        }
        synchronized (EndOfSrParasitesName.class) {
            if (workerStarted) {
                return;
            }
            workerStarted = true;
            Thread worker = new Thread(EndOfSrParasitesName::workerLoop, "SrParasites-GarbleThread");
            worker.setDaemon(true);
            worker.setPriority(Math.min(Thread.MAX_PRIORITY, Thread.NORM_PRIORITY + 2));
            worker.start();
        }
    }

    private static void workerLoop() {
        long lastNameStep = Long.MIN_VALUE;
        long lastTooltipStep = Long.MIN_VALUE;
        long lastHoverStart = 0L;
        while (true) {
            try {
                long now = System.nanoTime();
                double globalT = (now - GLOBAL_START_NANOS) * 1.0e-9D;
                liveNameSeconds = globalT;
                long nameStep = (long) (globalT * GARBLE_HZ);
                if (nameStep != lastNameStep) {
                    lastNameStep = nameStep;
                    Frame frame = computeFrame(globalT, false);
                    liveNameFrame = frame;
                    liveNameComponent = buildComponentFromFrame(frame);
                }

                long hoverStart = tooltipHoverStartNanos;
                if (hoverStart != 0L) {
                    double tipT = Math.max(0.0D, (now - hoverStart) * 1.0e-9D);
                    liveTooltipSeconds = tipT;
                    long tipStep = (long) (tipT * GARBLE_HZ);
                    if (hoverStart != lastHoverStart || tipStep != lastTooltipStep) {
                        lastHoverStart = hoverStart;
                        lastTooltipStep = tipStep;
                        liveTooltipFrame = computeFrame(tipT, true);
                    }
                } else {
                    lastHoverStart = 0L;
                    lastTooltipStep = Long.MIN_VALUE;
                }
            } catch (Throwable ignored) {
            }
            LockSupport.parkNanos(WORKER_SLEEP_NANOS);
        }
    }

    public static void setTooltipHoverStartNanos(long startNanos) {
        ensureWorkerStarted();
        if (tooltipHoverStartNanos != startNanos) {
            tooltipHoverStartNanos = startNanos;
            if (startNanos != 0L) {
                double tipT = Math.max(0.0D, (System.nanoTime() - startNanos) * 1.0e-9D);
                liveTooltipSeconds = tipT;
                liveTooltipFrame = computeFrame(tipT, true);
            }
        }
    }

    public static double globalSeconds() {
        ensureWorkerStarted();
        return liveNameSeconds;
    }

    public static Frame getLiveNameFrame() {
        ensureWorkerStarted();
        Frame f = liveNameFrame;
        return f != null ? f : computeFrame((System.nanoTime() - GLOBAL_START_NANOS) * 1.0e-9D, false);
    }

    public static double getLiveTooltipSeconds() {
        ensureWorkerStarted();
        long start = tooltipHoverStartNanos;
        if (start == 0L) {
            return 0.0D;
        }
        return Math.max(liveTooltipSeconds, (System.nanoTime() - start) * 1.0e-9D);
    }

    public static Frame getLiveTooltipFrame() {
        ensureWorkerStarted();
        Frame f = liveTooltipFrame;
        return f != null ? f : computeFrame(getLiveTooltipSeconds(), true);
    }

    public static long mixHash(long seed) {
        long h = seed * 6364136223846793005L + 0x9E3779B97F4A7C15L;
        h ^= (h >>> 33);
        h *= 0xff51afd7ed558ccdL;
        h ^= (h >>> 33);
        return h;
    }

    public static float hashFloat(long seed) {
        return (mixHash(seed) & 0xFFFFFFL) / (float) 0x1000000L;
    }

    public static char garbledChar(long tickSeed, int slot) {
        long h = mixHash(tickSeed * 131L + slot * 997L + 17L);
        return GARBLED_CHARS.charAt((int) (Math.abs(h) % GARBLED_CHARS.length()));
    }

    public static char tibetanChar(long seed) {
        long h = mixHash(seed);
        return TIBETAN_CURSE.charAt((int) (Math.abs(h) % TIBETAN_CURSE.length()));
    }

    public static boolean isRandomHoldGlitchFlash(double t) {
        double slotLen = 1.45D;
        long win = (long) Math.floor(t / slotLen);
        double local = t - win * slotLen;
        double start = 0.25D + hashFloat(win * 37L + 11L) * 0.85D;
        double dur = 0.20D + hashFloat(win * 53L + 29L) * 0.10D;
        return local >= start && local <= start + dur;
    }

    public static Frame computeFrame(double t, boolean includeIntro) {
        long jitterStep = (long) (t * GARBLE_HZ);

        if (includeIntro) {
            if (t < 8.00D) {
                int len = 9;
                char[] chars = new char[len];
                int[] colors = new int[len];
                boolean[] isGarbled = new boolean[len];
                boolean[] isChineseCursed = new boolean[len];
                for (int i = 0; i < len; i++) {
                    chars[i] = garbledChar(jitterStep, i);
                    colors[i] = COLOR_RED;
                    isGarbled[i] = true;
                }
                return new Frame(chars, colors, isGarbled, isChineseCursed, 2.4F, true, jitterStep);
            }
            if (t < 8.90D) {
                return morphToCn((t - 8.00D) / 0.90D, jitterStep, 3);
            }
            if (t < 10.90D) {
                return holdCn(t, jitterStep);
            }
            return computeCycleFrame(t - 10.90D, t, jitterStep);
        }

        return computeCycleFrame(t, t, jitterStep);
    }

    private static Frame computeCycleFrame(double rel, double absT, long jitterStep) {
        double cyc = ((rel % 13.30D) + 13.30D) % 13.30D;
        if (cyc < 0.45D) {
            int vanished = Math.min(4, (int) Math.floor((cyc / 0.45D) * 4.0D) + 1);
            char[] chars = CN_TITLE.toCharArray();
            int[] colors = new int[chars.length];
            boolean[] isGarbled = new boolean[chars.length];
            boolean[] isChineseCursed = new boolean[chars.length];
            for (int i = 0; i < chars.length; i++) colors[i] = COLOR_YELLOW;
            for (int k = 0; k < 4; k++) {
                int pos = CN_CHAR_INDICES[k];
                if (k < vanished) {
                    chars[pos] = garbledChar(jitterStep, pos + 10);
                    colors[pos] = COLOR_RED;
                    isGarbled[pos] = true;
                } else {
                    isChineseCursed[pos] = true;
                }
            }
            return new Frame(chars, colors, isGarbled, isChineseCursed, 2.0F, true, jitterStep);
        }
        if (cyc < 1.95D) {
            double p = (cyc - 0.45D) / 1.50D;
            double letterProg = p * EN_LETTER_INDICES.length;
            int activeIdx = Math.min(EN_LETTER_INDICES.length - 1, (int) Math.floor(letterProg));
            double sub = letterProg - Math.floor(letterProg);
            char[] chars = new char[EN_TITLE.length()];
            int[] colors = new int[EN_TITLE.length()];
            boolean[] isGarbled = new boolean[EN_TITLE.length()];
            boolean[] isChineseCursed = new boolean[EN_TITLE.length()];
            for (int i = 0; i < EN_TITLE.length(); i++) {
                if (EN_TITLE.charAt(i) == ' ') {
                    chars[i] = ' ';
                    colors[i] = COLOR_YELLOW;
                } else {
                    chars[i] = garbledChar(jitterStep, i + 20);
                    colors[i] = COLOR_RED;
                    isGarbled[i] = true;
                }
            }
            for (int k = 0; k < EN_LETTER_INDICES.length; k++) {
                int pos = EN_LETTER_INDICES[k];
                char upper = EN_TITLE.charAt(pos);
                if (k < activeIdx) {
                    chars[pos] = upper;
                    colors[pos] = COLOR_YELLOW;
                    isGarbled[pos] = false;
                } else if (k == activeIdx) {
                    chars[pos] = (sub < 0.5D) ? Character.toLowerCase(upper) : upper;
                    colors[pos] = COLOR_YELLOW;
                    isGarbled[pos] = false;
                }
            }
            return new Frame(chars, colors, isGarbled, isChineseCursed, 1.6F, false, jitterStep);
        }
        if (cyc < 6.95D) {
            boolean flash = isRandomHoldGlitchFlash(absT);
            char[] chars = EN_TITLE.toCharArray();
            int[] colors = new int[chars.length];
            boolean[] isGarbled = new boolean[chars.length];
            boolean[] isChineseCursed = new boolean[chars.length];
            for (int i = 0; i < chars.length; i++) {
                colors[i] = COLOR_YELLOW;
                if (flash && chars[i] != ' ' && hashFloat(jitterStep * 17L + i * 11L) > 0.22F) {
                    chars[i] = garbledChar(jitterStep, i + 70);
                    colors[i] = COLOR_RED;
                    isGarbled[i] = true;
                }
            }
            return new Frame(chars, colors, isGarbled, isChineseCursed, flash ? 2.8F : 0.65F, flash, jitterStep);
        }
        if (cyc < 7.40D) {
            int vanished = Math.min(EN_LETTER_INDICES.length,
                    (int) Math.floor(((cyc - 6.95D) / 0.45D) * EN_LETTER_INDICES.length) + 1);
            char[] chars = EN_TITLE.toCharArray();
            int[] colors = new int[chars.length];
            boolean[] isGarbled = new boolean[chars.length];
            boolean[] isChineseCursed = new boolean[chars.length];
            for (int i = 0; i < chars.length; i++) colors[i] = COLOR_YELLOW;
            for (int k = 0; k < vanished; k++) {
                int pos = EN_LETTER_INDICES[k];
                chars[pos] = garbledChar(jitterStep, pos + 30);
                colors[pos] = COLOR_RED;
                isGarbled[pos] = true;
            }
            return new Frame(chars, colors, isGarbled, isChineseCursed, 2.0F, true, jitterStep);
        }
        if (cyc < 8.30D) {
            return morphToCn((cyc - 7.40D) / 0.90D, jitterStep, 40);
        }
        return holdCn(absT, jitterStep);
    }

    private static Frame morphToCn(double u, long jitterStep, int salt) {
        int revealed = Math.min(4, (int) Math.floor(u * 4.0D) + 1);
        char[] chars = CN_TITLE.toCharArray();
        int[] colors = new int[chars.length];
        boolean[] isGarbled = new boolean[chars.length];
        boolean[] isChineseCursed = new boolean[chars.length];
        for (int i = 0; i < chars.length; i++) colors[i] = COLOR_YELLOW;
        for (int k = 0; k < 4; k++) {
            int pos = CN_CHAR_INDICES[k];
            if (k < revealed) {
                colors[pos] = COLOR_YELLOW;
                isChineseCursed[pos] = true;
            } else {
                chars[pos] = garbledChar(jitterStep, pos + salt);
                colors[pos] = COLOR_RED;
                isGarbled[pos] = true;
            }
        }
        return new Frame(chars, colors, isGarbled, isChineseCursed, 1.6F, false, jitterStep);
    }

    private static Frame holdCn(double absT, long jitterStep) {
        boolean flash = isRandomHoldGlitchFlash(absT);
        char[] chars = CN_TITLE.toCharArray();
        int[] colors = new int[chars.length];
        boolean[] isGarbled = new boolean[chars.length];
        boolean[] isChineseCursed = new boolean[chars.length];
        for (int i = 0; i < chars.length; i++) colors[i] = COLOR_YELLOW;
        for (int k = 0; k < 4; k++) {
            int pos = CN_CHAR_INDICES[k];
            if (flash && hashFloat(jitterStep * 19L + k * 13L) > 0.25F) {
                chars[pos] = garbledChar(jitterStep, pos + 90);
                colors[pos] = COLOR_RED;
                isGarbled[pos] = true;
            } else {
                isChineseCursed[pos] = true;
            }
        }
        return new Frame(chars, colors, isGarbled, isChineseCursed, flash ? 2.8F : 0.7F, flash, jitterStep);
    }

    private static Component buildComponentFromFrame(Frame frame) {
        MutableComponent root = Component.m_237113_(GLITCH_MARKER);
        for (int i = 0; i < frame.chars.length; i++) {
            int rgb = frame.colors[i] & 0x00FFFFFF;
            Style style = Style.f_131099_.m_131148_(TextColor.m_131266_(rgb));
            if (frame.isGarbled[i]) {
                style = style.m_131136_(Boolean.TRUE);
            }
            root.m_7220_(Component.m_237113_(String.valueOf(frame.chars[i])).m_130948_(style));
        }
        return root;
    }

    public static Component buildDynamicNameComponent() {
        ensureWorkerStarted();
        Component cached = liveNameComponent;
        return cached != null ? cached : buildComponentFromFrame(getLiveNameFrame());
    }
}
