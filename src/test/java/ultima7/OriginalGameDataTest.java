package ultima7;

import com.badlogic.gdx.utils.GdxNativesLoader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.ArrayList;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import com.badlogic.gdx.math.Rectangle;
import org.testng.SkipException;
import org.testng.annotations.Test;
import ultima7.Constants.Frame;
import ultima7.Constants.Record;
import ultima7.Constants.Chunk;
import ultima7.Constants.Region;
import ultima7.Constants.Shape;
import ultima7.Constants.ObjectEntry;
import static org.testng.Assert.*;

public class OriginalGameDataTest {

    @Test
    public void originalMoongatesMatchUsecodeDestinationsAndHaveWalkableArrivals() throws Exception {
        String directory = System.getProperty("ultima7.staticDir");
        if (directory == null) throw new SkipException("Set -Dultima7.staticDir to original game data");
        Path root = Path.of(directory).toAbsolutePath();
        GdxNativesLoader.load();
        List<Record> saved = new ArrayList<>(Constants.RECORDS);
        try {
            Constants.RECORDS.clear();
            byte[] tfa = Files.readAllBytes(root.resolve("TFA.DAT"));
            List<byte[]> shapes = Constants.readFlex(read(root.resolve("SHAPES.VGA")));
            for (int i = 0; i < shapes.size(); i++) {
                byte[] bytes = shapes.get(i) == null ? new byte[0] : shapes.get(i);
                Record record = new Record(i, 0, bytes.length, bytes);
                record.setShapeInfo(tfa);
                record.decodeFrames();
                for (Frame frame : record.frames) frame.bi.dispose();
                Constants.RECORDS.add(record);
            }
            Region[][] world = new Region[12][12];
            for (int id : new int[]{14, 19, 64, 74, 80, 82, 95, 111, 112, 116, 119, 133}) {
                world[id / 12][id % 12] = loadRegion(root, id);
            }
            WorldCollision collision = new WorldCollision(world, Constants.RECORDS);
            byte[] flags = new byte[1024];
            flags[Moongates.SPIRITUALITY_ACTIVE] = 1;
            Moongates gates = new Moongates(world, collision, flags);
            assertEquals(gates.getGates().size(), 10, "Nine standard gates plus the Castle of Fire exit");

            // Decode the three literal arrays from the installed BG function, rather than
            // validating our destination table against a second copy of our own constants.
            ByteBuffer code = originalFunction(root, 0x823);
            int textSize = Constants.read2(code);
            code.position(code.position() + textSize + 4); // text, argument count, local count
            int externs = Constants.read2(code);
            code.position(code.position() + externs * 2);
            int[][] coordinates = new int[3][9];
            for (int axis = 0; axis < 3; axis++) {
                for (int index = 8; index >= 0; index--) {
                    assertEquals(code.get() & 255, 0x1f); // pushi
                    coordinates[axis][index] = Constants.read2(code);
                }
                assertEquals(code.get() & 255, 0x1e); // array construction
                assertEquals(Constants.read2(code), 9);
                assertEquals(code.get() & 255, 0x12); // store local
                Constants.read2(code);
            }
            for (ObjectEntry gate : gates.getGates()) {
                int x = gate.currentChunk.sx * 256 + gate.currentChunk.cx * 16 + gate.tx;
                int y = gate.currentChunk.sy * 256 + gate.currentChunk.cy * 16 + gate.ty;
                Moongates.Destination destination = gates.destinationFor(gate);
                if (gate.egg.data2 == 0x6db) {
                    int index = gate.egg.data1 & 255;
                    assertEquals(destination.x, coordinates[0][index]);
                    assertEquals(destination.y, coordinates[1][index]);
                    assertEquals(destination.lift, coordinates[2][index]);
                }
                assertEquals(collision.findWalkingLift(destination.x, destination.y, destination.lift, 4), destination.lift,
                        "Original arrival must be walkable: " + destination.name);
                PlayerMovement walker = new PlayerMovement(collision, 4);
                boolean entered = false;
                Record shape = Constants.RECORDS.get(gate.shapeIndex);
                for (int dx = 0; dx < shape.get3dXtiles(gate.frameIndex) && !entered; dx++) {
                    for (Constants.Direction direction : new Constants.Direction[]{Constants.Direction.NORTH, Constants.Direction.SOUTH}) {
                        int fromY = y - direction.dy;
                        if (collision.findWalkingLift(x - dx, fromY, gate.tz, 4) != gate.tz) continue;
                        walker.setPosition(x - dx, fromY, gate.tz);
                        if (walker.tryMove(direction) && gates.contains(gate, walker.getX(), walker.getY(), walker.getLift())) {
                            entered = true;
                            break;
                        }
                    }
                }
                assertTrue(entered, "Walk into actual gate at " + x + "," + y);
                Moongates.Destination arrived = gates.step(walker);
                assertNotNull(arrived);
                assertEquals(walker.getX(), destination.x);
                assertEquals(walker.getY(), destination.y);
                assertEquals(walker.getLift(), destination.lift);
                assertNull(gates.step(walker), "No repeated teleport on arrival");
                // A normal step outside any gate rearms the next entry.
                walker.setPosition(1069, 2195, 0);
                gates.step(walker);
                System.out.printf("Original moongate %d,%d,%d -> %s %d,%d,%d%n",
                        x, y, gate.tz, destination.name, destination.x, destination.y, destination.lift);
            }
        } finally {
            Constants.RECORDS.clear();
            Constants.RECORDS.addAll(saved);
        }
    }

