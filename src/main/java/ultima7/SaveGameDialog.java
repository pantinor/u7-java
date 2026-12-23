package ultima7;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Input;
import com.badlogic.gdx.InputAdapter;
import com.badlogic.gdx.InputMultiplexer;
import com.badlogic.gdx.InputProcessor;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.PixmapIO;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.*;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

final class SaveGameDialog extends Table {

    interface Load {
        void open(Path path) throws IOException;
    }

    interface Save {
        void write(Path path, String name) throws IOException;
    }

    private static final Color MUTED = new Color(0xbab2a4ff);
    private static final Color WARNING = new Color(0xffaa97ff);
    private static final Color INSET = new Color(0x191816ff);
    private static final int ROW_HEIGHT = 50, ROW_GAP = 4;
    private final Skin skin;
    private final Save writer;
    private final Load loader;
    private final Runnable closed;
    private final InputProcessor previous;
    private final byte[] currentMap;
    private final Slot[] slots = new Slot[SaveGame.SLOTS];
    private final Table actions = new Table(), prompt = new Table(), info = new Table();
    private final Label message, question, placeholder;
    private final Image preview = new Image();
    private final TextField name;
    private final TextButton load, delete, confirm;
    private Texture texture;
    private boolean showingCurrentMap;
    private Slot selected;
    private Runnable pending;
    private boolean busy;

    SaveGameDialog(Stage stage, Skin skin, Load loader, Runnable closed) {
        this(stage, skin, loader, null, null, false, closed);
    }

    SaveGameDialog(Stage stage, Skin skin, Load loader, Save writer, byte[] currentMap, boolean saving, Runnable closed) {
        this.skin = skin;
        this.writer = writer;
        this.loader = loader;
        this.currentMap = currentMap;
        this.closed = closed;
        previous = Gdx.input.getInputProcessor();
        setName("save-browser");
        setFillParent(true);
        setTouchable(Touchable.enabled);
        setBackground(skin.newDrawable("white", new Color(0x080706cf)));
        pad(16);

        ScrollPane scroll = slotList();
        placeholder = label("", "medium24", MUTED);
        name = nameField();
        message = label("", "medium16", WARNING);
        question = label("", "hud18", GameFrame.TEXT);
        load = button("Load", "save-load", !saving, this::load);
        delete = button("Delete", "save-delete", false, this::delete);
        delete.getStyle().fontColor = WARNING;
        confirm = button("", "save-confirm", true, this::confirm);
        Table panel = new Table();
        panel.setBackground(skin.newDrawable("white", GameFrame.PANEL));
        panel.pad(24);
        Label title = GameFrame.headingLabel(skin, saving ? "Save Game" : "Load Game");
        panel.add(GameFrame.heading(skin, title)).growX().padBottom(18).row();

        Table body = new Table();
        body.add(scroll).minSize(0).grow().padRight(22);
        body.add(previewPanel()).minSize(0).prefWidth(396).growY();
        panel.add(body).grow().minSize(0).row();
        if (writer != null) {
            Table edit = new Table();
            edit.add(label("Save name", "hud18", GameFrame.GOLD)).padRight(16);
            edit.add(name).height(42).growX();
            panel.add(edit).growX().padTop(16).row();
        }
        panel.add(new Image(skin.newDrawable("white", new Color(0x685032ff)))).height(1).growX().pad(16, 0, 16, 0).row();
        panel.add(footer(saving)).growX().height(44);
        add(new Container<>(panel).background(skin.newDrawable("white", GameFrame.BRASS)).pad(1).fill())
                .prefWidth(920).minSize(0);

        select(initialSlot(saving));
        stage.addActor(this);
        validate();
        scroll.scrollTo(0, selected.getY(), 0, selected.getHeight());
        scroll.updateVisualScroll();
        stage.setKeyboardFocus(null);
        stage.setScrollFocus(scroll);
        Gdx.input.setInputProcessor(new InputMultiplexer(new InputAdapter() {
            @Override
            public boolean keyDown(int key) {
                if (key != Input.Keys.ESCAPE) return false;
                if (pending != null) clearPrompt();
                else dismiss();
                return true;
            }
        }, stage));
    }

    private Label label(String text, String font, Color color) {
        return new Label(text, new Label.LabelStyle(skin.getFont(font), color));
    }

    private ScrollPane slotList() {
        Table list = new Table().top();
        Button.ButtonStyle style = new Button.ButtonStyle();
        style.up = skin.newDrawable("white", new Color(0x32302cff));
        style.over = skin.newDrawable("white", new Color(0x413c34ff));
        style.checked = skin.newDrawable("white", new Color(0x51432eff));
        style.down = skin.newDrawable("white", new Color(0x665238ff));
        for (int i = 0; i < slots.length; i++) {
            slots[i] = new Slot(i, style);
            list.add(slots[i]).minWidth(0).growX().height(ROW_HEIGHT).spaceBottom(ROW_GAP).row();
        }
        ScrollPane pane = new ScrollPane(list, skin);
        pane.setScrollingDisabled(true, false);
        pane.setFadeScrollBars(false);
        return pane;
    }

