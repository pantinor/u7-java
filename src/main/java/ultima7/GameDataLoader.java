package ultima7;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.List;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.nio.charset.StandardCharsets;
import ultima7.GameData.*;
import ultima7.Shapes.ShapeClass;
import static ultima7.GameData.CHUNKS_PER_REGION;
import static ultima7.GameData.REGIONS_PER_AXIS;
import static ultima7.GameData.TILES_PER_CHUNK;

final class GameDataLoader {

    static final Path STATIC_DIR = Path.of("D:/ultima/ULTIMA7/STATIC");

    private final GameData game;

    private final Map<String, byte[]> initialFiles;
    private SaveGame save;

    private GameDataLoader(Path staticDir) throws IOException {
        initialFiles = readInitialFiles(staticDir.resolve("INITGAME.DAT"));
        game = new GameData(staticDir, requiredFile(initialFiles, "FLAGINIT"));
    }

    private GameDataLoader(GameData terrain) {
        initialFiles = Map.of();
        game = terrain;
    }

    static void loadTerrainArt(GameData terrain) throws IOException {
        GameDataLoader loader = new GameDataLoader(terrain);
        loader.loadPalettes();
        loader.loadShapes();
    }

    static GameData newGame(Path staticDir) throws IOException {
        return new GameDataLoader(staticDir).load();
    }

    static GameData savedGame(Path staticDir, SaveGame save) throws IOException {
        GameDataLoader loader = new GameDataLoader(staticDir);
        loader.save = save;
        return loader.load();
    }

    static Map<String, byte[]> readInitialFiles(Path archive) throws IOException {
        Map<String, byte[]> files = new HashMap<>();
        for (byte[] member : readFlex(readFile(archive))) {
            if (member == null || member.length < 13) {
                continue;
            }
            int end = 0;
            while (end < 13 && member[end] != 0) {
                end++;
            }
            if (end > 0 && member[end - 1] == '.') {
                end--;
            }
            String name = new String(member, 0, end, StandardCharsets.ISO_8859_1).toUpperCase(Locale.ROOT);
            files.put(name, java.util.Arrays.copyOfRange(member, 13, member.length));
        }
        return files;
    }

    static byte[] requiredFile(Map<String, byte[]> files, String name) throws IOException {
        byte[] bytes = files.get(name);
        if (bytes == null) {
            throw new IOException("INITGAME.DAT is missing " + name);
        }
        return bytes;
    }

    private GameData load() throws IOException {
        try {
            loadTransforms();
            loadPalettes();
            loadShapes();
            loadShapeAttributes();
            loadRegions();
            if (save == null) {
                loadObjects();
            }
            loadNpcs();
            if (save != null) {
                save.populate(game);
            }
            return game;
        } catch (IOException | RuntimeException | Error failure) {
            game.dispose();
            throw failure;
        }
    }

    private void loadTransforms() throws IOException {
        ByteBuffer xbb = readFile(game.staticDir.resolve("XFORM.TBL"));

        List<byte[]> transformEntries = readFlex(xbb);
        for (int i = 0; i < transformEntries.size(); i++) {
            byte[] entry = transformEntries.get(i);
            Xform xform = null;
            if (entry != null) {
                if (entry.length != 256) {
                    throw new IllegalArgumentException("Invalid transform length at index " + i);
                }
                xform = new Xform();
                System.arraycopy(entry, 0, xform.outputIndices, 0, 256);
            }
            game.xforms.add(xform);
        }
    }

    private void loadPalettes() throws IOException {
        ByteBuffer pbb = readFile(game.staticDir.resolve("PALETTES.FLX"));

        List<byte[]> paletteEntries = readFlex(pbb);
        for (int i = 0; i < paletteEntries.size(); i++) {
            byte[] entry = paletteEntries.get(i);
            game.palettes.add(entry == null ? null : new Palette(i, entry));
        }
    }

    private void loadShapes() throws IOException {
        ByteBuffer sbb = readFile(game.staticDir.resolve("SHAPES.VGA"));
        byte[] tfa = Files.readAllBytes(game.staticDir.resolve("TFA.DAT"));

        sbb.position(0x54);
        int numRecords = read4(sbb);

        sbb.position(0x80);
        for (int i = 0; i < numRecords; i++) {
            int offset = read4(sbb);
            int len = read4(sbb);
            byte[] entry = new byte[len];

            ShapeRecord rec = new ShapeRecord(i, offset, len, entry);
            game.records.add(rec);

            rec.setShapeInfo(tfa);
        }

        for (ShapeRecord rec : game.records) {
            sbb.position(rec.offset);
            sbb.get(rec.data);
            rec.createTextures(game.dayPalette());
        }
    }

