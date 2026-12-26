package ultima7;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Rectangle;
import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import ultima7.GameData.ObjectEntry;
import com.badlogic.gdx.utils.Disposable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import ultima7.GameData.Frame;
import ultima7.GameData.ShapeRecord;

public final class ChunkPalette implements Disposable {

    public static final Path DEFAULT_DIRECTORY = GameDataLoader.STATIC_DIR;
    private final GameData art;
    private final ByteBuffer tiles;
    private final Texture[] previews;
    private final Texture[] groundTextures;
    private final Map<Integer, List<Integer>> scenery = new HashMap<>();
    private final int[] colors;
    private final ObjectRendering ordering;
    private final Map<Integer, Sprite> sprites = new HashMap<>();
    private Sprite outlined;
    private int outlineRadius;
    private TextureRegion outline;

    public ChunkPalette(Path directory) throws IOException {
        tiles = ByteBuffer.wrap(Files.readAllBytes(directory.resolve("U7CHUNKS"))).order(ByteOrder.LITTLE_ENDIAN);
        if (tiles.capacity() == 0 || tiles.capacity() % 512 != 0) {
            throw new IOException("Invalid U7CHUNKS size");
        }
        previews = new Texture[tiles.capacity() / 512];
        groundTextures = new Texture[previews.length];
        colors = new int[previews.length];
        art = new GameData(directory, new byte[0]);
        ordering = new ObjectRendering(art.records, true);
        try {
            GameDataLoader.loadTerrainArt(art);
        } catch (IOException | RuntimeException failure) {
            art.dispose();
            throw failure;
        }
    }

    public int[] shapes() {
        return art.records.stream().filter(r -> r.num < 1024 && !r.isRawChunkBits() && r.frames.length > 0)
                .mapToInt(r -> r.num).toArray();
    }

    public Shapes.ShapeClass kind(int shape) {
        return art.records.get(shape).getShapeClass();
    }

    public int frames(int shape) {
        return shape >= art.records.size() ? 0 : Math.min(32, art.records.get(shape).frames.length);
    }

    public static final class Sprite {
        public final TextureRegion image;
        public final int left, above, width, depth, height;
        public final boolean solid;
        private final Frame frame;

        private Sprite(ShapeRecord record, int number) {
            frame = record.frame(number);
            image = frame.texture;
            left = frame.xleft;
            above = frame.yabove;
            width = record.get3dXtiles(number);
            depth = record.get3dYtiles(number);
            height = record.get3dHeight();
            solid = record.isSolid();
        }

        public boolean contains(int x, int y) {
            return x >= 0 && y >= 0 && x < frame.width && y < frame.height
                    && (frame.bi.getPixel(x, y) & 255) != 0;
        }
    }

    public Sprite sprite(int shape, int frame) {
        return sprites.computeIfAbsent(shape * 64 + frame, k -> new Sprite(art.records.get(shape), frame));
    }

