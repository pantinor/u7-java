package ultima7;

import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.InputListener;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.Dialog;
import com.badlogic.gdx.scenes.scene2d.ui.ButtonGroup;
import com.badlogic.gdx.scenes.scene2d.ui.CheckBox;
import com.badlogic.gdx.scenes.scene2d.ui.Cell;
import com.badlogic.gdx.scenes.scene2d.ui.ScrollPane;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.utils.Align;
import java.util.Locale;
import java.io.IOException;
import java.nio.file.Paths;

final class GoToDialog extends Dialog {

    private final TextField xField;
    private final TextField yField;
    private final Label error;
    private final Label destinationInfo;
    private final CheckBox manual;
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

        void to(int x, int y, int lift);
    }

    GoToDialog(Skin skin, int x, int y, Teleport teleport, Runnable closed) {
        super("Go to a destination", skin, "dialog");
        this.teleport = teleport;
        this.closed = closed;
        setName("goto-dialog");
        setModal(true);
        setMovable(false);
        getTitleLabel().setAlignment(Align.center);
        getTitleLabel().setFontScale(2f / 3f);
        padTop(40);
        getTitleTable().padBottom(getPadTop() - getBackground().getTopHeight());
        Label.LabelStyle labelStyle = skin.get(Label.LabelStyle.class);
        TextField.TextFieldStyle fieldStyle = skin.get("default-16", TextField.TextFieldStyle.class);
        xField = field("goto-x", x, fieldStyle);
        yField = field("goto-y", y, fieldStyle);
        CheckBox.CheckBoxStyle radioStyle = skin.get("radio", CheckBox.CheckBoxStyle.class);
        ButtonGroup<CheckBox> choices = new ButtonGroup<>();
        choices.setMinCheckCount(1);
        choices.setMaxCheckCount(1);
        manual = radio("Manual coordinates", "goto-manual", radioStyle, choices);
        manual.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                if (manual.isChecked()) {
                    selected = null;
                    destinationInfo.setText("Manual coordinates use ground level (Z=0).");
                    error.setText("");
                }
            }
        });
        destinationInfo = new Label("Manual coordinates use ground level (Z=0).", labelStyle);
        destinationInfo.setName("goto-destination-info");
        destinationInfo.setWrap(true);
        ChangeListener edited = new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                if (!updatingFields) {
                    manual.setChecked(true);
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
        controls.add(manual).colspan(2).growX().row();
        coordinates.defaults().pad(4);
        coordinates.add(new Label("X", labelStyle));
        coordinates.add(xField).width(120).height(36);
        coordinates.add(new Label("Y", labelStyle)).padLeft(20);
        coordinates.add(yField).width(120).height(36);
        controls.add(coordinates).colspan(2).left().row();
        controls.add(new Label("X: 0-" + (Constants.MAP_TILE_WIDTH - 1)
                + "     Y: 0-" + (Constants.MAP_TILE_HEIGHT - 1), labelStyle)).colspan(2).left().row();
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
            map = new GoToMap(Paths.get(Constants.STATICDIR, "SPRITES.VGA"), skin, x, y, this::selectMapPoint);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load the goto map", exception);
        }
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
        getButtonTable().defaults().pad(6).width(130).height(36);
        getButtonTable().add(go);
        getButtonTable().add(cancel);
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
                        return;
                    }
                    selected = destination;
                    updatingFields = true;
                    xField.setText(Integer.toString(destination.x));
                    yField.setText(Integer.toString(destination.y));
                    updatingFields = false;
                    updateMapTarget();
                    error.setText("");
                    destinationInfo.setText(destination.label + ": " + destination.x + ", " + destination.y
                            + ", Z=" + destination.lift + (group == GoToDestination.Group.MOONGATE ? " (beside gate)" : ""));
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
        float left = Math.min(680, Math.max(280, available * .48f));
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

    private void updateMapTarget() {
        try {
            map.target(parseCoordinate(xField.getText(), "X", Constants.MAP_TILE_WIDTH), parseCoordinate(yField.getText(), "Y", Constants.MAP_TILE_HEIGHT));
        } catch (IllegalArgumentException invalid) {
            map.target(-1, -1);
        }
    }

    private void selectMapPoint(int x, int y, boolean activate) {
        selected = null;
        manual.setChecked(true);
        updatingFields = true;
        xField.setText(Integer.toString(x));
        yField.setText(Integer.toString(y));
        updatingFields = false;
        updateMapTarget();
        destinationInfo.setText("Map: " + x + ", " + y + ", Z=0.");
        error.setText("");
        if (getStage() != null) getStage().setKeyboardFocus(map);
        if (activate) submit();
    }

    void submit() {
        if (dismissed) {
            return;
        }
        final int x;
        final int y;
        try {
            x = parseCoordinate(xField.getText(), "X", Constants.MAP_TILE_WIDTH);
        } catch (IllegalArgumentException invalid) {
            invalid(xField, invalid.getMessage());
            return;
        }
        try {
            y = parseCoordinate(yField.getText(), "Y", Constants.MAP_TILE_HEIGHT);
        } catch (IllegalArgumentException invalid) {
            invalid(yField, invalid.getMessage());
            return;
        }
        teleport.to(x, y, selected == null ? 0 : selected.lift);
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
        // Destinations of the original cheat-room teleporters, plus its entrance.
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
}