    private void loadShapeAttributes() throws IOException {
        byte[] weights = Files.readAllBytes(game.staticDir.resolve("WGTVOL.DAT"));
        byte[] occludes = Files.readAllBytes(game.staticDir.resolve("OCCLUDE.DAT"));
        for (ShapeRecord rec : game.records) {
            if (rec.num * 2 + 1 < weights.length) {
                rec.weight = weights[rec.num * 2] & 255;
                rec.volume = weights[rec.num * 2 + 1] & 255;
            }
        }

        Equipment.load(game.staticDir, game.records);
        MonsterData.load(game.staticDir.resolve("MONSTERS.DAT"), game.records);

        BitSet occludingShapes = BitSet.valueOf(occludes);
        for (ShapeRecord record : game.records) {
            record.occludes = occludingShapes.get(record.num);
        }
    }

    private void loadRegions() throws IOException {
        ByteBuffer chunks = readFile(game.staticDir.resolve("U7CHUNKS"));
        ByteBuffer map = readFile(game.staticDir.resolve("U7MAP"));
        for (int sy = 0; sy < REGIONS_PER_AXIS; sy++) {
            for (int sx = 0; sx < REGIONS_PER_AXIS; sx++) {
                Region region = new Region(sy * REGIONS_PER_AXIS + sx);
                game.regions[sy][sx] = region;
                for (int cy = 0; cy < CHUNKS_PER_REGION; cy++) {
                    for (int cx = 0; cx < CHUNKS_PER_REGION; cx++) {
                        Shape[][] tiles = new Shape[TILES_PER_CHUNK][TILES_PER_CHUNK];
                        Chunk chunk = new Chunk(sx, sy, cx, cy, read2(map), tiles);
                        region.chunks[cy][cx] = chunk;
                        readTiles(chunks, chunk);
                    }
                }
            }
        }
    }

    private void readTiles(ByteBuffer chunks, Chunk chunk) {
        chunks.position(chunk.id * TILES_PER_CHUNK * TILES_PER_CHUNK * 2);
        for (int y = 0; y < TILES_PER_CHUNK; y++) {
            for (int x = 0; x < TILES_PER_CHUNK; x++) {
                int tile = read2(chunks);
                Shape shape = new Shape(tile & 0x3ff, (tile >> 10) & 0x1f);
                chunk.shapes[y][x] = shape;
                ShapeRecord record = game.records.get(shape.shapeIndex);
                if (save != null || record.isRawChunkBits()) {
                    continue;
                }

                ObjectEntry object = new ObjectEntry();
                object.fixed = true;
                object.tx = x;
                object.ty = y;
                object.flat = record.get3dHeight() == 0;
                object.shapeIndex = shape.shapeIndex;
                object.frameIndex = shape.frameIndex;
                object.frame = record.frames[object.frameIndex];
                object.currentChunk = chunk;
                chunk.objects.add(object);
            }
        }
    }

    private void loadObjects() throws IOException {
        for (Region[] row : game.regions) {
            for (Region region : row) {
                getIRegObjects(region, "U7IREG");
                getFixedObjects(region, "U7IFIX");
            }
        }
    }

    private void loadNpcs() throws IOException {
        game.npcs.addAll(NpcLoader.read(ByteBuffer.wrap(requiredFile(initialFiles, "NPC.DAT")), game.records));
        if (save == null) {
            NpcLoader.populate(game.regions, game.records, game.npcs);
        }

    }

    private void getFixedObjects(Region region, String prefix) throws IOException {
        String fname = String.format("%s%02X", prefix, region.id);
        readFixedObjects(game.records, region, readFile(game.staticDir.resolve(fname)));
    }