    /** Cache only the hovered silhouette, padded to include its outer edges. */
    public TextureRegion outline(Sprite sprite, int radius) {
        if (outlined == sprite && outlineRadius == radius) return outline;
        int w = sprite.image.getRegionWidth(), h = sprite.image.getRegionHeight();
        Pixmap mask = new Pixmap(w + 2 * radius, h + 2 * radius, Pixmap.Format.RGBA8888);
        try {
            mask.setBlending(Pixmap.Blending.None);
            mask.setColor(1, 1, 1, 1);
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    if (sprite.contains(x, y) && (!sprite.contains(x - 1, y) || !sprite.contains(x + 1, y)
                            || !sprite.contains(x, y - 1) || !sprite.contains(x, y + 1))) {
                        mask.fillCircle(x + radius, y + radius, radius);
                    }
                }
            }
            for (int y = 0; y < h; y++) {
                for (int x = 0; x < w; x++) {
                    if (sprite.contains(x, y)) mask.drawPixel(x + radius, y + radius, 0);
                }
            }
            TextureRegion next = new TextureRegion(new Texture(mask));
            if (outline != null) outline.getTexture().dispose();
            outline = next;
            outlined = sprite;
            outlineRadius = radius;
            return outline;
        } finally {
            mask.dispose();
        }
    }

    public List<ObjectEntry> order(List<ObjectEntry> items, Rectangle view, int ceiling) {
        return ordering.orderObjects(items, 0, view, ceiling + 1);
    }

    public int size() {
        return previews.length;
    }

    public int overviewColor(int id) {
        if (colors[id] != 0) {
            return colors[id];
        }
        int r = 0, g = 0, b = 0, count = 0;
        for (int i = 0; i < 256; i++) {
            int tile = tiles.getShort(id * 512 + i * 2);
            ShapeRecord shape = art.records.get(tile & 1023);
            int index = (tile >> 10) & 31;
            if (!shape.isRawChunkBits() || index >= shape.frames.length) {
                continue;
            }
            int pixel = shape.frames[index].bi.getPixel(i % 8, (i / 16) % 8);
            r += pixel >>> 24;
            g += (pixel >>> 16) & 255;
            b += (pixel >>> 8) & 255;
            count++;
        }
        colors[id] = count == 0 ? 0x202020ff
                : (r / count << 24) | (g / count << 16) | (b / count << 8) | 255;
        return colors[id];
    }

    public Texture preview(int id) {
        return texture(id, previews, true);
    }

    public Texture ground(int id) {
        return texture(id, groundTextures, false);
    }

    // Let the editor order scenery alongside IFIX without clipping sprites at chunk edges.
    public void addScenery(List<ObjectEntry> items, int id, int cx, int cy) {
        List<Integer> offsets = scenery.computeIfAbsent(id, key -> {
            List<Integer> result = new ArrayList<>();
            for (int i = 0; i < 256; i++) {
                int tile = tiles.getShort(key * 512 + i * 2);
                ShapeRecord shape = art.records.get(tile & 1023);
                if (!shape.isRawChunkBits() && ((tile >> 10) & 31) < shape.frames.length) result.add(i);
            }
            return result;
        });
        if (offsets.isEmpty()) return;
        GameData.Chunk chunk = new GameData.Chunk(cx / 16, cy / 16, cx % 16, cy % 16, id, null);
        for (int i : offsets) {
            int tile = tiles.getShort(id * 512 + i * 2);
            ObjectEntry entry = new ObjectEntry();
            entry.currentChunk = chunk;
            entry.tx = i % 16;
            entry.ty = i / 16;
            entry.shapeIndex = tile & 1023;
            entry.frameIndex = (tile >> 10) & 31;
            items.add(entry);
        }
    }

    public static int tileX(ObjectEntry item) {
        return item.currentChunk.sx * 256 + item.currentChunk.cx * 16 + item.tx;
    }

    public static int tileY(ObjectEntry item) {
        return item.currentChunk.sy * 256 + item.currentChunk.cy * 16 + item.ty;
    }

    private Texture texture(int id, Texture[] cache, boolean includeSprites) {
        if (cache[id] == null) {
            Pixmap image = new Pixmap(128, 128, Pixmap.Format.RGBA8888);
            try {
                render(id, image, includeSprites);
                cache[id] = new Texture(image);
            } finally {
                image.dispose();
            }
        }
        return cache[id];
    }

    private void render(int id, Pixmap image, boolean includeSprites) {
        Frame ground = null;
        for (int i = 0; i < 256 && ground == null; i++) {
            int tile = tiles.getShort(id * 512 + i * 2);
            ShapeRecord shape = art.records.get(tile & 1023);
            int index = (tile >> 10) & 31;
            if (shape.isRawChunkBits() && index < shape.frames.length) ground = shape.frames[index];
        }
        for (int pass = 0; pass < (includeSprites ? 2 : 1); pass++) {
            for (int i = 0; i < 256; i++) {
                int tile = tiles.getShort(id * 512 + i * 2) & 0xffff;
                ShapeRecord shape = art.records.get(tile & 1023);
                int index = (tile >> 10) & 31;
                if (index >= shape.frames.length) {
                    continue;
                }
                Frame frame = shape.frames[index];
                int x = i % 16 * 8, y = i / 16 * 8;
                if (pass == 0) {
                    if (shape.isRawChunkBits()) {
                        ground = frame;
                    }
                    if (ground != null) {
                        image.drawPixmap(ground.bi, x, y);
                    }
                } else if (!shape.isRawChunkBits()) {
                    image.drawPixmap(frame.bi, x + 7 - frame.xleft, y + 7 - frame.yabove);
                }
            }
        }
    }

    @Override
    public void dispose() {
        if (outline != null) outline.getTexture().dispose();
        for (Texture texture : groundTextures) {
            if (texture != null) texture.dispose();
        }
        for (Texture texture : previews) {
            if (texture != null) {
                texture.dispose();
            }
        }
        art.dispose();
    }
}