    private static ByteBuffer originalFunction(Path root, int wanted) throws Exception {
        ByteBuffer usecode = read(root.resolve("USECODE"));
        while (usecode.remaining() >= 4) {
            int id = Constants.read2(usecode), size = Constants.read2(usecode);
            if (id == wanted) return usecode.slice().order(ByteOrder.LITTLE_ENDIAN);
            usecode.position(usecode.position() + size);
        }
        throw new AssertionError("Missing original usecode function " + wanted);
    }

    @Test
    public void decodeOriginalArchives() throws Exception {
        String directory = System.getProperty("ultima7.staticDir");
        if (directory == null) {
            throw new SkipException("Set -Dultima7.staticDir to an original Ultima VII STATIC directory");
        }
        Path root = Path.of(directory).toAbsolutePath();
        GdxNativesLoader.load();
        List<byte[]> shapes = Constants.readFlex(read(root.resolve("SHAPES.VGA")));
        byte[] tfa = Files.readAllBytes(root.resolve("TFA.DAT"));
        int frameCount = 0;
        int signedExtentCount = 0;
        for (int i = 0; i < shapes.size(); i++) {
            byte[] bytes = shapes.get(i);
            if (bytes == null) {
                bytes = new byte[0];
            }
            Record record = new Record(i, 0, bytes.length, bytes);
            record.setShapeInfo(tfa);
            record.decodeFrames();
            for (Frame frame : record.frames) {
                try {
                    assertEquals(frame.pixels.capacity(), frame.width * frame.height);
                    if (frame.xright < 0 || frame.ybelow < 0) {
                        signedExtentCount++;
                    }
                    frameCount++;
                } finally {
                    frame.bi.dispose();
                }
            }
        }
        int paletteCount = 0;
        for (byte[] bytes : Constants.readFlex(read(root.resolve("PALETTES.FLX")))) {
            if (bytes != null) {
                new Constants.Palette(paletteCount++, bytes);
            }
        }
        int transformCount = 0;
        for (byte[] bytes : Constants.readFlex(read(root.resolve("XFORM.TBL")))) {
            if (bytes != null) {
                assertEquals(bytes.length, 256);
                transformCount++;
            }
        }
        assertTrue(frameCount > 0);
        System.out.printf("Original data: %d shapes, %d frames, %d signed extents, %d palettes, %d transforms%n",
                shapes.size(), frameCount, signedExtentCount, paletteCount, transformCount);
    }

    private static ByteBuffer read(Path file) throws Exception {
        return ByteBuffer.wrap(Files.readAllBytes(file)).order(ByteOrder.LITTLE_ENDIAN);
    }

