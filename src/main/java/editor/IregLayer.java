package editor;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntFunction;
import ultima7.GameData.Chunk;
import ultima7.GameData.ObjectEntry;
import ultima7.Shapes;
import ultima7.Shapes.ShapeClass;

final class IregLayer {

    private final InitialArchive archive;
    private final Map<Integer, List<Item>> chunks = new HashMap<>();
    private final IntFunction<ShapeClass> classes;

    static final class Item extends ObjectEntry {

        final int x, y;
        final ShapeClass kind;
        final byte[] data;
        final List<Item> children = new ArrayList<>();
        byte[] prefix = new byte[0];
        int terminator = 1;

        Item(int x, int y, ShapeClass kind, byte[] data) {
            this.x = x;
            this.y = y;
            this.kind = kind;
            this.data = data;
            tx = x & 15;
            ty = y & 15;
            currentChunk = new Chunk(x / 256, y / 256, x / 16 % 16, y / 16 % 16, 0, null);
            shapeIndex = (data[2] & 255) | (data[3] & 3) << 8;
            frameIndex = (data[3] & 255) >>> 2;
            tz = (data[liftIndex()] & 255) >>> 4;
            quality = data[data.length <= 10 ? 5 : 7] & 255;
        }

        int liftIndex() {
            return data.length <= 10 ? 4 : data.length == 13 ? 10 : 9;
        }

        int key() {
            return keyFor(x / 16, y / 16);
        }

        boolean container() {
            return kind == ShapeClass.CONTAINER;
        }

        boolean trigger() {
            return kind == ShapeClass.HATCHABLE;
        }

        boolean hasFlags() {
            return container() || kind == ShapeClass.QUALITY_FLAGS;
        }

        int flagIndex() {
            return container() ? data.length - 1 : 5;
        }

        boolean flag(int bit) {
            return (data[flagIndex()] & bit) != 0;
        }

        int quantity() {
            return Math.max(1, quality & 127);
        }

        void setQuality(int value) {
            quality = value;
            data[data.length <= 10 ? 5 : 7] = (byte) value;
        }

        void setFlag(int bit, boolean enabled) {
            int i = flagIndex();
            data[i] = (byte) (enabled ? data[i] | bit : data[i] & ~bit);
            if (i == 5) {
                quality = data[i] & 255;
            }
        }

        Item copy() {
            Item copy = new Item(x, y, kind, data.clone());
            copy.prefix = prefix;
            copy.terminator = terminator;
            for (Item child : children) {
                copy.children.add(child.copy());
            }
            return copy;
        }

        void updateContents() {
            if (!container()) {
                return;
            }
            int last = children.isEmpty() ? 0 : children.get(children.size() - 1).shapeIndex;
            data[4] = (byte) last;
            data[5] = (byte) (last >>> 8);
        }

        void write(ByteArrayOutputStream out) {
            out.writeBytes(prefix);
            out.write(data.length);
            out.writeBytes(data);
            if (container() && (data[4] != 0 || data[5] != 0)) {
                for (Item child : children) {
                    child.write(out);
                }
                out.write(terminator);
            }
        }

        byte[] bytes() {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            write(out);
            return out.toByteArray();
        }
    }

    IregLayer(byte[] source, IntFunction<ShapeClass> classes, boolean blank) throws IOException {
        archive = new InitialArchive(source);
        this.classes = classes;
        if (blank) {
            return;
        }
        for (int region = 0; region < 144; region++) {
            ByteBuffer in = archive.region(region);
            for (int i = 0; i < 256; i++) {
                int key = region * 256 + i;
                while (in.hasRemaining() && in.get(in.position()) != 0) {
                    Item item = read(in, region, 0);
                    if (item.key() != key) {
                        throw new IOException("Unexpected IREG chunk in region " + region);
                    }
                    chunks.computeIfAbsent(key, k -> new ArrayList<>()).add(item);
                }
                if (!in.hasRemaining()) {
                    throw new IOException("Truncated IREG region " + region);
                }
                in.get();
            }
            if (in.hasRemaining()) {
                throw new IOException("Unsupported trailing IREG data in region " + region);
            }
        }
    }

