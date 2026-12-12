package ultima7;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.headless.mock.graphics.MockGraphics;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Matrix4;
import com.badlogic.gdx.utils.GdxNativesLoader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.List;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import ultima7.Constants.Chunk;
import ultima7.Constants.Frame;
import ultima7.Constants.ObjectEntry;
import ultima7.Constants.Palette;
import ultima7.Constants.Record;
import ultima7.Constants.Region;
import ultima7.Constants.Shape;
import static org.mockito.Mockito.*;
import static org.testng.Assert.*;

public class ConstantsTest {

    @BeforeClass
    public void loadNatives() {
        GdxNativesLoader.load();
    }

    @Test
    public void dimensionsComeFromEachShapesOwnTriplet() {
        byte[] tfa = {0, 0, 0, (byte) (5 << 5), (byte) 0x80, (byte) (0x80 | (3 << 3) | 6)};
        Record first = record(0, new byte[0]);
        Record second = record(1, new byte[0]);
        first.setShapeInfo(tfa);
        second.setShapeInfo(tfa);
        assertEquals(first.dims, new int[]{1, 1, 0});
        assertEquals(second.dims, new int[]{7, 4, 5});
        assertTrue(second.isNotSelectable());
        assertTrue(second.isTranslucent());
        assertEquals(second.get3dXtiles(32), 4);
        assertEquals(second.get3dYtiles(32), 7);
        Record extra = record(1024, new byte[0]);
        extra.setShapeInfo(tfa);
        assertEquals(extra.dims, new int[]{1, 1, 0});
    }

    @Test
    public void sparseFlexArchivesKeepTheirIndices() {
        ByteBuffer archive = littleEndian(157);
        archive.putInt(0x54, 3);
        archive.putInt(0x80, 152);
        archive.putInt(0x84, 2);
        archive.putInt(0x90, 154);
        archive.putInt(0x94, 3);
        archive.position(152);
        archive.put(new byte[]{1, 2, 3, 4, 5});
        List<byte[]> entries = Constants.readFlex(archive);
        assertEquals(entries.size(), 3);
        assertEquals(entries.get(0), new byte[]{1, 2});
        assertNull(entries.get(1));
        assertEquals(entries.get(2), new byte[]{3, 4, 5});
    }

    @Test
    public void omittedPixelsStayTransparentAndBlackPixelsStayOpaque() {
        // A 4x3 frame: raw pixels on row 0; a literal plus a repeated run on row 1.
        ByteBuffer shape = littleEndian(37);
        shape.putInt(37).putInt(8);
        shape.putShort((short) 2).putShort((short) 1).putShort((short) 1).putShort((short) 1);
        shape.putShort((short) 4).putShort((short) -1).putShort((short) -1).put((byte) 0).put((byte) 7);
        shape.putShort((short) 7).putShort((short) 0).putShort((short) 0);
        shape.put((byte) 2).put((byte) 8).put((byte) 5).put((byte) 9);
        shape.putShort((short) 0);
        Record record = record(150, shape.array());
        record.decodeFrames();
        try {
            Frame frame = record.frames[0];
            assertEquals(frame.pixels.array(), new byte[]{0, 7, -1, -1, -1, 8, 9, 9, -1, -1, -1, -1});
            Palette palette = new Palette(0, new byte[768]);
            assertEquals(palette.rgb(0), 0x000000ff);
            assertEquals(palette.rgb(255), 0);
        } finally {
            dispose(record);
        }
    }

    @Test
    public void spanLengthsAreUnsigned() {
        int width = 17000;
        ByteBuffer shape = littleEndian(24 + width);
        shape.putInt(shape.capacity()).putInt(8);
        shape.putShort((short) (width - 1)).putShort((short) 0).putShort((short) 0).putShort((short) 0);
        shape.putShort((short) (width << 1)).putShort((short) 0).putShort((short) 0);
        for (int i = 0; i < width; i++) {
            shape.put((byte) 42);
        }
        shape.putShort((short) 0);
        Record record = record(150, shape.array());
        record.decodeFrames();
        try {
            assertEquals(record.frames[0].pixels.get(width - 1), (byte) 42);
        } finally {
            dispose(record);
        }
    }

    @Test
    public void emptyRecordsHaveNoFrames() {
        Record record = record(1024, new byte[0]);
        record.decodeFrames();
        assertEquals(record.frames.length, 0);
    }

