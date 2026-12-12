package ultima7;

import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.ui.Button;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.WidgetGroup;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.Scaling;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import ultima7.Constants.Frame;
import ultima7.Constants.ObjectEntry;
import ultima7.Constants.Record;

final class InventoryGump extends WidgetGroup implements Disposable {

    private static final int[][] POSITIONS = {{114, 10}, {115, 24}, {115, 37}, {115, 55}, {115, 71}, {114, 85},
    {76, 98}, {35, 70}, {37, 56}, {37, 37}, {37, 24}, {37, 11}};
    private final Inventory inventory;
    private final Texture texture;
    private final Frame frame;
    private final Image background;
    private final Button[] slots = new Button[12];
    private final Label weight;
    private static final int CROP_X = 26;
    private static final int CROP_RIGHT = 3;

    InventoryGump(Inventory inventory, Skin skin, Path file, Consumer<Equipment.Slot> clicked) throws IOException {
        this.inventory = inventory;
        List<byte[]> entries = Constants.readFlex(ByteBuffer.wrap(Files.readAllBytes(file)).order(ByteOrder.LITTLE_ENDIAN));
        int shape = inventory.avatar.shapeIndex == 989 ? 58 : 57;
        byte[] bytes = entries.get(shape);
        Record gump = new Record(shape, 0, bytes.length, bytes);
        gump.decodeFrames();
        frame = gump.frames[0];
        try {
            for (int y = 0; y < frame.height; y++) {
                for (int x = 0; x < frame.width; x++) {
                    frame.bi.drawPixel(x, y, Constants.palettes.get(Constants.PALETTE_DAY).rgb(frame.pixels.get(y * frame.width + x) & 255));
                }
            }
            texture = new Texture(frame.bi);
        } finally {
            for (Frame image : gump.frames) {
                image.bi.dispose();
            }
        }
        background = new Image(new TextureRegion(texture, CROP_X, 0, frame.width - CROP_X - CROP_RIGHT, frame.height));
        background.setTouchable(com.badlogic.gdx.scenes.scene2d.Touchable.disabled);
        addActor(background);
        Label.LabelStyle weightStyle = new Label.LabelStyle(skin.getFont("font24"), com.badlogic.gdx.graphics.Color.BLACK);
        weight = new Label("", weightStyle);
        weight.setAlignment(Align.center);
        weight.setTouchable(com.badlogic.gdx.scenes.scene2d.Touchable.disabled);
        addActor(weight);
        for (int n = 0; n < slots.length; n++) {
            final Equipment.Slot slot = Equipment.Slot.of(n);
            Button.ButtonStyle style = new Button.ButtonStyle();
            style.up = skin.getDrawable("clear");
            style.over = skin.getDrawable("dim");
            Button button = new Button(style);
            button.setName("inventory-slot-" + n);
            button.addListener(new ClickListener() {
                @Override
                public void clicked(InputEvent event, float x, float y) {
                    clicked.accept(slot);
                }
            });
            slots[n] = button;
            addActor(button);
        }
        setName("inventory-gump");
        refresh();
    }

    void refresh() {
        weight.setText(String.format(java.util.Locale.ROOT, "%.1f/%.0f", inventory.weight(inventory.avatar) / 10f, inventory.capacity(inventory.avatar) / 10f));
        for (int n = 0; n < slots.length; n++) {
            slots[n].clearChildren();
            for (ObjectEntry item : inventory.avatar.contents) {
                if (item.inventorySlot == n) {
                    Record info = inventory.record(item);
                    Frame sprite = info == null || info.frames == null ? null : info.frame(item.frameIndex);
                    if (sprite != null && sprite.texture != null) {
                        Image icon = new Image(sprite.texture);
                        icon.setScaling(Scaling.fit);
                        slots[n].add(icon).grow();
                    }
                    break;
                }
            }
        }
        invalidate();
    }

    @Override
    public float getPrefWidth() {
        return (frame.width - CROP_X - CROP_RIGHT) * 3f;
    }

    @Override
    public float getPrefHeight() {
        return frame.height * 3f;
    }

    @Override
    public void layout() {
        float width = frame.width - CROP_X - CROP_RIGHT;
        float scale = Math.min(getWidth() / width, getHeight() / frame.height);
        float left = (getWidth() - width * scale) / 2, bottom = (getHeight() - frame.height * scale) / 2;
        background.setBounds(left, bottom, width * scale, frame.height * scale);
        weight.setBounds(left, bottom + (frame.height - 129) * scale, width * scale, 12 * scale);
        for (int n = 0; n < slots.length; n++) {
            float x = left + (POSITIONS[n][0] + frame.xleft - CROP_X) * scale;
            float y = bottom + (frame.height - POSITIONS[n][1] - frame.yabove) * scale;
            slots[n].setBounds(x - 10 * scale, y - 10 * scale, 20 * scale, 20 * scale);
        }
    }

    Equipment.Slot slotAt(float stageX, float stageY) {
        Vector2 point = stageToLocalCoordinates(new Vector2(stageX, stageY));
        for (int n = 0; n < slots.length; n++) {
            Actor slot = slots[n];
            if (point.x >= slot.getX() && point.x < slot.getRight() && point.y >= slot.getY() && point.y < slot.getTop()) {
                return Equipment.Slot.of(n);
            }
        }
        return null;
    }

    @Override
    public void dispose() {
        texture.dispose();
    }
}
