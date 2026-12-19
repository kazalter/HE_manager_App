package com.hemanager.motion;

import org.json.JSONObject;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

/** An optional offline copy of the same private server preview pack. No APK assets. */
final class PreviewPack {
    interface Check {
        void verify(File file, int maxSide) throws Exception;
    }

    static final int LIMIT = 40 * 1024 * 1024;

    static boolean isMenu(String key) {
        return key != null && key.matches("menu_(0[1-9]|[12][0-9]|3[0-3])");
    }

    static boolean isBackdrop(String key) {
        return "street".equals(key) || "yard".equals(key) || isMenu(key);
    }

    static List<String> backgrounds(JSONObject revisions) {
        List<String> allowed = new ArrayList<>();
        if (revisions != null) {
            for (Iterator<String> it = revisions.keys(); it.hasNext(); ) {
                String key = it.next();
                if (isBackdrop(key)) allowed.add(key);
            }
        }
        Collections.sort(allowed);
        return allowed;
    }

    static String label(JSONObject names, String key) {
        if (names == null || !(names.opt(key) instanceof String name)) return "";
        name = name.trim();
        return name.length() <= 32 && !name.matches("(?s).*[\\p{C}\\p{Zl}\\p{Zp}].*") ? name : "";
    }

    static String digest(MessageDigest hash) {
        return String.format(Locale.ROOT, "%064x", new java.math.BigInteger(1, hash.digest()));
    }

    private static void copy(InputStream in, OutputStream out, int limit, MessageDigest hash)
            throws IOException {
        byte[] buffer = new byte[16384];
        int bytes = 0;
        for (int n; (n = in.read(buffer)) != -1; ) {
            if ((bytes += n) > limit || Thread.currentThread().isInterrupted())
                throw new IOException("预览包超出限制");
            if (hash != null) hash.update(buffer, 0, n);
            out.write(buffer, 0, n);
        }
    }

    // Copy only declared files for installed IDs. Never use ZIP names as destination paths.
    static int install(InputStream source, File cache, Set<String> allowed, Check check)
            throws Exception {
        File dir = new File(cache, ".imported");
        if (!dir.isDirectory() && !dir.mkdirs() && !dir.isDirectory())
            throw new IOException("无法创建预览缓存");
        File archive = File.createTempFile("pack", ".tmp", dir);
        Map<File, File> pending = new LinkedHashMap<>();
        try {
            try (OutputStream out = new FileOutputStream(archive)) {
                copy(source, out, LIMIT, null);
            }
            int count = 0, remaining = LIMIT;
            try (ZipFile zip = new ZipFile(archive)) {
                ZipEntry index = zip.getEntry("index.json");
                if (index == null || zip.size() > 2500) throw new IOException("无效预览包");
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                try (InputStream in = zip.getInputStream(index)) {
                    copy(in, data, 512 * 1024, null);
                }
                JSONObject doc = new JSONObject(data.toString(StandardCharsets.UTF_8.name()));
                if (doc.optInt("version") != 1) throw new IOException("不支持的预览包版本");
                for (String group : new String[] {"covers", "backgrounds"}) {
                    boolean cover = group.equals("covers");
                    JSONObject revisions = doc.optJSONObject(group);
                    if (revisions == null) continue;
                    for (String key : cover ? allowed : backgrounds(revisions)) {
                        if (!Library.valid(key) || !revisions.has(key)) continue;
                        ZipEntry entry = zip.getEntry(group + "/" + key + ".jpg");
                        if (entry == null) throw new IOException("预览包缺图");
                        File tmp = File.createTempFile("img", ".tmp", dir);
                        pending.put(tmp, new File(dir, group + "-" + key + ".jpg"));
                        MessageDigest hash = MessageDigest.getInstance("SHA-256");
                        try (InputStream in = zip.getInputStream(entry);
                                OutputStream out = new FileOutputStream(tmp)) {
                            copy(in, out, Math.min(remaining, (cover ? 512 : 2048) * 1024), hash);
                        }
                        remaining -= (int) tmp.length();
                        if (!digest(hash).equals(revisions.optString(key)))
                            throw new IOException("预览包校验失败");
                        check.verify(tmp, cover ? 640 : 2048);
                        if (cover) count++;
                        else if (isMenu(key)) {
                            String name = label(doc.optJSONObject("backgroundNames"), key);
                            File label = File.createTempFile("name", ".tmp", dir);
                            pending.put(label, new File(dir, key + ".label"));
                            try (DataOutputStream out =
                                    new DataOutputStream(new FileOutputStream(label))) {
                                out.writeUTF(name);
                            }
                        }
                    }
                }
            }
            if (count == 0) throw new IOException("没有匹配的已安装装束");
            for (Map.Entry<File, File> item : pending.entrySet())
                if (!item.getKey().renameTo(item.getValue())) throw new IOException("无法保存预览");
            return count;
        } finally {
            archive.delete();
            for (File part : pending.keySet()) part.delete();
        }
    }
}
