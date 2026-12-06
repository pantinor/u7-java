package ultima7;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Pixmap.Format;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Animation;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.utils.Array;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;

public class Constants {

    public static final List<Palette> palettes = new ArrayList<>();
    public static final List<Xform> xforms = new ArrayList<>();

    public static final String STATICDIR = "D://ultima//ULTIMA7//STATIC//";
    public static final String GAMEDATDIR = "D://ultima//ULTIMA7//GAMEDAT//";

    public static final int TILE_DIM = 8;
    public static final int TRANSPARENT_INDEX = 255;
    public static final int MAP_TILE_WIDTH = (2048 * 12) / TILE_DIM;
    public static final int MAP_TILE_HEIGHT = (2048 * 12) / TILE_DIM;

    public static final Region[][] REGIONS = new Region[12][12];
    public static final List<Record> RECORDS = new ArrayList<>();
    public static final List<NpcLoader.Npc> NPCS = new ArrayList<>();

    public static enum Direction {
        NORTH(0, -1, 0), EAST(1, 0, 2), SOUTH(0, 1, 4), WEST(-1, 0, 6),
        NORTH_EAST(1, -1, 1), SOUTH_EAST(1, 1, 3), SOUTH_WEST(-1, 1, 5), NORTH_WEST(-1, -1, 7);

        public final int dx;
        public final int dy;
        public final int compassIndex;

        Direction(int dx, int dy, int compassIndex) {
            this.dx = dx;
            this.dy = dy;
            this.compassIndex = compassIndex;
        }
    }

