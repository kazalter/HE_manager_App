package com.hemanager.motion;

import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.TextureData;
import com.badlogic.gdx.graphics.g2d.TextureAtlas;
import com.badlogic.gdx.graphics.g2d.TextureAtlas.TextureAtlasData.Page;

/**
 * Atlas rectangles, trim offsets and mesh UVs are in the packer's coordinate system. Unity may
 * resample each axis of a full page independently. Both TextureRegion and
 * MeshAttachment.updateRegion() divide by Texture dimensions. Keep those logical dimensions here,
 * while GL upload and memory accounting use the physical TextureData.
 */
public final class AtlasTexture extends Texture {
    private final int width, height;

    public AtlasTexture(Page page, TextureData data) {
        super(data);
        width = Math.round(page.width);
        height = Math.round(page.height);
    }

    @Override
    public int getWidth() {
        return width > 0 ? width : super.getWidth();
    }

    @Override
    public int getHeight() {
        return height > 0 ? height : super.getHeight();
    }

    public static TextureAtlas pack(TextureAtlas.TextureAtlasData pages) {
        // libGDX sets rotate only for 90 degrees. Both quarter turns swap the packed axes.
        for (var region : pages.getRegions()) if (region.degrees == 270) region.rotate = true;
        return new TextureAtlas(pages);
    }

    static long bytes(Texture texture) {
        TextureData data = texture.getTextureData();
        return 4L * data.getWidth() * data.getHeight();
    }
}