    private Item read(ByteBuffer in, int region, int depth) throws IOException {
        if (depth > 64 || !in.hasRemaining()) {
            throw new IOException("Invalid container nesting");
        }
        int n = in.get() & 255;
        byte[] prefix = new byte[0];
        if (n == 2 && in.remaining() >= 3) {
            prefix = new byte[]{2, in.get(), in.get()};
            n = in.get() & 255;
        }
        if ((n != 6 && n != 10 && n != 12 && n != 13 && n != 18) || n > in.remaining()) {
            throw new IOException("Unsupported IREG record length " + n + " in region " + region);
        }
        byte[] raw = new byte[n];
        in.get(raw);
        int shape = (raw[2] & 255) | ((raw[3] & 3) << 8);
        ShapeClass kind = classes.apply(shape);
        int x = (raw[0] & 255) + (depth == 0 ? region % 12 * 256 : 0);
        int y = (raw[1] & 255) + (depth == 0 ? region / 12 * 256 : 0);
        Item item = new Item(x, y, kind, raw);
        item.prefix = prefix;
        if (item.container()) {
            if (n != 12 && n != 13) {
                throw new IOException("Invalid IREG container");
            }
            if (raw[4] != 0 || raw[5] != 0) {
                while (in.hasRemaining() && (in.get(in.position()) & 255) > 1) {
                    item.children.add(read(in, region, depth + 1));
                }
                if (!in.hasRemaining()) {
                    throw new IOException("Unterminated IREG container");
                }
                item.terminator = in.get() & 255;
            }
        }
        return item;
    }

    static boolean placeable(ShapeClass kind) {
        return kind == ShapeClass.CONTAINER || kind == ShapeClass.QUALITY || kind == ShapeClass.QUANTITY
                || kind == ShapeClass.HAS_HP || kind == ShapeClass.QUALITY_FLAGS || kind == ShapeClass.SPELLBOOK;
    }

    Item create(Item old, int shape, int frame, int x, int y, int z) {
        if (shape < 0 || shape > 1023 || frame < 0 || frame > 63 || x < 0 || y < 0
                || x >= 3072 || y >= 3072 || z < 0 || z > 15) {
            throw new IllegalArgumentException("Invalid IREG position or shape.");
        }
        ShapeClass kind = classes.apply(shape);
        boolean same = old != null && old.shapeIndex == shape;
        if (!same && (!placeable(kind) || Shapes.isEditorMarker(shape))) {
            throw new IllegalArgumentException("Choose an IREG item or container.");
        }
        if (old != null && old.container() && !old.children.isEmpty() && kind != ShapeClass.CONTAINER) {
            throw new IllegalArgumentException("Empty the container before changing its type.");
        }
        boolean keep = old != null && old.kind == kind;
        byte[] raw = keep ? old.data.clone() : new byte[kind == ShapeClass.CONTAINER ? 12 : kind == ShapeClass.SPELLBOOK ? 18 : 6];
        raw[0] = (byte) x;
        raw[1] = (byte) y;
        raw[2] = (byte) shape;
        raw[3] = (byte) (frame << 2 | shape >>> 8);
        if (!keep && kind == ShapeClass.QUANTITY) {
            raw[5] = 1;
        }
        if (!keep && kind == ShapeClass.SPELLBOOK) {
            raw[17] = -1;
        }
        int lift = raw.length <= 10 ? 4 : raw.length == 13 ? 10 : 9;
        raw[lift] = (byte) (z << 4 | raw[lift] & 15);
        Item result = new Item(x, y, kind, raw);
        if (old != null) {
            result.prefix = old.prefix;
            result.terminator = old.terminator;
            result.children.addAll(old.children);
        }
        return result;
    }

    private static int keyFor(int cx, int cy) {
        return (cy / 16 * 12 + cx / 16) * 256 + cy % 16 * 16 + cx % 16;
    }

    List<Item> at(int cx, int cy) {
        return chunks.getOrDefault(keyFor(cx, cy), List.of());
    }

    // Changes replace complete trees. Undo restores object identity and native record order.
    boolean change(Item before, Item after, EditHistory history) {
        if (before == null && after == null) {
            return false;
        }
        if (before != null && after != null && before.key() == after.key()
                && Arrays.equals(before.bytes(), after.bytes())) {
            return false;
        }
        List<Item> from = before == null ? null : chunks.get(before.key());
        List<Item> to = after == null ? null : chunks.computeIfAbsent(after.key(), k -> new ArrayList<>());
        int index = 0;
        if (from != null) {
            while (index < from.size() && from.get(index) != before) {
                index++;
            }
            if (index == from.size()) {
                return false;
            }
        }
        final int oldIndex = index;
        int newIndex = to == null ? -1 : to == from ? index : to.size();
        Runnable apply = () -> {
            if (from != null) {
                from.remove(oldIndex);
            }
            if (to != null) {
                to.add(newIndex, after);
            }
        };
        apply.run();
        history.record(() -> {
            if (to != null) {
                to.remove(newIndex);
            }
            if (from != null) {
                from.add(oldIndex, before);
            }
        }, apply);
        return true;
    }

    byte[] encode() {
        byte[][] regions = new byte[144][];
        for (int r = 0; r < regions.length; r++) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            for (int i = 0; i < 256; i++) {
                for (Item item : chunks.getOrDefault(r * 256 + i, List.of())) {
                    item.write(out);
                }
                out.write(0);
            }
            regions[r] = out.toByteArray();
        }
        return archive.encode(regions);
    }
}
