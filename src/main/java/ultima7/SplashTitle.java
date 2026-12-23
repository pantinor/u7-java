package ultima7;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture.TextureFilter;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.PixmapPacker;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator.FreeTypeFontParameter;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Disposable;

final class SplashTitle implements Disposable {

    private static final String TITLE = "Ultima VII";
    private static final String SUBTITLE = "The Black Gate and the Forge of Virtue";
    private final BitmapFont title, subtitle;

    SplashTitle(Group artwork) {
        FreeTypeFontGenerator generator = new FreeTypeFontGenerator(Gdx.files.classpath("fonts/ultima.ttf"));
        try {
            title = titleFont(generator);
            FreeTypeFontParameter small = new FreeTypeFontParameter();
            small.characters = SUBTITLE;
            small.size = 58;
            small.spaceX = 3;
            small.color = new Color(0xd4e2ffff);
            small.borderColor = new Color(0x080a28ff);
            small.borderWidth = 1.5f;
            small.shadowOffsetY = 2;
            small.minFilter = small.magFilter = TextureFilter.Linear;
            subtitle = generator.generateFont(small);
        } finally {
            generator.dispose();
        }
        // Center each line on the jewel, above and below the painted divider.
        addLine(artwork, "start-title", TITLE, title, 906, 148, 115);
        addLine(artwork, "start-subtitle", SUBTITLE, subtitle, 864, 35, 305);
    }

    private static void addLine(Group artwork, String name, String text, BitmapFont font,
            int width, int capHeight, int centerY) {
        Label line = new Label(text, new Label.LabelStyle(font, Color.WHITE));
        line.setName(name);
        line.setTouchable(Touchable.disabled);
        line.setFontScale(width / line.getPrefWidth(), capHeight / font.getCapHeight());
        line.setSize(width, capHeight);
        line.setPosition(791, artwork.getHeight() - centerY, Align.center);
        artwork.addActor(line);
    }

    private static BitmapFont titleFont(FreeTypeFontGenerator generator) {
        FreeTypeFontParameter large = new FreeTypeFontParameter();
        large.characters = TITLE;
        large.size = 246;
        large.spaceX = 9;
        large.borderWidth = 3.5f;
        large.shadowOffsetY = 5;
        // FreeType supplies the face and outline coverage in separate color channels.
        large.color = Color.RED;
        large.borderColor = Color.GREEN;
        large.shadowColor = new Color(0x000000bb);
        large.packer = new PixmapPacker(1024, 1024, Pixmap.Format.RGBA8888, 2, false);
        try {
            var data = generator.generateData(large);
            data.getGlyph(' ').xadvance = 36;
            BitmapFont.Glyph cap = data.getGlyph('U');
            TITLE.chars().distinct().filter(c -> c != ' ').forEach(c -> {
                BitmapFont.Glyph glyph = data.getGlyph((char) c);
                Pixmap page = large.packer.getPages().get(glyph.page).getPixmap();
                shade(page, glyph, cap);
            });
            Array<TextureRegion> pages = new Array<>();
            large.packer.updateTextureRegions(pages, TextureFilter.Linear, TextureFilter.Linear, false);
            BitmapFont font = new BitmapFont(data, pages, false);
            font.setOwnsTexture(true);
            return font;
        } finally {
            large.packer.dispose();
        }
    }

    private static void shade(Pixmap page, BitmapFont.Glyph glyph, BitmapFont.Glyph cap) {
        page.setBlending(Pixmap.Blending.None);
        Color face = new Color(), edge = new Color();
        Color blue = new Color(0x142471ff), silver = new Color(0xf1f8ffff);
        // Align the gradient to the cap height so short letters share the same baseline.
        int offset = cap.yoffset + cap.height - glyph.yoffset - glyph.height;
        for (int y = 0; y < glyph.height; y++) {
            float t = Math.max(0, Math.min(1, (offset + y) / (cap.height - 10f)));
            face.set(0x000008ff).lerp(blue, t * (.45f + .55f * t));
            float highlight = Math.max(0, 1 - Math.abs(y - 3) / 10f);
            edge.set(0x4564adff).lerp(silver, Math.max(highlight, (float) Math.pow(Math.abs(2 * t - 1), 3)));
            for (int x = glyph.srcX; x < glyph.srcX + glyph.width; x++) {
                int mask = page.getPixel(x, glyph.srcY + y);
                float fill = (mask >>> 24) / 255f, rim = (mask >>> 16 & 255) / 255f;
                page.drawPixel(x, glyph.srcY + y, Color.rgba8888(
                        face.r * fill + edge.r * rim, face.g * fill + edge.g * rim,
                        face.b * fill + edge.b * rim, (mask & 255) / 255f));
            }
        }
    }

    @Override
    public void dispose() {
        title.dispose();
        subtitle.dispose();
    }
}