    public static void init() throws Exception {

        ByteBuffer cbb = readFile(STATICDIR + "U7CHUNKS");
        ByteBuffer mbb = readFile(STATICDIR + "U7MAP");
        ByteBuffer sbb = readFile(STATICDIR + "SHAPES.VGA");
        ByteBuffer pbb = readFile(STATICDIR + "PALETTES.FLX");
        ByteBuffer xbb = readFile(STATICDIR + "XFORM.TBL");
        byte[] tfa = Files.readAllBytes(Paths.get(STATICDIR + "TFA.DAT"));
        byte[] occludes = Files.readAllBytes(Paths.get(STATICDIR + "OCCLUDE.DAT"));

        /*
        XFORM.TBL:    flex file with shape transform tables
          These are matrix used to transform the color of pixels that are seen
          through semi-transparent effect (glass, cloud, blood...)
          table     = 256 new_color (one for each possible color index)
          new_color = byte  (the new color index to use)        
         */
        List<byte[]> transformEntries = readFlex(xbb);
        for (int i = 0; i < transformEntries.size(); i++) {
            byte[] entry = transformEntries.get(i);
            Xform xform = null;
            if (entry != null) {
                if (entry.length != 256) {
                    throw new IllegalArgumentException("Invalid transform length at index " + i);
                }
                xform = new Xform(i);
                System.arraycopy(entry, 0, xform.outputIndices, 0, 256);
            }
            xforms.add(xform);
        }

        List<byte[]> paletteEntries = readFlex(pbb);
        for (int i = 0; i < paletteEntries.size(); i++) {
            byte[] entry = paletteEntries.get(i);
            palettes.add(entry == null ? null : new Palette(i, entry));
        }

        /*
        SHAPES.VGA:   flex file with $464 shapes
        $0..$95     the Game Tiles (floor)
        $96..$3FF   the Game Shapes
        $400..$40B  extra shapes (sex/skin/dress variants of Avatar)
        $40C..$463  empty
         */
        sbb.position(0x54);
        int numRecords = read4(sbb);

        /*
        TFA.DAT:      $400 entries (one for each Game Shape & Tiles)
        tfa     = $400 triplet
        triplet = tfa1, tfa2, tfa3
        tfa1    = byte [b0..1 =?
                        b2    =animated shape
                        b3..4 =?
                        b5..b7=height of shape]
        tfa2    = byte [b0..b6=?
                        b7    =is transparent (cannot be selected, cannot place item on it)]
        tfa3    = byte [b0..b2=X size of the shape - 1  (number of tiles covered)
                        b3..b5=Y size of the shape - 1  (number of tiles covered)
                        b6    =is a light source
                        b7    =contains transparency colors (light,dark,blood)]
         */
        sbb.position(0x80);
        for (int i = 0; i < numRecords; i++) {
            int offset = read4(sbb);
            int len = read4(sbb);
            byte[] entry = new byte[len];

            Record rec = new Record(i, offset, len, entry);
            RECORDS.add(rec);

            rec.setShapeInfo(tfa);
        }

        for (Record rec : RECORDS) {
            sbb.position(rec.offset);
            sbb.get(rec.data);
            rec.set();
            //System.out.println(rec);
        }

        for (int i = 0; i < occludes.length; i++) {
            byte bits = occludes[i];
            int shnum = i * 8;
            BitSet bitset = BitSet.valueOf(new byte[]{bits});
            for (int b = 0; b < 8; b++) {
                if (bitset.get(b)) {
                    if (shnum + b < RECORDS.size()) {
                        RECORDS.get(shnum + b).occludes = true;
                    }
                }
            }
        }

        int[][][][] chunkIds = new int[12][12][16][16];

        for (int yy = 0; yy < 12; yy++) {
            for (int xx = 0; xx < 12; xx++) {
                for (int y = 0; y < 16; y++) {
                    for (int x = 0; x < 16; x++) {
                        int id = read2(mbb);
                        chunkIds[yy][xx][y][x] = id;
                    }
                }
            }
        }

        for (int yy = 0; yy < 12; yy++) {
            for (int xx = 0; xx < 12; xx++) {
                Region region = new Region(yy * 12 + xx);
                REGIONS[yy][xx] = region;
                for (int y = 0; y < 16; y++) {
                    for (int x = 0; x < 16; x++) {
                        int chunkId = chunkIds[yy][xx][y][x];
                        int offset = chunkId * 512;
                        Shape[][] shapes = new Shape[16][16];
                        region.chunks[y][x] = new Chunk(xx, yy, x, y, chunkId, shapes);
                        for (int tiley = 0; tiley < 16; tiley++) {
                            for (int tilex = 0; tilex < 16; tilex++) {
                                int shapeIndex = (cbb.get(offset + 0) & 0xff) + 256 * (cbb.get(offset + 1) & 3);
                                int frameIndex = (cbb.get(offset + 1) >> 2) & 0x1f;
                                Shape s = new Shape(shapeIndex, frameIndex);
                                shapes[tiley][tilex] = s;
                                offset += 2;

                                Record r = RECORDS.get(s.shapeIndex);
                                if (!r.isRawChunkBits()) {
                                    ObjectEntry e = new ObjectEntry();
                                    e.tx = tilex;
                                    e.ty = tiley;
                                    e.tz = 0;
                                    e.flat = r.get3dHeight() == 0;
                                    e.shapeIndex = s.shapeIndex;
                                    e.frameIndex = s.frameIndex;
                                    e.frame = r.frames[e.frameIndex];
                                    e.currentChunk = region.chunks[y][x];
                                    region.chunks[y][x].objects.add(e);
                                }
                            }
                        }
                    }
                }
            }
        }

        for (int yy = 0; yy < 12; yy++) {
            for (int xx = 0; xx < 12; xx++) {
                Region region = REGIONS[yy][xx];
                getIRegObjects(region, "U7IREG");//these files do not exist until after game data is saved
                getFixedObjects(region, "U7IFIX");
            }
        }

        NPCS.clear();
        NPCS.addAll(NpcLoader.loadInitial(Paths.get(STATICDIR, "INITGAME.DAT"), RECORDS));
        NpcLoader.populate(REGIONS, RECORDS, NPCS);

//        for (int yy = 0; yy < 12; yy++) {
//            for (int xx = 0; xx < 12; xx++) {
//                Region region = REGIONS[yy][xx];
//                for (int y = 0; y < 16; y++) {
//                    for (int x = 0; x < 16; x++) {
//                        Chunk c = region.chunks[y][x];
//                        System.out.printf("Region [%d] chunk [%d,%d] objects %d\n ", region.id, y, x, c.objects.size());
//                        if (!c.objects.isEmpty()) {
//                            for (ObjectEntry e : c.objects) {
//                                System.out.println("\t" + e.toString());
//                            }
//                        }
//                    }
//                }
//            }
//        }
    }

