import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import javax.crypto.Cipher;
import javax.crypto.spec.*;

final class SealedAuthorityWriter {
    static void array(StringBuilder out, byte[] bytes) {
        out.append('{');
        for (byte b : bytes) out.append(b & 255).append(',');
        out.append('}');
    }

    static void write(Path path, Map<String, byte[]> images) throws java.io.IOException {
        write(path, images, null);
    }

    private static byte[] encryptName(String name, long seed) {
        byte[] raw = name.getBytes(StandardCharsets.UTF_8);
        byte[] enc = new byte[raw.length];
        long z = seed;
        for (int i = 0; i < raw.length; i++) {
            z += 0x9E3779B97F4A7C15L;
            long x = z;
            x = (x ^ (x >>> 30)) * 0xBF58476D1CE4E5B9L;
            x = (x ^ (x >>> 27)) * 0x94D049BB133111EBL;
            x ^= (x >>> 31);
            enc[i] = (byte) ((raw[i] & 255) ^ (int) ((x >>> ((i & 7) * 8)) & 255L));
        }
        return enc;
    }

    static void write(Path path, Map<String, byte[]> images, byte[] baseline) throws java.io.IOException {
        SecureRandom random = new SecureRandom();
        byte[] key = new byte[32];
        byte[] k0 = new byte[32], k1 = new byte[32], k2 = new byte[32], k3 = new byte[32];
        random.nextBytes(key);
        random.nextBytes(k0);
        random.nextBytes(k2);
        random.nextBytes(k3);

        for (int i = 0; i < 32; i++) {
            int m1 = (k2[i] ^ k3[i]) & 0xFF;
            int m0 = ((key[i] & 0xFF) - m1) & 0xFF;
            k1[i] = (byte) ((k0[i] & 0xFF) ^ m0);
        }

        StringBuilder out = new StringBuilder("/* Generated AES-256-GCM encrypted-name 4-share class authority. */\n#include <stdint.h>\n");
        out.append("static const unsigned char transcen_k0[32]="); array(out, k0); out.append(";\n");
        out.append("static const unsigned char transcen_k1[32]="); array(out, k1); out.append(";\n");
        out.append("static const unsigned char transcen_k2[32]="); array(out, k2); out.append(";\n");
        out.append("static const unsigned char transcen_k3[32]="); array(out, k3); out.append(";\n");
        out.append("typedef struct {const unsigned char *enc_name;uint16_t name_len;uint64_t name_seed;const unsigned char *cipher;jint size;unsigned char format,nonce[12],tag[16],sha256[32];} transcen_authority_entry;\n");

        List<String> records = new ArrayList<>();
        Set<String> nonces = new HashSet<>();
        int index = 0;
        try {
            var items = new LinkedHashMap<>(images);
            if (baseline != null) items.put("transcen/own_baseline", baseline);
            String baselineRecord = null;
            for (var entry : items.entrySet()) {
                String name = entry.getKey();
                if (!name.matches("[A-Za-z0-9_$/]+") || name.length() >= 255) {
                    throw new IllegalArgumentException("Unsupported authority identifier: " + name);
                }
                boolean archive = name.equals("transcen/own_baseline");
                byte format = (byte) (archive ? 1 : 0);
                byte[] nonce = new byte[12];
                do {
                    random.nextBytes(nonce);
                } while (!nonces.add(Base64.getEncoder().encodeToString(nonce)));

                byte[] digest = MessageDigest.getInstance("SHA-256").digest(entry.getValue());
                Cipher aes = Cipher.getInstance("AES/GCM/NoPadding");
                aes.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(key, "AES"), new GCMParameterSpec(128, nonce));
                aes.updateAAD(name.getBytes(StandardCharsets.UTF_8));
                aes.updateAAD(digest);
                aes.updateAAD(new byte[]{format});
                byte[] sealed = aes.doFinal(entry.getValue());
                byte[] cipher = Arrays.copyOf(sealed, sealed.length - 16);
                byte[] tag = Arrays.copyOfRange(sealed, sealed.length - 16, sealed.length);

                long nameSeed = random.nextLong();
                byte[] encName = encryptName(name, nameSeed);
                out.append("static const unsigned char transcen_en_").append(index).append("[]=");
                array(out, encName);
                out.append(";\n");
                out.append("static const unsigned char transcen_sealed_").append(index).append("[]=");
                array(out, cipher);
                out.append(";\n");

                StringBuilder row = new StringBuilder("{transcen_en_").append(index)
                        .append(',').append(encName.length)
                        .append(',').append(Long.toUnsignedString(nameSeed)).append("ULL,transcen_sealed_")
                        .append(index++).append(',').append(entry.getValue().length).append(',').append(format).append(',');
                array(row, nonce); row.append(',');
                array(row, tag); row.append(',');
                array(row, digest); row.append('}');
                if (archive) baselineRecord = row.toString();
                else records.add(row + ",\n");
            }
            out.append("static const transcen_authority_entry transcen_authority[]={\n");
            records.forEach(out::append);
            out.append("};\n");
            if (baselineRecord != null) {
                out.append("static const transcen_authority_entry transcen_sealed_baseline=").append(baselineRecord).append(";\n");
            }
            Files.writeString(path, out.toString(), StandardCharsets.UTF_8);
            System.out.println("Sealed native authority: images=" + images.size()
                    + " cipher=AES-256-GCM 4-share encrypted-names repair-archive-sealed=" + (baseline != null));
        } catch (GeneralSecurityException failure) {
            throw new java.io.IOException("Class authority sealing failed", failure);
        } finally {
            Arrays.fill(key, (byte) 0);
            Arrays.fill(k0, (byte) 0);
            Arrays.fill(k1, (byte) 0);
            Arrays.fill(k2, (byte) 0);
            Arrays.fill(k3, (byte) 0);
        }
    }
}
