package ultima7;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.InputListener;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.ButtonGroup;
import com.badlogic.gdx.scenes.scene2d.ui.Cell;
import com.badlogic.gdx.scenes.scene2d.ui.CheckBox;
import com.badlogic.gdx.scenes.scene2d.ui.Dialog;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import com.badlogic.gdx.scenes.scene2d.ui.WidgetGroup;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.TimeUtils;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import ultima7.GameData.Frame;
import ultima7.GameData.ShapeRecord;

final class GoToDialog extends Dialog {

    private final TextField xField;
    private final TextField yField;
    private final Label error;
    private final Label destinationInfo;
    private final Label sextant;
    private final ButtonGroup<CheckBox> choices = new ButtonGroup<>();
    private final int[] carpet;
    private final Cell<ScrollPane> moonList;
    private final Cell<ScrollPane> cheatList;
    private final Cell<Label> infoCell;
    private final Cell<Label> errorCell;
    private final Table controls = new Table(), body = new Table(), coordinates = new Table();
    private final GoToMap map;
    private final Teleport teleport;
    private final Runnable closed;
    private GoToDestination selected;
    private boolean updatingFields;
    private boolean dismissed;

    @FunctionalInterface
    interface Teleport {

        boolean to(int x, int y, int lift, boolean boardCarpet);
    }

