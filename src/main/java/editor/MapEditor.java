package editor;

import com.badlogic.gdx.ApplicationAdapter;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Graphics;
import com.badlogic.gdx.Input.Buttons;
import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.backends.lwjgl.LwjglApplication;
import com.badlogic.gdx.backends.lwjgl.LwjglApplicationConfiguration;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.MathUtils;
import com.badlogic.gdx.scenes.scene2d.*;
import com.badlogic.gdx.scenes.scene2d.ui.*;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.ScreenUtils;
import com.badlogic.gdx.utils.viewport.ScreenViewport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import ultima7.ChunkPalette;
import ultima7.GameData.ObjectEntry;
import ultima7.Shapes;
import editor.FixedTool.Placement;
import utils.FreeTypeSkin;

public final class MapEditor extends ApplicationAdapter {

    private static final Path PROJECT = Path.of(".").toAbsolutePath().normalize();
    private static final Path MAPS = PROJECT.resolve("maps");
    private MapStore store;
    private FixedLayer fixed;
    private IregLayer movable;

    private Stage stage;
    private Skin skin;
    private TextButton.TextButtonStyle standard, selectedStyle;
    private Table root;
    private Label status;
    private Label mapTitle;
    private Texture overview;
    private TextField directory;
    private ChunkPalette palette;
    private ChunkMap map;
    private int columns = 3;
    private String name;
    private Board board;
    private TextButton displayButton;
    private int windowWidth, windowHeight;
    private boolean fullscreen = true;

    public static void main(String[] args) {
        LwjglApplicationConfiguration config = new LwjglApplicationConfiguration();
        config.title = "Ultima VII  |  Map Editor";
        Graphics.DisplayMode desktop = LwjglApplicationConfiguration.getDesktopDisplayMode();
        config.width = desktop.width;
        config.height = desktop.height;
        config.undecorated = true;
        config.resizable = false;
        new LwjglApplication(new MapEditor(), config);
    }

    @Override
    public void create() {
        stage = new Stage(new ScreenViewport());
        Gdx.input.setInputProcessor(stage);
        skin = new FreeTypeSkin(Gdx.files.classpath("skin/uiskin.json"));
        standard = new TextButton.TextButtonStyle(skin.get(TextButton.TextButtonStyle.class));
        standard.up = skin.newDrawable("white", Color.valueOf("25405a"));
        standard.over = skin.newDrawable("white", Color.valueOf("365b79"));
        standard.down = skin.newDrawable("white", Color.valueOf("14776d"));
        standard.checked = standard.checkedOver = null;
        standard.disabled = skin.newDrawable("white", Color.valueOf("26313e"));
        skin.add("editor", standard);
        selectedStyle = new TextButton.TextButtonStyle(standard);
        selectedStyle.up = skin.newDrawable("white", Color.valueOf("f4c95e"));
        selectedStyle.over = skin.newDrawable("white", Color.valueOf("ffda81"));
        selectedStyle.fontColor = selectedStyle.overFontColor = Color.valueOf("102536");
        selectedStyle.downFontColor = Color.WHITE;
        skin.add("emphasis", selectedStyle);
        windowWidth = Math.min(1280, Gdx.graphics.getDisplayMode().width * 9 / 10);
        windowHeight = Math.min(800, Gdx.graphics.getDisplayMode().height * 9 / 10);
        displayButton = button(displayLabel(), this::toggleDisplay);
        stage.getRoot().addCaptureListener(new InputListener() {
            @Override
            public boolean keyDown(InputEvent event, int keycode) {
                if (board != null && stage.getActors().peek() == root
                        && !(stage.getKeyboardFocus() instanceof TextField)
                        && (Gdx.input.isKeyPressed(Keys.CONTROL_LEFT) || Gdx.input.isKeyPressed(Keys.CONTROL_RIGHT))
                        && (keycode == Keys.Z || keycode == Keys.Y)) {
                    board.replay(keycode == Keys.Y || Gdx.input.isKeyPressed(Keys.SHIFT_LEFT)
                            || Gdx.input.isKeyPressed(Keys.SHIFT_RIGHT));
                    event.stop();
                    return true;
                }
                if (keycode != Keys.F11) {
                    return false;
                }
                toggleDisplay();
                return true;
            }
        });
        root = new Table(skin);
        root.setFillParent(true);
        stage.addActor(root);
        status = new Label("", skin);
        status.setColor(Color.GOLD);
        directory = new TextField(Gdx.app.getPreferences("ultima7").getString(
                "staticDirectory", ChunkPalette.DEFAULT_DIRECTORY.toString()), skin);
        menu();
    }

    private String displayLabel() {
        return fullscreen ? "Window (F11)" : "Fullscreen (F11)";
    }

