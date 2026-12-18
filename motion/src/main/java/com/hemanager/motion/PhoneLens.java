package com.hemanager.motion;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.PolygonSpriteBatch;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.esotericsoftware.spine.Slot;

import org.json.JSONArray;

/** Sample the phone's alpha mask in screen space, retaining Spine's per-slot blending. */
final class PhoneLens {
    private static final String VERTEX =
            """
            attribute vec4 a_position;
            attribute vec4 a_color;
            attribute vec2 a_texCoord0;
            uniform mat4 u_projTrans;
            varying vec4 v_color;
            varying vec2 v_uv;
            void main(){
                v_color=a_color;
                v_color.a*=255.0/254.0;
                v_uv=a_texCoord0;
                gl_Position=u_projTrans*a_position;
            }
            """;
    private static final String FRAGMENT =
            """
            #ifdef GL_ES
            precision mediump float;
            #endif
            varying vec4 v_color;
            varying vec2 v_uv;
            uniform sampler2D u_texture;
            uniform sampler2D u_mask;
            uniform vec4 u_rect;
            uniform float u_pma;
            void main(){
                vec2 xy=(gl_FragCoord.xy-u_rect.xy)/u_rect.zw;
                float alpha=texture2D(u_mask,vec2(xy.x,1.0-xy.y)).a;
                if(alpha<=0.0)discard;
                vec4 c=v_color*texture2D(u_texture,v_uv);
                gl_FragColor=vec4(c.rgb*mix(1.0,alpha,u_pma),c.a*alpha);
            }
            """;
    private ShaderProgram shader;
    private Texture mask, frame;
    private final Slot[] hidden;
    private final float[] alphas;

    PhoneLens(Rig main, JSONArray slots) {
        hidden = new Slot[slots == null ? 0 : slots.length()];
        alphas = new float[hidden.length];
        for (int i = 0; i < hidden.length; i++)
            hidden[i] = main.skeleton.findSlot(slots.optString(i));
        if (main.scene.mask == null) return;
        try {
            shader = new ShaderProgram(VERTEX, FRAGMENT);
            if (!shader.isCompiled()) throw new IllegalStateException(shader.getLog());
            mask = new Texture(new FileHandle(main.scene.mask));
            frame = new Texture(new FileHandle(main.scene.frame));
            mask.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
            frame.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        } catch (RuntimeException failure) {
            dispose();
            android.util.Log.w("HEMotion", "Phone mask unavailable, using scissor", failure);
        }
    }

    void drawMain(PolygonSpriteBatch batch, Rig main) {
        for (int i = 0; i < hidden.length; i++)
            if (hidden[i] != null) {
                alphas[i] = hidden[i].getColor().a;
                hidden[i].getColor().a = 0;
            }
        main.draw(batch);
        for (int i = 0; i < hidden.length; i++)
            if (hidden[i] != null) hidden[i].getColor().a = alphas[i];
    }

    void draw(PolygonSpriteBatch batch, Rig layer, int x, int y, int w, int h) {
        Gdx.gl.glEnable(GL20.GL_SCISSOR_TEST);
        Gdx.gl.glScissor(x, y, w, h);
        if (shader != null) {
            mask.bind(1);
            Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
            batch.setShader(shader);
            shader.bind();
            shader.setUniformi("u_mask", 1);
            shader.setUniformf("u_rect", x, y, w, h);
            shader.setUniformf("u_pma", layer.scene.pma ? 1f : 0f);
        }
        layer.drawLayer(batch, false);
        Gdx.gl.glDisable(GL20.GL_SCISSOR_TEST);
        if (shader != null) {
            batch.setShader(null);
            batch.setBlendFunction(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
            float scale = layer.camera.viewportWidth / Gdx.graphics.getWidth();
            batch.begin();
            batch.draw(
                    frame,
                    layer.camera.position.x - layer.camera.viewportWidth / 2 + x * scale,
                    layer.camera.position.y - layer.camera.viewportHeight / 2 + y * scale,
                    w * scale,
                    h * scale);
            batch.end();
        }
    }

    void dispose() {
        if (shader != null) shader.dispose();
        if (frame != null) frame.dispose();
        if (mask != null) mask.dispose();
        shader = null;
        frame = mask = null;
    }
}