    @Test
    public void originalRoofsAndDungeonCapsUsePlayerRelativeVisibility() throws Exception {
        String directory = System.getProperty("ultima7.staticDir");
        if (directory == null) {
            throw new SkipException("Set -Dultima7.staticDir to an original Ultima VII STATIC directory");
        }
        Path root = Path.of(directory).toAbsolutePath();
        GdxNativesLoader.load();
        List<Record> saved = new ArrayList<>(Constants.RECORDS);
        try {
            Constants.RECORDS.clear();
            byte[] tfa = Files.readAllBytes(root.resolve("TFA.DAT"));
            List<byte[]> shapes = Constants.readFlex(read(root.resolve("SHAPES.VGA")));
            for (int i = 0; i < shapes.size(); i++) {
                byte[] bytes = shapes.get(i) == null ? new byte[0] : shapes.get(i);
                Record record = new Record(i, 0, bytes.length, bytes);
                record.setShapeInfo(tfa);
                record.decodeFrames();
                for (Frame frame : record.frames) {
                    frame.bi.dispose();
                }
                Constants.RECORDS.add(record);
            }
            List<Region> regions = java.util.Arrays.asList(loadRegion(root, 100), loadRegion(root, 4));
            Region[][] world = new Region[12][12];
            List<ObjectEntry> objects = new ArrayList<>();
            for (Region region : regions) {
                world[region.id / 12][region.id % 12] = region;
                for (Chunk[] row : region.chunks) {
                    for (Chunk chunk : row) {
                        objects.addAll(chunk.objects);
                    }
                }
            }
            WorldCollision collision = new WorldCollision(world, Constants.RECORDS);
            WorldVisibility visibility = new WorldVisibility(collision);
            Constants.Palette palette = new Constants.Palette(0, Constants.readFlex(read(root.resolve("PALETTES.FLX"))).get(0));
            List<Constants.Xform> transforms = readTransforms(root);
            Rectangle room = new Rectangle(1044 * 8, 2175 * 8, 50 * 8, 48 * 8);
            List<ObjectEntry> exterior = ObjectRendering.orderObjects(objects, 0, room);
            assertTrue(exterior.stream().anyMatch(e -> e.tz >= 5 && Constants.RECORDS.get(e.shapeIndex).isBuilding()));
            ImageIO.write(renderScene(regions, exterior, palette, room, transforms, true), "png",
                    Path.of("target", "roof-exterior.png").toFile());
            visibility.update(1066, 2182, 0);
            assertEquals(visibility.getCutoffLift(), 5);
            assertEquals(visibility.getDungeonLift(), 0);
            List<ObjectEntry> interior = ObjectRendering.orderObjects(objects, 0, room, visibility.getCutoffLift());
            assertTrue(interior.size() < exterior.size());
            assertTrue(interior.stream().allMatch(e -> e.tz < 5));
            ImageIO.write(renderScene(regions, interior, palette, room, transforms, true), "png",
                    Path.of("target", "roof-interior.png").toFile());

            int caveX = -1, caveY = -1;
            for (ObjectEntry object : objects) {
                if (!Shapes.isDungeonCeiling(object.shapeIndex) || object.tz != 5) {
                    continue;
                }
                Record cap = Constants.RECORDS.get(object.shapeIndex);
                int ax = object.currentChunk.sx * 256 + object.currentChunk.cx * 16 + object.tx;
                int ay = object.currentChunk.sy * 256 + object.currentChunk.cy * 16 + object.ty;
                for (int y = ay - cap.get3dYtiles(object.frameIndex) + 1; y <= ay && caveX < 0; y++) {
                    for (int x = ax - cap.get3dXtiles(object.frameIndex) + 1; x <= ax; x++) {
                        if (collision.findWalkingLift(x, y, 0, 4) == 0) {
                            visibility.update(x, y, 0);
                            if (visibility.getDungeonLift() == 5) {
                                caveX = x;
                                caveY = y;
                                break;
                            }
                        }
                    }
                }
                if (caveX >= 0) {
                    break;
                }
            }
            assertTrue(caveX >= 0, "Find an actual walkable cave under the original region 04 mountain caps");
            visibility.update(caveX, caveY, 0);
            Rectangle cave = new Rectangle((caveX - 24) * 8, (caveY - 20) * 8, 48 * 8, 40 * 8);
            List<ObjectEntry> underground = ObjectRendering.orderObjects(objects, 0, cave, visibility.getCutoffLift());
            assertTrue(underground.stream().noneMatch(e -> Shapes.isDungeonCeiling(e.shapeIndex) && e.tz >= 5));
            BufferedImage image = renderScene(regions, underground, palette, cave, transforms, true);
            java.awt.Graphics2D graphics = image.createGraphics();
            graphics.setColor(java.awt.Color.BLACK);
            List<Rectangle> mask = visibility.maskedSpans(cave);
            assertFalse(mask.isEmpty(), "Cave rendering must mask the exterior");
            for (Rectangle span : mask) {
                graphics.fillRect((int) (span.x - cave.x), (int) (span.y - cave.y), (int) span.width, (int) span.height);
            }
            graphics.dispose();
            ImageIO.write(image, "png", Path.of("target", "dungeon-cutaway.png").toFile());
            assertEquals(collision.findWalkingLift(caveX, caveY, 0, 4), 0, "Cutaways must preserve walkability");
            visibility.update(1066, 2182, 0); // Teleport out of the cave into the ordinary building.
            assertEquals(visibility.getDungeonLift(), 0);
            assertTrue(visibility.maskedSpans(room).isEmpty());
            System.out.printf("Original visibility: Trinsic %d exterior / %d interior objects; cave at %d,%d with %d black spans%n",
                    exterior.size(), interior.size(), caveX, caveY, mask.size());
        } finally {
            Constants.RECORDS.clear();
            Constants.RECORDS.addAll(saved);
        }
    }

