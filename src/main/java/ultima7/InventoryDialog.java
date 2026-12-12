package ultima7;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Vector2;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.*;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.scenes.scene2d.utils.DragListener;
import com.badlogic.gdx.scenes.scene2d.utils.Drawable;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Disposable;
import com.badlogic.gdx.utils.Scaling;
import com.badlogic.gdx.utils.TimeUtils;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import ultima7.GameData.Frame;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;

final class InventoryDialog extends Dialog {

    interface WorldActions {

        String dropNear(ObjectEntry item);

        String dropAt(ObjectEntry item, float stageX, float stageY);

        void preview(ObjectEntry item, float stageX, float stageY);

        void cancelPreview();

        void viewMap(ObjectEntry item);

        default void read(ObjectEntry item) {
        }

    }
    private final Runnable closed;
    private final Skin skin;
    private final Inventory inventory;
    private final ItemNames names;
    private final WorldActions world;
    private final Table list = new Table(), details = new Table(), containerItems = new Table();
    private final Table leftColumn = new Table();
    private final ObjectEntry openContainer;
    private final ScrollPane containerScroll;
    private Label carryingTarget, containerTarget;
    private final ScrollPane scroll;
    private final ScrollPane inspection;
    private final Table body, center;
    private final Label status;
    private final Label armor;
    private final TextButton drop;
    private final Drawable selectionTint;
    private final Map<ObjectEntry, Table> rows = new IdentityHashMap<>();
    private final InventoryGump gump;
    private ObjectEntry selected, dragged;
    private boolean dismissed;
    private Object lastClickSource;
    private ObjectEntry lastClickItem;
    private long lastClickTime;

    InventoryDialog(GameData game, Skin skin, Inventory inventory, ItemNames names, WorldActions world, Runnable closed) throws IOException {
        this(game, skin, inventory, names, world, closed, null);
    }

    InventoryDialog(GameData game, Skin skin, Inventory inventory, ItemNames names, WorldActions world, Runnable closed, ObjectEntry openContainer) throws IOException {
        super("Inventory", skin, "dialog");
        this.skin = skin;
        this.inventory = inventory;
        this.names = names;
        this.world = world;
        this.closed = closed;
        this.openContainer = openContainer;
        setName("inventory-dialog");
        setModal(true);
        setMovable(false);
        pad(18);
        padTop(40);
        getTitleLabel().setAlignment(Align.center);
        getTitleLabel().setFontScale(2f / 3f);
        // Center the title in the skin's header, above the content's extra padding.
        getTitleTable().padBottom(getPadTop() - getBackground().getTopHeight());
        status = new Label("", skin, "error");
        status.setWrap(true);
        details.setName("inventory-inspection");
        selectionTint = skin.newDrawable("default-round", new Color(0x56728fff));
        selectionTint.setLeftWidth(0);
        selectionTint.setRightWidth(0);
        selectionTint.setTopHeight(0);
        selectionTint.setBottomHeight(0);
        selectionTint.setMinWidth(0);
        selectionTint.setMinHeight(0);
        list.top();
        scroll = new ScrollPane(list, skin);
        scroll.setName("inventory-items");
        scroll.setFadeScrollBars(false);
        scroll.setScrollingDisabled(true, false);
        scroll.setFlickScroll(false);
        scroll.setCancelTouchFocus(false);
        leftColumn.top();
        containerItems.top();
        containerScroll = new ScrollPane(containerItems, skin);
        containerScroll.setName("inventory-container-items");
        containerScroll.setFadeScrollBars(false);
        containerScroll.setScrollingDisabled(true, false);
        containerScroll.setFlickScroll(false);
        containerScroll.setCancelTouchFocus(false);
        if (openContainer != null) {
            containerTarget = new Label(names.name(openContainer), skin, "section");
            containerTarget.setStyle(new Label.LabelStyle(containerTarget.getStyle()));
            containerTarget.setName("inventory-container-target");
            leftColumn.add(containerTarget).growX().left().padBottom(6);
            leftColumn.row();
            leftColumn.add(containerScroll).growX().height(180).padBottom(12);
            leftColumn.row();
        }
        leftColumn.add(scroll).grow();
        gump = new InventoryGump(game.dayPalette(), inventory, skin, game.staticDir.resolve("GUMPS.VGA"), this::clickSlot);
        center = new Table();
        center.top();
        center.add(gump).grow().minHeight(120).prefHeight(gump.getPrefHeight());
        center.row();
        armor = new Label("", skin, "section");
        armor.setName("inventory-armor");
        center.add(armor).growX().left().padTop(8);
        center.row();
        inspection = new ScrollPane(details, skin);
        inspection.setFadeScrollBars(false);
        inspection.setScrollingDisabled(true, false);
        center.add(inspection).growX().minHeight(80).prefHeight(140).padTop(10);
        center.row();
        drop = button("Drop", "inventory-drop", () -> {
            if (selected == null) {
                return;
            }
            String error = world.dropNear(selected);
            status.setText(error == null ? "" : error);
            refresh();
        });
        center.add(drop).growX().height(36).padTop(10);
        body = new Table();
        body.defaults().top();
        body.add(leftColumn).grow().minWidth(160).prefWidth(288);
        body.add(center).width(gump.getPrefWidth()).padLeft(16).padRight(16);
        getContentTable().add(body).grow();
        getContentTable().row();
        getContentTable().add(status).growX().padTop(8);
        getButtonTable().add(button("Close", "inventory-close", this::dismiss)).width(120).height(36).padTop(10);
        refresh();
    }

