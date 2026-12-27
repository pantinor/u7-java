package editor;

import java.util.ArrayList;
import java.util.List;

final class EditHistory {

    private static final int LIMIT = 200;

    private static final class Stroke {

        final List<Runnable> undo = new ArrayList<>();
        final List<Runnable> redo = new ArrayList<>();
    }

    private final List<Stroke> actions = new ArrayList<>();
    private Stroke current;
    private int cursor;
    private int saved;

    EditHistory(boolean newMap) {
        saved = newMap ? -1 : 0;
    }

    void record(Runnable undo, Runnable redo) {
        if (current == null) {
            // A new branch can never reach a save point in the discarded future.
            if (saved > cursor) {
                saved = -1;
            }
            actions.subList(cursor, actions.size()).clear();
            current = new Stroke();
            actions.add(current);
            cursor++;
            if (cursor > LIMIT) {
                actions.remove(0);
                cursor--;
                if (saved >= 0) {
                    saved--;
                }
            }
        }
        current.undo.add(undo);
        current.redo.add(redo);
    }

    void finishStroke() {
        current = null;
    }

    boolean canUndo() {
        return cursor > 0;
    }

    boolean canRedo() {
        return cursor < actions.size();
    }

    boolean dirty() {
        return saved != cursor;
    }

    void markSaved() {
        finishStroke();
        saved = cursor;
    }

    void undo() {
        if (!canUndo()) {
            return;
        }
        finishStroke();
        List<Runnable> steps = actions.get(--cursor).undo;
        for (int i = steps.size() - 1; i >= 0; i--) {
            steps.get(i).run();
        }
    }

    void redo() {
        if (!canRedo()) {
            return;
        }
        finishStroke();
        actions.get(cursor++).redo.forEach(Runnable::run);
    }
}
