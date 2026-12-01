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
            long tag = ProbeProto.readVarint(input);
            if (tag == 8) {
                currentTime = ProbeProto.readVarint(input);
            } else if (tag == 16) {
                ProbeProto.readVarint(input);
            } else {
                throw new IOException("Unexpected field in Orbit's server-time response: " + tag);
            }
        }
        if (currentTime <= 0) {
            throw new IOException("Orbit's server-time response has no positive currentTimeMillis");
        }
        return currentTime;
    }
}