    @Test
    public void iregRecordsConsumeAllBytesAndIncludeTheLastEntry() {
        List<Record> saved = new java.util.ArrayList<>(Constants.RECORDS);
        Record record = record(0, new byte[64]);
        record.frames = new Frame[]{new Frame(0, 8, 8)};
        try {
            Constants.RECORDS.clear();
            Constants.RECORDS.add(record);
            Region region = new Region(0);
            region.chunks[0][0] = new Chunk(0, 0, 0, 0, 0, null);
            ByteBuffer entries = ByteBuffer.wrap(new byte[]{
                12, 1, 2, 0, 0, 0, 0, 0, 99, 0, 0x30, 0, 6,
                6, 3, 4, 0, 0, 0x50, 7
            }).order(ByteOrder.LITTLE_ENDIAN);
            Constants.readIRegObjects(region, entries);
            List<ObjectEntry> objects = region.chunks[0][0].objects;
            assertEquals(objects.size(), 2);
            assertEquals(objects.get(0).tx, 1);
            assertEquals(objects.get(0).ty, 2);
            assertEquals(objects.get(0).tz, 3);
            assertEquals(objects.get(1).tx, 3);
            assertEquals(objects.get(1).ty, 4);
            assertEquals(objects.get(1).tz, 5);
            assertEquals(objects.get(0).quality, 99);
            assertNull(objects.get(0).egg, "Twelve-byte non-egg entries must not become triggers");
            assertEquals(objects.get(1).quality, 7);
            record.tfa[1] = Shapes.hatchable;
            region.chunks[0][0].objects.clear();
            Constants.readIRegObjects(region, ByteBuffer.wrap(new byte[]{
                12, 1, 2, 0, 0, 0x45, (byte) 0x80, 100, 7, 0x12, 0x20, (byte) 0xdb, 6
            }).order(ByteOrder.LITTLE_ENDIAN));
            ObjectEntry egg = region.chunks[0][0].objects.get(0);
            assertEquals(egg.egg.typeWord, 0x8045);
            assertEquals(egg.egg.type(), 5);
            assertEquals(egg.egg.criteria(), 4);
            assertEquals(egg.egg.probability, 100);
            assertEquals(egg.egg.data1, 0x1207);
            assertEquals(egg.egg.data2, 0x6db);
            assertEquals(egg.quality, 7);
            assertEquals(egg.tz, 2);
        } finally {
            Constants.RECORDS.clear();
            Constants.RECORDS.addAll(saved);
            dispose(record);
        }
    }

    @Test public void mapContainerContentsRemainInsideTheirContainer() {
        List<Record> saved = new java.util.ArrayList<>(Constants.RECORDS);
        Record bag = record(0, new byte[64]);
        bag.frames = new Frame[]{new Frame(0, 8, 8)};
        bag.tfa[1] = Shapes.container;
        try {
            Constants.RECORDS.clear(); Constants.RECORDS.add(bag);
            Region region = new Region(0);
            region.chunks[0][0] = new Chunk(0,0,0,0,0,null);
            ByteBuffer data = ByteBuffer.wrap(new byte[]{
                12,1,2,0,0,1,0,0,0,0,0,0,0, // Nonempty bag on map.
                6,9,8,0,0,0,7, // Contained item, with container coordinates.
                1, // End bag.
                6,3,4,0,0,0,9 // Following map object.
            }).order(ByteOrder.LITTLE_ENDIAN);
            Constants.readIRegObjects(region,data);
            assertEquals(region.chunks[0][0].objects.size(),2);
            ObjectEntry container = region.chunks[0][0].objects.get(0);
            assertEquals(container.contents.size(),1);
            assertSame(container.contents.get(0).owner,container);
            assertNull(container.contents.get(0).currentChunk);
            assertEquals(container.contents.get(0).quality,7);
            assertEquals(region.chunks[0][0].objects.get(1).quality,9);
        } finally { Constants.RECORDS.clear(); Constants.RECORDS.addAll(saved); dispose(bag); }
    }

