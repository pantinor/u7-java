package ultima7;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Pixmap.Format;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Animation;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.Disposable;
import java.nio.file.Path;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import static ultima7.GameDataLoader.read2;
import static ultima7.GameDataLoader.read4;

public final class GameData implements Disposable {

    public static final int TILE_DIM = 8;
    public static final int REGIONS_PER_AXIS = 12;
    public static final int CHUNKS_PER_REGION = 16;
    public static final int TILES_PER_CHUNK = 16;
    public static final int MAP_TILE_WIDTH = REGIONS_PER_AXIS * CHUNKS_PER_REGION * TILES_PER_CHUNK;
    public static final int MAP_TILE_HEIGHT = MAP_TILE_WIDTH;

    int nextObjectId = 1;
    final Path staticDir;
    final byte[] flags;
    private Texture whitePixel;

    GameData() {
        this(GameDataLoader.STATIC_DIR, new byte[0]);
    }

    GameData(Path staticDir, byte[] flags) {
        this.staticDir = staticDir;
        this.flags = flags;
    }

    final List<Palette> palettes = new ArrayList<>();
    final List<Xform> xforms = new ArrayList<>();
    final Region[][] regions = new Region[REGIONS_PER_AXIS][REGIONS_PER_AXIS];
    final List<ShapeRecord> records = new ArrayList<>();
    final List<NpcLoader.Npc> npcs = new ArrayList<>();

    Palette dayPalette() {
        return palettes.get(Palette.DAY);
    }

    @Override
    public void dispose() {
        for (ShapeRecord record : records) {
            if (record != null) {
                record.dispose();
            }
        }
        records.clear();
        if (whitePixel != null) {
            whitePixel.dispose();
            whitePixel = null;
        }
    }

    static Chunk chunkAt(Region[][] regions, int cx, int cy) {
        if (cx < 0 || cy < 0) {
            return null;
        }
        int sx = cx / CHUNKS_PER_REGION;
        int sy = cy / CHUNKS_PER_REGION;
        if (sy >= regions.length || regions[sy] == null || sx >= regions[sy].length) {
            return null;
        }
        Region region = regions[sy][sx];
        return region == null ? null : region.chunks[cy % CHUNKS_PER_REGION][cx % CHUNKS_PER_REGION];
    }

    Chunk neighbor(Chunk chunk, Chunk.Neighbor direction) {
        if (direction == Chunk.Neighbor.SELF) {
            return chunk;
        }
        return chunkAt(regions, chunk.sx * CHUNKS_PER_REGION + chunk.cx + direction.dx,
                chunk.sy * CHUNKS_PER_REGION + chunk.cy + direction.dy);
    }

    public static class Region {

        int id;
        Chunk[][] chunks = new Chunk[CHUNKS_PER_REGION][CHUNKS_PER_REGION];

        public Region(int id) {
            this.id = id;
        }

    }

    public static class Chunk {

        public enum Neighbor {
            SELF(0, 0), ABOVE(0, -1), ABOVE_LEFT(-1, -1), ABOVE_RIGHT(1, -1),
            LEFT(-1, 0), RIGHT(1, 0), BELOW(0, 1), BELOW_RIGHT(1, 1), BELOW_LEFT(-1, 1);

            final int dx, dy;

            Neighbor(int dx, int dy) {
                this.dx = dx;
                this.dy = dy;
            }
        }

        int sx;
        int sy;
        int cx;
        int cy;

        int id;
        Shape[][] shapes;

        final List<ObjectEntry> objects = new ArrayList<>();

        public Chunk(int sx, int sy, int cx, int cy, int id, Shape[][] shapes) {
            this.sx = sx;
            this.sy = sy;
            this.cx = cx;
            this.cy = cy;
            this.id = id;
            this.shapes = shapes;
        }

        @Override
        public int hashCode() {
            int hash = 3;
            hash = 17 * hash + this.sx;
            hash = 17 * hash + this.sy;
            hash = 17 * hash + this.cx;
            hash = 17 * hash + this.cy;
            return hash;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (obj == null) {
                return false;
            }
            if (getClass() != obj.getClass()) {
                return false;
            }
            final Chunk other = (Chunk) obj;
            if (this.sx != other.sx) {
                return false;
            }
            if (this.sy != other.sy) {
                return false;
            }
            if (this.cx != other.cx) {
                return false;
            }
            return this.cy == other.cy;
        }