    @Test
    public void orderOriginalTrinsicScene() throws Exception {
        String directory = System.getProperty("ultima7.staticDir");
        if (directory == null) {
            throw new SkipException("Set -Dultima7.staticDir to an original Ultima VII STATIC directory");
        }
        Path root = Path.of(directory).toAbsolutePath();
        GdxNativesLoader.load();
        List<Record> saved = new ArrayList<>(Constants.RECORDS);
        try {
            Constants.RECORDS.clear();
            List<byte[]> shapes = Constants.readFlex(read(root.resolve("SHAPES.VGA")));
            byte[] tfa = Files.readAllBytes(root.resolve("TFA.DAT"));
            for (int i = 0; i < shapes.size(); i++) {
                byte[] bytes = shapes.get(i) == null ? new byte[0] : shapes.get(i);
                Record record = new Record(i, 0, bytes.length, bytes);
                record.setShapeInfo(tfa);
                record.decodeFrames();
                for (Frame frame : record.frames) {
                    frame.bi.dispose(); // Preview uses the indexed pixels directly, without a GPU.
                }
                Constants.RECORDS.add(record);
            }
            List<Region> regions = java.util.Arrays.asList(loadRegion(root, 99), loadRegion(root, 100), loadRegion(root, 111));
            List<ObjectEntry> objects = new ArrayList<>();
            for (Region region : regions) {
                for (Chunk[] row : region.chunks) {
                    for (Chunk chunk : row) {
                        objects.addAll(chunk.objects);
                    }
                }
            }
            Rectangle view = new Rectangle(1044 * 8, 2175 * 8, 50 * 8, 48 * 8);
            long start = System.nanoTime();
            Region[][] world = new Region[12][12];
            for (Region region : regions) {
                world[region.id / 12][region.id % 12] = region;
            }
            WorldVisibility visibility = new WorldVisibility(new WorldCollision(world, Constants.RECORDS));
            visibility.update(1066, 2182, 0); // View the murder room from beneath its original roof.
            assertEquals(visibility.getCutoffLift(), 5);
            List<ObjectEntry> ordered = ObjectRendering.orderObjects(objects, 0, view, visibility.getCutoffLift());
            System.out.printf("Trinsic: %d visible objects ordered in %.2f ms%n", ordered.size(), (System.nanoTime() - start) / 1e6);
            for (int i = 0; i < ordered.size(); i++) {
                ObjectEntry object = ordered.get(i);
                String name = Shapes.SHAPE_NAMES.getOrDefault(object.shapeIndex, "");
                if (name.equals("TREE") || name.equals("TABLE") || name.equals("SHOVEL")) {
                    System.out.printf("order=%d shape=%d %s tile=%d,%d,%d%n", i, object.shapeIndex, name,
                            object.currentChunk.sx * 256 + object.currentChunk.cx * 16 + object.tx,
                            object.currentChunk.sy * 256 + object.currentChunk.cy * 16 + object.ty, object.tz);
                }
            }
            int table = findObject(ordered, 1018, 1061, 2204);
            int tree = findObject(ordered, 453, 1060, 2209);
            int shovel = findObject(ordered, 625, 1065, 2205);
            int wall = findObject(ordered, 497, 1064, 2207);
            assertTrue(table >= 0 && tree >= 0 && shovel >= 0 && wall >= 0, "Expected objects from the Trinsic scene");
            assertTrue(table < tree, "Tree canopy must cover the table behind it");
            assertTrue(shovel < wall, "Wall must cover the shovel behind it");
            int redFigure = findObject(ordered, 414, 1066, 2182);
            int backWall = findObject(ordered, 355, 1068, 2180);
            assertTrue(redFigure >= 0 && backWall >= 0, "Expected red body and back wall");
            assertTrue(backWall < redFigure, "Red figure must remain visible in front of the north wall");
            Constants.Palette palette = new Constants.Palette(0, Constants.readFlex(read(root.resolve("PALETTES.FLX"))).get(0));
            List<Constants.Xform> transforms = readTransforms(root);
            BufferedImage preview = renderScene(regions, ordered, palette, view, transforms, true);
            Path output = Path.of("target", "trinsic-order.png");
            ImageIO.write(preview, "png", output.toFile());
            ObjectEntry figure = ordered.get(redFigure);
            Frame figureFrame = ObjectRendering.frameFor(figure, 0);
            int figureX = (1066 + 1) * 8 - 1 - figureFrame.xleft - (int) view.x;
            int figureY = (2182 + 1) * 8 - 1 - figureFrame.yabove - (int) view.y;
            int visibleHeadPixels = 0;
            for (int y = 0; y < figureFrame.height / 3; y++) {
                for (int x = 0; x < figureFrame.width; x++) {
                    int index = figureFrame.pixels.get(y * figureFrame.width + x) & 255;
                    if (index != Constants.TRANSPARENT_INDEX) {
                        int expected = (palette.rgb(index) >>> 8) | 0xff000000;
                        assertEquals(preview.getRGB(figureX + x, figureY + y), expected,
                                "Red figure's head must not be overwritten by the back wall");
                        visibleHeadPixels++;
                    }
                }
            }
            assertTrue(visibleHeadPixels > 0);
            verifyStainedGlass(regions, objects, palette, transforms);
            verifyBoundaryTree(regions, objects, palette, transforms);
            verifyWalkingAndDoors(regions, objects);
            verifyWalkingCursorPixels(root, palette);
            verifyPortcullises(regions, objects, palette, transforms);
            List<NpcLoader.Npc> npcs = NpcLoader.loadInitial(root.resolve("INITGAME.DAT"), Constants.RECORDS);
            assertEquals(npcs.size(), 356);
            assertEquals(npcs.stream().filter(n -> n.used && !n.dead).count(), 291L);
            NpcLoader.Npc iolo = npcs.get(1);
            assertEquals(iolo.name, "Iolo");
            assertEquals(iolo.x, 1069);
            assertEquals(iolo.y, 2212);
            assertEquals(iolo.frame, 16);
            int placed = NpcLoader.populate(world, Constants.RECORDS, npcs);
            assertTrue(placed > 0);
            assertEquals(NpcLoader.populate(world, Constants.RECORDS, npcs), placed);
            List<ObjectEntry> actors = new ArrayList<>();
            for (Region region : regions) for (Chunk[] row : region.chunks) for (Chunk chunk : row)
                for (ObjectEntry object : chunk.objects) if (object.npc != null) actors.add(object);
            assertEquals(actors.size(), placed);
            ObjectEntry avatar = actors.stream().filter(e -> e.npc.id == 0).findFirst().orElseThrow();
            assertEquals(avatar.frameIndex, 32);
            assertEquals(avatar.npc.x, 1079);
            assertEquals(avatar.npc.y, 2214);
            Frame reflected = ObjectRendering.frameFor(avatar, 0);
            assertSame(ObjectRendering.frameFor(avatar, 100), reflected, "Saved pose must not cycle through actions");
            Frame original = Constants.RECORDS.get(721).frames[0];
            assertEquals(reflected.width, original.height);
            assertEquals(reflected.height, original.width);
            for (int y = 0; y < original.height; y++) for (int x = 0; x < original.width; x++)
                assertEquals(reflected.pixels.get(x * reflected.width + y), original.pixels.get(y * original.width + x));
            List<ObjectEntry> populated = new ArrayList<>(objects);
            populated.addAll(actors);
            List<ObjectEntry> withNpcs = ObjectRendering.orderObjects(populated, 0, view, visibility.getCutoffLift());
            assertTrue(withNpcs.stream().anyMatch(e -> e.npc != null && e.npc.id == 1));
            ImageIO.write(renderScene(regions, withNpcs, palette, view, transforms, true), "png",
                    Path.of("target", "npc-trinsic.png").toFile());
            reflected.bi.dispose();
            System.out.printf("Original NPCs: %d roster slots, 291 active, %d placed in Trinsic regions%n", npcs.size(), placed);
            assertTrue(objects.stream().anyMatch(e -> e.shapeIndex == Shapes.EGG), "Original trigger markers remain in the data");
            assertTrue(ordered.stream().noneMatch(e -> e.shapeIndex == Shapes.EGG), "Editor-only eggs must not be drawn");
            assertFalse(ordered.isEmpty());
        } finally {
            Constants.RECORDS.clear();
            Constants.RECORDS.addAll(saved);
        }
    }

