package com.hemanager.motion;

import static org.junit.Assert.*;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.zip.*;

public class PreviewPackTest {
    @Rule public TemporaryFolder temp = new TemporaryFolder();

    private InputStream archive(boolean correct) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] body = new byte[] {1, 2, 3};
        MessageDigest hash = MessageDigest.getInstance("SHA-256");
        hash.update(body);
        String digest = correct ? PreviewPack.digest(hash) : "invalid";
        String json = "{version:1,covers:{a:'" + digest + "',b:'" + digest + "'}}";
        try (ZipOutputStream zip = new ZipOutputStream(buf)) {
            zip.putNextEntry(new ZipEntry("index.json"));
            zip.write(json.getBytes("UTF-8"));
            for (String path : new String[] {"covers/a.jpg", "covers/b.jpg", "../escape.jpg"}) {
                zip.putNextEntry(new ZipEntry(path));
                zip.write(body);
            }
        }
        return new ByteArrayInputStream(buf.toByteArray());
    }

    @Test
    public void onlyImportAuthorizedNames() throws Exception {
        File cache = temp.newFolder();
        assertEquals(
                1,
                PreviewPack.install(
                        archive(true),
                        cache,
                        Collections.singleton("a"),
                        (file, side) -> assertEquals(640, side)));
        assertTrue(new File(cache, ".imported/covers-a.jpg").isFile());
        assertFalse(new File(cache, ".imported/covers-b.jpg").exists());
        assertFalse(new File(cache, "escape.jpg").exists());
    }

    @Test
    public void badDigestOrInvalidImageCannotPublish() throws Exception {
        File cache = temp.newFolder();
        assertThrows(
                IOException.class,
                () ->
                        PreviewPack.install(
                                archive(false),
                                cache,
                                Collections.singleton("a"),
                                (file, side) -> fail()));
        assertThrows(
                IOException.class,
                () ->
                        PreviewPack.install(
                                archive(true),
                                cache,
                                Collections.singleton("a"),
                                (file, side) -> {
                                    throw new IOException();
                                }));
        assertEquals(0, new File(cache, ".imported").list().length);
    }

    @Test
    public void localPackWhenAvailable() throws Exception {
        String root = System.getenv("HE_MOTION_AUDIT");
        if (root == null) return;
        File pack = new File(root, "../../motion-v3/previews-v1.zip");
        if (!pack.isFile()) return;
        Set<String> allowed = new HashSet<>(Arrays.asList(new File(root, "skins").list()));
        File cache = temp.newFolder();
        try (InputStream input = new FileInputStream(pack)) {
            int count =
                    PreviewPack.install(
                            input,
                            cache,
                            allowed,
                            (path, side) -> {
                                try (InputStream bytes = new FileInputStream(path)) {
                                    assertEquals(255, bytes.read());
                                    assertEquals(216, bytes.read());
                                }
                            });
            assertTrue(count > 0);
            System.out.println("verified covers=" + count);
        }
    }
}
