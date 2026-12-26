package editor;

import org.testng.annotations.Test;
import static org.testng.Assert.*;

public class EditHistoryTest {
    @Test
    public void wholeStrokeReplaysInOrder() {
        EditHistory history = new EditHistory(false);
        int[] value = {2};
        history.record(() -> value[0] = 0, () -> value[0] = 1);
        history.record(() -> value[0] = 1, () -> value[0] = 2);
        history.finishStroke();
        history.undo();
        assertEquals(value[0], 0);
        assertFalse(history.canUndo());
        assertFalse(history.dirty());
        history.redo();
        assertEquals(value[0], 2);
        assertTrue(history.dirty());
    }

    @Test
    public void savedStateAndBranching() {
        EditHistory history = new EditHistory(true);
        assertTrue(history.dirty());
        history.record(() -> {}, () -> {});
        history.markSaved();
        assertFalse(history.dirty());
        history.undo();
        assertTrue(history.dirty());
        history.redo();
        assertFalse(history.dirty());
        history.undo();
        history.record(() -> {}, () -> {});
        assertTrue(history.dirty());
        assertFalse(history.canRedo());
    }

    @Test
    public void limitMovesSavePointWithHistory() {
        EditHistory history = new EditHistory(false);
        for (int i = 0; i < 201; i++) {
            history.record(() -> {}, () -> {});
            history.finishStroke();
            if (i == 0) history.markSaved();
        }
        for (int i = 0; i < 200; i++) {
            assertTrue(history.canUndo());
            history.undo();
        }
        assertFalse(history.canUndo());
        assertFalse(history.dirty());
    }

    @Test
    public void restoreExactObjectAndOrder() {
        FixedLayer layer = new FixedLayer();
        FixedLayer.Item a = new FixedLayer.Item(2, 3, 4, 150, 32);
        FixedLayer.Item b = new FixedLayer.Item(2, 3, 4, 150, 33);
        layer.add(a);
        layer.add(b);
        byte[] before = layer.encode(0);
        int position = layer.remove(a);
        layer.restore(a, position);
        assertSame(layer.at(0, 0).get(0), a);
        assertEquals(layer.encode(0), before);
    }
}