    @Test
    public void rawTilesDoNotHaveShapeHeaders() {
        byte[] tiles = new byte[128];
        tiles[0] = 12;
        tiles[127] = 34;
        Record record = record(0, tiles);
        record.decodeFrames();
        try {
            assertEquals(record.frames.length, 2);
            assertEquals(record.frames[0].pixels.get(0), (byte) 12);
            assertEquals(record.frames[1].pixels.get(63), (byte) 34);
        } finally {
            dispose(record);
        }
    }

    @Test
    public void neighborsCrossRegionBoundariesInTheCorrectDirection() {
        Region[][] saved = new Region[12][12];
        for (int sy = 0; sy < 12; sy++) {
            for (int sx = 0; sx < 12; sx++) {
                saved[sy][sx] = Constants.REGIONS[sy][sx];
                Region region = new Region(sy * 12 + sx);
                Constants.REGIONS[sy][sx] = region;
                for (int cy = 0; cy < 16; cy++) {
                    for (int cx = 0; cx < 16; cx++) {
                        region.chunks[cy][cx] = new Chunk(sx, sy, cx, cy, 0, null);
                    }
                }
            }
        }
        try {
            int[][] directions = {{0, 0}, {0, -1}, {-1, -1}, {1, -1}, {-1, 0}, {1, 0}, {0, 1}, {1, 1}, {-1, 1}};
            for (int y : new int[]{0, 1, 15, 16, 31, 191}) {
                for (int x : new int[]{0, 1, 15, 16, 31, 191}) {
                    Chunk chunk = Constants.REGIONS[y / 16][x / 16].chunks[y % 16][x % 16];
                    for (Chunk.Neighbor neighbor : Chunk.Neighbor.values()) {
                        int nx = x + directions[neighbor.ordinal()][0];
                        int ny = y + directions[neighbor.ordinal()][1];
                        Chunk expected = nx < 0 || ny < 0 || nx >= 192 || ny >= 192 ? null
                                : Constants.REGIONS[ny / 16][nx / 16].chunks[ny % 16][nx % 16];
                        assertSame(chunk.getNeighbor(neighbor), expected, x + "," + y + " " + neighbor);
                    }
                }
            }
        } finally {
            for (int y = 0; y < 12; y++) {
                System.arraycopy(saved[y], 0, Constants.REGIONS[y], 0, 12);
            }
        }
    }

    @DataProvider
    public Object[][] tombstonePositions() {
        // Expected world pixel bounds from Exult's hotspot and the original shape 715/frame 0 extents.
        return new Object[][]{{1f, 0, 1925f, 22650f}, {2f, 0, 3850f, 45300f}, {2f, 3, 3826f, 45324f}};
    }

    @Test(dataProvider = "tombstonePositions")
    public void rendererUsesSignedFrameOffsets(float scale, int lift, float expectedX, float expectedY) {
        List<Record> savedRecords = new java.util.ArrayList<>(Constants.RECORDS);
        com.badlogic.gdx.Graphics savedGraphics = Gdx.graphics;
        Record floor = record(0, new byte[64]);
        floor.frames = new Frame[]{new Frame(0, 8, 8)};
        floor.frames[0].texture = mock(TextureRegion.class);
        Record tombstone = record(715, new byte[16]);
        tombstone.frames = new Frame[]{new Frame(0, -1, 18, 10, -2)};
        tombstone.frames[0].texture = mock(TextureRegion.class);
        tombstone.tfa[1] = 0x80; // Non-selectable does not mean invisible.
        try {
            Constants.RECORDS.clear();
            for (int i = 0; i <= 715; i++) {
                Constants.RECORDS.add(i == 715 ? tombstone : floor);
            }
            Region[][] regions = new Region[12][12];
            Region region = new Region(0);
            regions[0][0] = region;
            Shape[][] tiles = new Shape[16][16];
            for (Shape[] row : tiles) {
                java.util.Arrays.fill(row, new Shape(0, 0));
            }
            for (int cy = 0; cy < 16; cy++) {
                for (int cx = 0; cx < 16; cx++) {
                    region.chunks[cy][cx] = new Chunk(0, 0, cx, cy, 0, tiles);
                }
            }
            Chunk chunk = new Chunk(0, 0, 15, 15, 0, tiles);
            region.chunks[15][15] = chunk;
            ObjectEntry object = new ObjectEntry();
            object.shapeIndex = 715;
            object.tx = 2;
            object.ty = 0;
            object.tz = lift;
            object.currentChunk = chunk;
            chunk.objects.add(object);
            Batch batch = mock(Batch.class);
            Gdx.graphics = new MockGraphics();
            U7MapRenderer renderer = new U7MapRenderer(regions, scale, batch);
            renderer.setView(new Matrix4(), expectedX - 2 * scale, expectedY - 2 * scale, 24 * scale, 16 * scale);
            renderer.render();
            verify(batch).draw(tombstone.frames[0].texture, expectedX, expectedY, 18 * scale, 9 * scale);
        } finally {
            Constants.RECORDS.clear();
            Constants.RECORDS.addAll(savedRecords);
            Gdx.graphics = savedGraphics;
            dispose(floor);
            dispose(tombstone);
        }
    }

