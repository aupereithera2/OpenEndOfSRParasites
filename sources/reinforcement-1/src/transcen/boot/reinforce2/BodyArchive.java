package transcen.boot.reinforce2;

import java.io.*;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import net.lingala.zip4j.io.inputstream.ZipInputStream;
import net.lingala.zip4j.model.LocalFileHeader;
import net.lingala.zip4j.model.enums.AesKeyStrength;
import net.lingala.zip4j.model.enums.EncryptionMethod;

public final class BodyArchive {
    public static final String ZIP = "/transcen/body.zip";
    public static final String DIGEST = "/transcen/body.sha256";
    public static final String ENTRY = "transcenzombie-body.jar";
    private static final int MAX_BODY_BYTES = 64 * 1024 * 1024;

    private BodyArchive() {}

    public static InputStream open(Class<?> provider, String path) throws IOException {
        try {
            byte[] expected;
            try (InputStream hash = provider.getResourceAsStream(DIGEST)) {
                if (hash == null) throw new IOException("BA-01");
                expected = new byte[32];
                new DataInputStream(hash).readFully(expected);
                if (hash.read() != -1) throw new IOException("BA-02");
            }
            byte[] wrapped = DynamicKeyVault.openBytes(provider, path);
            return new ByteArrayInputStream(decode(new ByteArrayInputStream(wrapped), expected, provider));
        } catch (Throwable failure) {
            transcen.boot.ReinforcedBoot.tamperTerminate(0xDEAD2004);
            if (failure instanceof IOException) throw (IOException) failure;
            throw new IOException("BA-99", failure);
        }
    }

    private static byte[] decode(InputStream source, byte[] expected, Class<?> anchor) throws IOException {
        char[] key = DynamicKeyVault.deriveBodyPassword(anchor, expected);
        try (ZipInputStream zip = new ZipInputStream(source, key)) {
            LocalFileHeader entry = zip.getNextEntry();
            if (entry == null || !ENTRY.equals(entry.getFileName()) || !entry.isEncrypted()
                    || entry.getEncryptionMethod() != EncryptionMethod.AES
                    || entry.getAesExtraDataRecord() == null
                    || entry.getAesExtraDataRecord().getAesKeyStrength() != AesKeyStrength.KEY_STRENGTH_256)
                throw new IOException("BA-03");
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            MessageDigest digest;
            try {
                digest = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException missing) {
                throw new IOException("BA-04", missing);
            }
            byte[] buffer = new byte[8192];
            for (int count; (count = zip.read(buffer)) != -1;) {
                if (count > MAX_BODY_BYTES - body.size()) throw new IOException("BA-05");
                body.write(buffer, 0, count);
                digest.update(buffer, 0, count);
            }
            if (zip.getNextEntry() != null || !MessageDigest.isEqual(expected, digest.digest()))
                throw new IOException("BA-06");
            return body.toByteArray();
        } finally {
            Arrays.fill(key, '\0');
        }
    }
}
