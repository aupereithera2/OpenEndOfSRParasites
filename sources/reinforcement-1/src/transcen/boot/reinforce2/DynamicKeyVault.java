package transcen.boot.reinforce2;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

public final class DynamicKeyVault {
    private static final String SHARE3_PATH = "/transcen/v3_d0.bin";
    private static final long SEED_A = 0x51A79E3779B97F4AL;
    private static final long SEED_B = 0xD1B54A32D192ED03L;
    private static final long SEED_C = 0xBF58476D1CE4E5B9L;
    private static final long SEED_D = 0x94D049BB133111EBL;

    private static final int MATRIX_0 = 0x243F6A88;
    private static final int MATRIX_1 = 0x85A308D3;
    private static final int MATRIX_2 = 0x13198A2E;
    private static final int MATRIX_3 = 0x03707344;
    private static final int MATRIX_4 = 0xA4093822;
    private static final int MATRIX_5 = 0x299F31D0;
    private static final int MATRIX_6 = 0x082EFA98;
    private static final int MATRIX_7 = 0xEC4E6C89;

    private static final String[] META_BINDINGS = {
            "/META-INF/services/net.minecraftforge.fml.loading.ImmediateWindowProvider",
            "/META-INF/services/cpw.mods.modlauncher.api.ITransformationService",
            "/META-INF/services/net.minecraftforge.forgespi.locating.IModLocator"
    };

    private static final char[] PWD_ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray();

    private DynamicKeyVault() {}

    public static InputStream openStream(Class<?> anchor, String resource) throws IOException {
        return new ByteArrayInputStream(openBytes(anchor, resource));
    }

    public static InputStream openStreamIfPresent(Class<?> anchor, String resource) throws IOException {
        if (anchor == null || resource == null || resource.isEmpty()) return null;
        String norm = resource.charAt(0) == '/' ? resource : "/" + resource;
        byte[] raw = readResourceBytes(anchor, norm);
        if (raw == null) return null;
        return new ByteArrayInputStream(openFromRaw(anchor, norm, raw));
    }

    public static byte[] openBytes(Class<?> anchor, String resource) throws IOException {
        if (anchor == null || resource == null || resource.isEmpty()) {
            throw new IOException("Vault-E0");
        }
        String norm = resource.charAt(0) == '/' ? resource : "/" + resource;
        byte[] raw = readResourceBytes(anchor, norm);
        return openFromRaw(anchor, norm, raw);
    }