    private TextButton button(String text, String name, Runnable action) {
        TextButton button = new TextButton(text, skin);
        button.setName(name);
        button.getLabel().setWrap(true);
        button.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                action.run();
            }
        });
        return button;
    }

    private void refresh() {
        float position = scroll.getScrollY();
        list.clearChildren();
        containerItems.clearChildren();
        rows.clear();
        if (!inventory.accessible(selected, openContainer)) {
            selected = inventory.avatar.contents.isEmpty() ? null : inventory.avatar.contents.get(0);
        }
        if (openContainer != null) {
            for (ObjectEntry child : openContainer.contents) {
                row(child, 0, true, containerItems);
            }
            if (openContainer.contents.isEmpty()) {
                containerItems.add(new Label("Empty", skin)).pad(12);
            }
        }
        boolean anyReady = inventory.avatar.contents.stream().anyMatch(inventory::readied);
        if (anyReady) {
            section("Readied");
            for (ObjectEntry item : inventory.avatar.contents) {
                if (inventory.readied(item)) {
                    row(item, 0, false);
                }
            }
        }
        carryingTarget = new Label("Carried", skin, "section");
        carryingTarget.setStyle(new Label.LabelStyle(carryingTarget.getStyle()));
        carryingTarget.setName("inventory-carried-target");
        list.add(carryingTarget).growX().left().padTop(8).padBottom(8);
        list.row();
        for (ObjectEntry item : inventory.avatar.contents) {
            if (!inventory.readied(item)) {
                row(item, 0, true);
            } else if (!item.contents.isEmpty() && !inventory.locked(item)) {
                for (ObjectEntry child : item.contents) {
                    row(child, 1, true);
                }
            }
        }
        if (inventory.avatar.contents.isEmpty()) {
            list.add(new Label("Empty", skin)).pad(16);
            list.row();
        }
        armor.setText("Armor: " + inventory.armorProtection());
        gump.refresh();
        updateSelectionTint();
        showDetails();
        invalidateHierarchy();
        scroll.layout();
        scroll.setScrollY(position);
        scroll.updateVisualScroll();
    }

    private void section(String text) {
        list.add(new Label(text, skin, "section")).growX().left().padTop(8).padBottom(8);
        list.row();
    }

    private Image icon(ObjectEntry item) {
        Image icon = new Image();
        ShapeRecord shape = inventory.record(item);
        Frame frame = shape == null || shape.frames == null ? null : shape.frame(item.frameIndex);
        if (frame != null && frame.texture != null) {
            icon.setDrawable(new TextureRegionDrawable(frame.texture));
        }
        icon.setScaling(Scaling.fit);
        return icon;
    }

    private void row(ObjectEntry item, int depth, boolean contents) {
        row(item, depth, contents, list);
    }

    private void row(ObjectEntry item, int depth, boolean contents, Table destination) {
        Table row = new Table();
        row.setName("inventory-item-" + item.shapeIndex + "-" + item.frameIndex);
        row.setTouchable(Touchable.enabled);
        row.padLeft(Math.min(depth, 6) * 12).padRight(8);
        row.add(icon(item)).size(40, 40).padRight(8);
        Label name = new Label(names.name(item), skin);
        name.setWrap(true);
        name.setTouchable(Touchable.disabled);
        row.add(name).growX().minHeight(40);
        rows.put(item, row);
        row.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                if (dragged == null) {
                    selectItem(item, row);
                }
            }
        });
        DragListener drag = new DragListener() {
            @Override
            public void dragStart(InputEvent event, float x, float y, int pointer) {
                lastClickSource = null;
                selected = item;
                dragged = item;
                updateSelectionTint();
                showDetails();
                world.preview(item, event.getStageX(), event.getStageY());
            }

            @Override
            public void drag(InputEvent event, float x, float y, int pointer) {
                if (dismissed || dragged == null) {
                    return;
                }
                setVisible(inside(event.getStageX(), event.getStageY()));
                world.preview(item, event.getStageX(), event.getStageY());
                autoScroll(event.getStageX(), event.getStageY());
                highlightTarget(dropTarget(event.getStageX(), event.getStageY()));
            }

            @Override
            public void dragStop(InputEvent event, float x, float y, int pointer) {
                if (dragged == null || dismissed) {
                    return;
                }
                if (event.isTouchFocusCancel()) {
                    cancelDrag();
                    return;
                }
                world.cancelPreview();
                setVisible(true);
                Equipment.Slot slot = gump.slotAt(event.getStageX(), event.getStageY());
                ObjectEntry target = dropTarget(event.getStageX(), event.getStageY());
                String error = target != null ? inventory.store(item, target)
                        : slot != null ? inventory.ready(item, slot)
                                : !inside(event.getStageX(), event.getStageY()) ? world.dropAt(item, event.getStageX(), event.getStageY()) : null;
                dragged = null;
                status.setText(error == null ? "" : error);
                refresh();
            }
        };
        drag.setTapSquareSize(4);
        row.addListener(drag);
        destination.add(row).growX().padBottom(5);
        destination.row();
        if (contents && !inventory.locked(item)) {
            for (ObjectEntry child : item.contents) {
                row(child, depth + 1, true, destination);
            }
        }
    }

    private ObjectEntry dropTarget(float x, float y) {
        Actor hit = getStage().hit(x, y, true);
        if (hit == null) {
            return null;
        }
        for (Map.Entry<ObjectEntry, Table> entry : rows.entrySet()) {
            if (hit.isDescendantOf(entry.getValue())) {
                ObjectEntry item = entry.getKey();
                return inventory.container(item) ? item : item.owner;
            }
        }
        if (hit.isDescendantOf(containerScroll) || containerTarget != null && hit.isDescendantOf(containerTarget)) {
            return openContainer;
        }
        if (hit.isDescendantOf(scroll)) {
            return inventory.avatar;
        }
        Equipment.Slot slot = gump.slotAt(x, y);
        if (slot != null) {
            if (dragged != null && Equipment.slots(dragged, inventory.record(dragged)).contains(slot)) {
                return null;
            }
            for (ObjectEntry item : inventory.avatar.contents) {
                if (item.inventorySlot == slot.id && inventory.container(item)) {
                    return item;
                }
            }
        } else if (hit.isDescendantOf(gump)) {
            return inventory.avatar;
        }
        return null;
    }

    private void autoScroll(float x, float y) {
        for (ScrollPane pane : new ScrollPane[]{scroll, containerScroll}) {
            com.badlogic.gdx.math.Vector2 p = pane.stageToLocalCoordinates(new com.badlogic.gdx.math.Vector2(x, y));
            if (p.x < 0 || p.x > pane.getWidth() || p.y < 0 || p.y > pane.getHeight()) {
                continue;
            }
            if (p.y < 24) {
                pane.setScrollY(pane.getScrollY() + 12);
            } else if (p.y > pane.getHeight() - 24) {
                pane.setScrollY(pane.getScrollY() - 12);
            }
            pane.updateVisualScroll();
        }
    }

    private boolean inside(float x, float y) {
        return x >= getX() && x < getRight() && y >= getY() && y < getTop();
    }

    private void updateSelectionTint() {
        for (Map.Entry<ObjectEntry, Table> entry : rows.entrySet()) {
            entry.getValue().setBackground(entry.getKey() == selected ? selectionTint : null);
        }
        if (carryingTarget != null) {
            carryingTarget.getStyle().background = null;
        }
        if (containerTarget != null) {
            containerTarget.getStyle().background = null;
        }
    }

    private void highlightTarget(ObjectEntry target) {
        updateSelectionTint();
        Table row = rows.get(target);
        if (row != null) {
            row.setBackground(selectionTint);
        }
        if (target == inventory.avatar) {
            carryingTarget.getStyle().background = selectionTint;
        }
        if (target != null && target == openContainer) {
            containerTarget.getStyle().background = selectionTint;
        }
    }

    private void selectItem(ObjectEntry item, Object source) {
        long now = TimeUtils.nanoTime();
        boolean doubleClick = lastClickItem == item && lastClickSource == source && now - lastClickTime <= 350_000_000L;
        selected = item;
        status.setText("");
        lastClickItem = item;
        lastClickSource = source;
        lastClickTime = now;
        if (doubleClick) {
            lastClickSource = null;
            if (item.shapeIndex == 178) {
                updateSelectionTint();
                showDetails();
                world.viewMap(item);
                return;
            }
            if (ReadingView.readable(item)) {
                updateSelectionTint();
                showDetails();
                world.read(item);
                return;
            }
            if (inventory.locked(item)) {
                updateSelectionTint();
                showDetails();
                status.setText("That container is locked or sealed.");
                return;
            }
            List<Equipment.Slot> slots = Equipment.slots(item, inventory.record(item));
            String error = inventory.readied(item) ? inventory.unready(item) : slots.isEmpty() ? "This item cannot be readied." : inventory.ready(item, slots.get(0));
            status.setText(error == null ? "" : error);
            refresh();
        } else {
            updateSelectionTint();
            showDetails();
        }
    }

    private void showDetails() {
        details.clearChildren();
        details.top();
        details.defaults().growX().left();
        drop.setDisabled(!inventory.carried(selected));
        if (selected == null) {
            return;
        }
        ObjectEntry item = selected;
        ShapeRecord shape = inventory.record(item);
        Label title = new Label(names.name(item), skin, "default-24");
        title.setWrap(true);
        details.add(title).padBottom(12);
        details.row();
        detail("Quantity: " + inventory.quantity(item));
        detail(String.format(Locale.ROOT, "Weight: %.1f stones", inventory.weight(item) / 10f));
        if (shape != null && shape.armor >= 0) {
            detail("Protection: " + shape.armor);
        }
        if (shape != null && shape.damage >= 0) {
            detail("Damage: " + shape.damage);
        }
        if (!item.contents.isEmpty()) {
            detail("Contents: " + item.contents.size());
        }
        if (inventory.readied(item)) {
            detail("Readied: " + Equipment.Slot.of(item.inventorySlot));
        } else if (item.owner != inventory.avatar) {
            detail("In: " + names.name(item.owner));
        }
    }

    private void detail(String text) {
        Label label = new Label(text, skin);
        label.setWrap(true);
        details.add(label).padBottom(5);
        details.row();
    }

    private void clickSlot(Equipment.Slot slot) {
        for (ObjectEntry item : inventory.avatar.contents) {
            if (item.inventorySlot == slot.id) {
                selectItem(item, slot);
                return;
            }
        }
        lastClickSource = null;
        if (selected != null) {
            String error = inventory.ready(selected, slot);
            status.setText(error == null ? "" : error);
            refresh();
        }
    }

    boolean isItemDragging() {
        return dragged != null;
    }

    void cancelDrag() {
        dragged = null;
        updateSelectionTint();
        world.cancelPreview();
        if (!dismissed) {
            setVisible(true);
        }
    }

    void open(Stage stage) {
        show(stage, null);
        centerOn(stage);
        stage.setScrollFocus(scroll);
    }

    void centerOn(Stage stage) {
        setSize(Math.max(1, Math.min(660, stage.getWidth() - 32)), Math.max(1, Math.min(790, stage.getHeight() - 32)));
        float available = Math.max(1, getWidth() - 36), gumpWidth = Math.min(gump.getPrefWidth(), available * .5f);
        body.getCell(leftColumn).minWidth(Math.min(200, available * .4f));
        body.getCell(center).width(gumpWidth).padLeft(12).padRight(0).growY();
        center.getCell(gump).prefHeight(gump.getPrefHeight() * gumpWidth / gump.getPrefWidth());
        setPosition((stage.getWidth() - getWidth()) / 2, (stage.getHeight() - getHeight()) / 2);
    }

    void dismiss() {
        if (dismissed) {
            return;
        }
        dismissed = true;
        cancelDrag();
        hide(null);
        gump.dispose();
        closed.run();
    }

    private static final class InventoryGump extends WidgetGroup implements Disposable {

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

        InventoryGump(GameData.Palette palette, Inventory inventory, Skin skin, Path file, Consumer<Equipment.Slot> clicked) throws IOException {
            this.inventory = inventory;
            List<byte[]> entries = GameDataLoader.readFlex(ByteBuffer.wrap(Files.readAllBytes(file)).order(ByteOrder.LITTLE_ENDIAN));
            int shape = inventory.avatar.shapeIndex == 989 ? 58 : 57;
            byte[] bytes = entries.get(shape);
            ShapeRecord gump = new ShapeRecord(shape, 0, bytes.length, bytes);
            gump.decodeFrames();
            frame = gump.frames[0];
            try {
                for (int y = 0; y < frame.height; y++) {
                    for (int x = 0; x < frame.width; x++) {
                        frame.bi.drawPixel(x, y, palette.rgb(frame.pixels.get(y * frame.width + x) & 255));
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
                        ShapeRecord info = inventory.record(item);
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
}
