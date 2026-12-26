package editor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.testng.annotations.Test;
import static org.testng.Assert.*;

public class ChunkMapTest {
    @Test
    public void nativeRegionLayoutAndBounds() throws IOException {
        Path dir = Files.createTempDirectory("u7map");
        Path binary = dir.resolve("U7MAP");
        try {
            ChunkMap map = new ChunkMap();
            assertEquals(map.get(191, 191), 0);
            map.put(191, 191, 3071);
            map.put(16, 0, 0x345);
            map.put(0, 16, 123);
            map.put(16, 17, 789);
            map.save(dir);
            try (var files = Files.list(dir)) {
                assertEquals(files.count(), 1L);
            }
            byte[] bytes = Files.readAllBytes(binary);
            assertEquals(bytes.length, 73728);
            assertEquals(bytes[512], (byte) 0x45);
            assertEquals(bytes[513], (byte) 3);
            assertEquals(bytes[12 * 512], (byte) 123);
            assertEquals(bytes[73727], (byte) 11);
            ChunkMap loaded = ChunkMap.load(binary, 3072);
            assertEquals(loaded.width, 192);
            assertEquals(loaded.height, 192);
            assertEquals(loaded.get(16, 17), 789);
            assertEquals(loaded.get(191, 191), 3071);
            Files.write(binary, new byte[2]);
            try {
                ChunkMap.load(binary, 3072);
                fail("Accepted a truncated map");
            } catch (IOException expected) {
                assertTrue(expected.getMessage().contains("length"));
            }
        } finally {
            Files.deleteIfExists(binary);
            Files.delete(dir);
        }
    }

    @Test(expectedExceptions = IndexOutOfBoundsException.class)
    public void rejectOutOfRangeChunk() {
        new ChunkMap().put(192, 0, 1);
    }
}