    private static Region loadRegion(Path root, int regionId) throws Exception {
    Region region = new Region(regionId);
    ByteBuffer map = read(root.resolve("U7MAP"));
    ByteBuffer chunks = read(root.resolve("U7CHUNKS"));
    for (int cy = 0; cy < 16; cy++) {
        for (int cx = 0; cx < 16; cx++) {
            int id = Constants.read2(map, regionId * 512 + (cy * 16 + cx) * 2);
            Shape[][] tiles = new Shape[16][16];
            Chunk chunk = new Chunk(regionId % 12, regionId / 12, cx, cy, id, tiles);
            region.chunks[cy][cx] = chunk;
            for (int ty = 0; ty < 16; ty++) {
                for (int tx = 0; tx < 16; tx++) {
                    int packed = Constants.read2(chunks, id * 512 + (ty * 16 + tx) * 2);
                    Shape shape = new Shape(packed & 1023, (packed >> 10) & 31);
                    tiles[ty][tx] = shape;
                    Record record = Constants.RECORDS.get(shape.shapeIndex);
                    if (!record.isRawChunkBits()) {
                        ObjectEntry object = new ObjectEntry();
                        object.shapeIndex = shape.shapeIndex;
                        object.frameIndex = shape.frameIndex;
                        object.tx = tx;
                        object.ty = ty;
                        object.currentChunk = chunk;
                        object.frame = record.frames[shape.frameIndex];
                        chunk.objects.add(object);
                    }
                }
            }
        }
    }
    Path savedObjects = root.resolveSibling("GAMEDAT").resolve(String.format("U7IREG%02X", regionId));
    if (!Files.exists(savedObjects)) {
        throw new SkipException("Scene check requires region save data");
    }
    Constants.readIRegObjects(region, read(savedObjects));
    List<byte[]> fixed = Constants.readFlex(read(root.resolve(String.format("U7IFIX%02X", regionId))));
    for (int i = 0; i < fixed.size(); i++) {
        if (fixed.get(i) == null) {
            continue;
        }
        Constants.ObjectEntries entries = new Constants.ObjectEntries(i, 0, fixed.get(i).length, fixed.get(i), true);
        entries.set();
        Chunk chunk = region.chunks[i / 16][i % 16];
        for (ObjectEntry object : entries.entries) {
            object.currentChunk = chunk;
            chunk.objects.add(object);
        }
    }
        return region;
    }

