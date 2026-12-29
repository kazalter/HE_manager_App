package com.hemanager.motion;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;

/** Validate every page before any texture request. A SkeletonRenderer has one blend mode. */
public final class AtlasPages {
    public final List<String> names = new ArrayList<>();
    public boolean pma;

    public AtlasPages(Reader reader) throws IOException {
        BufferedReader in = new BufferedReader(reader);
        boolean header = false, next = true, marked = false;
        for (String raw; (raw = in.readLine()) != null; ) {
            String line = raw.trim();
            if (line.isEmpty()) {
                if (!next) finish(marked);
                next = true;
            } else if (next) {
                if (!line.matches("(?i)[\\p{L}\\p{N}_ -][\\p{L}\\p{N}_. -]{0,206}\\.png")
                        || line.contains("..")
                        || names.size() >= 12) throw new IOException("图集页格式异常");
                names.add(line);
                next = marked = false;
                header = true;
            } else if (header) {
                int colon = line.indexOf(':');
                if (colon < 0) header = false;
                else if (line.substring(0, colon).trim().equals("pma"))
                    marked = Boolean.parseBoolean(line.substring(colon + 1).trim());
            }
        }
        if (!next) finish(marked);
        if (names.isEmpty()) throw new IOException("图集为空");
    }

    private void finish(boolean marked) throws IOException {
        if (names.size() > 1 && pma != marked) throw new IOException("图集透明度格式不一致");
        pma = marked;
    }
}
