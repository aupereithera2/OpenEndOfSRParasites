package transcen.boot.reinforce2;

import java.nio.charset.StandardCharsets;

public final class PayloadCipher {
    private PayloadCipher() { }

    public static byte[] apply(String name, byte[] input) {
        if (name == null || input == null || input.length == 0)
            throw new IllegalArgumentException("Name and nonempty input are required");
        if (name.indexOf('\0') >= 0)
            throw new IllegalArgumentException("Name cannot contain a C-string terminator");
        long state = 0xC2B2AE3D27D4EB4FL;
        for (byte item : name.getBytes(StandardCharsets.UTF_8)) {
            state ^= item & 255L;
            state *= 0x100000001B3L;
        }
        state ^= 0x9E3779B97F4A7C15L;
        byte[] output = new byte[input.length];
        for (int i = 0; i < input.length; i++) {
            state ^= state << 13;
            state ^= state >>> 7;
            state ^= state << 17;
            output[i] = (byte)(input[i] ^ (byte)(state ^ (state >>> 32)));
        }
        return output;
    }
}
