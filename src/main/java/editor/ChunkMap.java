package editor;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import static ultima7.GameData.CHUNKS_PER_REGION;
import static ultima7.GameData.REGIONS_PER_AXIS;

final class ChunkMap {
    static final int SIDE = REGIONS_PER_AXIS * CHUNKS_PER_REGION;
    final int width = SIDE, height = SIDE;
    // Zero-filled cells reference the open ocean in Black Gate.
    private final ByteBuffer data = ByteBuffer.allocate(SIDE * SIDE * 2).order(ByteOrder.LITTLE_ENDIAN);

    private int offset(int x, int y) {
        if (x < 0 || x >= width || y < 0 || y >= height) throw new IndexOutOfBoundsException();
        int n = CHUNKS_PER_REGION;
        int region = y / n * REGIONS_PER_AXIS + x / n;
        return 2 * (region * n * n + y % n * n + x % n);
    }

    int get(int x, int y) {
        return Short.toUnsignedInt(data.getShort(offset(x, y)));
    }

    void put(int x, int y, int chunk) {
        data.putShort(offset(x, y), (short) chunk);
    }

    static ChunkMap load(Path file, int count) throws IOException {
        if (Files.size(file) != SIDE * SIDE * 2) throw new IOException("Invalid U7MAP length.");
        ChunkMap map = new ChunkMap();
        map.data.put(Files.readAllBytes(file));
        for (int i = 0; i < map.data.capacity(); i += 2) {
            if (Short.toUnsignedInt(map.data.getShort(i)) >= count) {
                throw new IOException("Map references an unavailable chunk at byte " + i);
            }
        }
        return map;
    }

    void save(Path directory) throws IOException {
        Files.createDirectories(directory);
        MapStore.replace(directory.resolve("U7MAP"), data.array());
    }
}