    private Slot initialSlot(boolean saving) {
        for (Slot slot : slots) {
            if (saving ? slot.index != 0 && !slot.occupied : slot.metadata != null) return slot;
        }
        return slots[0];
    }

    private final class Slot extends Button {
        final int index;
        final Path path;
        final Label title, date;
        final Cell<Label> dateCell;
        final Image marker;
        SaveGame.Metadata metadata;
        boolean occupied;

        Slot(int index, ButtonStyle style) {
            super(style);
            this.index = index;
            path = SaveGame.slot(index);
            setName("save-slot-" + index);
            setProgrammaticChangeEvents(false);
            marker = new Image(skin.newDrawable("white", GameFrame.GOLD));
            add(marker).width(4).growY();
            Label number = label(index == 0 ? "Quick" : String.format("%02d", index), "medium16", GameFrame.GOLD);
            number.setAlignment(Align.center);
            add(number).width(62);
            add(new Image(skin.newDrawable("white", new Color(0x655c4bff)))).size(1, 28);
            title = label("", "hud18", GameFrame.TEXT);
            title.setEllipsis(true);
            date = label("", "font16", MUTED);
            date.setEllipsis(true);
            Table text = new Table().left();
            text.add(title).minWidth(0).growX().row();
            dateCell = text.add(date).minWidth(0).growX();
            add(text).minWidth(0).growX().pad(0, 14, 0, 14);
            listen(this, () -> {
                if (selected != this) select(this);
                else setChecked(true);
            });
            refresh();
        }

        void refresh() {
            metadata = null;
            occupied = Files.exists(path);
            if (occupied) {
                try {
                    metadata = SaveGame.metadata(path);
                } catch (IOException | RuntimeException ignored) {
                    // Keep damaged files selectable for deletion or overwriting.
                }
            }
            title.setText(metadata != null ? metadata.name : occupied ? "Unreadable save" : "Empty slot");
            title.setColor(metadata != null ? Color.WHITE : occupied ? WARNING : MUTED);
            date.setText(metadata == null ? "" : metadata.savedAt);
            dateCell.height(metadata == null ? 0 : 18);
        }

        void highlight(boolean active) {
            setChecked(active);
            marker.setVisible(active);
        }

        String description() {
            return index == 0 ? "the quick save" : "slot " + index;
        }
    }

    private Table previewPanel() {
        Table right = new Table();
        preview.setScaling(Scaling.fit);
        preview.setName("save-preview");
        placeholder.setAlignment(Align.center);
        Table mat = new Table();
        mat.setBackground(skin.newDrawable("white", INSET));
        mat.add(new Stack(preview, placeholder)).minSize(0).grow().pad(5);
        right.add(new Container<>(mat).background(skin.newDrawable("white", GameFrame.BRASS)).pad(1).fill())
                .minSize(0).prefSize(396).grow().row();
        info.setBackground(skin.newDrawable("white", new Color(0x32302cff)));
        info.pad(12, 16, 12, 16);
        right.add(info).minWidth(0).growX().height(124).padTop(16);
        return right;
    }

    private TextField nameField() {
        var style = new TextField.TextFieldStyle(skin.get("default-16", TextField.TextFieldStyle.class));
        style.font = skin.getFont("hud18");
        style.fontColor = GameFrame.TEXT;
        style.messageFontColor = MUTED;
        style.background = skin.newDrawable("textfield", new Color(0x5e594fff));
        style.background.setPadding(3, 12, 3, 12);
        style.focusedBackground = skin.newDrawable("textfield", new Color(0x9b805aff));
        style.focusedBackground.setPadding(style.background);
        TextField field = new TextField("", style);
        field.setName("save-name");
        field.setMaxLength(36);
        return field;
    }

    private Stack footer(boolean saving) {
        actions.defaults().height(44);
        actions.add(button("Back", "save-back", false, this::dismiss)).width(110).padRight(10);
        actions.add(delete).width(110);
        message.setWrap(true);
        message.setAlignment(Align.center);
        actions.add(message).minWidth(0).growX().pad(0, 12, 0, 12);
        if (writer != null && !saving) actions.add(button("Save", "save-write", false, this::write)).width(126).padRight(10);
        actions.add(load).width(126);
        if (saving) actions.add(button("Save", "save-write", true, this::write)).width(126).padLeft(10);

        prompt.defaults().height(44);
        question.setWrap(true);
        prompt.add(question).growX().minWidth(0).padRight(12);
        prompt.add(button("Cancel", "save-cancel", false, this::clearPrompt)).width(114).padRight(10);
        prompt.add(confirm).width(140);
        return new Stack(actions, prompt);
    }