    public static class Region {

        int id;
        Chunk[][] chunks = new Chunk[16][16];

        public Region(int id) {
            this.id = id;
        }

    }

    public static class Chunk {

        public static enum Neighbor {
            SELF, ABOVE, ABOVE_LEFT, ABOVE_RIGHT, LEFT, RIGHT, BELOW, BELOW_RIGHT, BELOW_LEFT
        };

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

        public Chunk getNeighbor(Neighbor direction) {

            Chunk neighborChunk = null;

            try {
                switch (direction) {
                    case ABOVE: {
                        if (cy == 0) {
                            neighborChunk = REGIONS[sy - 1][sx].chunks[15][cx];
                        } else {
                            neighborChunk = REGIONS[sy][sx].chunks[cy - 1][cx];
                        }
                        break;
                    }
                    case ABOVE_LEFT: {
                        if (cy == 0 && cx == 0) {
                            neighborChunk = REGIONS[sy - 1][sx - 1].chunks[15][15];
                        } else if (cy == 0 && cx > 0) {
                            neighborChunk = REGIONS[sy - 1][sx].chunks[15][cx - 1];
                        } else if (cy > 0 && cx == 0) {
                            neighborChunk = REGIONS[sy][sx - 1].chunks[cy - 1][15];
                        } else {
                            neighborChunk = REGIONS[sy][sx].chunks[cy - 1][cx - 1];
                        }
                        break;
                    }
                    case ABOVE_RIGHT: {
                        if (cy == 0 && cx == 15) {
                            neighborChunk = REGIONS[sy - 1][sx + 1].chunks[15][0];
                        } else if (cy == 0 && cx < 15) {
                            neighborChunk = REGIONS[sy - 1][sx].chunks[15][cx + 1];
                        } else if (cy > 0 && cx == 15) {
                            neighborChunk = REGIONS[sy][sx + 1].chunks[cy - 1][0];
                        } else {
                            neighborChunk = REGIONS[sy][sx].chunks[cy - 1][cx + 1];
                        }
                        break;
                    }
                    case LEFT: {
                        if (cx == 0) {
                            neighborChunk = REGIONS[sy][sx - 1].chunks[cy][15];
                        } else {
                            neighborChunk = REGIONS[sy][sx].chunks[cy][cx - 1];
                        }
                        break;
                    }
                    case RIGHT: {
                        if (cx == 15) {
                            neighborChunk = REGIONS[sy][sx + 1].chunks[cy][0];
                        } else {
                            neighborChunk = REGIONS[sy][sx].chunks[cy][cx + 1];
                        }
                        break;
                    }
                    case BELOW: {
                        if (cy == 15) {
                            neighborChunk = REGIONS[sy + 1][sx].chunks[0][cx];
                        } else {
                            neighborChunk = REGIONS[sy][sx].chunks[cy + 1][cx];
                        }
                        break;
                    }
                    case BELOW_RIGHT: {
                        if (cy == 15 && cx == 15) {
                            neighborChunk = REGIONS[sy + 1][sx + 1].chunks[0][0];
                        } else if (cy == 15 && cx < 15) {
                            neighborChunk = REGIONS[sy + 1][sx].chunks[0][cx + 1];
                        } else if (cy < 15 && cx == 15) {
                            neighborChunk = REGIONS[sy][sx + 1].chunks[cy + 1][0];
                        } else {
                            neighborChunk = REGIONS[sy][sx].chunks[cy + 1][cx + 1];
                        }
                        break;
                    }
                    case BELOW_LEFT: {
                        if (cy == 15 && cx == 0) {
                            neighborChunk = REGIONS[sy + 1][sx - 1].chunks[0][15];
                        } else if (cy == 15 && cx > 0) {
                            neighborChunk = REGIONS[sy + 1][sx].chunks[0][cx - 1];
                        } else if (cy < 15 && cx == 0) {
                            neighborChunk = REGIONS[sy][sx - 1].chunks[cy + 1][15];
                        } else {
                            neighborChunk = REGIONS[sy][sx].chunks[cy + 1][cx - 1];
                        }
                        break;
                    }
                    case SELF:
                        neighborChunk = this;
                        break;
                }

            } catch (Exception e) {
                //nothing
            }

            return neighborChunk;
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

        boolean hasTranslucentPixels() {
            for (int i = 0; i < pixels.capacity(); i++) {
                int color = pixels.get(i) & 255;
                if (color >= IndexedSurface.FIRST_TRANSLUCENT && color < TRANSPARENT_INDEX) {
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
            Arrays.fill(this.pixels.array(), (byte) TRANSPARENT_INDEX);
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
            Arrays.fill(this.pixels.array(), (byte) TRANSPARENT_INDEX);
        }

        @Override
        public String toString() {
            return "Frame{" + "number=" + number + ", width=" + width + ", height=" + height + ", xright=" + xright + ", xleft=" + xleft + ", yabove=" + yabove + ", ybelow=" + ybelow + '}';
        }

    }

    public static class Record {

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

        public Record(int num, int offset, int len, byte[] data) {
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
            return String.format("Record %d [%s] isField [%s] isAnimated [%s] isSolid [%s] is Water [%s] isDoor [%s] isLightSource [%s] hgt [%d] frames[%d]",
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

        void set() {
            decodeFrames();

            for (int f = 0; f < frames.length; f++) {

                this.frames[f].pixels.position(0);

                for (int y = 0; y < this.frames[f].height; y++) {
                    for (int x = 0; x < this.frames[f].width; x++) {

                        int idx = this.frames[f].pixels.get() & 0xff;
                        int rgb = palettes.get(PALETTE_DAY).rgb(idx);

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

        /**
         * Frame bit 5 requests Exult's NW/SE diagonal reflection, not the last
         * stored frame.
         */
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

    public static int PALETTE_DAY = 0;
    public static int PALETTE_DAWN = 1;
    public static int PALETTE_NIGHT = 2;
    public static int PALETTE_INVISIBLE = 3;
    public static int PALETTE_OVERCAST = 4;
    public static int PALETTE_FOG = 5;
    public static int PALETTE_SPELL = 6;
    public static int PALETTE_CANDLE = 7;
    public static int PALETTE_RED = 8;
    public static int PALETTE_LIGHTNING = 10;
    public static int PALETTE_SINGLE_LIGHT = 11;
    public static int PALETTE_MANY_LIGHTS = 12;

    public static class Palette {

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

        int rgb(int idx, int xformIndex) {
            if (idx == TRANSPARENT_INDEX) {
                return 0;
            }
            Xform xf = xforms.get(xformIndex);
            int ix = xf.outputIndices[idx] & 0xff;

            int r = palette[3 * ix];
            int g = palette[3 * ix + 1];
            int b = palette[3 * ix + 2];

            int rgb8888 = (r << 24) | (g << 16) | (b << 8) | 255;
            return rgb8888;
        }

        int rgb(int idx) {
            if (idx == TRANSPARENT_INDEX) {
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

    public static void getFixedObjects(Region region, String prefix) throws Exception {

        String chars = "0123456789abcdef";
        String fname = (prefix + chars.charAt(region.id / 16) + chars.charAt(region.id % 16)).toUpperCase();

        ByteBuffer bb = readFile(STATICDIR + fname);

        bb.position(0x54);
        int num = read4(bb);

        if (num < 1) {
            return;
        }

        ObjectEntries[] entries = new ObjectEntries[num];

        bb.position(0x80);
        for (int i = 0; i < num; i++) {
            int offset = read4(bb);
            int len = read4(bb);
            if (len > 0) {
                byte[] data = new byte[len];
                ObjectEntries obj = new ObjectEntries(i, offset, len, data, true);
                entries[i] = obj;
            }
        }

        for (ObjectEntries obj : entries) {
            if (obj == null) {
                continue;
            }
            bb.position(obj.offset);
            bb.get(obj.data);
            obj.set();
        }

        for (int cy = 0; cy < 16; cy++) {
            for (int cx = 0; cx < 16; cx++) {
                int idx = cy * 16 + cx;
                ObjectEntries obje = entries[idx];

                if (obje == null) {
                    continue;
                }

                Chunk chunk = region.chunks[cy][cx];

                for (ObjectEntry obj : obje.entries) {
                    obj.currentChunk = chunk;
                    chunk.objects.add(obj);
                }

            }
        }

    }

    public static int IREG_EXTENDED = 254;
    public static int IREG_SPECIAL = 255;
    public static int IREG_UCSCRIPT = 1;
    public static int IREG_ENDMARK = 2;
    public static int IREG_ATTS = 3;
    public static int IREG_STRING = 4;

    public static void getIRegObjects(Region region, String prefix) throws Exception {

        String chars = "0123456789abcdef";
        String fname = (prefix + chars.charAt(region.id / 16) + chars.charAt(region.id % 16)).toUpperCase();

        if (Files.notExists(Paths.get(GAMEDATDIR + fname))) {
            return;
        }

        readIRegObjects(region, readFile(GAMEDATDIR + fname));
    }

    static void readIRegObjects(Region region, ByteBuffer bb) {
        while (bb.position() < bb.limit()) {

            int index_id = -1;
            boolean extended = false;

            int len = bb.get() & 0xff;

            if (len == 2) {
                index_id = read2(bb); //for containers
                continue;
            }

            if (len == IREG_SPECIAL) {
                //todo
                continue;
            }

            if (len == IREG_EXTENDED) {
                extended = true;
                len = bb.get() & 0xff;
            }

            if (len != 6 && len != 10 && len != 12) {
                continue;
            }

            if (bb.position() + len > bb.limit()) {
                break;
            }

            byte b0 = bb.get();
            byte b1 = bb.get();
            byte b2 = bb.get();
            byte b3 = bb.get();

            int cx = (b0 >> 4) & 0xf;
            int cy = (b1 >> 4) & 0xf;

            Chunk chunk = region.chunks[cy][cx];

            ObjectEntry e = new ObjectEntry();

            e.tx = b0 & 0xf;
            e.ty = b1 & 0xf;
            e.shapeIndex = (b2 & 0xff) + 256 * (b3 & 3);
            e.frameIndex = (b3 & 0xff) >> 2;
            e.currentChunk = chunk;

            Record rec = RECORDS.get(e.shapeIndex);

            if (e.frameIndex < rec.frames.length) {
                e.frame = rec.frames[e.frameIndex];
            } else {
                //System.out.printf("IREG Got object entry [%s] with incorrect frame [%d] frames length [%d] len [%d]\n", e, e.frameIndex, rec.frames.length, len);
                e.frame = rec.frames[rec.frames.length - 1];
            }

            if (len == 6) {
                e.tz = (bb.get() >> 4) & 0xf;
                e.quality = bb.get() & 0xff;
            } else if (len == 10) {
                e.tz = (bb.get() >> 4) & 0xf;
                e.quality = bb.get() & 0xff;
                bb.getInt();//todo
            } else if (len == 12) {
                int type = read2(bb);
                int probability = bb.get() & 0xff;
                int data1 = read2(bb);
                e.quality = data1 & 0xff;
                e.tz = (bb.get() >> 4) & 0xf;
                int data2 = read2(bb);
                // Containers also have twelve-byte entries, with different meanings.
                if (rec.getShapeClass() == Shapes.hatchable) {
                    e.egg = new EggData(type, probability, data1, data2);
                }
            }

            chunk.objects.add(e);

        }

    }

    /**
     * Original IREG egg fields, including activation criteria, flags and
     * usecode arguments.
     */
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

        public int tx;
        public int ty;
        public int tz;
        public int shapeIndex;
        public int frameIndex;
        public int quality;
        public EggData egg;
        public NpcLoader.Npc npc;
        public Frame frame;
        public Chunk currentChunk; //current chunk that this object is in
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

        void set() {
            if (this.fixed) {
                int cnt = len / 4;
                this.entries = new ArrayList<>();
                for (int i = 0; i < cnt; i++) {
                    byte b0 = bb.get();
                    byte b1 = bb.get();
                    byte b2 = bb.get();
                    byte b3 = bb.get();

                    ObjectEntry e = new ObjectEntry();
                    e.tx = (b0 >> 4) & 0xf;
                    e.ty = b0 & 0xf;
                    e.tz = b1 & 0xf;
                    e.shapeIndex = (b2 & 0xff) + 256 * (b3 & 3);
                    e.frameIndex = (b3 >> 2) & 0x1f;

                    Record rec = RECORDS.get(e.shapeIndex);

                    e.frame = rec.frames[e.frameIndex];

                    entries.add(e);
                }
            }

        }

    }

    public static int read4(ByteBuffer bb) {
        int ret = read4(bb, bb.position());
        bb.getInt();
        return ret;
    }

    public static int read4(ByteBuffer bb, int idx) {
        return (bb.get(idx + 0) & 0xff) << 0
                | (bb.get(idx + 1) & 0xff) << 8
                | (bb.get(idx + 2) & 0xff) << 16
                | (bb.get(idx + 3) & 0xff) << 24;
    }

    public static int read2(ByteBuffer bb) {
        int ret = read2(bb, bb.position());
        bb.getShort();
        return ret;
    }

    public static int read2(ByteBuffer bb, int idx) {
        return (bb.get(idx + 0) & 0xff) << 0
                | (bb.get(idx + 1) & 0xff) << 8;
    }

    private static ByteBuffer readFile(String path) throws java.io.IOException {
        return ByteBuffer.wrap(Files.readAllBytes(Paths.get(path))).order(ByteOrder.LITTLE_ENDIAN);
    }

    static List<byte[]> readFlex(ByteBuffer archive) {
        int count = read4(archive, 0x54);
        if (count < 0 || 0x80L + 8L * count > archive.limit()) {
            throw new IllegalArgumentException("Invalid FLX record count");
        }
        List<byte[]> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            int offset = read4(archive, 0x80 + i * 8);
            int length = read4(archive, 0x84 + i * 8);
            if (offset == 0 || length == 0) {
                entries.add(null); // Preserve archive indices across empty slots.
                continue;
            }
            if (offset < 0 || length < 0 || (long) offset + length > archive.limit()) {
                throw new IllegalArgumentException("Invalid FLX entry at index " + i);
            }
            byte[] entry = new byte[length];
            archive.position(offset);
            archive.get(entry);
            entries.add(entry);
        }
        return entries;
    }

    public static Texture getTexture(Color color, int w, int h) {
        Pixmap red = new Pixmap(w, h, Format.RGBA8888);
        red.setColor(color);
        red.fillRectangle(0, 0, w, h);
        Texture t = new Texture(red);
        red.dispose();
        return t;
    }

}