        @Override
        public String toString() {
            return "Chunk{" + "sx=" + sx + ", sy=" + sy + ", cx=" + cx + ", cy=" + cy + ", id=" + id + '}';
        }

    }

    public static class Shape {

        int shapeIndex;
        int frameIndex;

        public Shape(int shapeIndex, int frameIndex) {
            this.shapeIndex = shapeIndex;
            this.frameIndex = frameIndex;
        }

    }

    public static class Frame {

        int number;
        int width;
        int height;

        int xright;
        int xleft;
        int yabove;
        int ybelow;

        Pixmap bi;
        TextureRegion texture;
        ByteBuffer pixels;

        void dispose() {
            if (texture != null) {
                texture.getTexture().dispose();
                texture = null;
            }
            if (bi != null) {
                if (!bi.isDisposed()) {
                    bi.dispose();
                }
                bi = null;
            }
        }

        boolean hasVisiblePixels() {
            for (int i = 0; i < pixels.capacity(); i++) {
                if ((pixels.get(i) & 255) != Palette.TRANSPARENT_INDEX) return true;
            }
            return false;
        }

        boolean hasTranslucentPixels() {
            for (int i = 0; i < pixels.capacity(); i++) {
                int color = pixels.get(i) & 255;
                if (color >= IndexedSurface.FIRST_TRANSLUCENT && color < Palette.TRANSPARENT_INDEX) {
                    return true;
                }
            }
            return false;
        }

        public Frame(int number, int xright, int xleft, int yabove, int ybelow) {
            this.xright = xright;
            this.xleft = xleft;
            this.yabove = yabove;
            this.ybelow = ybelow;
            this.number = number;
            this.width = xright + xleft + 1;
            this.height = yabove + ybelow + 1;
            this.bi = new Pixmap(width, height, Format.RGBA8888);
            this.bi.setBlending(Pixmap.Blending.None);
            this.pixels = ByteBuffer.allocate(width * height);
            Arrays.fill(this.pixels.array(), (byte) Palette.TRANSPARENT_INDEX);
        }

        public Frame(int number, int width, int height) {
            this.number = number;
            this.width = width;
            this.height = height;
            this.xleft = width;
            this.yabove = height;
            this.xright = -1;
            this.ybelow = -1;
            this.bi = new Pixmap(width, height, Format.RGBA8888);
            this.bi.setBlending(Pixmap.Blending.None);
            this.pixels = ByteBuffer.allocate(width * height);
            Arrays.fill(this.pixels.array(), (byte) Palette.TRANSPARENT_INDEX);
        }

        @Override
        public String toString() {
            return "Frame{" + "number=" + number + ", width=" + width + ", height=" + height + ", xright=" + xright + ", xleft=" + xleft + ", yabove=" + yabove + ", ybelow=" + ybelow + '}';
        }

    }

    public static class ShapeRecord {

        MonsterData monster;
        int readyType = -1, armor = -1, damage = -1;
        int armorImmunity, damageType;
        int attackAnimation = 2;
        int attackSound = -1;
        int weaponUse, weaponRange, weaponBonus;
        int ammo = -1;
        boolean lucky, autoHit, noDamage;
        boolean readySpell;
        int weight, volume;

        int num;
        int offset;
        int len;
        byte[] data;
        ByteBuffer bb;
        Frame[] frames;
        boolean occludes;
        Animation anim;
        private final java.util.Map<Integer, Frame> reflectedFrames = new java.util.HashMap<>();

        int[] tfa = new int[3];
        int[] dims = new int[3];

        public ShapeRecord(int num, int offset, int len, byte[] data) {
            this.num = num;
            this.offset = offset;
            this.len = len;
            this.data = data;
            this.bb = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        }

        void setShapeInfo(byte[] shapeInfo) {
            // Some archives have extra Avatar shapes with no corresponding TFA entry.
            for (int b = 0; b < 3; b++) {
                tfa[b] = num * 3 + b < shapeInfo.length ? shapeInfo[num * 3 + b] & 0xff : 0;
            }
            dims[0] = 1 + (tfa[2] & 7);
            dims[1] = 1 + ((tfa[2] >> 3) & 7);
            dims[2] = (tfa[0] >> 5) & 7;
        }

        @Override
        public String toString() {
            return String.format("ShapeRecord %d [%s] isField [%s] isAnimated [%s] isSolid [%s] is Water [%s] isDoor [%s] isLightSource [%s] hgt [%d] frames[%d]",
                    this.num, isRawChunkBits() ? "RAW" : "SHP", isField(), isAnimated(), isSolid(), isWater(), isDoor(), isLightSource(), dims[2],
                    frames != null ? frames.length : this.len / 8 * 8);
        }

