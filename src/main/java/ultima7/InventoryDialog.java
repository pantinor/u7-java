package ultima7;

import com.badlogic.gdx.Input.Keys;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.HashMap;
import java.util.Set;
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

        boolean unlock(ObjectEntry item);

        String useTorch(Inventory source, ObjectEntry item);

        void chooseEater(ObjectEntry item);

        void readSpellbook(ObjectEntry book);

        String dropNear(Inventory source, ObjectEntry item);

        String dropAt(Inventory source, ObjectEntry item, float stageX, float stageY);

        void preview(ObjectEntry item, float stageX, float stageY);

        void cancelPreview();

        void viewMap(ObjectEntry item);

        default void read(ObjectEntry item) {
        }

    }
    private final Runnable closed;
    private final Skin skin;
    private Inventory inventory;
    private final List<ObjectEntry> party;
    private final Table roster = new Table();
    private final Label partyTotal;
    private final Label memberTitle;
    private final Map<ObjectEntry, Table> memberRows = new IdentityHashMap<>();
    private final Map<ObjectEntry, Label> goldLabels = new IdentityHashMap<>();
    private boolean placingOnMap;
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
    private final Set<ObjectEntry> collapsed = Collections.newSetFromMap(new IdentityHashMap<>());
    private final InventoryGump gump;
    private ObjectEntry selected, dragged;
    private boolean dismissed;
    private Object lastClickSource;
    private ObjectEntry lastClickItem;
    private long lastClickTime;

    InventoryDialog(GameData game, Skin skin, List<ObjectEntry> party, ItemNames names, WorldActions world,
            Runnable closed, ObjectEntry openContainer) throws IOException {
        super("", skin, "dialog");
        this.skin = skin;
        this.party = party;
        this.inventory = new Inventory(game.records, party.get(0));
        this.names = names;
        this.world = world;
        this.closed = closed;
        this.openContainer = openContainer;
        setName("inventory-dialog");
        setModal(true);
        setMovable(false);
        getTitleTable().setVisible(false);
        setBackground(skin.newDrawable("white", new Color(0x414141ff)));
        pad(16);
        status = new Label("", skin);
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
        partyTotal = new Label("", skin, "section");
        partyTotal.setColor(new Color(0xffd679ff));
        memberTitle = new Label("", skin, "default-24");
        memberTitle.setName("inventory-member-title");
        memberTitle.setEllipsis(true);
        leftColumn.top();
        leftColumn.add(memberTitle).growX().padBottom(12).row();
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
            Table upper = new Table();
            upper.add(containerTarget).growX().left().padBottom(6).row();
            upper.add(containerScroll).growX().height(180);
            leftColumn.add(borderedPanel(upper)).growX().padBottom(10).row();
            Table lower = new Table();
            lower.add(scroll).grow();
            leftColumn.add(borderedPanel(lower)).grow();
        } else {
            leftColumn.add(scroll).grow();
        }
        gump = new InventoryGump(game.dayPalette(), party, skin, game.staticDir.resolve("GUMPS.VGA"), this::clickSlot);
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
        drop = button("Drop (D)", "inventory-drop", this::dropSelected);
        Label hint = new Label("Drag over Drop to place on the map", skin);
        hint.setWrap(true);
        hint.setAlignment(Align.center);
        body = new Table();
        body.defaults().top();
        buildRoster();
        body.add(roster).growY().padRight(20);
        body.add(leftColumn).grow().minWidth(160).prefWidth(288);
        body.add(center).width(gump.getPrefWidth()).padLeft(16).padRight(16);
        getContentTable().add(body).grow();
        getContentTable().row();
        getContentTable().add(status).growX().padTop(8);
        getContentTable().row();
        getContentTable().add(hint).growX().padTop(6);
        getButtonTable().add(drop).width(120).height(36).padTop(10).padRight(12);
        getButtonTable().add(button("Pool Gold (P)", "inventory-pool-gold", this::poolGold))
                .width(160).height(36).padTop(10).padRight(12);
        getButtonTable().add(button("Combine Items (C)", "inventory-combine-items", this::combineItems))
                .width(208).height(36).padTop(10).padRight(12);
        getButtonTable().add(button("Empty All Containers (E)", "inventory-empty", this::emptyContainers))
                .width(278).height(36).padTop(10).padRight(12);
        getButtonTable().add(button("Close", "inventory-close", this::dismiss)).width(120).height(36).padTop(10);
        refresh();
    }

    private String memberName(ObjectEntry member) {
        return member == party.get(0) ? "Avatar" : names.name(member);
    }

    private void buildRoster() {
        roster.top().pad(12);
        roster.setBackground(skin.newDrawable("white", new Color(0x303236ff)));
        roster.add(new Label("Party", skin, "default-24")).left().padBottom(12).row();
        Table members = new Table();
        members.top();
        for (ObjectEntry member : party) {
            Table row = new Table();
            row.setName("inventory-member-" + member.npc.id);
            row.setTouchable(Touchable.enabled);
            row.pad(8);
            row.add(icon(member)).size(44).padRight(10);
            Table info = new Table();
            Label name = new Label(memberName(member), skin, "section");
            name.setEllipsis(true);
            Label gold = new Label("", skin);
            gold.setColor(new Color(0xffd679ff));
            info.add(name).growX().row();
            info.add(gold).growX().padTop(4);
            row.add(info).growX();
            memberRows.put(member, row);
            goldLabels.put(member, gold);
            row.addListener(new ClickListener() {
                @Override
                public void clicked(InputEvent event, float x, float y) {
                    if (dragged == null && member != inventory.holder) {
                        selectMember(member);
                        status.setText("");
                    }
                }
            });
            members.add(row).growX().padBottom(4).row();
        }
        ScrollPane pane = new ScrollPane(members, skin);
        pane.setScrollingDisabled(true, false);
        pane.setFadeScrollBars(false);
        roster.add(pane).grow().row();
        roster.add(partyTotal).left().padTop(12);
    }

    private void selectMember(ObjectEntry member) {
        inventory = new Inventory(inventory.records, member);
        selected = null;
        lastClickSource = null;
        scroll.setScrollY(0);
        inspection.setScrollY(0);
        refresh();
    }

    private Table borderedPanel(Table panel) {
        Table border = new Table();
        border.setBackground(skin.newDrawable("white", new Color(0xbda675ff)));
        panel.setBackground(skin.newDrawable("white", new Color(0x303236ff)));
        panel.pad(6);
        border.add(panel).grow().pad(2);
        return border;
    }

    boolean shortcut(int key) {
        if (dragged != null) {
            return false;
        }
        switch (key) {
            case Keys.P:
                poolGold();
                break;
            case Keys.C:
                combineItems();
                break;
            case Keys.E:
                emptyContainers();
                break;
            case Keys.D:
                dropSelected();
                break;
            default:
                return false;
        }
        return true;
    }

    private void dropSelected() {
        if (dragged != null || !inventory.carried(selected)) {
            return;
        }
        String error = world.dropNear(inventory, selected);
        status.setText(error == null ? "" : error);
        refresh();
    }

    private void emptyContainers() {
        if (dragged != null) {
            return;
        }
        inventory.emptyContainers();
        status.setText("Unlocked containers emptied.");
        refresh();
    }

    private void poolGold() {
        if (dragged != null) {
            return;
        }
        int moved = inventory.poolGold(party);
        status.setText(moved + " gold transferred to " + memberName(inventory.holder) + ".");
        refresh();
    }

    private void combineItems() {
        if (dragged != null) {
            return;
        }
        String error = inventory.combineItems();
        status.setText(error == null ? "Items combined." : error);
        refresh();
    }

    private void updateRoster() {
        int total = 0;
        for (ObjectEntry member : party) {
            int coins = inventory.gold(member);
            total += coins;
            goldLabels.get(member).setText(coins + " gold");
            memberRows.get(member).setBackground(member == inventory.holder ? selectionTint : null);
        }
        partyTotal.setText("Party gold   " + total);
        memberTitle.setText(memberName(inventory.holder));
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

    void foodResult(String message) {
        status.setText(message);
        refresh();
    }

    private void refresh() {
        updateRoster();
        float position = scroll.getScrollY();
        list.clearChildren();
        containerItems.clearChildren();
        rows.clear();
        if (!inventory.accessible(selected, openContainer)) {
            selected = inventory.holder.contents.isEmpty() ? null : inventory.holder.contents.get(0);
        }
        if (openContainer != null) {
            for (ObjectEntry child : openContainer.contents) {
                row(child, 0, containerItems);
            }
            if (openContainer.contents.isEmpty()) {
                containerItems.add(new Label("Empty", skin)).pad(12);
            }
        }
        boolean anyReady = inventory.holder.contents.stream().anyMatch(inventory::readied);
        if (anyReady) {
            section("Readied");
            for (ObjectEntry item : inventory.holder.contents) {
                if (inventory.readied(item)) {
                    row(item, 0, list);
                }
            }
        }
        carryingTarget = new Label("Carried", skin, "section");
        carryingTarget.setStyle(new Label.LabelStyle(carryingTarget.getStyle()));
        carryingTarget.setName("inventory-carried-target");
        list.add(carryingTarget).growX().left().padTop(8).padBottom(8);
        list.row();
        for (ObjectEntry item : inventory.holder.contents) {
            if (!inventory.readied(item)) {
                row(item, 0, list);
            }
        }
        if (inventory.holder.contents.isEmpty()) {
            list.add(new Label("Empty", skin)).pad(16);
            list.row();
        }
        armor.setText("Armor: " + inventory.armorProtection());
        gump.refresh(inventory);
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
        Frame frame = shape == null || shape.frames == null ? null : shape.frame(inventory.iconFrame(item));
        if (frame != null && frame.texture != null) {
            icon.setDrawable(new TextureRegionDrawable(frame.texture));
        }
        icon.setScaling(Scaling.fit);
        return icon;
    }

    private void row(ObjectEntry item, int depth, Table destination) {
        Table row = new Table();
        row.setName("inventory-item-" + item.shapeIndex + "-" + item.frameIndex);
        row.setTouchable(Touchable.enabled);
        row.padLeft(Math.min(depth, 6) * 18).padRight(8);
        if (depth > 0) {
            row.add(new Label("|-", skin)).padRight(4);
        }
        boolean branch = !item.contents.isEmpty() && !inventory.locked(item);
        Label toggle = branch ? new Label(collapsed.contains(item) ? "[+]" : "[-]", skin) : null;
        if (branch) {
            toggle.setTouchable(Touchable.enabled);
            row.add(toggle).width(32).height(40);
        }
        row.add(icon(item)).size(40, 40).padRight(8);
        Label name = new Label(names.name(item), skin);
        name.setWrap(true);
        name.setTouchable(Touchable.disabled);
        row.add(name).growX().minHeight(40);
        rows.put(item, row);
        row.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                if (dragged != null) {
                    return;
                }
                if (branch && event.getTarget() == toggle) {
                    if (!collapsed.remove(item)) {
                        collapsed.add(item);
                    }
                    selected = item;
                    lastClickSource = null;
                    refresh();
                } else {
                    selectItem(item, row, destination == containerItems);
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
                world.preview(item, event.getStageX(), event.getStageY());
                Vector2 point = drop.stageToLocalCoordinates(new Vector2(event.getStageX(), event.getStageY()));
                if (placingOnMap || drop.hit(point.x, point.y, true) != null) {
                    placingOnMap = true;
                    setVisible(false);
                    return;
                }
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
                if (placingOnMap) {
                    placingOnMap = false;
                    dragged = null;
                    String error = world.dropAt(inventory, item, event.getStageX(), event.getStageY());
                    status.setText(error == null ? "" : error);
                    refresh();
                    return;
                }
                Equipment.Slot slot = gump.slotAt(event.getStageX(), event.getStageY());
                ObjectEntry target = dropTarget(event.getStageX(), event.getStageY());
                String error = memberRows.containsKey(target)
                        ? new Inventory(inventory.records, target).store(item, target)
                        : target != null ? inventory.store(item, target)
                                : slot != null ? inventory.ready(item, slot) : null;
                dragged = null;
                status.setText(error == null ? "" : error);
                refresh();
            }
        };
        drag.setTapSquareSize(4);
        row.addListener(drag);
        destination.add(row).growX().padBottom(5);
        destination.row();
        if (branch && !collapsed.contains(item)) {
            for (ObjectEntry child : item.contents) {
                row(child, depth + 1, destination);
            }
        }
    }

    private ObjectEntry dropTarget(float x, float y) {
        Actor hit = getStage().hit(x, y, true);
        if (hit == null) {
            return null;
        }
        for (ObjectEntry member : party) {
            if (hit.isDescendantOf(memberRows.get(member))) {
                return member;
            }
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
            return inventory.holder;
        }
        Equipment.Slot slot = gump.slotAt(x, y);
        if (slot != null) {
            if (dragged != null && Equipment.slots(dragged, inventory.record(dragged)).contains(slot)) {
                return null;
            }
            for (ObjectEntry item : inventory.holder.contents) {
                if (item.inventorySlot == slot.id && inventory.container(item)) {
                    return item;
                }
            }
        } else if (hit.isDescendantOf(gump)) {
            return inventory.holder;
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

    private void updateSelectionTint() {
        for (ObjectEntry member : party) {
            memberRows.get(member).setBackground(member == inventory.holder ? selectionTint : null);
        }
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
        if (memberRows.containsKey(target)) {
            memberRows.get(target).setBackground(selectionTint);
        }
        Table row = rows.get(target);
        if (row != null) {
            row.setBackground(selectionTint);
        }
        if (target == inventory.holder) {
            carryingTarget.getStyle().background = selectionTint;
        }
        if (target != null && target == openContainer) {
            containerTarget.getStyle().background = selectionTint;
        }
    }

    private void selectItem(ObjectEntry item, Object source, boolean fromContainer) {
        long now = TimeUtils.nanoTime();
        boolean doubleClick = lastClickItem == item && lastClickSource == source && now - lastClickTime <= 350_000_000L;
        selected = item;
        status.setText("");
        lastClickItem = item;
        lastClickSource = source;
        lastClickTime = now;
        if (doubleClick) {
            lastClickSource = null;
            if (fromContainer) {
                String error = inventory.store(item, inventory.holder);
                status.setText(error == null ? "" : error);
                refresh();
                return;
            }
            if (item.spellbook != null) {
                world.readSpellbook(item);
                return;
            }
            if (UsecodeWorld.isFood(item)) {
                world.chooseEater(item);
                return;
            }
            if (Inventory.isTorch(item)) {
                status.setText(world.useTorch(inventory, item));
                refresh();
                return;
            }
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
                if (world.unlock(item)) {
                    refresh();
                } else {
                    updateSelectionTint();
                    showDetails();
                    status.setText(item.shapeIndex == 522 ? "Chest is locked." : "That container is sealed.");
                }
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
        if (item.spellbook != null) {
            detail("Double-click to open the spellbook (B).");
        }
        if (UsecodeWorld.isFood(item)) {
            detail("Double-click to choose a party member.");
        }
        if (Inventory.isTorch(item)) {
            if (item.shapeIndex == Inventory.LIT_TORCH) {
                detail("Double-click to extinguish.");
            } else {
                detail(item.quality == 255 ? "Spent" : "Double-click to ready and light.");
            }
        }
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
        } else if (item.owner != inventory.holder) {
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
        for (ObjectEntry item : inventory.holder.contents) {
            if (item.inventorySlot == slot.id) {
                selectItem(item, slot, false);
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
        placingOnMap = false;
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
        setBounds(0, 0, stage.getWidth(), stage.getHeight());
        float available = Math.max(1, getWidth() - getPadLeft() - getPadRight() - 32);
        float rosterWidth = Math.min(288, available * .24f);
        float gumpWidth = Math.min(460, available * .36f);
        body.getCell(roster).width(rosterWidth);
        body.getCell(leftColumn).minWidth(0);
        body.getCell(center).width(gumpWidth).padLeft(12).padRight(0).growY();
        center.getCell(gump).prefHeight(gump.getPrefHeight() * gumpWidth / gump.getPrefWidth());
        invalidateHierarchy();
        validate();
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
        private final Map<Integer, Frame> artwork = new HashMap<>();
        private final Image background = new Image();
        private Frame frame;
        private final Button[] slots = new Button[12];
        private final Label weight;
        private static final int CROP_X = 26;
        private static final int CROP_RIGHT = 3;

        private static int gumpShape(ObjectEntry member) {
            switch (member.shapeIndex) {
                case 721:
                    return 57;
                case 989:
                    return 58;
                case 465:
                    return 59; // Iolo
                case 489:
                    return 60; // Spark
                case 487:
                    return 61; // Shamino
                case 488:
                    return 62; // Dupre
                case 490:
                    return 63; // Jaana
                case 452:
                    return 67;
                case 460:
                    return 68;
                case 229:
                case 299:
                case 382:
                case 446:
                case 448:
                case 454:
                case 456:
                case 459:
                case 461:
                case 463:
                case 469:
                case 532:
                case 753:
                case 881:
                case 929:
                    return 66;
                default:
                    return 65;
            }
        }

        private static Frame loadArtwork(GameData.Palette palette, int shape, byte[] bytes) {
            ShapeRecord gump = new ShapeRecord(shape, 0, bytes.length, bytes);
            try {
                gump.decodeFrames();
                Frame image = gump.frames[0];
                for (int y = 0; y < image.height; y++) {
                    for (int x = 0; x < image.width; x++) {
                        image.bi.drawPixel(x, y, palette.rgb(image.pixels.get(y * image.width + x) & 255));
                    }
                }
                image.texture = new TextureRegion(new Texture(image.bi), CROP_X, 0,
                        image.width - CROP_X - CROP_RIGHT, image.height);
                return image;
            } finally {
                if (gump.frames != null) {
                    for (Frame image : gump.frames) {
                        if (image != null) {
                            image.bi.dispose();
                        }
                    }
                }
            }
        }

        InventoryGump(GameData.Palette palette, List<ObjectEntry> party, Skin skin, Path file,
                Consumer<Equipment.Slot> clicked) throws IOException {
            List<byte[]> entries = GameDataLoader.readFlex(ByteBuffer.wrap(Files.readAllBytes(file)));
            try {
                for (ObjectEntry member : party) {
                    int shape = gumpShape(member);
                    if (shape >= entries.size() || entries.get(shape) == null) {
                        throw new IOException("Missing inventory gump " + shape);
                    }
                    artwork.computeIfAbsent(shape, id -> loadArtwork(palette, id, entries.get(id)));
                }
            } catch (IOException | RuntimeException failure) {
                dispose();
                throw failure;
            }
            background.setName("inventory-artwork");
            showArtwork(party.get(0));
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
        }

        private void showArtwork(ObjectEntry member) {
            Frame next = artwork.get(gumpShape(member));
            if (frame == next) {
                return;
            }
            frame = next;
            background.setDrawable(new TextureRegionDrawable(frame.texture));
            invalidateHierarchy();
        }

        void refresh(Inventory inventory) {
            showArtwork(inventory.holder);
            weight.setText(String.format(java.util.Locale.ROOT, "%.1f/%.0f", inventory.weight(inventory.holder) / 10f, inventory.capacity(inventory.holder) / 10f));
            for (int n = 0; n < slots.length; n++) {
                slots[n].clearChildren();
                for (ObjectEntry item : inventory.holder.contents) {
                    if (item.inventorySlot == n) {
                        ShapeRecord info = inventory.record(item);
                        Frame sprite = info == null || info.frames == null ? null : info.frame(inventory.iconFrame(item));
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
            artwork.values().forEach(Frame::dispose);
            artwork.clear();
        }
    }
}