    static void readFixedObjects(List<ShapeRecord> records, Region region, ByteBuffer archive) {
        List<byte[]> chunks = readFlex(archive);
        for (int i = 0; i < Math.min(chunks.size(), CHUNKS_PER_REGION * CHUNKS_PER_REGION); i++) {
            byte[] data = chunks.get(i);
            if (data == null) {
                continue;
            }
            Chunk chunk = region.chunks[i / CHUNKS_PER_REGION][i % CHUNKS_PER_REGION];
            // Each IFIX entry packs local tile, lift, shape and frame into four bytes.
            for (int p = 0; p + 3 < data.length; p += 4) {
                ObjectEntry object = new ObjectEntry();
                object.fixed = true;
                object.tx = (data[p] & 0xff) >>> 4;
                object.ty = data[p] & 15;
                object.tz = data[p + 1] & 15;
                object.shapeIndex = (data[p + 2] & 255) | ((data[p + 3] & 3) << 8);
                object.frameIndex = (data[p + 3] & 255) >>> 2;
                object.frame = records.get(object.shapeIndex).frame(object.frameIndex);
                object.currentChunk = chunk;
                chunk.objects.add(object);
            }
        }
    }

    private static final int IREG_EXTENDED = 254;
    private static final int IREG_SPECIAL = 255;

    private void getIRegObjects(Region region, String prefix) throws IOException {

        String fname = String.format("%s%02X", prefix, region.id);

        ByteBuffer data = ByteBuffer.wrap(requiredFile(initialFiles, fname)).order(ByteOrder.LITTLE_ENDIAN);
        readIRegObjects(game.records, region, data);
    }

    static void readIRegObjects(List<ShapeRecord> records, Region region, ByteBuffer bb) {
        while (bb.position() < bb.limit()) {

            int len = bb.get() & 0xff;

            if (len == 2) {
                read2(bb); // Skip the container index.
                continue;
            }

            if (len == IREG_SPECIAL) {
                //todo
                continue;
            }

            if (len == IREG_EXTENDED) {
                len = bb.get() & 0xff;
            }

            if (len != 6 && len != 10 && len != 12 && len != 18) {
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

            ShapeRecord rec = records.get(e.shapeIndex);

            if (e.frameIndex < rec.frames.length) {
                e.frame = rec.frames[e.frameIndex];
            } else {
                e.frame = rec.frames[rec.frames.length - 1];
            }

            if (len == 18) {
                int start = bb.position() - 4;
                if (e.shapeIndex == Spellbook.SHAPE) {
                    e.spellbook = Spellbook.read(bb, start);
                }
                e.tz = (bb.get(start + 9) & 255) >>> 4;
                bb.position(start + len);
            } else if (len == 6) {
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
                if (e.shapeIndex == 330) {
                    e.readStone(type, probability, e.quality);
                }
                e.tz = (bb.get() >> 4) & 0xf;
                int data2 = read2(bb);
                if (rec.getShapeClass() == ShapeClass.BARGE) {
                    e.bargeWidth = type & 255;
                    e.bargeHeight = type >>> 8;
                }
                if (rec.getShapeClass() == ShapeClass.HATCHABLE) {
                    e.egg = new EggData(type, probability, data1, data2);
                }
            }

            chunk.objects.add(e);

            if (len == 12 && e.egg == null && rec.getShapeClass() != ShapeClass.VIRTUE_STONE
                    && rec.getShapeClass() != ShapeClass.BARGE && read2(bb, bb.position() - 8) != 0) {
                e.contents.addAll(NpcLoader.readInventory(bb, records, 0));
                for (ObjectEntry item : e.contents) {
                    item.owner = e;
                }
            }

        }

    }

    static int read4(ByteBuffer bb) {
        int ret = read4(bb, bb.position());
        bb.getInt();
        return ret;
    }

    static int read4(ByteBuffer bb, int idx) {
        return (bb.get(idx + 0) & 0xff) << 0
                | (bb.get(idx + 1) & 0xff) << 8
                | (bb.get(idx + 2) & 0xff) << 16
                | (bb.get(idx + 3) & 0xff) << 24;
    }

    static int read2(ByteBuffer bb) {
        int ret = read2(bb, bb.position());
        bb.getShort();
        return ret;
    }

    static int read2(ByteBuffer bb, int idx) {
        return (bb.get(idx + 0) & 0xff) << 0
                | (bb.get(idx + 1) & 0xff) << 8;
    }

    private static ByteBuffer readFile(Path path) throws IOException {
        return ByteBuffer.wrap(Files.readAllBytes(path)).order(ByteOrder.LITTLE_ENDIAN);
    }

    static List<byte[]> optionalFlex(Path file) {
        if (Files.isRegularFile(file)) {
            try {
                ByteBuffer archive = readFile(file);
                if (archive.limit() >= 128) {
                    return readFlex(archive);
                }
            } catch (IOException | IllegalArgumentException ex) {
                System.err.println("Cannot load " + file + ": " + ex.getMessage());
            }
        }
        return List.of();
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

}