    private void toggleDisplay() {
        Graphics.DisplayMode desktop = LwjglApplicationConfiguration.getDesktopDisplayMode();
        if (!fullscreen) {
            windowWidth = Gdx.graphics.getWidth();
            windowHeight = Gdx.graphics.getHeight();
        }
        Gdx.graphics.setUndecorated(!fullscreen);
        if (Gdx.graphics.setWindowedMode(fullscreen ? windowWidth : desktop.width,
                fullscreen ? windowHeight : desktop.height)) {
            fullscreen = !fullscreen;
            Gdx.graphics.setResizable(!fullscreen);
            org.lwjgl.opengl.Display.setLocation(fullscreen ? 0 : (desktop.width - windowWidth) / 2,
                    fullscreen ? 0 : (desktop.height - windowHeight) / 2);
        } else {
            Gdx.graphics.setUndecorated(fullscreen);
        }
        displayButton.setText(displayLabel());
    }

    private TextButton button(String title, Runnable action) {
        TextButton button = new TextButton(title, standard);
        button.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                action.run();
            }
        });
        return button;
    }

    private void releaseMap() {
        board = null;
        movable = null;
        if (overview != null) {
            overview.dispose();
            overview = null;
        }
        if (palette != null) {
            palette.dispose();
            palette = null;
        }
    }

    private void menu() {
        releaseMap();
        stage.setScrollFocus(null);
        root.clearChildren();
        status.setEllipsis(false);
        status.setText("");
        Label title = new Label("Ultima VII   /   Map Editor", skin);
        title.setFontScale(1.8f);
        root.add(title).padBottom(32).row();
        root.add("STATIC directory").left().padBottom(6).row();
        root.add(directory).size(520, 36).row();
        Table actions = new Table(skin);
        root.add(actions).pad(16).row();
        root.add(status).row();
        Table form = new Table(skin);
        root.add(form).row();
        actions.add(button("Create New Map", () -> newForm(form))).size(250, 44).padRight(20);
        actions.add(button("Load Map", () -> loadForm(form))).size(250, 44);
        actions.row();
        actions.add(button("Load Original Map", () -> open(null, null))).colspan(2).size(520, 40).padTop(8);
        Table controls = new Table(skin);
        root.add(controls).padTop(20);
        controls.add(displayButton).size(160, 36).padRight(10);
        controls.add(button("Exit", Gdx.app::exit)).size(140, 36);
    }

    private void newForm(Table form) {
        status.setText("");
        form.clearChildren();
        TextField title = new TextField("", skin);
        title.setMessageText("Map name");
        title.setMaxLength(60);
        form.add(title).size(400, 36).row();
        form.add("192 x 192 chunks   /   3,072 x 3,072 tiles").pad(10).row();
        form.add(button("Create", () -> {
            String value = title.getText().trim();
            if (!value.matches("[A-Za-z0-9 _-]+")) {
                status.setText("Use letters, numbers, spaces, underscores or hyphens.");
            } else if (Files.exists(MAPS.resolve(value))) {
                status.setText("Name already in use. Choose another name.");
            } else {
                open(value, new ChunkMap());
            }
        })).size(190, 38);
        stage.setKeyboardFocus(title);
    }

    private void loadForm(Table form) {
        status.setText("");
        form.clearChildren();
        try {
            if (Files.notExists(MAPS)) {
                status.setText("No saved maps yet.");
                return;
            }
            try (Stream<Path> entries = Files.list(MAPS)) {
                String[] names = entries.filter(p -> Files.isRegularFile(p.resolve("U7MAP")))
                        .map(p -> p.getFileName().toString()).sorted().toArray(String[]::new);
                if (names.length == 0) {
                    status.setText("No saved maps in " + MAPS.toAbsolutePath().normalize());
                    return;
                }
                SelectBox<String> list = new SelectBox<>(skin, "default-16");
                list.setItems(names);
                list.setMaxListCount(8);
                form.add(list).size(320, 36).padRight(10);
                form.add(button("Open", () -> open(list.getSelected(), null))).size(140, 36);
            }
        } catch (IOException e) {
            status.setText(e.getMessage());
        }
    }

    private void open(String value, ChunkMap created) {
        try {
            Path path = Path.of(directory.getText().trim()).toRealPath();
            store = new MapStore(PROJECT, path);
            palette = new ChunkPalette(path);
            Path archive = path.resolve("INITGAME.DAT");
            boolean blank = created != null;
            if (created != null) {
                map = created;
                fixed = new FixedLayer();
            } else if (value == null) {
                map = ChunkMap.load(path.resolve("U7MAP"), palette.size());
                fixed = FixedLayer.load(path, true);
            } else {
                Path folder = store.folder(value, false);
                map = ChunkMap.load(folder.resolve("U7MAP"), palette.size());
                fixed = FixedLayer.load(folder, false);
                Path saved = folder.resolve("INITGAME.DAT");
                blank = Files.notExists(saved);
                if (!blank) {
                    archive = saved;
                }
            }
            movable = new IregLayer(Files.readAllBytes(archive), palette::kind, blank);
            Pixmap pixels = new Pixmap(map.width, map.height, Pixmap.Format.RGBA8888);
            try {
                for (int y = 0; y < map.height; y++) {
                    for (int x = 0; x < map.width; x++) {
                        pixels.drawPixel(x, y, palette.overviewColor(map.get(x, y)));
                    }
                }
                overview = new Texture(pixels);
            } finally {
                pixels.dispose();
            }
        } catch (IOException | RuntimeException e) {
            releaseMap();
            status.setText("Cannot open map or STATIC data - " + e.getMessage());
            return;
        }
        name = value;
        board = new Board(created != null);
        stage.setKeyboardFocus(null);
        root.clearChildren();
        Table bar = new Table(skin);
        root.add(bar).growX().pad(10).row();
        bar.add(button("Menu", () -> leave("return to the menu", this::menu))).size(90, 36);
        bar.add(board.undoButton).size(72, 36).padLeft(10);
        bar.add(board.redoButton).size(72, 36).padLeft(4);
        mapTitle = new Label(title(), skin);
        mapTitle.setEllipsis(true);
        bar.add(mapTitle).minWidth(80).padLeft(24);
        board.updateHistory();
        status.setEllipsis(true);
        bar.add(status).minWidth(80).expandX().right().padRight(18);
        bar.add(displayButton).size(160, 36).padRight(10);
        bar.add(button("Save", this::save)).size(100, 36);
        bar.add(button("Exit", () -> leave("exit the editor", Gdx.app::exit))).size(100, 36).padLeft(10);
        root.add(board.tools()).growX().padBottom(6).row();
        root.add(board).grow().row();
        root.add(board.footer()).growX().pad(6);
        stage.setScrollFocus(board);
    }

    private void leave(String action, Runnable proceed) {
        if (!board.history.dirty()) {
            proceed.run();
            return;
        }
        Dialog prompt = new Dialog("Unsaved changes", skin) {
            @Override
            protected void result(Object answer) {
                if (Boolean.TRUE.equals(answer)) {
                    proceed.run();
                }
            }
        };
        prompt.text("Discard changes and " + action + "?");
        prompt.button("Cancel", false).button("Discard", true).show(stage);
    }

    private String title() {
        return (name == null ? "Original map" : name) + "    " + map.width + " x " + map.height;
    }

    private void saveCopy() {
        TextField field = new TextField("", skin);
        field.setMessageText("New map name");
        field.setMaxLength(60);
        Label error = new Label("", skin);
        error.setColor(Color.GOLD);
        Dialog dialog = new Dialog("Save a copy", skin) {
            @Override
            protected void result(Object answer) {
                if (!Boolean.TRUE.equals(answer)) {
                    return;
                }
                String value = field.getText().trim();
                if (!value.matches("[A-Za-z0-9 _-]+")) {
                    error.setText("Use letters, numbers, spaces, underscores or hyphens.");
                    cancel();
                    return;
                }
                try {
                    store.folder(value, true);
                } catch (IOException e) {
                    error.setText(Files.exists(MAPS.resolve(value)) ? "Name already in use." : "Cannot create map folder.");
                    cancel();
                    return;
                }
                name = value;
                mapTitle.setText(title());
                save();
            }
        };
        dialog.getContentTable().add(new Label("Save under maps/ and keep the original unchanged.", skin)).pad(12).row();
        dialog.getContentTable().add(field).size(390, 36).row();
        dialog.getContentTable().add(error).pad(6);
        dialog.button("Cancel", false).button("Save Copy", true).key(Keys.ESCAPE, false).key(Keys.ENTER, true);
        dialog.show(stage);
        stage.setKeyboardFocus(field);
    }

    private void save() {
        if (name == null) {
            saveCopy();
            return;
        }
        try {
            store.save(name, map, fixed, movable.encode());
            board.history.markSaved();
            board.updateHistory();
            status.setText("Saved to maps/" + name);
        } catch (IOException e) {
            status.setText("Save failed - " + e.getMessage());
        }
    }

    private final class Board extends Widget {

        final EditHistory history;
        final TextButton undoButton = button("Undo", () -> replay(false));
        final TextButton redoButton = button("Redo", () -> replay(true));

        private void updateHistory() {
            status.setText(history.dirty() ? "Unsaved" : "");
            setAvailable(undoButton, history.canUndo());
            setAvailable(redoButton, history.canRedo());
        }

        private void setAvailable(TextButton button, boolean enabled) {
            button.setDisabled(!enabled);
            button.setTouchable(enabled ? Touchable.enabled : Touchable.disabled);
            button.setColor(enabled ? Color.WHITE : Color.GRAY);
        }

        private void replay(boolean forward) {
            if (forward ? !history.canRedo() : !history.canUndo()) {
                return;
            }
            if (forward) {
                history.redo();
            } else {
                history.undo();
            }
            tool.invalidate();
            updateHistory();
        }

        static final int CELL = 96, ROW = 112;
        static final int MINI = 192, FOOT = MINI + 32;
        final float scale = (float) MINI / Math.max(map.width, map.height);
        final float miniY = 4 + (MINI - map.height * scale) / 2;
        int selected, firstRow, size = 96;
        float panX, panY, mouseX, mouseY;
        boolean dragging, navigating;
        int pressed;
        boolean shapeMode, terrain = true, hovering;
        final FixedTool tool = new FixedTool(fixed, movable, palette, map);
        final Label help = new Label("", skin);
        final Label coordinates = new Label("X --    Y --    Z --", skin);
        int lastX = -1, lastY = -1, lastZ = -1;
        final Label liftLabel = new Label("", skin), limitLabel = new Label("", skin);
        final Label frameLabel = new Label("", skin), details = new Label("", skin);
        final TextButton chunks = button("Chunks", () -> switchTab(false));
        final TextButton shapes = button("Shapes", () -> switchTab(true));
        final TextButton terrainButton = button("", () -> {
            terrain = !terrain;
            refresh();
        });
        final TextButton fixedButton = button("", () -> {
            tool.visible = !tool.visible;
            refresh();
        });
        final TextButton movableButton = button("", () -> {
            tool.showIreg = !tool.showIreg;
            refresh();
        });
        boolean inspecting;
        final TextButton useAuto = button("Auto", () -> selectLayer(Placement.AUTO));
        final TextButton useFixed = button("IFIX", () -> selectLayer(Placement.IFIX));
        final TextButton useMovable = button("IREG", () -> selectLayer(Placement.IREG));
        final Label hoverLabel = new Label("", skin);
        ObjectEntry hovered;
        final TextButton place = button("Place", () -> mode(false));
        final TextButton inspect = button("Edit", () -> mode(true));
        final Table options = new Table(skin);
        int firstChunk, firstShape;
        final TextButton[] columnButtons = new TextButton[3];

        private int panelWidth() {
            return columns * CELL;
        }

        private float miniX() {
            return (panelWidth() - map.width * scale) / 2;
        }

        private void setColumns(int value) {
            stage.setKeyboardFocus(null);
            int active = shapeMode ? tool.index : selected;
            int visibleRows = Math.max(1, (int) ((getHeight() - FOOT) / ROW));
            boolean visible = active / columns >= firstRow && active / columns < firstRow + visibleRows;
            firstRow = firstRow * columns / value;
            columns = value;
            if (visible) {
                firstRow = Math.max(firstRow, active / columns - visibleRows + 1);
            }
            clamp();
            refresh();
        }

        final Color superColor = Color.valueOf("3689ff");
        final Color chunkColor = Color.valueOf("ff3838");
        final Color tileColor = Color.valueOf("39ff14");
        final CheckBox superGrid = new CheckBox(" Superchunks", skin);
        final CheckBox chunkGrid = new CheckBox(" Chunks", skin);
        final CheckBox tileGrid = new CheckBox(" Tiles", skin);

        Table footer() {
            Table footer = new Table(skin);
            footer.defaults().padRight(12);
            footer.add("Grid").padLeft(6);
            superGrid.setColor(superColor);
            chunkGrid.setColor(chunkColor);
            tileGrid.setColor(tileColor);
            chunkGrid.setChecked(true);
            footer.add(superGrid);
            footer.add(chunkGrid);
            footer.add(tileGrid);
            help.setWrap(true);
            footer.add(help).growX().padLeft(10);
            coordinates.setAlignment(Align.right);
            coordinates.setColor(Color.GOLD);
            footer.add(coordinates).width(185).right();
            return footer;
        }

        Table tools() {
            Table tools = new Table(skin);
            Table row = new Table(skin);
            tools.add(row).growX().row();
            row.defaults().height(32).padRight(4);
            row.add(chunks).width(68).padLeft(6);
            row.add(shapes).width(68);
            row.add("Cols").width(32).padLeft(4);
            for (int i = 0; i < columnButtons.length; i++) {
                int value = i + 3;
                columnButtons[i] = button(Integer.toString(value), () -> setColumns(value));
                row.add(columnButtons[i]).width(28);
            }
            row.add(terrainButton).width(98);
            row.add(fixedButton).width(82);
            row.add(movableButton).width(86).padRight(12);
            row.add(button("-", () -> lift(-1))).width(30);
            row.add(liftLabel).width(62);
            row.add(button("+", () -> lift(1))).width(30);
            row.add(button("-", () -> limit(-1))).width(30).padLeft(10);
            row.add(limitLabel).width(85);
            row.add(button("+", () -> limit(1))).width(30);
            row.add(button("All lifts", () -> limit(15))).width(68).expandX().left();

            tools.add(options).growX();
            options.defaults().height(30).padRight(6);
            options.add(useAuto).width(50).padLeft(8);
            options.add(useFixed).width(47);
            options.add(useMovable).width(50);
            options.add(place).width(52).padLeft(4);
            options.add(inspect).width(46).padRight(12);
            TextField number = new TextField("", skin);
            number.setMessageText("Name or ID");
            number.setMaxLength(40);
            number.setTextFieldListener((field, c) -> {
                if (c == '\r' || c == '\n') {
                    findShape(field.getText());
                }
            });
            options.add(number).width(130);
            options.add(button("Go", () -> findShape(number.getText()))).width(44);
            options.add(button("<", () -> cycle(-1))).width(32);
            options.add(frameLabel).width(74);
            options.add(button(">", () -> cycle(1))).width(32);
            options.add(button("Reflect", () -> {
                tool.frame ^= 32;
                refresh();
            })).width(80);
            details.setEllipsis(true);
            options.add(details).minWidth(100).growX();
            refresh();
            return tools;
        }

        private void findShape(String query) {
            String term = query.trim().toUpperCase(java.util.Locale.ROOT).replace(' ', '_');
            if (term.isEmpty()) {
                return;
            }
            int match = -1;
            for (int step = 1; step <= tool.shapes.length; step++) {
                int i = (tool.index + step) % tool.shapes.length;
                int id = tool.shapes[i];
                String label = Shapes.SHAPE_NAMES.getOrDefault(id, "");
                if (Integer.toString(id).equals(term) || label.equals(term)) {
                    match = i;
                    break;
                }
                if (match < 0 && label.contains(term)) {
                    match = i;
                }
            }
            if (match < 0) {
                details.setText("No match on this layer.");
                return;
            }
            tool.index = match;
            tool.frame = 0;
            firstRow = match / columns;
            mode(false);
        }

        private void refresh() {
            chunks.setStyle(shapeMode ? standard : selectedStyle);
            shapes.setStyle(shapeMode ? selectedStyle : standard);
            for (int i = 0; i < columnButtons.length; i++) {
                columnButtons[i].setStyle(columns == i + 3 ? selectedStyle : standard);
            }
            terrainButton.setText(terrain ? "Terrain on" : "Terrain off");
            fixedButton.setText(tool.visible ? "IFIX on" : "IFIX off");
            movableButton.setText(tool.showIreg ? "IREG on" : "IREG off");
            terrainButton.setColor(terrain ? Color.WHITE : Color.GRAY);
            fixedButton.setColor(tool.visible ? Color.WHITE : Color.GRAY);
            movableButton.setColor(tool.showIreg ? Color.WHITE : Color.GRAY);
            useAuto.setStyle(tool.placement == Placement.AUTO ? selectedStyle : standard);
            useFixed.setStyle(tool.placement == Placement.IFIX ? selectedStyle : standard);
            useMovable.setStyle(tool.placement == Placement.IREG ? selectedStyle : standard);
            place.setStyle(inspecting ? standard : selectedStyle);
            inspect.setStyle(inspecting ? selectedStyle : standard);
            liftLabel.setText("Lift " + tool.lift);
            limitLabel.setText("Show 0 to " + tool.ceiling);
            frameLabel.setText("Frame " + tool.frame);
            Placement target = tool.destination();
            details.setColor(inspecting || target == null ? Color.WHITE
                    : target == Placement.IFIX ? Color.CYAN : Color.YELLOW);
            if (inspecting) {
                details.setText("Edit visible IFIX and IREG objects");
            } else if (target == null) {
                details.setText("Auto cannot place #" + tool.shapes[tool.index]
                        + " (" + palette.kind(tool.shapes[tool.index]) + "). Choose IFIX for scenery only.");
            } else if (!tool.active()) {
                details.setText("Click Place to show " + target + " at lift " + tool.lift);
            } else {
                details.setText(target + "   /   " + tool.description());
            }
            options.setVisible(shapeMode);
            Table tools = (Table) options.getParent();
            tools.getCell(options).height(shapeMode ? 30 : 0);
            tools.invalidateHierarchy();
            help.setText((shapeMode ? (inspecting ? "Click to edit" : "Click to place") + "   /   Right-click to remove" : "Click to paint   /   Right-click for ocean")
                    + "   /   Shift-click to pick   /   Middle-drag to pan   /   Wheel to zoom");
        }

        private void mode(boolean edit) {
            inspecting = edit;
            if (!edit) {
                tool.revealDestination();
            }
            stage.setKeyboardFocus(null);
            refresh();
        }

        private void selectLayer(Placement placement) {
            tool.selectLayer(placement);
            if (placement == Placement.IFIX) {
                tool.visible = true;
            }
            if (placement == Placement.IREG) {
                tool.showIreg = true;
            }
            firstRow = tool.index / columns;
            mode(inspecting);
        }

        private void switchTab(boolean objects) {
            if (shapeMode) {
                firstShape = firstRow * columns;
            } else {
                firstChunk = firstRow * columns;
            }
            firstRow = (objects ? firstShape : firstChunk) / columns;
            shapeMode = objects;
            if (!objects) {
                terrain = true;
            }
            stage.setKeyboardFocus(null);
            refresh();
        }

        private void cycle(int step) {
            tool.cycle(step);
            refresh();
        }

        private void lift(int step) {
            tool.lift = MathUtils.clamp(tool.lift + step, 0, 15);
            tool.ceiling = Math.max(tool.ceiling, tool.lift);
            refresh();
        }

        private void limit(int step) {
            tool.ceiling = MathUtils.clamp(tool.ceiling + step, 0, 15);
            tool.lift = Math.min(tool.lift, tool.ceiling);
            refresh();
        }

        private int count() {
            return shapeMode ? tool.shapes.length : palette.size();
        }

        private float worldX(float x) {
            return (x - panelWidth() + panX) * 128 / size;
        }

        private float worldY(float y) {
            return (getHeight() - y + panY) * 128 / size;
        }

        private void updateCoordinates() {
            int z = shapeMode ? tool.lift : 0;
            int x = FixedTool.tile(worldX(mouseX), z);
            int y = FixedTool.tile(worldY(mouseY), z);
            if ((!hovering && !dragging) || mouseX < panelWidth() || mouseX >= getWidth()
                    || mouseY < 0 || mouseY >= getHeight() || x < 0 || y < 0
                    || x >= map.width * 16 || y >= map.height * 16) {
                x = y = z = -1;
            }
            if (x == lastX && y == lastY && z == lastZ) {
                return;
            }
            lastX = x;
            lastY = y;
            lastZ = z;
            coordinates.setText(x < 0 ? "X --    Y --    Z --" : "X " + x + "    Y " + y + "    Z " + z);
        }

        private void edit(float x, float y, boolean erase) {
            if (x < panelWidth() || x >= getWidth() || y < 0 || y >= getHeight()) {
                return;
            }
            if (shapeMode) {
                if (inspecting && !erase) {
                    ObjectEntry target = tool.hit(worldX(x), worldY(y));
                    if (target != null) {
                        properties(target);
                    }
                    return;
                }
                float px = worldX(x), py = worldY(y);
                if (!erase) {
                    if (tool.destination() == null) {
                        refresh();
                        details.setColor(Color.ORANGE);
                        return;
                    }
                    tool.revealDestination();
                    refresh();
                }
                if (tool.edit(px, py, erase, history)) {
                    updateHistory();
                } else if (!erase) {
                    details.setText(tool.fits(FixedTool.tile(px, tool.lift), FixedTool.tile(py, tool.lift))
                            ? "This shape is already here at lift " + tool.lift
                            : "Move the entire footprint inside the map.");
                }
            } else if (terrain) {
                paint(x, y, erase ? 0 : selected);
            }
        }

        private void properties(ObjectEntry target) {
            new ObjectProperties(skin, palette, map, movable, target, 0, edited -> {
                history.finishStroke();
                boolean changed = target instanceof IregLayer.Item
                        ? movable.change((IregLayer.Item) target, (IregLayer.Item) edited, history)
                        : fixed.replace((FixedLayer.Item) target, (FixedLayer.Item) edited, history);
                if (changed) {
                    history.finishStroke();
                    tool.invalidate();
                    updateHistory();
                }
            }).show(stage);
        }

        Board(boolean newMap) {
            history = new EditHistory(newMap);
            addListener(new InputListener() {
                @Override
                public boolean mouseMoved(InputEvent event, float x, float y) {
                    mouseX = x;
                    mouseY = y;
                    hovering = true;
                    return true;
                }

                @Override
                public void exit(InputEvent event, float x, float y, int pointer, Actor toActor) {
                    hovering = false;
                }

                @Override
                public boolean touchDown(InputEvent e, float x, float y, int pointer, int button) {
                    stage.setKeyboardFocus(null);
                    history.finishStroke();
                    mouseX = x;
                    mouseY = y;
                    pressed = button;
                    if (x < panelWidth()) {
                        if (y < FOOT) {
                            if (button != Buttons.LEFT || x < miniX() || x >= miniX() + map.width * scale
                                    || y < miniY || y >= miniY + map.height * scale) {
                                return false;
                            }
                            navigating = true;
                            navigate(x, y);
                            return true;
                        }
                        int id = (firstRow + (int) ((getHeight() - y) / ROW)) * columns + (int) x / CELL;
                        if (button != Buttons.LEFT || id >= count()) {
                            return false;
                        }
                        if (shapeMode) {
                            tool.index = id;
                            tool.frame = 0;
                            mode(false);
                        } else {
                            selected = id;
                        }
                        dragging = true;
                    } else if (button == Buttons.LEFT && (Gdx.input.isKeyPressed(Keys.SHIFT_LEFT)
                            || Gdx.input.isKeyPressed(Keys.SHIFT_RIGHT))) {
                        if (shapeMode) {
                            if (tool.pick(worldX(x), worldY(y))) {
                                firstRow = tool.index / columns;
                                mode(false);
                            }
                            return false;
                        }
                        int col = (int) ((x - panelWidth() + panX) / size);
                        int row = (int) ((getHeight() - y + panY) / size);
                        if (col < map.width && row < map.height) {
                            selected = map.get(col, row);
                            firstRow = selected / columns - (int) ((getHeight() - FOOT) / ROW) / 2;
                            clamp();
                        }
                        return false;
                    } else if (button != Buttons.MIDDLE) {
                        edit(x, y, button == Buttons.RIGHT);
                    }
                    return true;
                }

                @Override
                public void touchDragged(InputEvent e, float x, float y, int pointer) {
                    if (navigating) {
                        navigate(x, y);
                    } else if (pressed == Buttons.MIDDLE) {
                        panX += mouseX - x;
                        panY += y - mouseY;
                        clamp();
                    } else if (!dragging && !shapeMode) {
                        edit(x, y, pressed == Buttons.RIGHT);
                    }
                    mouseX = x;
                    mouseY = y;
                }

                @Override
                public void touchUp(InputEvent e, float x, float y, int pointer, int button) {
                    if (dragging && !e.isTouchFocusCancel()) {
                        edit(x, y, false);
                    }
                    dragging = false;
                    navigating = false;
                    history.finishStroke();
                }

                @Override
                public boolean scrolled(InputEvent e, float x, float y, float dx, float dy) {
                    if (stage.getActors().peek() != root) {
                        return false;
                    }
                    int step = dy > 0 ? 1 : -1;
                    if (x < panelWidth()) {
                        firstRow += step * 2;
                    } else {
                        int next = MathUtils.clamp(size - step * 16, 16, 256);
                        float ratio = (float) next / size;
                        panX = (panX + x - panelWidth()) * ratio - x + panelWidth();
                        panY = (panY + getHeight() - y) * ratio - getHeight() + y;
                        size = next;
                        tileGrid.setText(size < 48 ? " Tiles (zoom in)" : " Tiles");
                    }
                    clamp();
                    return true;
                }
            });
        }

        private void navigate(float x, float y) {
            panX = (x - miniX()) / scale * size - (getWidth() - panelWidth()) / 2;
            panY = (map.height - (y - miniY) / scale) * size - getHeight() / 2;
            clamp();
        }

        private void clamp() {
            int rows = (count() + columns - 1) / columns;
            firstRow = MathUtils.clamp(firstRow, 0, Math.max(0, rows - (int) ((getHeight() - FOOT) / ROW)));
            panX = Math.round(MathUtils.clamp(panX, 0, Math.max(0, map.width * size - getWidth() + panelWidth())));
            panY = Math.round(MathUtils.clamp(panY, 0, Math.max(0, map.height * size - getHeight())));
        }

        private void paint(float x, float y, int id) {
            if (x < panelWidth() || y < 0 || y >= getHeight() || x >= getWidth()) {
                return;
            }
            int col = (int) ((x - panelWidth() + panX) / size);
            int row = (int) ((getHeight() - y + panY) / size);
            if (col < map.width && row < map.height && map.get(col, row) != id) {
                int previous = map.get(col, row);
                setChunk(col, row, id);
                history.record(() -> setChunk(col, row, previous), () -> setChunk(col, row, id));
                updateHistory();
            }
        }

        private void setChunk(int col, int row, int id) {
            map.put(col, row, id);
            tool.invalidate();
            Pixmap pixel = new Pixmap(1, 1, Pixmap.Format.RGBA8888);
            try {
                pixel.drawPixel(0, 0, palette.overviewColor(id));
                overview.draw(pixel, col, row);
            } finally {
                pixel.dispose();
            }
        }

        private void drawOverview(Batch batch) {
            float x = getX() + miniX(), y = getY() + miniY;
            float w = map.width * scale, h = map.height * scale;
            batch.draw(overview, x, y, w, h);
            skin.getFont("font16").draw(batch, "Navigate   /   " + (shapeMode ? "Shape " + tool.shapes[tool.index]
                    : "Chunk " + selected), x, getY() + FOOT - 4);
            float left = x + panX * scale / size;
            float top = y + h - panY * scale / size;
            float width = Math.min(w, (getWidth() - panelWidth()) * scale / size);
            float height = Math.min(h, getHeight() * scale / size);
            batch.setColor(Color.GOLD);
            com.badlogic.gdx.graphics.g2d.TextureRegion line = skin.getRegion("white");
            batch.draw(line, left, top - 1, width, 1);
            batch.draw(line, left, top - height, width, 1);
            batch.draw(line, left, top - height, 1, height);
            batch.draw(line, left + width - 1, top - height, 1, height);
            batch.setColor(Color.WHITE);
        }

        private void drawHover(Batch batch, ObjectEntry item) {
            if (item != hovered) {
                hovered = item;
                String name = Shapes.SHAPE_NAMES.getOrDefault(item.shapeIndex, "Object").replace('_', ' ');
                hoverLabel.setText((item.fixed ? "IFIX" : "IREG") + "   /   #" + item.shapeIndex
                        + "  " + name + "   /   Frame " + item.frameIndex + "   /   Lift " + item.tz);
                hoverLabel.setColor(item.fixed ? Color.CYAN : Color.YELLOW);
                hoverLabel.pack();
            }
            float width = hoverLabel.getWidth() + 20;
            float x = getX() + Math.min(mouseX + 16, getWidth() - width - 6);
            float y = getY() + (mouseY > 60 ? mouseY - 46 : mouseY + 24);
            batch.setColor(.035f, .065f, .1f, .96f);
            batch.draw(skin.getRegion("white"), x, y, width, 30);
            batch.setColor(Color.WHITE);
            hoverLabel.setPosition(x + 10, y + (30 - hoverLabel.getHeight()) / 2);
            hoverLabel.draw(batch, 1);
        }

        private void drawGrids(Batch batch, float top) {
            // At one or two screen pixels per tile a grid would obscure the map.
            if (tileGrid.isChecked() && size >= 48) {
                float offset = shapeMode ? tool.lift * size / 32f : 0;
                grid(batch, top, size / 16, offset, tileColor, 1, .55f);
            }
            if (chunkGrid.isChecked()) {
                grid(batch, top, size, 0, chunkColor, 1, .9f);
            }
            if (superGrid.isChecked()) {
                grid(batch, top, size * 16, 0, superColor, 2, 1);
            }
            batch.setColor(Color.WHITE);
        }

        private void grid(Batch batch, float top, int step, float offset, Color color, int stroke, float opacity) {
            TextureRegion line = skin.getRegion("white");
            float left = getX() + panelWidth();
            float dx = panX + offset, dy = panY + offset;
            float width = Math.min(getWidth() - panelWidth(), map.width * size - dx);
            float height = Math.min(getHeight(), map.height * size - dy);
            batch.setColor(color.r, color.g, color.b, opacity);
            for (float x = MathUtils.ceil(dx / step) * step - dx; x <= width; x += step) {
                batch.draw(line, left + Math.min(Math.round(x), width - stroke), top - height, stroke, height);
            }
            for (float y = MathUtils.ceil(dy / step) * step - dy; y <= height; y += step) {
                batch.draw(line, left, top - Math.min(Math.round(y) + stroke, height), width, stroke);
            }
        }

        @Override
        public void draw(Batch batch, float alpha) {
            clamp();
            updateCoordinates();
            float top = getY() + getHeight();
            batch.flush();
            if (clipBegin(getX() + panelWidth(), getY(), getWidth() - panelWidth(), getHeight())) {
                // Use precomposited terrain at overview zoom to bound the depth sort.
                boolean scenery = terrain && size >= 64;
                for (int r = (int) panY / size; terrain && r < map.height && r * size < panY + getHeight(); r++) {
                    for (int c = (int) panX / size; c < map.width && c * size < panX + getWidth() - panelWidth(); c++) {
                        int id = map.get(c, r);
                        batch.draw(scenery ? palette.ground(id) : palette.preview(id), getX() + panelWidth() + c * size - panX,
                                top + panY - (r + 1) * size, size, size);
                    }
                }
                float zoom = size / 128f;
                tool.render(batch, getX() + panelWidth(), top, panX, panY, getWidth() - panelWidth(), getHeight(), zoom, scenery);
                drawGrids(batch, top);
                if (shapeMode && (hovering || dragging) && mouseX >= panelWidth() && stage.getActors().peek() == root) {
                    float left = getX() + panelWidth() - panX;
                    if (!inspecting && tool.active()) {
                        tool.preview(batch, skin.getRegion("white"), worldX(mouseX), worldY(mouseY),
                                left, top + panY, zoom);
                    }
                    ObjectEntry hit = dragging ? null : tool.hit(worldX(mouseX), worldY(mouseY));
                    if (hit != null) {
                        tool.highlight(batch, hit, left, top + panY, zoom);
                        drawHover(batch, hit);
                    }
                }
                batch.flush();
                clipEnd();
            }
            if (clipBegin(getX(), getY() + FOOT, panelWidth(), getHeight() - FOOT)) {
                BitmapFont font = skin.getFont("font16");
                for (int i = firstRow * columns; i < count(); i++) {
                    float y = top - (i / columns - firstRow) * ROW;
                    if (y <= getY() + FOOT) {
                        break;
                    }
                    float x = getX() + i % columns * CELL;
                    boolean active = i == (shapeMode ? tool.index : selected);
                    if (shapeMode) {
                        if (active) {
                            batch.setColor(.17f, .32f, .4f, 1);
                        } else {
                            batch.setColor(.09f, .15f, .21f, 1);
                        }
                        batch.draw(skin.getRegion("white"), x + 3, y - ROW + 1, 90, ROW - 3);
                        batch.setColor(Color.WHITE);
                        TextureRegion image = palette.sprite(tool.shapes[i], active ? tool.frame : 0).image;
                        float factor = Math.min(2f, 84f / Math.max(image.getRegionWidth(), image.getRegionHeight()));
                        float w = image.getRegionWidth() * factor, h = image.getRegionHeight() * factor;
                        batch.draw(image, x + 48 - w / 2, y - 46 - h / 2, w, h);
                    } else {
                        batch.draw(palette.preview(i), x + 6, y - 88, 84, 84);
                    }
                    font.setColor(active ? Color.GOLD : Color.WHITE);
                    font.draw(batch, (active ? "> " : "") + (shapeMode ? tool.shapes[i] : i), x + 25, y - 90);
                }
                font.setColor(Color.WHITE);
                batch.flush();
                clipEnd();
            }
            if (clipBegin()) {
                drawOverview(batch);
                if (dragging && !shapeMode) {
                    batch.setColor(1, 1, 1, .75f);
                    batch.draw(palette.preview(selected), getX() + mouseX - 40, getY() + mouseY - 40, 80, 80);
                    batch.setColor(Color.WHITE);
                }
                batch.flush();
                clipEnd();
            }
        }
    }

    @Override
    public void resize(int width, int height) {
        if (width <= 0 || height <= 0) {
            return;
        }
        ScreenViewport viewport = (ScreenViewport) stage.getViewport();
        viewport.setUnitsPerPixel(Math.max(1f, Math.max(960f / width, 540f / height)));
        stage.getViewport().update(width, height, true);
    }

    @Override
    public void render() {
        ScreenUtils.clear(.055f, .09f, .13f, 1);
        stage.act();
        // Removing a focused popup or list can leave Scene2D without a wheel target.
        if (board != null && stage.getActors().peek() == root && stage.getScrollFocus() == null) {
            stage.setScrollFocus(board);
        }
        stage.draw();
    }

    @Override
    public void dispose() {
        releaseMap();
        stage.dispose();
        skin.dispose();
    }
}
