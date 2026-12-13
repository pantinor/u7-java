package ultima7;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.Cursor;
import com.badlogic.gdx.graphics.Pixmap;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.Map;
import ultima7.GameData.Frame;
import ultima7.GameData.Palette;
import ultima7.GameData.ShapeRecord;

final class MovementCursor implements com.badlogic.gdx.utils.Disposable {

    private final Map<Direction, Cursor> arrows = new EnumMap<>(Direction.class);
    private Cursor hand;
    private Cursor greenSelect;
    private Cursor active;

    MovementCursor(Path file, Palette palette) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        ShapeRecord pointers = new ShapeRecord(0, 0, bytes.length, bytes);
        pointers.decodeFrames();
        try {
            hand = create(pointers.frames[0], palette);
            greenSelect = create(pointers.frames[2], palette);
            for (Direction direction : Direction.values()) {
                arrows.put(direction, create(pointers.frames[8 + direction.compassIndex], palette));
            }
        } catch (RuntimeException exception) {
            dispose();
            throw exception;
        } finally {
            for (Frame frame : pointers.frames) {
                frame.bi.dispose();
            }
        }
    }

    static Pixmap pixels(Frame frame, Palette palette) {
        // The current map scale is 2x; these original pointers all fit a 32x32 hardware cursor.
        Pixmap image = new Pixmap(32, 32, Pixmap.Format.RGBA8888);
        image.setBlending(Pixmap.Blending.None);
        for (int y = 0; y < frame.height; y++) {
            for (int x = 0; x < frame.width; x++) {
                int color = palette.rgb(frame.pixels.get(y * frame.width + x) & 255);
                for (int dy = 0; dy < 2; dy++) {
                    for (int dx = 0; dx < 2; dx++) {
                        image.drawPixel(x * 2 + dx, y * 2 + dy, color);
                    }
                }
            }
        }
        return image;
    }

    private static Cursor create(Frame frame, Palette palette) {
        Pixmap image = pixels(frame, palette);
        try {
            return Gdx.graphics.newCursor(image, frame.xleft * 2, frame.yabove * 2);
        } finally {
            image.dispose();
        }
    }

    void show(Direction direction, boolean insideMap, boolean canGrab) {
        if (!insideMap) {
            reset();
            return;
        }
        Cursor next = canGrab ? greenSelect : direction == null ? hand : arrows.get(direction);
        if (next != active) {
            Gdx.graphics.setCursor(next);
            active = next;
        }
    }

    void reset() {
        if (active != null) {
            Gdx.graphics.setSystemCursor(Cursor.SystemCursor.Arrow);
            active = null;
        }
    }

    @Override
    public void dispose() {
        reset();
        for (Cursor cursor : arrows.values()) {
            cursor.dispose();
        }
        arrows.clear();
        if (greenSelect != null) {
            greenSelect.dispose();
            greenSelect = null;
        }
        if (hand != null) {
            hand.dispose();
            hand = null;
        }
    }
}
