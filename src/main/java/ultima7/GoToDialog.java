package ultima7;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.Dialog;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import com.badlogic.gdx.scenes.scene2d.ui.Window.WindowStyle;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.utils.Align;
import java.util.function.BiConsumer;

final class GoToDialog extends Dialog {
    private final TextField xField;
    private final TextField yField;
    private final Label error;
    private final BiConsumer<Integer, Integer> teleport;
    private final Runnable closed;

    GoToDialog(Skin skin, BitmapFont font, int x, int y, BiConsumer<Integer, Integer> teleport, Runnable closed) {
        super("Go to coordinates", style(skin, font));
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
        error = new Label("", new Label.LabelStyle(font, new Color(1, 0.4f, 0.3f, 1)));
        error.setName("goto-error");
        error.setWrap(true);
        getContentTable().pad(18);
        getContentTable().defaults().pad(6);
        getContentTable().add(new Label("X: 0-" + (Constants.MAP_TILE_WIDTH - 1)
                + "     Y: 0-" + (Constants.MAP_TILE_HEIGHT - 1), labelStyle)).colspan(2).row();
        getContentTable().add(new Label("X", labelStyle)).right();
        getContentTable().add(xField).width(220).height(36).row();
        getContentTable().add(new Label("Y", labelStyle)).right();
        getContentTable().add(yField).width(220).height(36).row();
        getContentTable().add(new Label("Teleports to ground level.", labelStyle)).colspan(2).row();
        getContentTable().add(error).colspan(2).width(340).height(44).row();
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

    private static WindowStyle style(Skin skin, BitmapFont font) {
        WindowStyle style = new WindowStyle(skin.get("dialog", WindowStyle.class));
        style.titleFont = font;
        return style;
    }

    private static TextField field(String name, int value, TextField.TextFieldStyle style) {
        TextField field = new TextField(Integer.toString(value), style);
        field.setName(name);
        // Allow minus signs so the minimum check can explain negative input. Also ignores the opening G keyTyped event.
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
        setPosition((stage.getWidth() - getWidth()) / 2, (stage.getHeight() - getHeight()) / 2);
    }

    void submit() {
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
        teleport.accept(x, y);
        dismiss();
    }

    private void invalid(TextField field, String message) {
        error.setText(message);
        getStage().setKeyboardFocus(field);
        field.selectAll();
    }

    void dismiss() {
        hide(null);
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
}