    GoToDialog(GameData game, Skin skin, int x, int y, int[] carpet, Teleport teleport, Runnable closed) {
        super("", skin, "dialog");
        this.carpet = carpet;
        this.teleport = teleport;
        this.closed = closed;
        setName("goto-dialog");
        setModal(true);
        setMovable(false);
        getTitleTable().setVisible(false);
        setBackground(skin.newDrawable("white", new Color(0x414141ff)));
        pad(0);
        Label.LabelStyle labelStyle = skin.get(Label.LabelStyle.class);
        TextField.TextFieldStyle fieldStyle = skin.get("default-16", TextField.TextFieldStyle.class);
        xField = field("goto-x", x, fieldStyle);
        yField = field("goto-y", y, fieldStyle);
        CheckBox.CheckBoxStyle radioStyle = skin.get("radio", CheckBox.CheckBoxStyle.class);
        
        choices.setMinCheckCount(0);
        choices.setMaxCheckCount(1);
        destinationInfo = new Label("Manual coordinates use ground level (Z=0).", labelStyle);
        destinationInfo.setName("goto-destination-info");
        destinationInfo.setWrap(true);
        ChangeListener edited = new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                if (!updatingFields) {
                    clearDestination();
                    updateMapTarget();
                }
            }
        };
        xField.addListener(edited);
        yField.addListener(edited);
        Label.LabelStyle errorStyle = skin.get("error", Label.LabelStyle.class);
        error = new Label("", errorStyle);
        error.setName("goto-error");
        error.setWrap(true);
        getContentTable().pad(12);
        controls.defaults().pad(3);
        coordinates.defaults().pad(4);
        coordinates.add(new Label("X", labelStyle));
        coordinates.add(xField).width(120).height(36);
        coordinates.add(new Label("Y", labelStyle)).padLeft(20);
        coordinates.add(yField).width(120).height(36);
        controls.add(coordinates).colspan(2).left().row();
        
        sextant = new Label(sextantCoordinates(x, y), labelStyle);
        sextant.setName("goto-sextant");
        controls.add(sextant).colspan(2).left().row();
        
        controls.add(new Label("Moongates", labelStyle)).left();
        controls.add(new Label("Cheat destinations", labelStyle)).left().row();
        
        moonList = controls.add(destinationList(skin, radioStyle, choices, GoToDestination.Group.MOONGATE)).growY().minHeight(80).top();
        cheatList = controls.add(destinationList(skin, radioStyle, choices, GoToDestination.Group.CHEAT)).growY().minHeight(80).top();
        controls.row();
        infoCell = controls.add(destinationInfo).colspan(2).height(40).left();
        controls.row();
        errorCell = controls.add(error).colspan(2).height(30);
        controls.top();
        try {
            map = new GoToMap(game.dayPalette(), game.staticDir.resolve("SPRITES.VGA"), skin, x, y, this::selectMapPoint);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load the goto map", exception);
        }
        CheckBox encounters = new CheckBox(" Show combat encounters", skin);
        encounters.setName("goto-encounters");
        encounters.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                map.showEncounters(game, encounters.isChecked());
            }
        });
        body.add(controls).growY();
        body.add(map).grow().minWidth(0).minHeight(0).padLeft(16);
        getContentTable().add(body).grow();
        TextButton.TextButtonStyle buttonStyle = skin.get(TextButton.TextButtonStyle.class);
        TextButton go = new TextButton("Teleport", buttonStyle);
        go.setName("goto-submit");
        TextButton cancel = new TextButton("Cancel", buttonStyle);
        cancel.setName("goto-cancel");
        go.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                submit();
            }
        });
        cancel.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                dismiss();
            }
        });
        Table footer = getButtonTable();
        getCell(footer).growX();
        footer.add().expandX().uniformX().padLeft(12);
        footer.add(go).size(130, 36).pad(6);
        footer.add(cancel).size(130, 36).pad(6);
        footer.add(encounters).expandX().uniformX().right().padRight(12);
        padBottom(12);
    }

    private static CheckBox radio(String label, String name, CheckBox.CheckBoxStyle style, ButtonGroup<CheckBox> choices) {
        CheckBox button = new CheckBox(label, style);
        button.setName(name);
        button.getImageCell().padRight(8);
        button.getLabel().setWrap(true);
        button.getLabelCell().growX().minWidth(0);
        button.align(Align.left);
        choices.add(button);
        return button;
    }

    private ScrollPane destinationList(Skin skin, CheckBox.CheckBoxStyle style, ButtonGroup<CheckBox> choices,
            GoToDestination.Group group) {
        Table list = new Table();
        list.top().left();
        for (GoToDestination destination : GoToDestination.values()) {
            if (destination.group != group) {
                continue;
            }
            CheckBox button = radio(destination.label, destination.actorName(), style, choices);
            button.addListener(new ChangeListener() {
                @Override
                public void changed(ChangeEvent event, Actor actor) {
                    if (!button.isChecked()) {
                        if (selected == destination) {
                            selected = null;
                            destinationInfo.setText("Manual coordinates use ground level (Z=0).");
                            error.setText("");
                        }
                        return;
                    }
                    selected = destination;
                    boolean flying = destination == GoToDestination.CHEAT_MAGIC_CARPET;
                    if (flying && carpet == null) {
                        destinationInfo.setText("");
                        error.setText("No available Magic Carpet seats.");
                        return;
                    }
                    int x = flying ? carpet[0] : destination.x;
                    int y = flying ? carpet[1] : destination.y;
                    int z = flying ? carpet[2] : destination.lift;
                    updatingFields = true;
                    xField.setText(Integer.toString(x));
                    yField.setText(Integer.toString(y));
                    updatingFields = false;
                    updateMapTarget();
                    error.setText("");
                    destinationInfo.setText(destination.label + ": " + x + ", " + y
                            + ", Z=" + z + (group == GoToDestination.Group.MOONGATE ? " (beside gate)" : ""));
                    if (getStage() != null) {
                        getStage().setKeyboardFocus(button);
                    }
                }
            });
            list.add(button).growX().minHeight(26).padRight(18).row();
        }
        ScrollPane pane = new ScrollPane(list, skin);
        pane.setName(group == GoToDestination.Group.MOONGATE ? "goto-moons" : "goto-cheats");
        pane.setScrollingDisabled(true, false);
        pane.setFadeScrollBars(false);
        pane.setFlickScroll(false);
        pane.setOverscroll(false, false);
        pane.addListener(new InputListener() {
            @Override
            public void enter(InputEvent event, float x, float y, int pointer, Actor fromActor) {
                if (getStage() != null) {
                    getStage().setScrollFocus(pane);
                }
            }
        });
        return pane;
    }

    private static TextField field(String name, int value, TextField.TextFieldStyle style) {
        TextField field = new TextField(Integer.toString(value), style);
        field.setName(name);
        field.setProgrammaticChangeEvents(true);
        field.setTextFieldFilter((textField, character) -> character >= '0' && character <= '9' || character == '-');
        return field;
    }

    void open(Stage stage) {
        show(stage, null);
        centerOn(stage);
        stage.setKeyboardFocus(xField);
        xField.selectAll();
    }

    void centerOn(Stage stage) {
        setBounds(0, 0, Math.round(stage.getWidth()), Math.round(stage.getHeight()));
        float available = Math.max(1, getWidth() - getPadLeft() - getPadRight() - 40);
        float left = Math.min(680, Math.max(280, available * .42f));
        body.getCell(controls).width(left);
        moonList.width((left - 12) / 2);
        cheatList.width((left - 12) / 2);
        infoCell.width(left - 6);
        errorCell.width(left - 6);
        coordinates.getCell(xField).width(left < 400 ? 84 : 120);
        coordinates.getCell(yField).width(left < 400 ? 84 : 120);
        invalidateHierarchy();
        validate();
    }

    static String sextantCoordinates(int x, int y) {
        int latitude = (y - 0x46e) / 10;
        int longitude = (x - 0x3a5) / 10;
        return Math.abs(latitude) + (latitude < 0 ? " North, " : " South, ")
                + Math.abs(longitude) + (longitude < 0 ? " West" : " East");
    }

    private void updateMapTarget() {
        try {
            int x = parseCoordinate(xField.getText(), "X", GameData.MAP_TILE_WIDTH);
            int y = parseCoordinate(yField.getText(), "Y", GameData.MAP_TILE_HEIGHT);
            sextant.setText(sextantCoordinates(x, y));
            map.target(x, y);
        } catch (IllegalArgumentException invalid) {
            sextant.setText("");
            map.target(-1, -1);
        }
    }

    private void clearDestination() {
        selected = null;
        choices.uncheckAll();
        destinationInfo.setText("Manual coordinates use ground level (Z=0).");
        error.setText("");
    }

    private void selectMapPoint(int x, int y, boolean activate) {
        clearDestination();
        updatingFields = true;
        xField.setText(Integer.toString(x));
        yField.setText(Integer.toString(y));
        updatingFields = false;
        updateMapTarget();
        destinationInfo.setText("Map: " + x + ", " + y + ", Z=0.");
        error.setText("");
        if (getStage() != null) {
            getStage().setKeyboardFocus(map);
        }
        if (activate) {
            submit();
        }
    }

    void submit() {
        if (dismissed) {
            return;
        }
        final int x;
        final int y;
        try {
            x = parseCoordinate(xField.getText(), "X", GameData.MAP_TILE_WIDTH);
        } catch (IllegalArgumentException invalid) {
            invalid(xField, invalid.getMessage());
            return;
        }
        try {
            y = parseCoordinate(yField.getText(), "Y", GameData.MAP_TILE_HEIGHT);
        } catch (IllegalArgumentException invalid) {
            invalid(yField, invalid.getMessage());
            return;
        }
        boolean board = selected == GoToDestination.CHEAT_MAGIC_CARPET;
        if (board && carpet == null) return;
        if (!teleport.to(x, y, board ? carpet[2] : selected == null ? 0 : selected.lift, board)) {
            error.setText("Not enough available Magic Carpet seats for the party.");
            return;
        }
        dismiss();
    }

    private void invalid(TextField field, String message) {
        error.setText(message);
        getStage().setKeyboardFocus(field);
        field.selectAll();
    }

    void dismiss() {
        if (dismissed) {
            return;
        }
        dismissed = true;
        hide(null);
        map.dispose();
        closed.run();
    }

    static int parseCoordinate(String text, String axis, int size) {
        try {
            if (text == null || !text.trim().matches("-?[0-9]+")) {
                throw new NumberFormatException();
            }
            int value = Integer.parseInt(text.trim());
            if (value >= 0 && value < size) {
                return value;
            }
        } catch (NumberFormatException invalid) {
            // Malformed numbers and integer overflow use the same actionable range message.
        }
        throw new IllegalArgumentException(axis + " must be a whole number from 0 to " + (size - 1) + ".");
    }

    private enum GoToDestination {
        // Standard moongate arrival tiles put the walker beside the trigger.
        MOONGATE_BRITAIN(Group.MOONGATE, "Britain", 1231, 1314, 0),
        MOONGATE_JHELOM(Group.MOONGATE, "Jhelom", 261, 2826, 0),
        MOONGATE_YEW(Group.MOONGATE, "Yew", 519, 491, 0),
        MOONGATE_MINOC(Group.MOONGATE, "Minoc", 1855, 402, 0),
        MOONGATE_TRINSIC(Group.MOONGATE, "Trinsic", 1023, 2435, 1),
        MOONGATE_NEW_MAGINCIA(Group.MOONGATE, "New Magincia", 2175, 2338, 0),
        MOONGATE_SKARA_BRAE(Group.MOONGATE, "Skara Brae", 567, 1609, 0),
        MOONGATE_SPIRITUALITY(Group.MOONGATE, "Spirituality", 2919, 2402, 2),
        MOONGATE_MOONGLOW(Group.MOONGATE, "Moonglow", 2879, 1810, 0),
        MOONGATE_CASTLE_OF_FIRE(Group.MOONGATE, "Castle of Fire", 2231, 1575, 0),
        CHEAT_MAGIC_CARPET(Group.CHEAT, "Magic Carpet", -1, -1, -1),
        // Destinations of the original cheat-room teleporters, plus its entrance.
        CHEAT_AMBROSIA(Group.CHEAT, "Ambrosia", 2809, 203, 0),
        CHEAT_BRITAIN(Group.CHEAT, "Britain town", 936, 1352, 0),
        CHEAT_LORD_BRITISH(Group.CHEAT, "Lord British's throne", 935, 1142, 0),
        CHEAT_TRINSIC(Group.CHEAT, "Trinsic town", 996, 2216, 0),
        CHEAT_JHELOM(Group.CHEAT, "Jhelom town", 371, 2568, 0),
        CHEAT_NEW_MAGINCIA(Group.CHEAT, "New Magincia town", 2167, 2200, 0),
        CHEAT_SKARA_BRAE(Group.CHEAT, "Skara Brae town", 330, 1627, 0),
        CHEAT_MOONGLOW(Group.CHEAT, "Moonglow town", 2741, 1558, 0),
        CHEAT_EMPATH_ABBEY(Group.CHEAT, "Empath Abbey", 407, 394, 0),
        CHEAT_VESPER(Group.CHEAT, "Vesper", 2111, 1143, 0),
        CHEAT_BUCCANEERS_DEN(Group.CHEAT, "Buccaneer's Den", 1559, 1948, 0),
        CHEAT_SERPENTS_HOLD(Group.CHEAT, "Serpent's Hold", 1463, 2808, 0),
        CHEAT_TERFIN(Group.CHEAT, "Terfin", 2120, 2792, 0),
        CHEAT_DARK_TOWER(Group.CHEAT, "Dark Tower", 168, 1407, 0),
        CHEAT_DESPISE(Group.CHEAT, "Dungeon Despise", 634, 1050, 0),
        CHEAT_SPHERE_GENERATOR(Group.CHEAT, "Sphere generator", 535, 1134, 0),
        CHEAT_CUBE_GENERATOR(Group.CHEAT, "Cube generator", 1767, 2799, 0),
        CHEAT_TETRAHEDRON_GENERATOR(Group.CHEAT, "Tetrahedron generator", 2727, 908, 0),
        CHEAT_GUARDIAN(Group.CHEAT, "Guardian's throne", 2626, 2791, 0),
        CHEAT_BLACK_GATE(Group.CHEAT, "Black Gate", 2600, 2606, 0),
        CHEAT_TREASURE(Group.CHEAT, "Hidden treasure area", 166, 2436, 0),
        CHEAT_ROOM(Group.CHEAT, "Cheat-room entrance", 1895, 1207, 0);

        enum Group {
            MOONGATE, CHEAT
        }
        final Group group;
        final String label;
        final int x, y, lift;

        GoToDestination(Group group, String label, int x, int y, int lift) {
            this.group = group;
            this.label = label;
            this.x = x;
            this.y = y;
            this.lift = lift;
        }

        String actorName() {
            return "goto-" + name().toLowerCase(Locale.ROOT).replace('_', '-');
        }
    }

    static int encounterColor(GameData.EggData egg) {
        if ((egg.typeWord & EggActivation.ONCE) != 0) return 0x00ffffff;
        return egg.probability >= 100 ? 0xff0000ff : 0x39ff14ff;
    }

    private static final class EncounterOverlay extends Actor {
        private static final class Point {
            final float x, y;
            final int color;

            Point(GameData.ObjectEntry object) {
                x = (float) WorldMapProjection.mapX(ActorMotion.x(object));
                y = (float) WorldMapProjection.mapY(ActorMotion.y(object));
                color = encounterColor(object.egg);
            }
        }

        private final List<Point> points = new ArrayList<>();
        private final Texture pixel;
        private final Image map;

        EncounterOverlay(GameData game, Image map) {
            this.map = map;
            pixel = game.whitePixel();
            setName("goto-encounter-overlay");
            setTouchable(Touchable.disabled);
            for (int cy = 0; cy < GameData.MAP_TILE_HEIGHT / GameData.TILES_PER_CHUNK; cy++) {
                for (int cx = 0; cx < GameData.MAP_TILE_WIDTH / GameData.TILES_PER_CHUNK; cx++) {
                    GameData.Chunk chunk = GameData.chunkAt(game.regions, cx, cy);
                    if (chunk == null) continue;
                    for (GameData.ObjectEntry object : chunk.objects) {
                        GameData.EggData egg = object.egg;
                        if (egg == null || egg.type() != 1 || egg.probability == 0 || (egg.data1 & 0xfc) == 0) continue;
                        int id = egg.data2 & 1023;
                        ShapeRecord shape = id < game.records.size() ? game.records.get(id) : null;
                        if (shape == null || !shape.isNpc() || shape.monster == null
                                || !CombatAI.enemies(CombatAI.GOOD, MonsterSpawner.alignment(egg, shape.monster))) continue;
                        points.add(new Point(object));
                    }
                }
            }
            // Group overlapping markers by color, leaving one-time encounters on top.
            points.sort((a, b) -> Integer.compareUnsigned(b.color, a.color));
        }

        @Override
        public void draw(Batch batch, float parentAlpha) {
            float previous = batch.getPackedColor();
            float scale = map.getWidth() / map.getDrawable().getMinWidth();
            int current = 0;
            Color tint = getColor();
            for (Point point : points) {
                if (current != point.color) {
                    current = point.color;
                    Color.rgba8888ToColor(tint, current);
                    batch.setColor(tint.r, tint.g, tint.b, parentAlpha);
                }
                batch.draw(pixel, Math.round(map.getX() + point.x * scale),
                        Math.round(map.getTop() - point.y * scale), 1, 1);
            }
            batch.setPackedColor(previous);
        }
    }

    private static final class GoToMap extends WidgetGroup implements Disposable {

        @FunctionalInterface
        interface Selection {

            void select(int x, int y, boolean teleport);
        }
        private final Texture texture;
        private final Image image;
        private EncounterOverlay encounters;
        private final Group current, target;
        private final int imageWidth, imageHeight, currentX, currentY;
        private int targetX, targetY;
        private long lastClick;
        private float lastX, lastY;

        GoToMap(GameData.Palette palette, Path file, Skin skin, int x, int y, Selection selection) throws IOException {
            List<byte[]> entries = GameDataLoader.readFlex(ByteBuffer.wrap(Files.readAllBytes(file)).order(ByteOrder.LITTLE_ENDIAN));
            if (entries.size() <= 22 || entries.get(22) == null) {
                throw new IOException("SPRITES.VGA has no cloth map");
            }
            byte[] bytes = entries.get(22);
            ShapeRecord record = new ShapeRecord(22, 0, bytes.length, bytes);
            record.decodeFrames();
            if (record.frames.length == 0) {
                throw new IOException("Empty cloth map");
            }
            Frame frame = record.frames[0];
            imageWidth = frame.width;
            imageHeight = frame.height;
            try {
                for (int yy = 0; yy < imageHeight; yy++) {
                    for (int xx = 0; xx < imageWidth; xx++) {
                        frame.bi.drawPixel(xx, yy, palette.rgb(frame.pixels.get(yy * imageWidth + xx) & 255));
                    }
                }
                texture = new Texture(frame.bi);
            } finally {
                for (Frame f : record.frames) {
                    f.bi.dispose();
                }
            }
            currentX = x;
            currentY = y;
            targetX = x;
            targetY = y;
            setName("goto-map");
            setTouchable(Touchable.enabled);
            image = new Image(texture);
            image.setName("goto-map-image");
            image.setTouchable(Touchable.disabled);
            addActor(image);
            current = marker(skin, Color.WHITE, "goto-map-current");
            target = marker(skin, new Color(0xe52d27ff), "goto-map-target");
            addActor(current);
            addActor(target);
            addListener(new ClickListener() {
                @Override
                public void clicked(InputEvent event, float x, float y) {
                    if (x < image.getX() || x >= image.getRight() || y < image.getY() || y >= image.getTop()) {
                        lastClick = 0;
                        return;
                    }
                    int tileX = WorldMapProjection.tileX((x - image.getX()) * imageWidth / image.getWidth());
                    int tileY = WorldMapProjection.tileY((image.getTop() - y) * imageHeight / image.getHeight());
                    if (tileX < 0 || tileY < 0) {
                        lastClick = 0;
                        return;
                    }
                    long now = TimeUtils.nanoTime();
                    float dx = x - lastX, dy = y - lastY;
                    boolean twice = lastClick != 0 && now - lastClick <= 350_000_000L && dx * dx + dy * dy <= 36;
                    lastClick = twice ? 0 : now;
                    lastX = x;
                    lastY = y;
                    selection.select(tileX, tileY, twice);
                }
            });
        }

        void showEncounters(GameData game, boolean show) {
            if (encounters == null && show) {
                encounters = new EncounterOverlay(game, image);
                addActorAfter(image, encounters);
            }
            if (encounters != null) encounters.setVisible(show);
        }

        private Group marker(Skin skin, Color color, String name) {
            Group marker = new Group();
            marker.setName(name);
            marker.setTouchable(Touchable.disabled);
            marker.addActor(new Image(skin.newDrawable("white", color)));
            marker.addActor(new Image(skin.newDrawable("white", color)));
            return marker;
        }

        void target(int x, int y) {
            targetX = x;
            targetY = y;
            target.setVisible(x >= 0 && x < GameData.MAP_TILE_WIDTH && y >= 0 && y < GameData.MAP_TILE_HEIGHT);
            invalidate();
        }

        @Override
        public void layout() {
            float scale = Math.min(getWidth() / imageWidth, getHeight() / imageHeight);
            image.setBounds(Math.round((getWidth() - imageWidth * scale) / 2), Math.round((getHeight() - imageHeight * scale) / 2), imageWidth * scale, imageHeight * scale);
            place(current, currentX, currentY, scale);
            if (target.isVisible()) {
                place(target, targetX, targetY, scale);
            }
        }

        private void place(Group marker, int x, int y, float scale) {
            float px = image.getX() + (float) (WorldMapProjection.mapX(x) * scale);
            float py = image.getTop() - (float) (WorldMapProjection.mapY(y) * scale);
            marker.setPosition(px, py);
            marker.getChildren().get(0).setBounds(-2.5f * scale, -scale / 2, 5 * scale, scale);
            marker.getChildren().get(1).setBounds(-scale / 2, -2.5f * scale, scale, 5 * scale);
        }

        @Override
        public float getPrefWidth() {
            return imageWidth * 3;
        }

        @Override
        public float getPrefHeight() {
            return imageHeight * 3;
        }

        @Override
        public void dispose() {
            texture.dispose();
        }
    }
}
