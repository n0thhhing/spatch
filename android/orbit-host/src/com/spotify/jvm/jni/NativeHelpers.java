package com.spotify.jvm.jni;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;

// String maps cross JNI as UTF-8 "key\0value\0" pairs, the same encoding Spotify's own helper uses.
public final class NativeHelpers {
    private NativeHelpers() {}

    public static Map<String, String> byteArrayToMap(byte[] bytes) {
        Map<String, String> map = new LinkedHashMap<>();
        if (bytes == null) return map;
        int i = 0;
        while (i < bytes.length) {
            int keyEnd = nextNull(bytes, i);
            int valueEnd = nextNull(bytes, keyEnd + 1);
            map.put(new String(Arrays.copyOfRange(bytes, i, keyEnd), StandardCharsets.UTF_8),
                    new String(Arrays.copyOfRange(bytes, keyEnd + 1, valueEnd), StandardCharsets.UTF_8));
            i = valueEnd + 1;
        }
        return map;
    }

    public static byte[] mapToByteArray(Map<String, String> map) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (map != null) {
            for (Map.Entry<String, String> entry : map.entrySet()) {
                byte[] key = entry.getKey().getBytes(StandardCharsets.UTF_8);
                byte[] value = entry.getValue().getBytes(StandardCharsets.UTF_8);
                out.write(key, 0, key.length);
                out.write(0);
                out.write(value, 0, value.length);
                out.write(0);
            }
        }
        return out.toByteArray();
    }

    private static int nextNull(byte[] bytes, int offset) {
        while (offset < bytes.length && bytes[offset] != 0) offset++;
        return offset;
    }
}
