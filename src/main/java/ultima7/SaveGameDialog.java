package ultima7;

import com.badlogic.gdx.*;
import com.badlogic.gdx.graphics.*;
import com.badlogic.gdx.scenes.scene2d.*;
import com.badlogic.gdx.scenes.scene2d.ui.*;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

final class SaveGameDialog extends Table {

    interface Load {

        void open(Path path) throws IOException;
    }

    interface Save {

        void write(Path path, String name) throws IOException;
    }

    private final Save writer;
    private final Load loader;
    private final Runnable closed;
    private final InputProcessor previous;
    private final TextButton[] slots = new TextButton[SaveGame.SLOTS];
    private final Label info, message;
    private final Image preview = new Image();
    private final TextField name;
    private final TextButton save, load, delete, confirm, cancel, back;
    private Texture texture;
    private int selected;
    private Runnable pending;
    private boolean busy;

    SaveGameDialog(Stage stage, Skin skin, Load loader, Save writer, boolean saving, Runnable closed) {
        this.writer = writer;
        this.loader = loader;
        this.closed = closed;
        previous = Gdx.input.getInputProcessor();
        setName("save-browser");
        setFillParent(true);
        setTouchable(Touchable.enabled);
        setBackground(skin.newDrawable("white", new Color(0x303236ff)));
        pad(20);
        Table list = new Table();
        int initial = 0;
        for (int i = 0; i < slots.length; i++) {
            final int slot = i;
            slots[i] = button(skin, "", "save-slot-" + i, () -> select(slot));
            slots[i].getLabel().setEllipsis(true);
            slots[i].getLabel().setAlignment(Align.left);
            list.add(slots[i]).growX().height(46).spaceBottom(5).row();
            refresh(i);
            if (initial == 0 && i > 0 && Files.exists(SaveGame.slot(i)) != saving) {
                initial = i;
            }
        }
        if (!saving && Files.exists(SaveGame.slot(0))) {
            initial = 0;
        }
        ScrollPane scroll = new ScrollPane(list, skin);
        scroll.setScrollingDisabled(true, false);
        scroll.setFadeScrollBars(false);
        Table right = new Table();
        preview.setScaling(Scaling.fit);
        right.add(preview).grow().minHeight(80).row();
        info = new Label("", skin);
        info.setAlignment(Align.center);
        right.add(info).growX().height(100).row();
        name = new TextField("", skin, "default-16");
        name.setName("save-name");
        name.setMaxLength(36);
        name.setMessageText("Save name");
        if (writer != null) {
            right.add(name).growX().height(40).row();
        }
        Table body = new Table();
        body.add(scroll).grow().minWidth(210).prefWidth(360).padRight(20);
        body.add(right).grow().minWidth(210).prefWidth(480);
        add(body).grow().maxWidth(1000).maxHeight(560).row();
        message = new Label("", skin);
        message.setAlignment(Align.center);
        message.setWrap(true);
        add(message).height(58).growX().row();

        save = button(skin, "Save", "save-write", this::write);
        load = button(skin, "Load", "save-load", this::load);
        delete = button(skin, "Delete", "save-delete", this::delete);
        back = button(skin, "Back", "save-back", this::dismiss);
        confirm = button(skin, "Confirm", "save-confirm", () -> {
            Runnable action = pending;
            clearPrompt();
            if (action != null) {
                action.run();
            }
        });
        cancel = button(skin, "Cancel", "save-cancel", this::clearPrompt);
        Table normal = new Table(), prompt = new Table();
        normal.defaults().width(122).height(42).space(10);
        if (writer != null) {
            normal.add(save);
        }
        normal.add(load);
        normal.add(delete);
        normal.add(back);
        prompt.defaults().width(130).height(42).space(10);
        prompt.add(confirm);
        prompt.add(cancel);
        add(new Stack(normal, prompt));
        select(initial);
        stage.addActor(this);
        stage.setScrollFocus(scroll);
        Gdx.input.setInputProcessor(new InputMultiplexer(new InputAdapter() {
            @Override
            public boolean keyDown(int key) {
                if (key != Input.Keys.ESCAPE) {
                    return false;
                }
                if (pending != null) {
                    clearPrompt();
                } else {
                    dismiss();
                }
                return true;
            }
        }, stage));
    }

