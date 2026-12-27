package editor;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

final class InitialArchive {

    private final byte[] source;
    private final ByteBuffer directory;
    private final int[] slots = new int[144];
    private final List<Integer> entries = new ArrayList<>();

    InitialArchive(byte[] source) throws IOException {
        this.source = source;
        directory = ByteBuffer.wrap(source).order(ByteOrder.LITTLE_ENDIAN);
        if (source.length < 128 || directory.getInt(80) != 0xffff1a00) {
            throw new IOException("Invalid INITGAME.DAT");
        }
        int count = directory.getInt(84);
        if (count < 144 || count > (source.length - 128) / 8) {
            throw new IOException("Invalid FLEX directory");
        }
        for (int i = 0; i < count; i++) {
            int slot = 128 + i * 8;
            int offset = directory.getInt(slot), length = directory.getInt(slot + 4);
            if (length == 0) {
                continue;
            }
            if (offset < 128 + count * 8 || length < 0 || offset > source.length - length) {
                throw new IOException("Invalid FLEX member " + i);
            }
            entries.add(slot);
            if (length < 13) {
                continue;
            }
            String name = new String(source, offset, 13, StandardCharsets.ISO_8859_1)
                    .split("\\x00", 2)[0].toUpperCase(Locale.ROOT);
            if (!name.matches("U7IREG[0-9A-F]{2}[.]?")) {
                continue;
            }
            int region = Integer.parseInt(name.substring(6, 8), 16);
            if (region < slots.length) {
                if (slots[region] != 0) {
                    throw new IOException("Duplicate " + name);
                }
                slots[region] = slot;
            }
        }
        entries.sort(Comparator.comparingInt(directory::getInt));
        int end = 128 + count * 8;
        for (int slot : entries) {
            if (directory.getInt(slot) < end) {
                throw new IOException("Overlapping INITGAME members");
            }
            end = directory.getInt(slot) + directory.getInt(slot + 4);
        }
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] == 0) {
                throw new IOException(String.format("Missing U7IREG%02X", i));
            }
        }
    }

    ByteBuffer region(int id) {
        int slot = slots[id];
        return directory.slice(directory.getInt(slot) + 13, directory.getInt(slot + 4) - 13)
                .order(ByteOrder.LITTLE_ENDIAN);
    }

    byte[] encode(byte[][] regions) {
        int cursor = 0;
        ByteArrayOutputStream out = new ByteArrayOutputStream(source.length);
        byte[] header = java.util.Arrays.copyOf(source, 128 + directory.getInt(84) * 8);
        ByteBuffer updated = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN);
        for (int slot : entries) {
            int offset = directory.getInt(slot), length = directory.getInt(slot + 4);
            out.write(source, cursor, offset - cursor);
            updated.putInt(slot, out.size());
            int region = 0;
            while (region < slots.length && slots[region] != slot) {
                region++;
            }
            if (region == slots.length) {
                out.write(source, offset, length);
            } else {
                out.write(source, offset, 13);
                out.writeBytes(regions[region]);
                updated.putInt(slot + 4, 13 + regions[region].length);
            }
            cursor = offset + length;
        }
        out.write(source, cursor, source.length - cursor);
        byte[] result = out.toByteArray();
        System.arraycopy(header, 0, result, 0, header.length);
        return result;
    }
}