    private static List<Constants.Xform> readTransforms(Path root) throws Exception {
        List<Constants.Xform> transforms = new ArrayList<>();
        List<byte[]> entries = Constants.readFlex(read(root.resolve("XFORM.TBL")));
        for (int i = 0; i < entries.size(); i++) {
            Constants.Xform transform = null;
            if (entries.get(i) != null) {
                transform = new Constants.Xform(i);
                System.arraycopy(entries.get(i), 0, transform.outputIndices, 0, 256);
            }
            transforms.add(transform);
        }
        return transforms;
    }

    private static BufferedImage renderScene(List<Region> regions, List<ObjectEntry> ordered, Constants.Palette palette,
            Rectangle view, List<Constants.Xform> transforms, boolean useTranslucency) {
        IndexedSurface surface = new IndexedSurface((int) view.width, (int) view.height, transforms);
        surface.reset((int) view.x, (int) view.y);
        for (Region region : regions) {
        for (Chunk[] row : region.chunks) {
            for (Chunk chunk : row) {
                for (int y = 0; y < 16; y++) {
                    for (int x = 0; x < 16; x++) {
                        Shape tile = chunk.shapes[y][x];
                        Record record = Constants.RECORDS.get(tile.shapeIndex);
                        if (!record.isRawChunkBits()) {
                            tile = chunk.shapes[y][x == 0 ? 1 : x - 1];
                            record = Constants.RECORDS.get(tile.shapeIndex);
                        }
                        if (record.isRawChunkBits()) {
                            surface.draw(record.frames[tile.frameIndex],
                                    (chunk.sx * 256 + chunk.cx * 16 + x) * 8, (chunk.sy * 256 + chunk.cy * 16 + y) * 8, false);
                        }
                    }
                }
            }
        }
        }
        for (ObjectEntry object : ordered) {
            Frame frame = ObjectRendering.frameFor(object, 0);
            int x = object.currentChunk.sx * 256 + object.currentChunk.cx * 16 + object.tx;
            int y = object.currentChunk.sy * 256 + object.currentChunk.cy * 16 + object.ty;
            surface.draw(frame, (x + 1) * 8 - 1 - 4 * object.tz - frame.xleft,
                    (y + 1) * 8 - 1 - 4 * object.tz - frame.yabove,
                    useTranslucency && Constants.RECORDS.get(object.shapeIndex).isTranslucent());
        }
        BufferedImage image = new BufferedImage(surface.width, surface.height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < surface.height; y++) {
            for (int x = 0; x < surface.width; x++) {
                int rgba = palette.rgb(surface.pixelAt((int) view.x + x, (int) view.y + y));
                image.setRGB(x, y, (rgba >>> 8) | 0xff000000);
            }
        }
        return image;
    }

    private static void verifyStainedGlass(List<Region> regions, List<ObjectEntry> objects, Constants.Palette palette,
            List<Constants.Xform> transforms) throws Exception {
        Rectangle view = new Rectangle(1014 * 8, 2207 * 8, 48 * 8, 44 * 8);
        List<ObjectEntry> ordered = ObjectRendering.orderObjects(objects, 0, view);
        int windowCount = 0;
        java.util.Set<Integer> specialColors = new java.util.HashSet<>();
        for (ObjectEntry object : ordered) {
            if ((object.shapeIndex == 438 || object.shapeIndex == 732) && object.frameIndex == 4) {
                Record record = Constants.RECORDS.get(object.shapeIndex);
                assertTrue(record.isTranslucent());
                Frame frame = ObjectRendering.frameFor(object, 0);
                assertTrue(frame.hasTranslucentPixels());
                for (int i = 0; i < frame.pixels.capacity(); i++) {
                    int color = frame.pixels.get(i) & 255;
                    if (color >= 238 && color < 255) {
                        specialColors.add(color);
                    }
                }
                windowCount++;
            }
        }
        assertTrue(windowCount >= 3, "Expected the chapel's stained-glass windows");
        assertTrue(specialColors.size() >= 3, "Glass must contain several distinct transform colors");
        BufferedImage before = renderScene(regions, ordered, palette, view, transforms, false);
        BufferedImage after = renderScene(regions, ordered, palette, view, transforms, true);
        int changed = 0;
        for (int y = 0; y < after.getHeight(); y++) {
            for (int x = 0; x < after.getWidth(); x++) {
                if (after.getRGB(x, y) != before.getRGB(x, y)) {
                    changed++;
                }
            }
        }
        assertTrue(changed > 0, "Translucent panes must not use ordinary palette colors");
        ImageIO.write(before, "png", Path.of("target", "stained-glass-before.png").toFile());
        ImageIO.write(after, "png", Path.of("target", "stained-glass-after.png").toFile());
        System.out.printf("Chapel: %d glass windows, source transform colors %s, %d corrected pixels%n",
                windowCount, specialColors, changed);
    }