    private TextButton button(Skin skin, String text, String id, Runnable action) {
        TextButton button = new TextButton(text, skin);
        button.setName(id);
        button.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                if (!busy && !button.isDisabled()) {
                    action.run();
                }
            }
        });
        return button;
    }

    private void refresh(int slot) {
        Path path = SaveGame.slot(slot);
        String title = "Empty";
        if (Files.exists(path)) {
            try {
                title = SaveGame.metadata(path).name;
            } catch (Exception e) {
                title = "Unreadable save";
            }
        }
        slots[slot].setText((slot == 0 ? "Quick   " : "0" + slot + "    ") + title);
    }

    private void select(int slot) {
        selected = slot;
        clearPrompt();
        for (int i = 0; i < slots.length; i++) {
            slots[i].setColor(i == slot ? Color.GOLD : Color.WHITE);
        }
        releasePreview();
        Path path = SaveGame.slot(slot);
        boolean exists = Files.exists(path);
        delete.setDisabled(!exists);
        load.setDisabled(!exists);
        name.setText("");
        info.setText(exists ? "" : "Empty slot");
        if (!exists) {
            return;
        }
        try {
            SaveGame.Metadata m = SaveGame.metadata(path);
            name.setText(m.name);
            info.setText(String.format("%s\n%s\nDay %d   %02d:%02d      Party of %d", m.savedAt, m.location,
                    m.minutes / 1440 + 1, m.minutes / 60 % 24, m.minutes % 60, m.partySize));
        } catch (Exception e) {
            load.setDisabled(true);
            message.setText("This slot is damaged or uses another save format.");
            return;
        }
        try {
            byte[] bytes = SaveGame.preview(path);
            if (bytes == null) {
                return;
            }
            java.nio.ByteBuffer header = java.nio.ByteBuffer.wrap(bytes);
            // Earlier saves contain a full-window 384 x 240 preview.
            int height = header.getInt(20);
            if (header.getInt(16) != 384 || (height != 384 && height != 240)) {
                return;
            }
            Pixmap image = new Pixmap(bytes, 0, bytes.length);
            try {
                texture = new Texture(image);
                preview.setDrawable(new TextureRegionDrawable(texture));
            } finally {
                image.dispose();
            }
        } catch (Exception e) {
            message.setText("Preview unavailable.");
        }
    }

    private void ask(String question, Runnable action) {
        message.setText(question);
        pending = action;
        load.getParent().setVisible(false);
        confirm.getParent().setVisible(true);
        name.setDisabled(true);
    }

    private void clearPrompt() {
        pending = null;
        message.setText("");
        load.getParent().setVisible(true);
        confirm.getParent().setVisible(false);
        name.setDisabled(false);
    }

    private void write() {
        Path path = SaveGame.slot(selected);
        String title = name.getText().trim();
        Runnable commit = () -> {
            try {
                writer.write(path, title.isEmpty() ? (selected == 0 ? "Quick Save" : "Save " + selected) : title);
                dismiss();
            } catch (Exception e) {
                Gdx.app.error("Save", "Write failed", e);
                message.setText("Could not save. The previous file is unchanged.");
            }
        };
        if (Files.exists(path)) {
            ask("Overwrite the selected save?", commit);
        } else {
            commit.run();
        }
    }

    private void load() {
        Path path = SaveGame.slot(selected);
        Runnable open = () -> {
            busy = true;
            message.setText("Loading Britannia...");
            Gdx.app.postRunnable(() -> {
                try {
                    loader.open(path);
                } catch (Exception e) {
                    busy = false;
                    Gdx.app.error("Save", "Load failed", e);
                    message.setText("Could not load this save. Your current game is unchanged.");
                }
            });
        };
        if (writer == null) {
            open.run();
        } else {
            ask("Load this save and discard unsaved progress?", open);
        }
    }

    private void delete() {
        Path path = SaveGame.slot(selected);
        ask("Permanently delete the selected save?", () -> {
            try {
                Files.delete(path);
                refresh(selected);
                select(selected);
            } catch (IOException e) {
                message.setText("Could not delete this save.");
            }
        });
    }

    private void releasePreview() {
        preview.setDrawable(null);
        if (texture != null) {
            texture.dispose();
        }
        texture = null;
    }

    void dismiss() {
        if (busy) {
            return;
        }
        Gdx.input.setInputProcessor(previous);
        dispose();
        closed.run();
    }

    void dispose() {
        releasePreview();
        remove();
    }

    static byte[] screenshot(U7MapRenderer renderer) throws IOException {
        Pixmap pixels = renderer.captureMap();
        PixmapIO.PNG png = new PixmapIO.PNG();
        try {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            png.setFlipY(false);
            png.write(bytes, pixels);
            return bytes.toByteArray();
        } finally {
            png.dispose();
            pixels.dispose();
        }
    }
}
