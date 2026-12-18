package com.hemanager.motion;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.PolygonSpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShapeRenderer;
import com.badlogic.gdx.math.Matrix4;

import java.io.File;
import java.util.concurrent.ExecutorService;

/** Behind the entire stage. No screen readback, extra framebuffer or change to the Spine camera. */
final class Backdrop {
    private final MotionActivity owner;
    private final Library library;
    private final ExecutorService io;
    private final Matrix4 projection = new Matrix4().setToOrtho2D(0, 0, 1, 1);
    private final Color a = new Color(0x172139ff),
            b = new Color(0x302338ff),
            c = new Color(0x4d465aff),
            d = new Color(0x284458ff);
    private Texture image;
    private boolean dark;
    private int generation;

    Backdrop(MotionActivity owner, Library library, ExecutorService io) {
        this.owner = owner;
        this.library = library;
        this.io = io;
    }

    void select(String key) {
        dispose();
        dark = "dark".equals(key);
        if (!library.hasBackdrop(key)) return;
        int request = generation;
        io.execute(
                () -> {
                    try {
                        File file = library.backdrop(key);
                        owner.postRunnable(
                                () -> {
                                    if (request != generation) return;
                                    try {
                                        image = new Texture(new FileHandle(file));
                                        image.setFilter(
                                                Texture.TextureFilter.Linear,
                                                Texture.TextureFilter.Linear);
                                        owner.trace("background ready " + key);
                                    } catch (RuntimeException error) {
                                        dispose();
                                        owner.notice("背景无法显示，已使用柔光");
                                    }
                                });
                    } catch (Exception unavailable) {
                        owner.postRunnable(
                                () -> {
                                    if (request == generation) owner.notice("背景暂不可用，已使用柔光");
                                });
                    }
                });
    }

    void draw(PolygonSpriteBatch batch, ShapeRenderer shapes, float aspect) {
        if (dark) return;
        if (image == null) {
            shapes.setProjectionMatrix(projection);
            shapes.begin(ShapeRenderer.ShapeType.Filled);
            shapes.rect(0, 0, 1, 1, a, b, c, d);
            shapes.end();
            return;
        }
        float ratio = (float) image.getWidth() / image.getHeight() / aspect;
        float width = Math.max(1, ratio), height = Math.max(1, 1 / ratio);
        batch.setProjectionMatrix(projection);
        batch.disableBlending();
        batch.setColor(.56f, .57f, .62f, 1);
        batch.begin();
        batch.draw(image, (1 - width) / 2, (1 - height) / 2, width, height);
        batch.end();
        batch.setColor(Color.WHITE);
        batch.enableBlending();
    }

    void dispose() {
        generation++;
        if (image != null) image.dispose();
        image = null;
    }
}
