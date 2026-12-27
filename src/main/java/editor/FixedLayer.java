package editor;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import ultima7.GameData.Chunk;
import ultima7.GameData.ObjectEntry;

final class FixedLayer {

    static final int REGIONS = 144;
    private static final int DATA = 128 + 256 * 8;
    private final Map<Integer, List<Item>> chunks = new HashMap<>();
    private final byte[][] archives = new byte[REGIONS][];
    private final boolean[] changed = new boolean[REGIONS];

    static final class Item extends ObjectEntry {

        final int x, y;
        private final int reserved;

        Item(int x, int y, int z, int shape, int frame) {
            if (x < 0 || y < 0 || x >= 3072 || y >= 3072 || z < 0 || z > 255
                    || shape < 0 || shape > 1023 || frame < 0 || frame > 63) {
                throw new IllegalArgumentException("Invalid IFIX object");
            }
            this.x = x;
            this.y = y;
            tx = x & 15;
            ty = y & 15;
            tz = z & 15;
            reserved = z & 240;
            shapeIndex = shape;
            frameIndex = frame;
            fixed = true;
            currentChunk = new Chunk(x / 256, y / 256, x / 16 % 16, y / 16 % 16, 0, null);
        }

        int key() {
            return (y / 256 * 12 + x / 256) * 256 + (y / 16 % 16) * 16 + x / 16 % 16;
        }
    }

    static String file(int region) {
        return String.format("U7IFIX%02X", region);
    }

    static FixedLayer load(Path folder, boolean original) throws IOException {
        FixedLayer layer = new FixedLayer();
        for (int region = 0; region < REGIONS; region++) {
            Path path = folder.resolve(file(region));
            if (!original && Files.notExists(path)) {
                continue; // Legacy terrain-only map.
            }
            layer.decode(region, Files.readAllBytes(path));
        }
        return layer;
    }

    void decode(int region, byte[] data) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN);
        if (data.length < DATA || b.getInt(80) != 0xffff1a00 || b.getInt(84) != 256 || b.getInt(88) != 0xcc) {
            throw new IOException("Unsupported IFIX archive " + file(region));
        }
        for (int i = 0; i < 256; i++) {
            int offset = b.getInt(128 + i * 8), length = b.getInt(132 + i * 8);
            if (length == 0) {
                continue;
            }
            if (offset < DATA || length < 0 || length % 4 != 0 || offset > data.length - length) {
                throw new IOException("Invalid chunk " + i + " in " + file(region));
            }
            List<Item> items = new ArrayList<>();
            chunks.put(region * 256 + i, items);
            for (int p = offset; p < offset + length; p += 4) {
                int xy = b.get(p) & 255, shape = b.getShort(p + 2) & 65535;
                items.add(new Item(region % 12 * 256 + i % 16 * 16 + (xy >> 4),
                        region / 12 * 256 + i / 16 * 16 + (xy & 15),
                        b.get(p + 1) & 255, shape & 1023, shape >> 10));
            }
        }
        archives[region] = data;
    }

    List<Item> at(int cx, int cy) {
        int region = cy / 16 * 12 + cx / 16;
        return chunks.getOrDefault(region * 256 + cy % 16 * 16 + cx % 16, List.of());
    }

    boolean add(Item item) {
        List<Item> items = chunks.computeIfAbsent(item.key(), k -> new ArrayList<>());
        for (Item old : items) {
            if (old.x == item.x && old.y == item.y && old.tz == item.tz
                    && old.shapeIndex == item.shapeIndex && old.frameIndex == item.frameIndex) {
                return false;
            }
        }
        items.add(item);
        changed[item.key() / 256] = true;
        return true;
    }

    int remove(Item item) {
        List<Item> items = chunks.get(item.key());
        for (int i = 0; i < items.size(); i++) {
            if (items.get(i) != item) {
                continue;
            }
            items.remove(i);
            changed[item.key() / 256] = true;
            return i;
        }
        throw new IllegalStateException("Missing IFIX object");
    }

    void restore(Item item, int index) {
        // Preserve the original order even when a native file contains duplicates.
        chunks.get(item.key()).add(index, item);
        changed[item.key() / 256] = true;
    }

    boolean replace(Item before, Item after, EditHistory history) {
        if (before.x == after.x && before.y == after.y && before.tz == after.tz
                && before.shapeIndex == after.shapeIndex && before.frameIndex == after.frameIndex) {
            return false;
        }
        for (Item item : at(after.x / 16, after.y / 16)) {
            if (item != before && item.x == after.x && item.y == after.y && item.tz == after.tz
                    && item.shapeIndex == after.shapeIndex && item.frameIndex == after.frameIndex) {
                throw new IllegalArgumentException("That object is already there.");
            }
        }
        Item next = new Item(after.x, after.y, before.reserved | after.tz, after.shapeIndex, after.frameIndex);
        int oldIndex = remove(before);
        List<Item> destination = chunks.computeIfAbsent(next.key(), k -> new ArrayList<>());
        int newIndex = before.key() == next.key() ? oldIndex : destination.size();
        restore(next, newIndex);
        history.record(() -> {
            remove(next);
            restore(before, oldIndex);
        }, () -> {
            remove(before);
            restore(next, newIndex);
        });
        return true;
    }

    byte[] encode(int region) {
        byte[] source = archives[region];
        if (!changed[region] && source != null) {
            return source;
        }
        int bytes = DATA;
        for (int i = 0; i < 256; i++) {
            bytes += chunks.getOrDefault(region * 256 + i, List.of()).size() * 4;
        }
        ByteBuffer b = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN);
        if (source != null) {
            b.put(source, 0, 128);
        } else {
            b.putInt(80, 0xffff1a00).putInt(84, 256).putInt(88, 0xcc);
        }
        b.position(DATA);
        for (int i = 0; i < 256; i++) {
            List<Item> items = chunks.get(region * 256 + i);
            if (items == null || items.isEmpty()) {
                continue;
            }
            b.putInt(128 + i * 8, b.position());
            b.putInt(132 + i * 8, items.size() * 4);
            for (Item item : items) {
                b.put((byte) (item.tx << 4 | item.ty)).put((byte) (item.reserved | item.tz));
                b.putShort((short) (item.shapeIndex | item.frameIndex << 10));
            }
        }
        return b.array();
    }
}
