package editor;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import org.testng.SkipException;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.ChunkPalette;
import ultima7.Shapes.ShapeClass;
import editor.IregLayer.Item;

public class IregLayerTest {
    private static ShapeClass type(int id) {
        if (id == 800 || id == 802) return ShapeClass.CONTAINER;
        if (id == 644) return ShapeClass.QUANTITY;
        if (id == 275) return ShapeClass.HATCHABLE;
        return ShapeClass.QUALITY;
    }

    // The unrelated member is first in the directory but last on disk.
    private static byte[] template() {
        int header = 128 + 145 * 8;
        ByteBuffer b = ByteBuffer.allocate(header + 144 * 269 + 20).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(80, 0xffff1a00).putInt(84, 145).putInt(88, 0xcc);
        for (int r = 0; r < 144; r++) {
            int pos = header + r * 269;
            b.putInt(136 + r * 8, pos).putInt(140 + r * 8, 269);
            b.position(pos);
            b.put(String.format("u7ireg%02x", r).getBytes(StandardCharsets.US_ASCII));
        }
        b.putInt(128, b.capacity() - 20).putInt(132, 20);
        b.position(b.capacity() - 20);
        b.put("npc.dat".getBytes(StandardCharsets.US_ASCII));
        b.putInt(b.capacity() - 4, 0x12345678);
        return b.array();
    }

    @Test
    public void nestedInventoryMovesBetweenRegionsAndReplays() throws Exception {
        byte[] source = template();
        IregLayer l = new IregLayer(source, IregLayerTest::type, false);
        assertEquals(l.encode(), source);
        EditHistory history = new EditHistory(false);
        Item chest = l.create(null, 800, 33, 255, 200, 7);
        chest.setQuality(211);
        chest.setFlag(8, true);
        Item bag = l.create(null, 802, 1, 20, 30, 0);
        Item gold = l.create(null, 644, 2, 255, 255, 0);
        gold.setQuality(45);
        gold.setFlag(128, true);
        bag.children.add(gold);
        bag.updateContents();
        chest.children.add(bag);
        chest.updateContents();
        l.change(null, chest, history);
        history.finishStroke();
        byte[] first = l.encode();
        Item moved = l.create(chest.copy(), 800, 33, 3071, 3071, 15);
        l.change(chest, moved, history);
        history.finishStroke();
        byte[] saved = l.encode();
        assertEquals(ByteBuffer.wrap(saved).order(ByteOrder.LITTLE_ENDIAN).getInt(128), saved.length - 20);
        assertEquals(Arrays.copyOfRange(saved, saved.length - 20, saved.length),
                Arrays.copyOfRange(source, source.length - 20, source.length));
        IregLayer reopened = new IregLayer(saved, IregLayerTest::type, false);
        assertTrue(reopened.at(15, 12).isEmpty());
        Item actual = reopened.at(191, 191).get(0);
        assertEquals(actual.frameIndex, 33);
        assertEquals(actual.tz, 15);
        assertEquals(actual.quality, 211);
        assertTrue(actual.flag(8));
        Item stack = actual.children.get(0).children.get(0);
        assertEquals(stack.quantity(), 45);
        assertTrue(stack.flag(128));
        assertEquals(reopened.encode(), saved);
        history.undo();
        assertEquals(l.encode(), first);
        history.redo();
        assertEquals(l.encode(), saved);
        l.change(moved, null, history);
        assertEquals(l.encode(), source);
        history.undo();
        assertEquals(l.encode(), saved);
        assertEquals(new IregLayer(saved, IregLayerTest::type, true).encode(), source);
    }

    @Test
    public void untouchedSpecialRecordSurvivesSiblingEdit() throws Exception {
        IregLayer l = new IregLayer(template(), IregLayerTest::type, false);
        Item egg = new Item(0, 0, ShapeClass.HATCHABLE,
                new byte[]{0, 0, 19, 1, 99, 7, 31, 21, 12, 9, 4, 8});
        EditHistory history = new EditHistory(false);
        l.change(null, egg, history);
        l.change(null, l.create(null, 800, 1, 3, 4, 0), history);
        IregLayer loaded = new IregLayer(l.encode(), IregLayerTest::type, false);
        assertEquals(loaded.at(0, 0).get(0).bytes(), egg.bytes());
        assertEquals(loaded.at(0, 0).size(), 2);
    }

    @Test(expectedExceptions = IOException.class)
    public void rejectTruncatedDirectory() throws IOException {
        new InitialArchive(Arrays.copyOf(template(), 140));
    }

    @Test
    public void originalArchiveIsLossless() throws Exception {
        Path root = ChunkPalette.DEFAULT_DIRECTORY;
        if (!Files.exists(root.resolve("INITGAME.DAT"))) throw new SkipException("Original data unavailable");
        byte[] archive = Files.readAllBytes(root.resolve("INITGAME.DAT"));
        byte[] tfa = Files.readAllBytes(root.resolve("TFA.DAT"));
        IregLayer layer = new IregLayer(archive, id -> ShapeClass.fromId(tfa[id * 3 + 1] & 15), false);
        assertEquals(layer.encode(), archive);
    }
}