        void decodeFrames() {

            bb.clear();
            if (len == 0) {
                frames = new Frame[0];
                return;
            }

            int nframes;

            if (!isRawChunkBits()) {
                nframes = offsetCount();

                if (nframes <= 0 || (long) nframes * 4 + 4 > len) {
                    throw new IllegalArgumentException("Invalid frame table for shape " + num);
                }
                if (nframes > 0) {

                    this.frames = new Frame[nframes];

                    int[] offsets = new int[nframes];
                    for (int n = 0; n < nframes; n++) {
                        offsets[n] = read4(this.bb, n * 4 + 4);
                    }

                    for (int n = 0; n < nframes; n++) {

                        int frameEnd = n + 1 < nframes ? offsets[n + 1] : len;
                        if (offsets[n] < 4 + nframes * 4 || frameEnd > len || frameEnd - offsets[n] < 8) {
                            throw new IllegalArgumentException("Invalid frame offset for shape " + num);
                        }
                        this.bb.limit(frameEnd);
                        this.bb.position(offsets[n]);

                        // These extents are signed: some images lie entirely to one side of the hotspot.
                        int xright = bb.getShort();
                        int xleft = bb.getShort();
                        int yabove = bb.getShort();
                        int ybelow = bb.getShort();

                        int width = xright + xleft + 1;
                        int height = yabove + ybelow + 1;

                        this.frames[n] = new Frame(n, xright, xleft, yabove, ybelow);

                        while (true) {
                            if (!bb.hasRemaining()) {
                                break; // Original archives also contain empty frames with only extents.
                            }
                            int scanData = read2(bb);
                            int scanLen = scanData >> 1;
                            int encoded = scanData & 1;

                            if (scanData == 0) {
                                break;
                            }

                            int offsetX = bb.getShort();
                            int offsetY = bb.getShort();

                            int px = xleft + offsetX;
                            int py = yabove + offsetY;
                            if (px < 0 || py < 0 || py >= height || px + scanLen > width) {
                                throw new IllegalArgumentException("Span outside frame for shape " + num);
                            }
                            int pixPtr = py * width + px;
                            this.frames[n].pixels.position(pixPtr);

                            if (encoded == 0) {
                                for (int b = 0; b < scanLen; b++) {
                                    this.frames[n].pixels.put(bb.get());
                                }
                            } else {

                                while (scanLen > 0) {
                                    int runData = bb.get() & 0xff;
                                    int runLen = runData >> 1;
                                    int repeat = runData & 1;

                                    if (runLen == 0 || runLen > scanLen) {
                                        throw new IllegalArgumentException("Invalid RLE run for shape " + num);
                                    }

                                    if (repeat == 0) {
                                        for (int b = 0; b < runLen; b++) {
                                            this.frames[n].pixels.put(bb.get());
                                        }
                                    } else {
                                        byte val = bb.get();
                                        for (int b = 0; b < runLen; b++) {
                                            this.frames[n].pixels.put(val);
                                        }
                                    }

                                    scanLen -= runLen;
                                }
                            }
                        }
                    }
                }

            } else {
                nframes = this.len / (8 * 8);
                this.frames = new Frame[nframes];
                for (int f = 0; f < nframes; f++) {
                    this.frames[f] = new Frame(f, 8, 8);
                    for (int y = 0; y < 8; y++) {
                        for (int x = 0; x < 8; x++) {
                            this.frames[f].pixels.put(bb.get());
                        }
                    }
                }
            }

        }

        void dispose() {
            if (frames != null) {
                for (Frame frame : frames) {
                    if (frame != null) {
                        frame.dispose();
                    }
                }
            }
            for (Frame frame : reflectedFrames.values()) {
                frame.dispose();
            }
            reflectedFrames.clear();
            anim = null;
        }

        void createTextures(Palette palette) {
            decodeFrames();

            for (int f = 0; f < frames.length; f++) {

                this.frames[f].pixels.position(0);

                for (int y = 0; y < this.frames[f].height; y++) {
                    for (int x = 0; x < this.frames[f].width; x++) {

                        int idx = this.frames[f].pixels.get() & 0xff;
                        int rgb = palette.rgb(idx);

                        this.frames[f].bi.drawPixel(x, y, rgb);
                    }
                }

                this.frames[f].texture = new TextureRegion(new Texture(this.frames[f].bi));

                // Retain palette indices: XFORM.TBL maps the background's index,
                // which cannot be recovered reliably from an RGBA texture.
            }

            if (this.isAnimated() && frames.length > 0) {
                Array<TextureRegion> arr = new Array<>();
                for (int f = 0; f < frames.length; f++) {
                    arr.add(this.frames[f].texture);
                }
                this.anim = new Animation(.3f, arr, Animation.PlayMode.LOOP);
            }

        }