    private static void verifyBoundaryTree(List<Region> regions, List<ObjectEntry> objects, Constants.Palette palette,
            List<Constants.Xform> transforms) throws Exception {
        Rectangle view = new Rectangle(1008 * 8, 2245 * 8, 36 * 8, 32 * 8);
        List<ObjectEntry> ordered = ObjectRendering.orderObjects(objects, 0, view);
        BufferedImage preview = renderScene(regions, ordered, palette, view, transforms, true);
        ImageIO.write(preview, "png", Path.of("target", "tree-wall-boundary.png").toFile());
        int tree = findObject(ordered, 453, 1023, 2263);
        int wall = findObject(ordered, 349, 1024, 2260);
        assertTrue(tree >= 0 && wall >= 0, "Expected tree and west wall at the region boundary");
        assertTrue(tree < wall, "East chunk's wall must cover the overlapping tree edge");
    }

    private static int findObject(List<ObjectEntry> objects, int shape, int x, int y) {
        for (int i = 0; i < objects.size(); i++) {
            ObjectEntry object = objects.get(i);
            int ox = object.currentChunk.sx * 256 + object.currentChunk.cx * 16 + object.tx;
            int oy = object.currentChunk.sy * 256 + object.currentChunk.cy * 16 + object.ty;
            if (object.shapeIndex == shape && ox == x && oy == y && object.tz == 0) {
                return i;
            }
        }
        return -1;
    }

    private static void verifyWalkingAndDoors(List<Region> regions, List<ObjectEntry> objects) {
        Region[][] map = new Region[12][12];
        for (Region region : regions) {
            map[region.id / 12][region.id % 12] = region;
        }
        WorldCollision collision = new WorldCollision(map, Constants.RECORDS);
        assertEquals(collision.findWalkingLift(1060, 2209, 0, 4), -1, "Tree trunk must block walking");
        assertEquals(collision.findWalkingLift(1063, 2180, 0, 4), -1, "Solid wall must block walking");
        assertEquals(collision.findWalkingLift(1059, 2182, 0, 4), 1, "A low bed allows a one-lift step");
        PlayerMovement walker = new PlayerMovement(collision, 4);
        walker.setPosition(1023, 2244, 0);
        assertTrue(walker.tryMove(Constants.Direction.EAST), "Open ground across a region boundary must be walkable");
        assertEquals(walker.getX(), 1024);

        ObjectEntry door = objects.get(findObject(objects, 376, 1071, 2188));
        int shape = door.shapeIndex;
        int frame = door.frameIndex;
        Frame sprite = door.frame;
        DoorInteraction interaction = new DoorInteraction(collision);
        try {
            assertEquals(door.frameIndex, 9);
            assertEquals(collision.findWalkingLift(1069, 2188, 0, 4), 0, "Original open doorway is passable");
            assertEquals(interaction.toggleNearest(1069, 2189, 0, 4), DoorInteraction.Result.CLOSED);
            assertEquals(door.shapeIndex, 270);
            assertEquals(door.frameIndex, 8);
            assertEquals(collision.findWalkingLift(1069, 2188, 0, 4), -1, "Closing the door must block the opening");
            assertEquals(interaction.toggleNearest(1069, 2189, 0, 4), DoorInteraction.Result.OPENED);
            assertEquals(collision.findWalkingLift(1069, 2188, 0, 4), 0, "Reopening must clear the opening immediately");
            door.frameIndex = 10;
            assertEquals(interaction.toggleNearest(1069, 2189, 0, 4), DoorInteraction.Result.LOCKED);
            door.frameIndex = 11;
            assertEquals(interaction.toggleNearest(1069, 2189, 0, 4), DoorInteraction.Result.MAGIC_LOCKED);
        } finally {
            door.shapeIndex = shape;
            door.frameIndex = frame;
            door.frame = sprite;
        }
    }

