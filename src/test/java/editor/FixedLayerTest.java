package editor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.testng.annotations.Test;
import static org.testng.Assert.*;

public class FixedLayerTest {
    @Test
    public void flexPlacementAndRemoval() throws IOException {
        FixedLayer layer = new FixedLayer();
        FixedLayer.Item item = new FixedLayer.Item(3071, 3065, 15, 999, 38);
        assertTrue(layer.add(item));
        assertFalse(layer.add(item));
        byte[] data = layer.encode(143);
        assertEquals(data.length, 2180);
        assertEquals(data[2176] & 255, 0xf9);
        assertEquals(data[2177] & 255, 15);
        assertEquals(data[2178] & 255, 231);
        assertEquals(data[2179] & 255, 155);
        FixedLayer loaded = new FixedLayer();
        loaded.decode(143, data);
        FixedLayer.Item read = loaded.at(191, 191).get(0);
        assertEquals(read.x, item.x);
        assertEquals(read.y, item.y);
        assertEquals(read.shapeIndex, 999);
        assertEquals(read.frameIndex, 38);
        assertEquals(read.tz, 15);
        loaded.remove(read);
        assertEquals(loaded.encode(143).length, 2176);
    }

    @Test
    public void liftProjection() {
        assertEquals(FixedTool.tile(80, 0), 10);
        assertEquals(FixedTool.tile(76, 1), 10);
        assertEquals(FixedTool.tile(20, 15), 10);
    }

    @Test(expectedExceptions = IOException.class)
    public void invalidArchive() throws IOException {
        FixedLayer layer = new FixedLayer();
        byte[] archive = layer.encode(0);
        archive[132] = 7;
        layer.decode(0, archive);
    }

    @Test
    public void rejectAssetAndTraversalDestinations() throws IOException {
        Path project = Files.createTempDirectory("editor-path");
        Path maps = Files.createDirectory(project.resolve("maps"));
        Path assets = Files.createDirectory(maps.resolve("STATIC"));
        try {
            MapStore store = new MapStore(project, assets);
            for (String name : new String[]{"STATIC", "../STATIC", "..", "sub/map"}) {
                try {
                    store.folder(name, false);
                    fail("Accepted unsafe map folder " + name);
                } catch (IOException expected) {
                    assertNotNull(expected.getMessage());
                }
            }
        } finally {
            Files.delete(assets);
            Files.delete(maps);
            Files.delete(project);
        }
    }
}
