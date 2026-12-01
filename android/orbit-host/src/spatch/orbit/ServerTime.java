package spatch.orbit;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;

final class ServerTime {
    static final String SERVICE = "spotify.time.esperanto.proto.ServerTimeProvider";
    static final String METHOD = "serverTime";

    private ServerTime() {}

    static long currentTimeMillis(byte[] payload) throws IOException {
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(payload));
        long currentTime = 0;
        while (input.available() > 0) {
            long tag = readVarint(input);
            if (tag == 8) {
                currentTime = readVarint(input);
            } else if (tag == 16) {
                readVarint(input);
            } else {
                throw new IOException("Unexpected field in Orbit's server-time response: " + tag);
            }
        }
        if (currentTime <= 0) {
            throw new IOException("Orbit's server-time response has no positive currentTimeMillis");
        }
        return currentTime;
    }

    private static long readVarint(DataInputStream input) throws IOException {
        long value = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            int next = input.readUnsignedByte();
            if (shift == 63 && next > 1) break;
            value |= (long) (next & 0x7f) << shift;
            if (next < 0x80) return value;
        }
        throw new IOException("Invalid varint in Orbit's server-time response");
    }
}
