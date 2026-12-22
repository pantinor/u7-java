package ultima7;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import ultima7.GameData.Frame;
import ultima7.GameData.Palette;
import ultima7.GameData.ShapeRecord;

final class ClothMapView extends Group implements com.badlogic.gdx.utils.Disposable {

    private final Texture texture;
    private final Image backdrop, picture;
    private final int imageWidth, imageHeight;

    final int markerX, markerY;

    ClothMapView(Path sprites, Skin skin, Palette palette, int tileX, int tileY, boolean showLocation) throws IOException {
        List<byte[]> entries = GameDataLoader.readFlex(ByteBuffer.wrap(Files.readAllBytes(sprites)).order(ByteOrder.LITTLE_ENDIAN));
        if (entries.size() <= 22 || entries.get(22) == null) {
            throw new IOException("SPRITES.VGA has no cloth map");
        }
        byte[] data = entries.get(22);
        ShapeRecord map = new ShapeRecord(22, 0, data.length, data);
        map.decodeFrames();
        if (map.frames.length == 0) {
            throw new IOException("The cloth map has no frames");
        }
        Frame frame = map.frames[0];
        imageWidth = frame.width;
        imageHeight = frame.height;

        markerX = mapX(tileX);
        markerY = mapY(tileY);
        try {
            Pixmap image = frame.bi;
            for (int y = 0; y < imageHeight; y++) {
                for (int x = 0; x < imageWidth; x++) {
                    image.drawPixel(x, y, palette.rgb(frame.pixels.get(y * imageWidth + x) & 255));
                }
            }
            if (showLocation) {
                image.setColor(palette.rgb(50));
                image.fillRectangle(markerX, markerY - 2, 1, 5);
                image.fillRectangle(markerX - 2, markerY, 5, 1);
            }
            texture = new Texture(image);
        } finally {
            for (Frame decoded : map.frames) {
                decoded.bi.dispose();
            }
        }
        setName("cloth-map-view");
        setTouchable(Touchable.disabled);
        backdrop = new Image(skin.getDrawable("dim"));
        picture = new Image(texture);
        picture.setName("cloth-map-image");
        addActor(backdrop);
        addActor(picture);
    }

    static int mapX(int tileX) {
        return (int) Math.round(tileX / 16.05 + 5);
    }

    static int mapY(int tileY) {
        return (int) Math.round(tileY / 15.95 + 4);
    }

    void fit(float width, float height) {
        setBounds(0, 0, width, height);
        backdrop.setBounds(0, 0, width, height);
        float fit = Math.min(Math.max(1, width - 32) / imageWidth, Math.max(1, height - 32) / imageHeight);
        float scale = fit >= 1 ? Math.min(4, (float) Math.floor(fit)) : fit;
        picture.setBounds((width - imageWidth * scale) / 2, (height - imageHeight * scale) / 2,
                imageWidth * scale, imageHeight * scale);
    }

    @Override
    public void dispose() {
        remove();
        texture.dispose();
    }
}
