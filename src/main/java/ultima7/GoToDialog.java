package ultima7;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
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
import com.badlogic.gdx.scenes.scene2d.ui.Window.WindowStyle;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.utils.Align;
import java.util.Locale;

final class GoToDialog extends Dialog {

    private final BitmapFont sharedFont;
    private final Color savedFontColor = new Color();
    private final TextField xField;
    private final TextField yField;
    private final Label error;
    private final Label destinationInfo;
    private final CheckBox manual;
    private final Texture radioTexture;
    private final Cell<ScrollPane> moonList;
    private final Cell<ScrollPane> cheatList;
    private final Cell<Label> infoCell;
    private final Cell<Label> errorCell;
    private final Teleport teleport;
    private final Runnable closed;
    private GoToDestination selected;
    private boolean updatingFields;
    private boolean dismissed;

    @FunctionalInterface
    interface Teleport {

        void to(int x, int y, int lift);
    }

    GoToDialog(Skin skin, BitmapFont font, int x, int y, Teleport teleport, Runnable closed) {
        super("Go to a destination", style(skin, font));
        sharedFont = font;
        this.teleport = teleport;
        this.closed = closed;
        setName("goto-dialog");
        setModal(true);
        setMovable(false);
        getTitleLabel().setAlignment(Align.center);
        Label.LabelStyle labelStyle = new Label.LabelStyle(font, Color.WHITE);
        TextField.TextFieldStyle fieldStyle = new TextField.TextFieldStyle(skin.get("default-16", TextField.TextFieldStyle.class));
        fieldStyle.font = font;
        fieldStyle.background = skin.getDrawable("textfield");
        xField = field("goto-x", x, fieldStyle);
        yField = field("goto-y", y, fieldStyle);
        radioTexture = radioTexture();
        CheckBox.CheckBoxStyle radioStyle = new CheckBox.CheckBoxStyle(
                new TextureRegionDrawable(new TextureRegion(radioTexture, 0, 0, 20, 20)),
                new TextureRegionDrawable(new TextureRegion(radioTexture, 20, 0, 20, 20)), font, Color.WHITE);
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
                }
            }
        };
        xField.addListener(edited);
        yField.addListener(edited);
        error = new Label("", new Label.LabelStyle(font, new Color(1, 0.4f, 0.3f, 1)));
        error.setName("goto-error");
        error.setWrap(true);
        getContentTable().pad(18);
        getContentTable().defaults().pad(6);
        getContentTable().add(manual).colspan(2).left().row();
        Table coordinates = new Table();
        coordinates.defaults().pad(4);
        coordinates.add(new Label("X", labelStyle));
        coordinates.add(xField).width(150).height(36);
        coordinates.add(new Label("Y", labelStyle)).padLeft(20);
        coordinates.add(yField).width(150).height(36);
        getContentTable().add(coordinates).colspan(2).left().row();
        getContentTable().add(new Label("X: 0-" + (Constants.MAP_TILE_WIDTH - 1)
                + "     Y: 0-" + (Constants.MAP_TILE_HEIGHT - 1), labelStyle)).colspan(2).left().row();
        getContentTable().add(new Label("Moongates", labelStyle)).left();
        getContentTable().add(new Label("Cheat destinations", labelStyle)).left().row();
        moonList = getContentTable().add(destinationList(skin, radioStyle, choices, GoToDestination.Group.MOONGATE))
                .width(310).height(360).top();
        cheatList = getContentTable().add(destinationList(skin, radioStyle, choices, GoToDestination.Group.CHEAT))
                .width(310).height(360).top();
        getContentTable().row();
        infoCell = getContentTable().add(destinationInfo).colspan(2).width(620).height(30).left();
        getContentTable().row();
        errorCell = getContentTable().add(error).colspan(2).width(620).height(30);
        getContentTable().row();
        TextButton.TextButtonStyle buttonStyle = new TextButton.TextButtonStyle(skin.get(TextButton.TextButtonStyle.class));
        buttonStyle.font = font;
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
        pack();
    }

    @Override
    public void draw(Batch batch, float parentAlpha) {
        // Scene2D text fields change the shared font color while drawing.
        savedFontColor.set(sharedFont.getColor());
        try {
            super.draw(batch, parentAlpha);
        } finally {
            sharedFont.setColor(savedFontColor);
        }
    }

    private static Texture radioTexture() {
        Pixmap pixels = new Pixmap(40, 20, Pixmap.Format.RGBA8888);
        for (int center : new int[]{10, 30}) {
            pixels.setColor(0xbbbfc9ff);
            pixels.fillCircle(center, 10, 8);
            pixels.setColor(0x252932ff);
            pixels.fillCircle(center, 10, 6);
        }
        pixels.setColor(0x79caffff);
        pixels.fillCircle(30, 10, 4);
        Texture texture = new Texture(pixels);
        pixels.dispose();
        return texture;
    }

    private static CheckBox radio(String label, String name, CheckBox.CheckBoxStyle style, ButtonGroup<CheckBox> choices) {
        CheckBox button = new CheckBox(label, style);
        button.setName(name);
        button.getImageCell().padRight(8);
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
                    error.setText("");
                    destinationInfo.setText(destination.label + ": " + destination.x + ", " + destination.y
                            + ", Z=" + destination.lift + (group == GoToDestination.Group.MOONGATE ? " (beside gate)" : ""));
                    if (getStage() != null) {
                        getStage().setKeyboardFocus(button);
                    }
                }
            });
            list.add(button).growX().height(30).padRight(18).row();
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

    private static WindowStyle style(Skin skin, BitmapFont font) {
        WindowStyle style = new WindowStyle(skin.get("dialog", WindowStyle.class));
        style.titleFont = font;
        return style;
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
        float height = Math.max(80, Math.min(360, stage.getHeight() - 460));
        float width = Math.max(180, Math.min(310, (stage.getWidth() - 84) / 2));
        moonList.height(height).width(width);
        cheatList.height(height).width(width);
        infoCell.width(width * 2 + 12);
        errorCell.width(width * 2 + 12);
        getContentTable().invalidateHierarchy();
        pack();
        setPosition((stage.getWidth() - getWidth()) / 2, (stage.getHeight() - getHeight()) / 2);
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
        radioTexture.dispose();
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
