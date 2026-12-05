import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import net.lingala.zip4j.ZipFile;
import net.lingala.zip4j.model.FileHeader;
import net.lingala.zip4j.model.ZipParameters;
import net.lingala.zip4j.model.enums.EncryptionMethod;

final class EncryptRelease {
    public static void main(String[] args) throws Exception {
        Path source = Path.of(args[0]);
        Path output = Path.of(args[1]);
        Path passwordPath = Path.of(args[2]);
        if (Files.exists(output) || Files.exists(passwordPath))
            throw new IOException("Use fresh output and password paths");

        byte[] secret = new byte[32];
        new SecureRandom().nextBytes(secret);
        char[] password = Base64.getUrlEncoder().withoutPadding().encodeToString(secret).toCharArray();
        Arrays.fill(secret, (byte) 0);
        Path staged = Files.createTempFile(output.toAbsolutePath().getParent(), ".release-", ".tmp");
        try {
            byte[] expected;
            try (InputStream input = Files.newInputStream(source)) {
                expected = digest(input);
            }
            ZipParameters encryption = new ZipParameters();
            encryption.setFileNameInZip(source.getFileName().toString());
            encryption.setEncryptFiles(true);
            encryption.setEncryptionMethod(EncryptionMethod.AES);
            encryption.setAesKeyStrength(net.lingala.zip4j.model.enums.AesKeyStrength.KEY_STRENGTH_256);
            try (InputStream input = Files.newInputStream(source);
                 ZipFile archive = new ZipFile(staged.toFile(), password)) {
                Files.delete(staged);
                archive.addStream(input, encryption);
            }
            verify(staged, source.getFileName().toString(), password, expected);
            Files.writeString(passwordPath, new String(password) + System.lineSeparator(),
                    StandardCharsets.US_ASCII, StandardOpenOption.CREATE_NEW);
            Files.move(staged, output);
            System.out.println("AES-256 ZIP round trip matched the complete source JAR");
        } finally {
            Arrays.fill(password, '\0');
            Files.deleteIfExists(staged);
        }
    }

    private static void verify(Path file, String name, char[] password, byte[] expected) throws Exception {
        try (ZipFile archive = new ZipFile(file.toFile(), password)) {
            List<FileHeader> headers = archive.getFileHeaders();
            if (headers.size() != 1 || !headers.get(0).getFileName().equals(name)
                    || headers.get(0).getEncryptionMethod() != EncryptionMethod.AES
                    || !headers.get(0).isEncrypted())
                throw new IOException("Unexpected encrypted archive format");
            try (InputStream input = archive.getInputStream(headers.get(0))) {
                if (!MessageDigest.isEqual(expected, digest(input)))
                    throw new IOException("Extracted JAR checksum mismatch");
            }
        }
        try (ZipFile archive = new ZipFile(file.toFile(), new char[]{'w', 'r', 'o', 'n', 'g'})) {
            try (InputStream input = archive.getInputStream(archive.getFileHeaders().get(0))) {
                digest(input);
            } catch (net.lingala.zip4j.exception.ZipException expectedFailure) {
                if (expectedFailure.getType() != net.lingala.zip4j.exception.ZipException.Type.WRONG_PASSWORD)
                    throw expectedFailure;
                System.out.println("Incorrect password rejected");
                return;
            }
        }
        throw new IOException("Incorrect password was accepted");
    }

    private static byte[] digest(InputStream input) throws IOException, NoSuchAlgorithmException {
        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        byte[] buffer = new byte[65536];
        for (int size; (size = input.read(buffer)) != -1;)
            sha.update(buffer, 0, size);
        return sha.digest();
    }
}
