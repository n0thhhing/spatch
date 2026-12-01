package com.spotify.jvm.jni;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

public final class NativeHelpers {
    private NativeHelpers() {}

    public static byte[] mapToByteArray(Map<String, String> headers) {
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        if (headers != null) {
            headers.forEach((key, value) -> {
                append(encoded, key);
                append(encoded, value);
            });
        }
        return encoded.toByteArray();
    }

    public static Map<String, String> byteArrayToMap(byte[] encoded) {
        Map<String, String> headers = new LinkedHashMap<>();
        if (encoded == null) return headers;
        for (int start = 0; start < encoded.length;) {
            int keyEnd = terminator(encoded, start);
            int valueEnd = terminator(encoded, keyEnd + 1);
            String key = new String(encoded, start, keyEnd - start, StandardCharsets.UTF_8);
            String value = new String(encoded, keyEnd + 1, valueEnd - keyEnd - 1, StandardCharsets.UTF_8);
            headers.put(key, value);
            start = valueEnd + 1;
        }
        return headers;
    }

    private static void append(ByteArrayOutputStream encoded, String string) {
        if (string.indexOf(0) >= 0) throw new IllegalArgumentException("Cosmos headers cannot contain NUL");
        byte[] bytes = string.getBytes(StandardCharsets.UTF_8);
        encoded.write(bytes, 0, bytes.length);
        encoded.write(0);
    }

    private static int terminator(byte[] encoded, int start) {
        for (int end = start; end < encoded.length; end++) {
            if (encoded[end] == 0) return end;
        }
        throw new IllegalArgumentException("Truncated Cosmos headers");
    }
}
