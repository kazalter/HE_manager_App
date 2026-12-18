package com.hemanager.motion;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.graphics.g2d.PolygonSpriteBatch;
import com.badlogic.gdx.graphics.glutils.FrameBuffer;

import java.io.File;
import java.util.concurrent.ExecutorService;

/** Make a local gallery preview from a successfully opened rig, never from an atlas sheet. */
final class Cover {
    static void capture(Rig rig, PolygonSpriteBatch batch, Library library, ExecutorService io) {
        try {
            File file = library.cover(rig.scene.id);
            if (file.isFile() && file.lastModified() >= rig.scene.json.lastModified()) return;
            FrameBuffer buffer = new FrameBuffer(Pixmap.Format.RGBA8888, 384, 240, false);
            Pixmap pixels;
            try {
                buffer.begin();
                Gdx.gl.glClearColor(.055f, .088f, .13f, 1);
                Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
                rig.resize(384, 240);
                rig.draw(batch);
                pixels = Pixmap.createFromFrameBuffer(0, 0, 384, 240);
            } finally {
                buffer.end();
                buffer.dispose();
                rig.resize(Gdx.graphics.getWidth(), Gdx.graphics.getHeight());
            }
            try {
                io.execute(
                        () -> {
                            File tmp = null;
                            try {
                                File parent = file.getParentFile();
                                if (!parent.isDirectory() && !parent.mkdirs()) return;
                                tmp = File.createTempFile("cover", ".tmp", parent);
                                PixmapIO.writePNG(new FileHandle(tmp), pixels, 3, true);
                                if (!tmp.renameTo(file)) tmp.delete();
                            } catch (Exception ignored) {
                                if (tmp != null) tmp.delete();
                            } finally {
                                pixels.dispose();
                            }
                        });
            } catch (java.util.concurrent.RejectedExecutionException closed) {
                pixels.dispose();
            }
        } catch (Exception ignored) {
            android.util.Log.w("HEMotion", "Preview unavailable");
        }
    }
}
