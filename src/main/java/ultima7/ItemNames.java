package ultima7;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import ultima7.Shapes.ShapeClass;

final class ItemNames {

    private final List<byte[]> text;
    private final List<ShapeRecord> records;

    ItemNames(Path file, List<ShapeRecord> records) throws IOException {
        this(GameDataLoader.readFlex(ByteBuffer.wrap(Files.readAllBytes(file)).order(ByteOrder.LITTLE_ENDIAN)), records);
    }

    ItemNames(List<byte[]> text, List<ShapeRecord> records) {
        this.text = text;
        this.records = records;
    }

    String name(ObjectEntry item) {
        if (item.npc != null) {
            return UsecodeWorld.name(item);
        }
        int shape = item.shapeIndex, frame = item.frameIndex & 31;
        int index = shape;
        if (shape == 377) {
            index = 0x500 + 11 + frame; // Food.
        } else if (shape == 650 && frame <= 1) {
            index = 0x500 + 44 - frame;
        } else if (shape == 675 && frame <= 20) {
            index = 0x500 + 45 + frame;
        } else if (shape == 842 && frame <= 7) {
            index = 0x500 + frame; // Reagents.
        } else if (shape == 955 && frame <= 2) {
            index = 0x500 + 8 + frame;
        }
        String raw = entry(index);
        if (raw.isEmpty()) {
            raw = entry(shape);
        }
        if (raw.isEmpty()) {
            raw = Shapes.SHAPE_NAMES.getOrDefault(shape, "Item " + shape).replace('_', ' ').toLowerCase(Locale.ROOT);
            if (raw.isEmpty()) {
                raw = "Item " + shape;
            }
        }
        int quantity = shape >= 0 && shape < records.size() && records.get(shape).getShapeClass() == ShapeClass.QUANTITY
                ? Math.max(1, item.quality & 127) : 1;
        return format(raw, quantity);
    }

    private String entry(int index) {
        if (index < 0 || index >= text.size() || text.get(index) == null) {
            return "";
        }
        byte[] bytes = text.get(index);
        int end = 0;
        while (end < bytes.length && bytes[end] != 0) {
            end++;
        }
        return new String(bytes, 0, end, StandardCharsets.ISO_8859_1).trim();
    }

    static String format(String raw, int quantity) {
        String[] parts = raw.split("/", -1);
        if (parts.length != 4) {
            return quantity <= 1 ? raw : quantity + " " + raw;
        }
        if (quantity > 1) {
            return quantity + " " + parts[1] + parts[3];
        }
        return (parts[0].isEmpty() ? "" : parts[0] + " ") + parts[1] + parts[2];
    }
}
