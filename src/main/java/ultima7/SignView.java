package ultima7;

import com.badlogic.gdx.Input;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.GlyphLayout;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Disposable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import ultima7.GameData.Frame;
import ultima7.GameData.ShapeRecord;

final class SignView extends Group implements Disposable {

    private final Texture texture;
    private final Image dim, picture;
    private final List<Label> lines = new ArrayList<>();
    private final int imageWidth, imageHeight, originX, originY;
    private final int[] area;
    private final float textScale, lineHeight;
    private final Runnable closed;
    private boolean disposed;

    SignView(GameData.Palette palette, Path gumps, Skin skin, SignText sign, Runnable closed) throws IOException {
        this.closed = closed;
        area = SignText.area(sign.gump);
        List<byte[]> entries = GameDataLoader.readFlex(ByteBuffer.wrap(Files.readAllBytes(gumps)).order(ByteOrder.LITTLE_ENDIAN));
        if (entries.size() <= sign.gump || entries.get(sign.gump) == null) {
            throw new IOException("Missing sign gump " + sign.gump);
        }
        byte[] bytes = entries.get(sign.gump);
        ShapeRecord record = new ShapeRecord(sign.gump, 0, bytes.length, bytes);
        record.decodeFrames();
        if (record.frames.length == 0) {
            throw new IOException("Empty sign gump " + sign.gump);
        }
        Frame frame = record.frames[0];
        imageWidth = frame.width;
        imageHeight = frame.height;
        originX = frame.xleft;
        originY = frame.yabove;
        try {
            for (int y = 0; y < imageHeight; y++) {
                for (int x = 0; x < imageWidth; x++) {
                    frame.bi.drawPixel(x, y, palette.rgb(frame.pixels.get(y * imageWidth + x) & 255));
                }
            }
            texture = new Texture(frame.bi);
        } finally {
            for (Frame f : record.frames) {
                f.bi.dispose();
            }
        }
        setName("sign-view");
        setTouchable(Touchable.enabled);
        dim = new Image(skin.getDrawable("dim"));
        dim.setTouchable(Touchable.disabled);
        addActor(dim);
        picture = new Image(texture);
        picture.setName("sign-picture");
        picture.setTouchable(Touchable.disabled);
        addActor(picture);
        Color textColor = new Color(sign.gump == 49 ? 0xffedb8ff : 0x302414ff);
        Label.LabelStyle style = new Label.LabelStyle(skin.getFont("font24"), textColor);
        GlyphLayout layout = new GlyphLayout();
        float widest = 1;
        for (int i = 0; i < sign.lines.size(); i++) {
            String text = sign.lines.get(i);
            layout.setText(style.font, text);
            widest = Math.max(widest, layout.width);
            Label line = new Label(text, style);
            line.setName("sign-line-" + i);
            line.setAlignment(Align.center);
            line.setTouchable(Touchable.disabled);
            lines.add(line);
            addActor(line);
        }
        lineHeight = style.font.getLineHeight();
        textScale = Math.min(1, Math.min((area[2] - 12) * 3f / widest, area[3] * 3f / ((lines.size() + 1) * lineHeight)));
        addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent e, float x, float y) {
                closed.run();
            }
        });
    }

    boolean keyDown(int key) {
        if (key == Input.Keys.ESCAPE || key == Input.Keys.ENTER || key == Input.Keys.NUMPAD_ENTER || key == Input.Keys.SPACE) {
            closed.run();
        }
        return true;
    }

    void fit(float width, float height) {
        setBounds(0, 0, width, height);
        dim.setBounds(0, 0, width, height);
        float scale = Math.min(3, Math.min(Math.max(1, width - 32) / imageWidth, Math.max(1, height - 32) / imageHeight));
        float x = (width - imageWidth * scale) / 2, y = (height - imageHeight * scale) / 2;
        picture.setBounds(x, y, imageWidth * scale, imageHeight * scale);
        float textX = x + (originX + area[0] + 6) * scale, top = y + (imageHeight - originY - area[1]) * scale;
        float rowHeight = area[3] * scale / (lines.size() + 1), textHeight = lineHeight * textScale * scale / 3;
        for (int i = 0; i < lines.size(); i++) {
            Label line = lines.get(i);
            line.setFontScale(textScale * scale / 3);
            line.setBounds(textX, top - (i + 1) * rowHeight - textHeight / 2, (area[2] - 12) * scale, textHeight);
        }
    }

    @Override
    public void dispose() {
        if (!disposed) {
            disposed = true;
            remove();
            texture.dispose();
        }
    }
}
