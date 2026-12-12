package ultima7;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.WidgetGroup;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.TimeUtils;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import ultima7.Constants.Frame;
import ultima7.Constants.Record;

/** Interactive original cloth map, with letterboxing excluded from coordinate picking. */
final class GoToMap extends WidgetGroup implements Disposable {
    @FunctionalInterface interface Selection { void select(int x, int y, boolean teleport); }
    private final Texture texture;
    private final Image image;
    private final Group current, target;
    private final int imageWidth, imageHeight, currentX, currentY;
    private int targetX, targetY;
    private long lastClick;
    private float lastX, lastY;

    GoToMap(Path file, Skin skin, int x, int y, Selection selection) throws IOException {
        List<byte[]> entries = Constants.readFlex(ByteBuffer.wrap(Files.readAllBytes(file)).order(ByteOrder.LITTLE_ENDIAN));
        if (entries.size() <= 22 || entries.get(22) == null) throw new IOException("SPRITES.VGA has no cloth map");
        byte[] bytes = entries.get(22);
        Record record = new Record(22, 0, bytes.length, bytes);
        record.decodeFrames();
        if (record.frames.length == 0) throw new IOException("Empty cloth map");
        Frame frame = record.frames[0]; imageWidth = frame.width; imageHeight = frame.height;
        try {
            for (int yy = 0; yy < imageHeight; yy++) for (int xx = 0; xx < imageWidth; xx++)
                frame.bi.drawPixel(xx, yy, Constants.palettes.get(Constants.PALETTE_DAY).rgb(frame.pixels.get(yy * imageWidth + xx) & 255));
            texture = new Texture(frame.bi);
        } finally { for (Frame f : record.frames) f.bi.dispose(); }
        currentX = x; currentY = y; targetX = x; targetY = y;
        setName("goto-map"); setTouchable(Touchable.enabled);
        image = new Image(texture); image.setName("goto-map-image"); image.setTouchable(Touchable.disabled); addActor(image);
        current = marker(skin, Color.WHITE, "goto-map-current");
        target = marker(skin, new Color(0xe52d27ff), "goto-map-target");
        addActor(current); addActor(target);
        addListener(new ClickListener() {
            @Override public void clicked(InputEvent event, float x, float y) {
                if (x < image.getX() || x >= image.getRight() || y < image.getY() || y >= image.getTop()) {
                    lastClick = 0; return;
                }
                int tileX = WorldMapProjection.tileX((x - image.getX()) * imageWidth / image.getWidth());
                int tileY = WorldMapProjection.tileY((image.getTop() - y) * imageHeight / image.getHeight());
                if (tileX < 0 || tileY < 0) { lastClick = 0; return; }
                long now = TimeUtils.nanoTime();
                float dx = x - lastX, dy = y - lastY;
                boolean twice = lastClick != 0 && now - lastClick <= 350_000_000L && dx * dx + dy * dy <= 36;
                lastClick = twice ? 0 : now; lastX = x; lastY = y;
                selection.select(tileX, tileY, twice);
            }
        });
    }

    private Group marker(Skin skin, Color color, String name) {
        Group marker = new Group(); marker.setName(name); marker.setTouchable(Touchable.disabled);
        marker.addActor(new Image(skin.newDrawable("white", color)));
        marker.addActor(new Image(skin.newDrawable("white", color)));
        return marker;
    }

    void target(int x, int y) {
        targetX = x; targetY = y;
        target.setVisible(x >= 0 && x < Constants.MAP_TILE_WIDTH && y >= 0 && y < Constants.MAP_TILE_HEIGHT);
        invalidate();
    }

    @Override public void layout() {
        float scale = Math.min(getWidth() / imageWidth, getHeight() / imageHeight);
        if (scale >= 1) scale = (float) Math.floor(scale);
        image.setBounds(Math.round((getWidth() - imageWidth * scale) / 2), Math.round((getHeight() - imageHeight * scale) / 2), imageWidth * scale, imageHeight * scale);
        place(current, currentX, currentY, scale);
        if (target.isVisible()) place(target, targetX, targetY, scale);
    }

    private void place(Group marker, int x, int y, float scale) {
        float px = image.getX() + Math.round(WorldMapProjection.mapX(x)) * scale;
        float py = image.getTop() - Math.round(WorldMapProjection.mapY(y)) * scale;
        marker.setPosition(px, py);
        marker.getChildren().get(0).setBounds(-2 * scale, -scale / 2, 5 * scale, scale);
        marker.getChildren().get(1).setBounds(-scale / 2, -2 * scale, scale, 5 * scale);
    }

    @Override public float getPrefWidth() { return imageWidth * 3; }
    @Override public float getPrefHeight() { return imageHeight * 3; }
    @Override public void dispose() { texture.dispose(); }
}
