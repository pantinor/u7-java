package ultima7;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import ultima7.GameData.Frame;
import ultima7.GameData.Palette;
import ultima7.GameData.Xform;

final class IndexedSurface {

    static final int FIRST_TRANSLUCENT = 238;
    final int width;
    final int height;
    private final byte[] pixels;
    private int[] highlighted;
    private boolean hasHighlights;
    private final List<Xform> transforms;
    private int originX;
    private int originY;

    IndexedSurface(int width, int height, List<Xform> transforms) {
        this.width = width;
        this.height = height;
        this.pixels = new byte[width * height];
        this.transforms = transforms;
    }

    void reset(int worldX, int worldY) {
        originX = worldX;
        originY = worldY;
        Arrays.fill(pixels, (byte) 0);
        hasHighlights = false;
    }

    void draw(Frame frame, int worldX, int worldY, boolean translucent) {
        draw(frame, worldX, worldY, translucent, false);
    }

    void draw(Frame frame, int worldX, int worldY, boolean translucent, boolean highlight) {
        draw(frame, worldX, worldY, translucent, highlight, 0);
    }

    void draw(Frame frame, int worldX, int worldY, boolean translucent, boolean highlight, int outline) {
        draw(frame, worldX, worldY, translucent, highlight, outline, false);
    }

    void draw(Frame frame, int worldX, int worldY, boolean translucent, boolean highlight, int outline, boolean invisible) {
        if ((highlight || outline != 0) && !hasHighlights) {
            if (highlighted == null) highlighted = new int[pixels.length];
            else Arrays.fill(highlighted, 0);
            hasHighlights = true;
        }
        int left = Math.max(0, originX - worldX);
        int top = Math.max(0, originY - worldY);
        int right = Math.min(frame.width, originX + width - worldX);
        int bottom = Math.min(frame.height, originY + height - worldY);
        for (int y = top; y < bottom; y++) {
            int src = y * frame.width + left;
            int dest = (worldY + y - originY) * width + worldX + left - originX;
            for (int x = left; x < right; x++, src++, dest++) {
                int color = frame.pixels.get(src) & 255;
                if (color == GameData.Palette.TRANSPARENT_INDEX) {
                    continue;
                }
                // Exult paints invisible party silhouettes with XFORM.TBL entry zero.
                if (invisible || translucent && color >= FIRST_TRANSLUCENT) {
                    int table = invisible ? 0 : 254 - color;
                    Xform transform = table < transforms.size() ? transforms.get(table) : null;
                    if (transform != null) {
                        pixels[dest] = transform.outputIndices[pixels[dest] & 255];
                    }
                } else {
                    pixels[dest] = (byte) color;
                }
                // Opaque foreground sprites cover items, but glass leaves them visible.
                if (hasHighlights && (highlight || outline != 0 || !translucent || color < FIRST_TRANSLUCENT)) {
                    highlighted[dest] = highlight ? 0x39ff14ff
                            : outline != 0 && edge(frame, src, x, y) ? outline : 0;
                }
            }
        }
    }

    private static boolean edge(Frame frame, int src, int x, int y) {
        int transparent = GameData.Palette.TRANSPARENT_INDEX;
        return x == 0 || y == 0 || x == frame.width - 1 || y == frame.height - 1
                || (frame.pixels.get(src - 1) & 255) == transparent || (frame.pixels.get(src + 1) & 255) == transparent
                || (frame.pixels.get(src - frame.width) & 255) == transparent
                || (frame.pixels.get(src + frame.width) & 255) == transparent;
    }

    void writeColors(int[] colors, java.nio.IntBuffer destination) {
        destination.clear();
        if (!hasHighlights) {
            for (byte index : pixels) destination.put(colors[index & 255]);
            return;
        }
        for (int i = 0; i < pixels.length; i++) {
            destination.put(highlighted[i] != 0 ? highlighted[i] : colors[pixels[i] & 255]);
        }
    }

    int pixelAt(int worldX, int worldY) {
        return pixels[(worldY - originY) * width + worldX - originX] & 255;
    }

    void copySpriteColors(Frame frame, int worldX, int worldY, Palette palette, ByteBuffer rgba) {
        for (int y = 0; y < frame.height; y++) {
            for (int x = 0; x < frame.width; x++) {
                int color = 0;
                int sx = worldX + x - originX;
                int sy = worldY + y - originY;
                if ((frame.pixels.get(y * frame.width + x) & 255) != GameData.Palette.TRANSPARENT_INDEX
                        && sx >= 0 && sx < width && sy >= 0 && sy < height) {
                    color = palette.rgb(pixels[sy * width + sx] & 255);
                }
                int offset = (y * frame.width + x) * 4;
                rgba.put(offset, (byte) (color >>> 24));
                rgba.put(offset + 1, (byte) (color >>> 16));
                rgba.put(offset + 2, (byte) (color >>> 8));
                rgba.put(offset + 3, (byte) color);
            }
        }
    }
}