    private static ByteBuffer littleEndian(int size) {
        return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN);
    }

    @Test
    public void rendererAppliesObserverCutawayAndDungeonMaskToDrawingAndPicking() {
        List<Record> savedRecords = new java.util.ArrayList<>(Constants.RECORDS);
        com.badlogic.gdx.Graphics savedGraphics = Gdx.graphics;
        com.badlogic.gdx.graphics.GL20 savedGl = Gdx.gl;
        com.badlogic.gdx.graphics.GL20 savedGl20 = Gdx.gl20;
        CollisionTestWorld world = new CollisionTestWorld();
        world.chunk(0, 0);
        Record floor = world.records.get(0);
        floor.frames = new Frame[]{new Frame(0, 8, 8)};
        floor.frames[0].texture = mock(TextureRegion.class);
        Record cap = world.shape(180, true, false, 2, 2, 1);
        cap.tfa[1] = Shapes.building;
        Record item = world.shape(1, false, false, 1, 1, 1);
        for (Record record : new Record[]{cap, item}) {
            record.frames = new Frame[]{new Frame(0, 16, 0, 0, 16)};
            record.frames[0].pixels.put(0, (byte) 7);
            record.frames[0].texture = mock(TextureRegion.class);
        }
        world.object(180, 8, 8, 5);
        ObjectEntry visible = world.object(1, 5, 5, 0);
        world.object(1, 9, 7, 0);
        U7MapRenderer renderer = null;
        try {
            Constants.RECORDS.clear();
            Constants.RECORDS.addAll(world.records);
            Gdx.graphics = new MockGraphics();
            Gdx.gl = mock(com.badlogic.gdx.graphics.GL20.class);
            Gdx.gl20 = Gdx.gl;
            Batch batch = mock(Batch.class);
            renderer = new U7MapRenderer(world.regions, 2, batch);
            renderer.setView(new Matrix4(), 48, (Constants.MAP_TILE_HEIGHT * 8 - 88) * 2, 128, 128);
            renderer.setObserver(7, 7, 0);
            renderer.render();
            verify(batch, never()).draw(eq(cap.frames[0].texture), anyFloat(), anyFloat(), anyFloat(), anyFloat());
            verify(batch).draw(any(com.badlogic.gdx.graphics.Texture.class), eq(40f),
                    eq((Constants.MAP_TILE_HEIGHT * 8 - 44) * 2f), eq(32f), eq(16f));
            assertSame(renderer.pickObject(47, 47), visible);
            assertNull(renderer.pickObject(79, 63), "Blackness must intercept clicks on masked scenery");
            reset(batch);
            renderer.setObserver(4, 4, 0);
            renderer.render();
            verify(batch).draw(eq(cap.frames[0].texture), anyFloat(), anyFloat(), anyFloat(), anyFloat());
            verify(batch, never()).draw(any(com.badlogic.gdx.graphics.Texture.class), anyFloat(), anyFloat(), anyFloat(), anyFloat());
            assertNotNull(renderer.pickObject(79, 63), "Leaving the cave restores picking outside");
        } finally {
            if (renderer != null) {
                renderer.dispose();
            }
            Constants.RECORDS.clear();
            Constants.RECORDS.addAll(savedRecords);
            Gdx.graphics = savedGraphics;
            Gdx.gl = savedGl;
            Gdx.gl20 = savedGl20;
            dispose(floor);
            dispose(cap);
            dispose(item);
        }
    }

    private static Record record(int number, byte[] data) {
        return new Record(number, 0, data.length, data);
    }

    private static void dispose(Record record) {
        for (Frame frame : record.frames) {
            frame.bi.dispose();
        }
    }
}