    private static void verifyWalkingCursorPixels(Path root, Constants.Palette palette) throws Exception {
        byte[] bytes = Files.readAllBytes(root.resolve("POINTERS.SHP"));
        Record pointers = new Record(0, 0, bytes.length, bytes);
        pointers.decodeFrames();
        try {
            for (int index : new int[]{0, 8, 9, 10, 11, 12, 13, 14, 15}) {
                Frame frame = pointers.frames[index];
                com.badlogic.gdx.graphics.Pixmap image = MovementCursor.pixels(frame, palette);
                try {
                    assertEquals(image.getWidth(), 32);
                    assertEquals(image.getHeight(), 32);
                    assertTrue(frame.xleft * 2 >= 0 && frame.xleft * 2 < 32);
                    assertTrue(frame.yabove * 2 >= 0 && frame.yabove * 2 < 32);
                    for (int y = 0; y < frame.height; y++) {
                        for (int x = 0; x < frame.width; x++) {
                            int expected = palette.rgb(frame.pixels.get(y * frame.width + x) & 255);
                            assertEquals(image.getPixel(x * 2, y * 2), expected);
                            assertEquals(image.getPixel(x * 2 + 1, y * 2 + 1), expected);
                        }
                    }
                } finally {
                    image.dispose();
                }
            }
        } finally {
            for (Frame frame : pointers.frames) {
                frame.bi.dispose();
            }
        }
    }

    private static void verifyPortcullises(List<Region> regions, List<ObjectEntry> objects, Constants.Palette palette,
            List<Constants.Xform> transforms) throws Exception {
        Region[][] map = new Region[12][12];
        for (Region region : regions) {
            map[region.id / 12][region.id % 12] = region;
        }
        WorldCollision collision = new WorldCollision(map, Constants.RECORDS);
        int[][] gates = {
            {949, 1096, 2213, 271, 1102, 2217, 1}, // East gate.
            {950, 1013, 2104, 272, 1017, 2097, 3}, // North gate.
            {950, 1013, 2328, 272, 1017, 2334, 2}  // South gate.
        };
        for (int[] data : gates) {
            ObjectEntry winch = objects.get(findObject(objects, data[0], data[1], data[2]));
            ObjectEntry gate = objects.get(findObject(objects, data[3], data[4], data[5]));
            assertEquals(winch.quality, data[6]);
            assertEquals(gate.quality, winch.quality);
            Record info = Constants.RECORDS.get(gate.shapeIndex);
            int passageX = data[4] - info.get3dXtiles(gate.frameIndex) / 2;
            int passageY = data[5] - info.get3dYtiles(gate.frameIndex) / 2;
            int actorX = data[1] + 1;
            int actorY = data[2];
            int startLift = gate.tz;
            int startFrame = winch.frameIndex;
            Frame startSprite = winch.frame;
            Rectangle view = new Rectangle((data[1] - 8) * 8, (data[2] - 7) * 8, 26 * 8, 24 * 8);
            PortcullisInteraction controls = new PortcullisInteraction(collision);
            try {
                List<ObjectEntry> drawn = ObjectRendering.orderObjects(objects, 0, view);
                Frame frame = ObjectRendering.frameFor(winch, 0);
                int left = (data[1] + 1) * 8 - 1 - frame.xleft;
                int top = (data[2] + 1) * 8 - 1 - frame.yabove;
                boolean pickable = false;
                for (int y = 0; y < frame.height && !pickable; y++) {
                    for (int x = 0; x < frame.width && !pickable; x++) {
                        pickable = ObjectRendering.pickObject(drawn, left + x + 0.5f, top + y + 0.5f, 0) == winch;
                    }
                }
                assertTrue(pickable, "Original winch must have visible selectable pixels");
                if (data[6] == 1) {
                    ImageIO.write(renderScene(regions, drawn, palette, view, transforms, true), "png",
                            Path.of("target", "portcullis-before.png").toFile());
                }
                assertEquals(collision.findWalkingLift(passageX, passageY, 0, 4), -1);
                assertEquals(controls.activate(winch, actorX, actorY, 0, 4), PortcullisInteraction.Result.RAISING);
                for (int i = 0; i < 4; i++) {
                    controls.update(0.1f, actorX, actorY, 0, 4);
                }
                assertEquals(gate.tz, 4);
                assertEquals(collision.findWalkingLift(passageX, passageY, 0, 4), 0,
                        "Original Trinsic portcullis must clear the walking passage");
                if (data[6] == 1) {
                    drawn = ObjectRendering.orderObjects(objects, 0, view);
                    ImageIO.write(renderScene(regions, drawn, palette, view, transforms, true), "png",
                            Path.of("target", "portcullis-after.png").toFile());
                }
                assertEquals(controls.activate(winch, actorX, actorY, 0, 4), PortcullisInteraction.Result.LOWERING);
                for (int i = 0; i < 4; i++) {
                    controls.update(0.1f, actorX, actorY, 0, 4);
                }
                assertEquals(gate.tz, 0);
                assertEquals(collision.findWalkingLift(passageX, passageY, 0, 4), -1);
            } finally {
                gate.tz = startLift;
                winch.frameIndex = startFrame;
                winch.frame = startSprite;
            }
        }
        System.out.println("Verified north, east, and south Trinsic winches and portcullises");
    }
}
