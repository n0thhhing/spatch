package spatch.orbit;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

// Spotify's resolved remote configuration (remote-config-resolver ResolveResponse) as the core asks for it:
// lookupBool / lookupInt / lookupEnum by scope and name. No Android types here, so it can be checked on the JVM.
final class RemoteConfigValues {
    private final Map<String, Object> values;

    private RemoteConfigValues(Map<String, Object> values) { this.values = values; }

    static RemoteConfigValues empty() { return new RemoteConfigValues(new HashMap<>()); }

    int size() { return values.size(); }

    /**
     * ResolveResponse{1: Configuration{3: repeated AssignedValue{1: Identifier{1: scope, 2: name},
     * 3: BoolValue{1: bool}, 4: IntValue{1: int32}, 5: EnumValue{1: string}}}}.
     */
    static RemoteConfigValues parse(byte[] response) {
        Map<String, Object> values = new HashMap<>();
        byte[] configuration = new Reader(response).message(1);
        if (configuration == null) return new RemoteConfigValues(values);
        Reader config = new Reader(configuration);
        while (config.next()) {
            if (config.field != 3 || config.wire != 2) { config.skip(); continue; }
            Reader assigned = new Reader(config.bytes());
            String scope = null, name = null;
            Object value = null;
            while (assigned.next()) {
                if (assigned.wire != 2) { assigned.skip(); continue; }
                byte[] body = assigned.bytes();
                switch (assigned.field) {
                    case 1: {
                        Reader id = new Reader(body);
                        while (id.next()) {
                            if (id.field == 1 && id.wire == 2) scope = id.string();
                            else if (id.field == 2 && id.wire == 2) name = id.string();
                            else id.skip();
                        }
                        break;
                    }
                    case 3: value = new Reader(body).varint(1, 0) != 0; break;
                    case 4: value = (int) new Reader(body).varint(1, 0); break;
                    case 5: { byte[] s = new Reader(body).message(1); value = s == null ? "" : new String(s, StandardCharsets.UTF_8); break; }
                    default: break;
                }
            }
            if (scope != null && name != null && value != null) values.put(key(scope, name), value);
        }
        return new RemoteConfigValues(values);
    }

    /** The reply to one lookup; an empty message means "unset", which makes the core use its built-in default. */
    byte[] answer(String method, byte[] lookup) {
        Reader request = new Reader(lookup);
        String scope = "", name = "";
        while (request.next()) {
            if (request.field == 1 && request.wire == 2) scope = request.string();
            else if (request.field == 2 && request.wire == 2) name = request.string();
            else request.skip();
        }
        Object value = values.get(key(scope, name));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if ("lookupBool".equals(method) && value instanceof Boolean) {
            out.write(0x08);
            out.write((Boolean) value ? 1 : 0);
        } else if ("lookupInt".equals(method) && value instanceof Integer) {
            out.write(0x08);
            // int32 is sign-extended to 64 bits on the wire, so negatives take ten bytes.
            long v = (Integer) value;
            while ((v & ~0x7FL) != 0) { out.write((int) ((v & 0x7F) | 0x80)); v >>>= 7; }
            out.write((int) v);
        } else if ("lookupEnum".equals(method) && value instanceof String) {
            byte[] s = ((String) value).getBytes(StandardCharsets.UTF_8);
            out.write(0x0A);
            int n = s.length;
            while ((n & ~0x7F) != 0) { out.write((n & 0x7F) | 0x80); n >>>= 7; }
            out.write(n);
            out.write(s, 0, s.length);
        }
        return out.toByteArray();
    }

    private static String key(String scope, String name) { return scope + '\u0000' + name; }

    /** A minimal protobuf reader: field, wire type, and the value just read. */
    private static final class Reader {
        private final byte[] b;
        private int pos;
        int field;
        int wire;

        Reader(byte[] b) { this.b = b; }

        boolean next() {
            if (pos >= b.length) return false;
            long tag = readVarint();
            field = (int) (tag >>> 3);
            wire = (int) (tag & 7);
            return true;
        }

        long readVarint() {
            long v = 0;
            for (int shift = 0; shift < 64; shift += 7) {
                byte x = b[pos++];
                v |= (long) (x & 0x7F) << shift;
                if ((x & 0x80) == 0) return v;
            }
            throw new IllegalArgumentException("bad varint");
        }

        byte[] bytes() {
            int n = (int) readVarint();
            if (n < 0 || pos + n > b.length) throw new IllegalArgumentException("bad length");
            byte[] out = java.util.Arrays.copyOfRange(b, pos, pos + n);
            pos += n;
            return out;
        }

        String string() { return new String(bytes(), StandardCharsets.UTF_8); }

        void skip() {
            switch (wire) {
                case 0: readVarint(); break;
                case 1: pos += 8; break;
                case 2: bytes(); break;
                case 5: pos += 4; break;
                default: throw new IllegalArgumentException("unsupported wire type " + wire);
            }
        }

        /** The first length-delimited value of `want`, or null. */
        byte[] message(int want) {
            while (next()) {
                if (field == want && wire == 2) return bytes();
                skip();
            }
            return null;
        }

        /** The first varint value of `want`, or `fallback`. */
        long varint(int want, long fallback) {
            while (next()) {
                if (field == want && wire == 0) return readVarint();
                skip();
            }
            return fallback;
        }
    }
}
