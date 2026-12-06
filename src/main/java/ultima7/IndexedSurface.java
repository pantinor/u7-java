package ultima7;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import ultima7.Constants.Frame;
import ultima7.Constants.Palette;
import ultima7.Constants.Xform;

/**
 * Indexed background used to resolve the game's destination-dependent
 * glass/effect colors.
 */
final class IndexedSurface {

    // Exult uses 17 original transforms: source colors 238..254, in reverse archive order.
    static final int FIRST_TRANSLUCENT = 238;
    final int width;
    final int height;
    private final byte[] pixels;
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
    }

    void draw(Frame frame, int worldX, int worldY, boolean translucent) {
        int left = Math.max(0, originX - worldX);
        int top = Math.max(0, originY - worldY);
        int right = Math.min(frame.width, originX + width - worldX);
        int bottom = Math.min(frame.height, originY + height - worldY);
        for (int y = top; y < bottom; y++) {
            int src = y * frame.width + left;
            int dest = (worldY + y - originY) * width + worldX + left - originX;
            for (int x = left; x < right; x++, src++, dest++) {
                int color = frame.pixels.get(src) & 255;
                if (color == Constants.TRANSPARENT_INDEX) {
                    continue;
                }
                if (translucent && color >= FIRST_TRANSLUCENT) {
                    int table = 254 - color;
                    Xform transform = table < transforms.size() ? transforms.get(table) : null;
                    // Exult treats absent transform slots as identity mappings.
                    if (transform != null) {
                        pixels[dest] = transform.outputIndices[pixels[dest] & 255];
                    }
                } else {
                    pixels[dest] = (byte) color;
                }
            }
        }
    }

    int pixelAt(int worldX, int worldY) {
        return pixels[(worldY - originY) * width + worldX - originX] & 255;
    }

    /**
     * Extract just this sprite after composition; its omitted pixels remain
     * transparent.
     */
    void copySpriteColors(Frame frame, int worldX, int worldY, Palette palette, ByteBuffer rgba) {
        for (int y = 0; y < frame.height; y++) {
            for (int x = 0; x < frame.width; x++) {
                int color = 0;
                int sx = worldX + x - originX;
                int sy = worldY + y - originY;
                if ((frame.pixels.get(y * frame.width + x) & 255) != Constants.TRANSPARENT_INDEX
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