    private static void verifyCallerContext() {
        String vaultPkg = DynamicKeyVault.class.getPackageName();
        String vaultPrefix = vaultPkg.isEmpty() ? null : (vaultPkg + ".");
        String violation = StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).walk(frames -> {
            boolean checkedImmediate = false;
            for (java.util.Iterator<StackWalker.StackFrame> it = frames.iterator(); it.hasNext(); ) {
                Class<?> c = it.next().getDeclaringClass();
                if (c == DynamicKeyVault.class) continue;
                String n = c.getName();
                if (n.startsWith("q7.s0.")) continue;
                if (!checkedImmediate) {
                    checkedImmediate = true;
                    boolean ownCaller = (vaultPrefix != null && n.startsWith(vaultPrefix))
                            || n.startsWith("transcen.boot.");
                    if (!ownCaller || n.startsWith("java.lang.reflect.") || n.startsWith("jdk.internal.reflect.")) {
                        return "direct-external:" + n;
                    }
                    continue;
                }
                if (n.equals("cpw.mods.bootstraplauncher.BootstrapLauncher")) {
                    return null;
                }
                boolean trusted = n.startsWith("java.") || n.startsWith("javax.")
                        || n.startsWith("jdk.") || n.startsWith("sun.")
                        || (vaultPrefix != null && n.startsWith(vaultPrefix))
                        || n.startsWith("q7.")
                        || n.startsWith("transcen.")
                        || n.startsWith("com.example.transcenmod.")
                        || n.startsWith("net.minecraftforge.fml.")
                        || n.startsWith("cpw.mods.modlauncher.")
                        || n.startsWith("cpw.mods.bootstraplauncher.")
                        || n.startsWith("cpw.mods.cl.");
                if (!trusted) {
                    return "foreign-frame:" + n;
                }
            }
            return null;
        });
        if (violation != null) {
            transcen.boot.ReinforcedBoot.tamperTerminate(0xDEAD2009);
            throw new SecurityException("Vault caller context denied: " + violation);
        }
    }

    private static byte[] openFromRaw(Class<?> anchor, String norm, byte[] raw) throws IOException {
        verifyCallerContext();
        if (raw == null || raw.length < 32) {
            throw new IOException("Vault-E1");
        }
        byte[] share2 = synthShare2(anchor);
        byte[] master = reconstructMaster(anchor, share2);
        byte[] subkey = null;
        try {
            byte[] normBytes = norm.getBytes(StandardCharsets.UTF_8);
            subkey = deriveSubkey(master, normBytes, share2);
            byte[] ivMask = sha256(subkey, normBytes, share2);
            byte[] nonce = new byte[12];
            for (int i = 0; i < 12; i++) {
                nonce[i] = (byte) (raw[i] ^ ivMask[i]);
            }
            int maskedLen = ((raw[12] & 255) << 24) | ((raw[13] & 255) << 16)
                    | ((raw[14] & 255) << 8) | (raw[15] & 255);
            int maskInt = ((ivMask[12] & 255) << 24) | ((ivMask[13] & 255) << 16)
                    | ((ivMask[14] & 255) << 8) | (ivMask[15] & 255);
            int expectedPlainLen = maskedLen ^ maskInt;
            if (expectedPlainLen < 0 || expectedPlainLen != raw.length - 32) {
                transcen.boot.ReinforcedBoot.tamperTerminate(0xDEAD2003);
                throw new IOException("Vault-E2");
            }
            byte[] lenBytes = new byte[] {
                    (byte) (expectedPlainLen >>> 24),
                    (byte) (expectedPlainLen >>> 16),
                    (byte) (expectedPlainLen >>> 8),
                    (byte) expectedPlainLen
            };
            byte[] aad = sha256(normBytes, share2, lenBytes);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(subkey, "AES"), new GCMParameterSpec(128, nonce));
            cipher.updateAAD(aad);
            return cipher.doFinal(raw, 16, raw.length - 16);
        } catch (GeneralSecurityException gse) {
            transcen.boot.ReinforcedBoot.tamperTerminate(0xDEAD2003);
            throw new IOException("Vault-E3", gse);
        } finally {
            wipe(share2);
            wipe(master);
            wipe(subkey);
        }
    }

    public static char[] deriveBodyPassword(Class<?> anchor, byte[] bodySha256) throws IOException {
        verifyCallerContext();
        if (anchor == null || bodySha256 == null || bodySha256.length != 32) {
            throw new IOException("Vault-E4");
        }
        byte[] share2 = synthShare2(anchor);
        byte[] master = reconstructMaster(anchor, share2);
        byte[] k0 = null;
        byte[] k1 = null;
        try {
            byte[] label = "body-inner-v2".getBytes(StandardCharsets.UTF_8);
            k0 = deriveSubkey(master, label, bodySha256);
            k1 = sha256(k0, share2, bodySha256);
            char[] out = new char[64];
            for (int i = 0; i < 32; i++) {
                int v0 = k0[i] & 255;
                int v1 = k1[i] & 255;
                out[i * 2] = PWD_ALPHABET[(v0 ^ (v1 >>> 2)) & 63];
                out[i * 2 + 1] = PWD_ALPHABET[((v1 << 1) ^ (v0 >>> 3)) & 63];
            }
            return out;
        } finally {
            wipe(share2);
            wipe(master);
            wipe(k0);
            wipe(k1);
        }
    }

    public static long mixTag(Class<?> anchor, String name) {
        long h = SEED_A ^ SEED_D;
        try {
            byte[] s0 = synthShare0();
            byte[] s1 = synthShare1(anchor);
            for (int i = 0; i < 32; i++) {
                h = Long.rotateLeft(h, 11) ^ ((s0[i] & 255L) + ((s1[i] & 255L) << 8));
                h = mbaMix64(h, SEED_B + i);
            }
            wipe(s0);
            wipe(s1);
        } catch (Throwable ignored) {
        }
        byte[] nameBytes = name.getBytes(StandardCharsets.UTF_8);
        for (byte b : nameBytes) {
            h ^= b & 255L;
            h = mbaMix64(h, SEED_C);
        }
        return h;
    }

    private static byte[] reconstructMaster(Class<?> anchor, byte[] share2) throws IOException {
        byte[] share0 = synthShare0();
        byte[] share1 = synthShare1(anchor);
        byte[] blob = readResourceBytes(anchor, SHARE3_PATH);
        if (blob == null || blob.length != 320) {
            wipe(share0);
            wipe(share1);
            transcen.boot.ReinforcedBoot.tamperTerminate(0xDEAD2003);
            throw new IOException("Vault-E5");
        }
        byte[] salt = Arrays.copyOfRange(blob, 0, 32);
        byte[] permDigest = sha256(share0, share1, salt);
        byte[] master = new byte[32];
        for (int i = 0; i < 32; i++) {
            int poolIdx = 32 + (permDigest[i] & 255);
            int s3 = (blob[288 + i] & 255) ^ (blob[poolIdx] & 255);
            master[i] = (byte) ((share0[i] & 255) ^ (share1[i] & 255) ^ (share2[i] & 255) ^ s3);
        }
        wipe(share0);
        wipe(share1);
        wipe(salt);
        wipe(permDigest);
        return master;
    }

    private static byte[] synthShare0() {
        long a = SEED_A;
        long b = SEED_B;
        long c = SEED_C;
        long d = SEED_D;
        for (int round = 0; round < 16; round++) {
            long m0 = mbaAdd64(a, b);
            long m1 = Long.rotateLeft(c ^ m0, 17);
            a = mbaMix64(a ^ m1, b | 1L);
            b = mbaAdd64(Long.rotateRight(b, 13), d);
            c = mbaMix64(c ^ d, a | 1L);
            d = mbaAdd64(Long.rotateLeft(d, 23), round * 0x9E3779B97F4A7C15L);
        }
        byte[] out = new byte[32];
        putLongBE(out, 0, a);
        putLongBE(out, 8, b);
        putLongBE(out, 16, c);
        putLongBE(out, 24, d);
        return out;
    }

    private static byte[] synthShare1(Class<?> anchor) {
        int[] lane = {
                MATRIX_0, MATRIX_1, MATRIX_2, MATRIX_3,
                MATRIX_4, MATRIX_5, MATRIX_6, MATRIX_7
        };
        String pkg = DynamicKeyVault.class.getPackageName();
        byte[] pkgBytes = pkg.getBytes(StandardCharsets.UTF_8);
        for (int pass = 0; pass < 4; pass++) {
            for (int i = 0; i < pkgBytes.length; i++) {
                int idx = (i + pass) & 7;
                int prev = lane[(idx + 7) & 7];
                int val = lane[idx] ^ ((pkgBytes[i] & 255) * 0x01010101);
                val = ((val ^ prev) + ((val & prev) << 1)) ^ Integer.rotateLeft(lane[(idx + 3) & 7], 7);
                lane[idx] = val * 0x45D9F3B;
            }
            for (int i = 0; i < 8; i++) {
                lane[i] = Integer.rotateLeft(lane[i] ^ lane[(i + 5) & 7], (i * 5 + 3) & 31) + 0x7F4A7C15;
            }
        }
        byte[] out = new byte[32];
        for (int i = 0; i < 8; i++) {
            int v = lane[i];
            out[i * 4] = (byte) (v >>> 24);
            out[i * 4 + 1] = (byte) (v >>> 16);
            out[i * 4 + 2] = (byte) (v >>> 8);
            out[i * 4 + 3] = (byte) v;
        }
        return out;
    }

    private static byte[] synthShare2(Class<?> anchor) throws IOException {
        MessageDigest md = shaDigest();
        for (String path : META_BINDINGS) {
            byte[] part = readResourceBytes(anchor, path);
            if (part == null) {
                part = readResourceBytes(DynamicKeyVault.class, path);
            }
            if (part == null || part.length == 0) {
                throw new IOException("Vault-E6");
            }
            md.update((byte) part.length);
            md.update(part);
        }
        return md.digest();
    }

    private static byte[] deriveSubkey(byte[] master, byte[] label, byte[] extra) throws IOException {
        MessageDigest md = shaDigest();
        md.update(master);
        md.update(label);
        if (extra != null) md.update(extra);
        byte[] state = md.digest();
        byte[] ctr = new byte[4];
        for (int i = 0; i < 1024; i++) {
            ctr[0] = (byte) (i >>> 24);
            ctr[1] = (byte) (i >>> 16);
            ctr[2] = (byte) (i >>> 8);
            ctr[3] = (byte) i;
            md.reset();
            md.update(state);
            md.update(master);
            md.update(label);
            md.update(ctr);
            state = md.digest();
        }
        return state;
    }

    private static byte[] readResourceBytes(Class<?> anchor, String path) throws IOException {
        try (InputStream in = anchor.getResourceAsStream(path)) {
            if (in == null) return null;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) != -1; ) {
                out.write(buf, 0, n);
            }
            return out.toByteArray();
        }
    }

    private static byte[] sha256(byte[] a, byte[] b, byte[] c) throws IOException {
        MessageDigest md = shaDigest();
        if (a != null) md.update(a);
        if (b != null) md.update(b);
        if (c != null) md.update(c);
        return md.digest();
    }

    private static MessageDigest shaDigest() throws IOException {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException missing) {
            throw new IOException("Vault-E7", missing);
        }
    }

    private static long mbaAdd64(long x, long y) {
        return (x ^ y) + ((x & y) << 1);
    }

    private static long mbaMix64(long z, long mul) {
        z = mbaAdd64(z ^ (z >>> 30), 0x517CC1B727220A95L);
        z *= (mul | 1L);
        return z ^ (z >>> 27);
    }

    private static void putLongBE(byte[] out, int off, long val) {
        for (int i = 0; i < 8; i++) {
            out[off + i] = (byte) (val >>> (56 - i * 8));
        }
    }

    private static void wipe(byte[] buf) {
        if (buf != null) Arrays.fill(buf, (byte) 0);
    }
}
