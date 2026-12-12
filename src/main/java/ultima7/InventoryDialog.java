package ultima7;

import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.*;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.scenes.scene2d.utils.Drawable;
import com.badlogic.gdx.scenes.scene2d.utils.DragListener;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Scaling;
import com.badlogic.gdx.utils.TimeUtils;
import com.badlogic.gdx.graphics.Color;
import java.io.IOException;
import java.nio.file.Paths;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.IdentityHashMap;
import ultima7.Constants.Frame;
import ultima7.Constants.ObjectEntry;
import ultima7.Constants.Record;

final class InventoryDialog extends Dialog {

    interface WorldActions {

        String dropNear(ObjectEntry item);

        String dropAt(ObjectEntry item, float stageX, float stageY);

        void preview(ObjectEntry item, float stageX, float stageY);

        void cancelPreview();

        void viewMap(ObjectEntry item);
    }
    private final Runnable closed;
    private final Skin skin;
    private final Inventory inventory;
    private final ItemNames names;
    private final WorldActions world;
    private final Table list = new Table(), details = new Table();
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

    InventoryDialog(Skin skin, Inventory inventory, ItemNames names, WorldActions world, Runnable closed) throws IOException {
        super("Inventory", skin, "dialog");
        this.skin = skin;
        this.inventory = inventory;
        this.names = names;
        this.world = world;
        this.closed = closed;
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
        gump = new InventoryGump(inventory, skin, Paths.get(Constants.STATICDIR, "GUMPS.VGA"), this::clickSlot);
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
        body.add(scroll).grow().minWidth(160).prefWidth(288);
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
        rows.clear();
        if (!inventory.carried(selected)) {
            selected = inventory.avatar.contents.isEmpty() ? null : inventory.avatar.contents.get(0);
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
        section("Carried");
        for (ObjectEntry item : inventory.avatar.contents) {
            if (!inventory.readied(item)) {
                row(item, 0, true);
            } else if (!item.contents.isEmpty()) {
                list.add(new Label(names.name(item), skin, "section")).growX().left().padTop(8).padBottom(6);
                list.row();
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
        Record shape = inventory.record(item);
        Frame frame = shape == null || shape.frames == null ? null : shape.frame(item.frameIndex);
        if (frame != null && frame.texture != null) {
            icon.setDrawable(new TextureRegionDrawable(frame.texture));
        }
        icon.setScaling(Scaling.fit);
        return icon;
    }

    private void row(ObjectEntry item, int depth, boolean contents) {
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
                String error = slot != null ? inventory.ready(item, slot) : !inside(event.getStageX(), event.getStageY()) ? world.dropAt(item, event.getStageX(), event.getStageY()) : null;
                dragged = null;
                status.setText(error == null ? "" : error);
                refresh();
            }
        };
        drag.setTapSquareSize(4);
        row.addListener(drag);
        list.add(row).growX().padBottom(5);
        list.row();
        if (contents) {
            for (ObjectEntry child : item.contents) {
                row(child, depth + 1, true);
            }
        }
    }

    private boolean inside(float x, float y) {
        return x >= getX() && x < getRight() && y >= getY() && y < getTop();
    }

    private void updateSelectionTint() {
        for (Map.Entry<ObjectEntry, Table> entry : rows.entrySet()) {
            entry.getValue().setBackground(entry.getKey() == selected ? selectionTint : null);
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
        drop.setDisabled(selected == null);
        if (selected == null) {
            return;
        }
        ObjectEntry item = selected;
        Record shape = inventory.record(item);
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
        body.getCell(scroll).minWidth(Math.min(200, available * .4f));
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
}