        Frame frame(int index) {
            if (index >= 0 && index < frames.length) {
                return frames[index];
            }
            int base = index & 31;
            if ((index & 32) == 0 || base >= frames.length) {
                throw new IllegalArgumentException("Invalid frame " + index + " for shape " + num);
            }
            return reflectedFrames.computeIfAbsent(index, key -> {
                Frame original = frames[base];
                Frame reflected = new Frame(index, original.ybelow, original.yabove, original.xleft, original.xright);
                for (int y = 0; y < original.height; y++) {
                    for (int x = 0; x < original.width; x++) {
                        reflected.pixels.put(x * reflected.width + y, original.pixels.get(y * original.width + x));
                        if (original.texture != null) {
                            reflected.bi.drawPixel(y, x, original.bi.getPixel(x, y));
                        }
                    }
                }
                if (original.texture != null) {
                    reflected.texture = new TextureRegion(new Texture(reflected.bi));
                }
                return reflected;
            });
        }

        boolean isRawChunkBits() {
            return this.len < 4 || this.len != shapeSize();
        }

        int shapeSize() {
            return read4(this.bb, 0);
        }

        int offsetCount() {
            return (read4(this.bb, 4) - 4) / 4;
        }

        boolean isAnimated() {
            return (tfa[0] & (1 << 2)) != 0;
        }

        boolean isSolid() {
            return (tfa[0] & (1 << 3)) != 0;
        }

        boolean isWater() {
            return (tfa[0] & (1 << 4)) != 0;
        }

        boolean isPoisonous() {
            return (tfa[1] & (1 << 4)) != 0;
        }

        boolean isField() {
            return (tfa[1] & (1 << 4)) != 0;
        }

        boolean isDoor() {
            return (tfa[1] & (1 << 5)) != 0;
        }

        boolean occludes() {
            return this.occludes;
        }

        boolean isNotSelectable() {
            return (tfa[1] & (1 << 7)) != 0;
        }

        boolean isLightSource() {
            return (tfa[2] & (1 << 6)) != 0;
        }

        boolean isTranslucent() {
            return (tfa[2] & (1 << 7)) != 0;
        }

        public int getShapeClass() {
            return (int) (tfa[1] & 15);
        }

        public boolean isBuilding() {
            int c = getShapeClass();
            return c == Shapes.building;
        }

        public boolean isUnusable() {
            int c = getShapeClass();
            return c == Shapes.unusable;
        }

        public boolean isNpc() {
            int c = getShapeClass();
            return c == Shapes.human || c == Shapes.monster;
        }

        public int get3dXtiles(int framenum) {
            return dims[(framenum >> 5) & 1];
        }

        public int get3dYtiles(int framenum) {
            return dims[1 ^ ((framenum >> 5) & 1)];
        }

        public int get3dHeight() {
            return dims[2];
        }

    }

    public static class Palette {
        public static final int TRANSPARENT_INDEX = 255;
        public static final int DAY = 0;
        public static final int DAWN = 1;
        public static final int NIGHT = 2;
        public static final int INVISIBLE = 3;
        public static final int OVERCAST = 4;
        public static final int FOG = 5;
        public static final int SPELL = 6;
        public static final int CANDLE = 7;
        public static final int RED = 8;
        public static final int LIGHTNING = 10;
        public static final int SINGLE_LIGHT = 11;
        public static final int MANY_LIGHTS = 12;

        int num;
        byte[] data = new byte[768];
        int[] palette = new int[768];

        public Palette(int num, byte[] data) {
            if (data.length != 256 * 3) {
                throw new IllegalArgumentException("Invalid palette length at index " + num);
            }
            this.num = num;
            this.data = data;

            for (int i = 0; i < 256; i++) {
                palette[i * 3] = data[i * 3] << 2;
                palette[i * 3 + 1] = data[i * 3 + 1] << 2;
                palette[i * 3 + 2] = data[i * 3 + 2] << 2;
            }
        }