    private TextButton button(String text, String id, boolean primary, Runnable action) {
        var style = new TextButton.TextButtonStyle();
        style.font = skin.getFont("hud18");
        style.up = skin.newDrawable("default-round", new Color(primary ? 0x655c9aff : 0x605b55ff));
        style.over = skin.newDrawable("default-round", new Color(primary ? 0x867fc4ff : 0x817261ff));
        style.down = skin.newDrawable("default-round-down", new Color(0x49413aff));
        style.disabled = skin.newDrawable("default-round", new Color(0x44423eff));
        style.fontColor = primary ? GameFrame.GOLD : GameFrame.TEXT;
        style.overFontColor = Color.WHITE;
        style.disabledFontColor = new Color(0x918b81ff);
        TextButton button = new TextButton(text, style);
        button.setName(id);
        listen(button, action);
        return button;
    }

    private void listen(Button button, Runnable action) {
        button.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                if (!busy && !button.isDisabled()) action.run();
            }
        });
    }

    private void select(Slot slot) {
        clearPrompt();
        for (Slot row : slots) row.highlight(row == slot);
        selected = slot;
        SaveGame.Metadata data = slot.metadata;
        delete.setDisabled(!slot.occupied);
        load.setDisabled(data == null);
        name.setText(data == null ? "" : data.name);
        name.setMessageText(defaultName());
        info.clearChildren();
        if (data != null) {
            detail("Location", data.location);
            detail("Game time", "Day " + (data.minutes / 1440 + 1) + "     " + GameScreen.clockText(data.minutes, WorldWeather.CLEAR));
            detail("Party size", Integer.toString(data.partySize));
        } else if (slot.occupied) {
            info.add(label("Unreadable save", "hud18", WARNING)).row();
            info.add(label("Damaged file or unsupported format.", "medium16", MUTED)).padTop(6);
        } else {
            info.add(label(writer == null ? "Empty slot" : "Current game", "hud18", GameFrame.GOLD)).row();
            info.add(label(writer == null ? "Select a saved game to load." : "Save to " + slot.description() + ".",
                    "medium16", MUTED)).padTop(6);
        }
        showPreview(slot);
    }

    private void detail(String key, String value) {
        info.add(label(key, "hud18", MUTED)).left().expandY();
        Label text = label(value, "hud18", GameFrame.TEXT);
        text.setEllipsis(true);
        text.setAlignment(Align.right);
        info.add(text).growX().minWidth(0).padLeft(8).row();
    }

    private void showPreview(Slot slot) {
        if (!slot.occupied && showingCurrentMap) return;
        releasePreview();
        placeholder.setText(slot.occupied ? "Preview unavailable" : "No saved game");
        if (slot.occupied && slot.metadata == null) return;
        try {
            byte[] bytes = slot.occupied ? SaveGame.preview(slot.path) : currentMap;
            if (bytes == null || bytes.length < 24) return;
            // Earlier saves contain a full-window 384 x 240 preview.
            ByteBuffer header = ByteBuffer.wrap(bytes);
            int height = header.getInt(20);
            if (header.getInt(16) != 384 || (height != 384 && height != 240)) return;
            Pixmap image = new Pixmap(bytes, 0, bytes.length);
            try {
                texture = new Texture(image);
                showingCurrentMap = !slot.occupied;
                preview.setDrawable(new TextureRegionDrawable(texture));
                placeholder.setText("");
            } finally {
                image.dispose();
            }
        } catch (IOException | RuntimeException ignored) {
            // A missing or invalid screenshot does not prevent loading the save.
        }
    }

    private void ask(String text, String actionName, Runnable action) {
        question.setText(text);
        confirm.setText(actionName);
        pending = action;
        actions.setVisible(false);
        prompt.setVisible(true);
        name.setDisabled(true);
        getStage().setKeyboardFocus(null);
    }

    private void confirm() {
        Runnable action = pending;
        clearPrompt();
        if (action != null) action.run();
    }

    private void clearPrompt() {
        pending = null;
        message.setText("");
        actions.setVisible(true);
        prompt.setVisible(false);
        name.setDisabled(false);
    }

    private String defaultName() {
        return selected.index == 0 ? "Quick Save" : "Save " + selected.index;
    }

    private void write() {
        Path path = selected.path;
        String title = name.getText().trim();
        String saveName = title.isEmpty() ? defaultName() : title;
        Runnable commit = () -> {
            try {
                writer.write(path, saveName);
                dismiss();
            } catch (Exception e) {
                Gdx.app.error("Save", "Write failed", e);
                message.setText("Could not save. The previous file is unchanged.");
            }
        };
        if (Files.exists(path)) {
            ask("Overwrite " + selected.description() + "?", "Overwrite", commit);
        } else {
            commit.run();
        }
    }

    private void load() {
        Path path = selected.path;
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
            ask("Load " + selected.description() + " and discard unsaved progress?", "Load", open);
        }
    }

    private void delete() {
        Path path = selected.path;
        ask("Permanently delete " + selected.description() + "?", "Delete", () -> {
            try {
                Files.delete(path);
                selected.refresh();
                select(selected);
            } catch (IOException e) {
                message.setText("Could not delete this save.");
            }
        });
    }

    private void releasePreview() {
        showingCurrentMap = false;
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
