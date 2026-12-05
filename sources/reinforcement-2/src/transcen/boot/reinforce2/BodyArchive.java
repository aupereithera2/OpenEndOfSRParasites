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
        try (InputStream hash = provider.getResourceAsStream(DIGEST);
             InputStream source = provider.getResourceAsStream(path)) {
            if (hash == null || source == null) throw new IOException("Transcen body archive is missing");
            byte[] expected = new byte[32];
            new DataInputStream(hash).readFully(expected);
            if (hash.read() != -1) throw new IOException("Invalid Transcen body SHA-256");
            return new ByteArrayInputStream(decode(source, expected));
        }
    }

    public static char[] password(byte[] sha256) {
        char[] text = new char[sha256.length * 2];
        for (int i = 0; i < sha256.length; i++) {
            text[i * 2] = Character.forDigit((sha256[i] & 255) >>> 4, 16);
            text[i * 2 + 1] = Character.forDigit(sha256[i] & 15, 16);
        }
        return text;
    }

    private static byte[] decode(InputStream source, byte[] expected) throws IOException {
        char[] key = password(expected);
        try (ZipInputStream zip = new ZipInputStream(source, key)) {
            LocalFileHeader entry = zip.getNextEntry();
            if (entry == null || !ENTRY.equals(entry.getFileName()) || !entry.isEncrypted()
                    || entry.getEncryptionMethod() != EncryptionMethod.AES
                    || entry.getAesExtraDataRecord() == null
                    || entry.getAesExtraDataRecord().getAesKeyStrength() != AesKeyStrength.KEY_STRENGTH_256)
                throw new IOException("Expected one AES-256 Transcen body JAR");
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            MessageDigest digest;
            try {
                digest = MessageDigest.getInstance("SHA-256");
            } catch (NoSuchAlgorithmException missing) {
                throw new IOException("SHA-256 is unavailable", missing);
            }
            byte[] buffer = new byte[8192];
            for (int count; (count = zip.read(buffer)) != -1;) {
                if (count > MAX_BODY_BYTES - body.size()) throw new IOException("Transcen body JAR is too large");
                body.write(buffer, 0, count);
                digest.update(buffer, 0, count);
            }
            if (zip.getNextEntry() != null || !MessageDigest.isEqual(expected, digest.digest()))
                throw new IOException("Transcen body archive does not match its SHA-256");
            return body.toByteArray();
        } finally {
            Arrays.fill(key, '\0');
        }
    }
}
