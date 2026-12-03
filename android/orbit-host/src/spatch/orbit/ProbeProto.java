package spatch.orbit;

import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

final class ProbeProto {
    private ProbeProto() {}

    static void bytes(ByteArrayOutputStream output, int number, byte[] value) {
        varint(output, (number << 3) | 2);
        varint(output, value.length);
        output.write(value, 0, value.length);
    }

    static void number(ByteArrayOutputStream output, int number, int value) {
        varint(output, number << 3);
        varint(output, value);
    }

    static byte[] bytes(byte[] message, int field) throws IOException {
        return (byte[]) readField(message, field, 2);
    }

    static long number(byte[] message, int field) throws IOException {
        return (long) readField(message, field, 0);
    }

    static byte[] optionalBytes(byte[] message, int field) throws IOException {
        return optionalBytes(message, field, 0);
    }

    static byte[] optionalBytes(byte[] message, int field, int occurrence) throws IOException {
        return (byte[]) findField(message, field, 2, occurrence);
    }

    static long numberOrZero(byte[] message, int field) throws IOException {
        Long value = (Long) findField(message, field, 0, 0);
        return value == null ? 0 : value;
    }

    static byte[] onlyMessage(byte[] message, int field) throws IOException {
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(message));
        if (readVarint(input) != ((field << 3) | 2)) throw new IOException("Unexpected protobuf result");
        byte[] nested = readBytes(input);
        if (input.available() != 0) throw new IOException("Unexpected fields after the protobuf result");
        return nested;
    }

    static String stringMapValue(byte[] message, int field, String key) throws IOException {
        byte[] expectedKey = key.getBytes(StandardCharsets.UTF_8);
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(message));
        String value = null;
        while (input.available() > 0) {
            if (readVarint(input) != ((field << 3) | 2)) throw new IOException("Unexpected field in map reply");
            byte[] entry = readBytes(input);
            if (Arrays.equals(bytes(entry, 1), expectedKey)) {
                value = new String(bytes(entry, 2), StandardCharsets.UTF_8);
            }
        }
        return value;
    }

    private static Object readField(byte[] message, int field, int wire) throws IOException {
        Object value = findField(message, field, wire, 0);
        if (value == null) throw new IOException("Missing protobuf field " + field);
        return value;
    }

    private static Object findField(byte[] message, int field, int wire, int occurrence) throws IOException {
        DataInputStream input = new DataInputStream(new ByteArrayInputStream(message));
        while (input.available() > 0) {
            long tag = readVarint(input);
            if (tag == ((field << 3) | wire) && occurrence-- == 0) {
                if (wire == 2) return readBytes(input);
                return readVarint(input);
            }
            int kind = (int) (tag & 7);
            if (kind == 0) {
                readVarint(input);
            } else if (kind == 2) {
                skip(input, readLength(input));
            } else if (kind == 1 || kind == 5) {
                skip(input, kind == 1 ? 8 : 4);
            } else {
                throw new IOException("Unsupported protobuf wire type " + kind);
            }
        }
        return null;
    }

    private static void skip(DataInputStream input, int length) throws IOException {
        if (input.skipBytes(length) != length) throw new IOException("Truncated protobuf field");
    }

    private static byte[] readBytes(DataInputStream input) throws IOException {
        byte[] bytes = new byte[readLength(input)];
        input.readFully(bytes);
        return bytes;
    }

    private static int readLength(DataInputStream input) throws IOException {
        long length = readVarint(input);
        if (length < 0 || length > input.available()) throw new IOException("Truncated protobuf data");
        return (int) length;
    }

    static long readVarint(DataInputStream input) throws IOException {
        long value = 0;
        for (int shift = 0; shift < 64; shift += 7) {
            int next = input.readUnsignedByte();
            if (shift == 63 && next > 1) break;
            value |= (long) (next & 0x7f) << shift;
            if (next < 0x80) return value;
        }
        throw new IOException("Invalid protobuf varint");
    }

    private static void varint(ByteArrayOutputStream output, int value) {
        while (value >= 0x80) {
            output.write((value & 0x7f) | 0x80);
            value >>>= 7;
        }
        output.write(value);
    }
}