        int rgb(int idx) {
            if (idx == Palette.TRANSPARENT_INDEX) {
                return 0;
            }

            int r = palette[3 * idx];
            int g = palette[3 * idx + 1];
            int b = palette[3 * idx + 2];

            int rgb8888 = (r << 24) | (g << 16) | (b << 8) | 255;
            return rgb8888;
        }

    }

    public static class Xform {

        int num;
        byte[] outputIndices = new byte[256];

        public Xform(int num) {
            this.num = num;
        }
    }

    public static final class EggData {

        public final int typeWord, probability, data1, data2;

        public EggData(int typeWord, int probability, int data1, int data2) {
            this.typeWord = typeWord;
            this.probability = probability;
            this.data1 = data1;
            this.data2 = data2;
        }

        public int type() {
            return typeWord & 15;
        }

        public int criteria() {
            return (typeWord >> 4) & 7;
        }
    }

    public static class ObjectEntry {
        int objectId;

        public int tx;
        public int ty;
        public int tz;
        public int shapeIndex;
        public int frameIndex;
        public int quality;
        public EggData egg;
        Spellbook spellbook;
        public NpcLoader.Npc npc;
        public boolean fixed;
        public ObjectEntry owner;
        boolean hidden;
        boolean defeated, corpse;
        ObjectEntry body;
        public int inventorySlot = -1;
        public final List<ObjectEntry> contents = new ArrayList<>();
        public Frame frame;
        public Chunk currentChunk;
        public boolean flat;

        public List<ObjectEntry> dependents = new ArrayList<>();

        @Override
        public int hashCode() {
            int hash = 7;
            hash = 79 * hash + this.tx;
            hash = 79 * hash + this.ty;
            hash = 79 * hash + this.tz;
            hash = 79 * hash + this.shapeIndex;
            hash = 79 * hash + this.frameIndex;
            return hash;
        }

        @Override
        public boolean equals(Object obj) {
            if (this == obj) {
                return true;
            }
            if (obj == null) {
                return false;
            }
            if (getClass() != obj.getClass()) {
                return false;
            }
            final ObjectEntry other = (ObjectEntry) obj;
            if (this.tx != other.tx) {
                return false;
            }
            if (this.ty != other.ty) {
                return false;
            }
            if (this.tz != other.tz) {
                return false;
            }
            if (this.shapeIndex != other.shapeIndex) {
                return false;
            }
            return this.frameIndex == other.frameIndex;
        }

        @Override
        public String toString() {
            return "ObjectEntry{" + "tx=" + tx + ", ty=" + ty + ", tz=" + tz + ", shapeIndex=" + shapeIndex + ", frameIndex=" + frameIndex + ", dependents=" + dependents.size() + " " + frame + '}';
        }

    }

    public static class ObjectEntries {

        int num;
        int offset;
        int len;
        byte[] data;
        boolean fixed;
        ByteBuffer bb;
        List<ObjectEntry> entries;

        public ObjectEntries(int num, int offset, int len, byte[] data, boolean fixed) {
            this.num = num;
            this.offset = offset;
            this.len = len;
            this.data = data;
            this.fixed = fixed;
            this.bb = ByteBuffer.wrap(data);
            this.bb.order(ByteOrder.LITTLE_ENDIAN);
        }

        void decode(List<ShapeRecord> records) {
            if (this.fixed) {
                int cnt = len / 4;
                this.entries = new ArrayList<>();
                for (int i = 0; i < cnt; i++) {
                    byte b0 = bb.get();
                    byte b1 = bb.get();
                    byte b2 = bb.get();
                    byte b3 = bb.get();

                    ObjectEntry e = new ObjectEntry();
                    e.fixed = true;
                    e.tx = (b0 >> 4) & 0xf;
                    e.ty = b0 & 0xf;
                    e.tz = b1 & 0xf;
                    e.shapeIndex = (b2 & 0xff) + 256 * (b3 & 3);
                    e.frameIndex = (b3 >> 2) & 0x1f;

                    ShapeRecord rec = records.get(e.shapeIndex);

                    e.frame = rec.frames[e.frameIndex];

                    entries.add(e);
                }
            }

        }

    }

    Texture whitePixel() {
        if (whitePixel == null) {
            Pixmap pixel = new Pixmap(1, 1, Format.RGBA8888);
            try {
                pixel.setColor(Color.WHITE);
                pixel.fill();
                whitePixel = new Texture(pixel);
            } finally {
                pixel.dispose();
            }
        }
        return whitePixel;
    }
}
