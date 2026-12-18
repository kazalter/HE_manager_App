package com.hemanager.motion;

import com.badlogic.gdx.utils.JsonReader;
import com.badlogic.gdx.utils.JsonValue;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;

/**
 * SkeletonJson consumes numeric values, never their original source spelling. Avoid retaining
 * millions of redundant strings and a power-of-two input buffer.
 */
final class SkeletonReader extends JsonReader {
    private final HashMap<String, String> keys = new HashMap<>();

    private String key(String name) {
        if (name == null || keys.size() >= 4096) return name;
        String found = keys.get(name);
        if (found != null) return found;
        keys.put(name, name);
        return name;
    }

    @Override
    protected void number(String name, double value, String source) {
        super.number(key(name), value, null);
    }

    @Override
    protected void number(String name, long value, String source) {
        super.number(key(name), value, null);
    }

    static JsonValue read(File file) throws IOException {
        long size = file.length();
        if (size <= 0 || size > 48L * 1024 * 1024) throw new IOException("无效骨骼大小");
        char[] input = new char[(int) size];
        int used = 0;
        try (Reader reader =
                new InputStreamReader(new FileInputStream(file), StandardCharsets.UTF_8)) {
            while (used < input.length) {
                int n = reader.read(input, used, input.length - used);
                if (n < 0) break;
                used += n;
            }
        }
        return new SkeletonReader().parse(input, 0, used);
    }
}
