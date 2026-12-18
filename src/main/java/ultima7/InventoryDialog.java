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
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import ultima7.Equipment.Slot;
import ultima7.GameData.Frame;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;

final class InventoryDialog extends Dialog implements UsecodeWorld.Gumps {

    interface WorldActions {

        String activate(Inventory source, ObjectEntry item, ItemInteraction.Action action);

        boolean targeting();

        boolean hasScript(ObjectEntry item);

        void target(ObjectEntry item);

        String dropNear(Inventory source, ObjectEntry item);

        String dropAt(Inventory source, ObjectEntry item, float stageX, float stageY);

        void preview(ObjectEntry item, float stageX, float stageY);

        void cancelPreview();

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
    private final TextButton use, drop;
    private final Drawable selectionTint;
    private final Map<ObjectEntry, Table> rows = new IdentityHashMap<>();
    private ObjectEntry selected, dragged;
    private boolean dismissed;
    private final ItemInteraction clicks = new ItemInteraction();


    private enum Category { All, Weapons, Armor, Food, Magic, Misc }

    private final Map<Slot, Table> slots = new EnumMap<>(Slot.class);
    private final Map<ObjectEntry, Float> positions = new IdentityHashMap<>();
    private final Map<ObjectEntry, Image> loads = new IdentityHashMap<>();
    private final Map<Category, TextButton> tabs = new EnumMap<>(Category.class);
    private final Table equipment = new Table();
    private final Artwork artwork;
    private final TextField search;
    private final TextButton scope, secondary, sort;
    private final Label hover;
    private final Drawable tile, compatible, invalid;
    private boolean entireParty, byName;
    private ObjectEntry folder;
    private Category category = Category.All;
    private int columns = 6;
    private float restoreScroll = -1;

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

        tile = color(0x25282dff);
        compatible = color(0x325e46ff);
        invalid = color(0x753e3aff);
        hover = new Label("", new Label.LabelStyle(skin.getFont("medium16"), Color.WHITE));
        hover.getStyle().background = color(0x11161afa);
        hover.setAlignment(Align.center);
        hover.setTouchable(Touchable.disabled);
        hover.setVisible(false);
        search = new TextField("", skin, "default-16");
        search.setName("inventory-search");
        search.setMessageText("Search items");
        search.addListener(new ChangeListener() {
            @Override public void changed(ChangeEvent event, Actor actor) {
                scroll.setScrollY(0);
                refresh();
            }
        });
        addCaptureListener(new com.badlogic.gdx.scenes.scene2d.InputListener() {
            @Override public boolean touchDown(InputEvent event, float x, float y, int pointer, int button) {
                if (searching() && event.getTarget() != search) getStage().setKeyboardFocus(InventoryDialog.this);
                return false;
            }
        });
        scope = button("Entire Party", "inventory-party", () -> {
            if (folder != null) folder = null;
            else entireParty = !entireParty;
            scroll.setScrollY(0);
            selected = null;
            refresh();
        });
        sort = button("Sort A–Z", "inventory-sort", () -> {
            byName = !byName;
            scroll.setScrollY(0);
            refresh();
        });
        Table tools = new Table();
        tools.add(scope).width(126).height(34);
        tools.add(search).minWidth(0).growX().height(34).padLeft(6).padRight(6);
        tools.add(sort).width(100).height(34);
        leftColumn.add(tools).growX().padBottom(8).row();
        Table filters = new Table();
        for (Category c : Category.values()) {
            TextButton tab = button(c.name(), "inventory-filter-" + c, () -> {
                category = c;
                scroll.setScrollY(0);
                refresh();
            });
            tabs.put(c, tab);
            filters.add(tab).minWidth(0).growX().height(32).padRight(2);
        }
        leftColumn.add(filters).growX().padBottom(8).row();
        scroll.setCancelTouchFocus(false);
        partyTotal = new Label("", skin, "section");
        partyTotal.setColor(new Color(0xffd679ff));
        memberTitle = new Label("", skin, "default-24");
        memberTitle.setName("inventory-member-title");
        memberTitle.setEllipsis(true);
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
            containerTarget.setEllipsis(true);
            containerTarget.setName("inventory-container-target");
            Table upper = new Table(), actions = new Table();
            actions.add(containerTarget).growX().minWidth(0);
            actions.add(button("Take All", "inventory-take-all", () -> loot(false))).size(100, 32);
            actions.add(button("Distribute", "inventory-distribute", () -> loot(true))).size(116, 32).padLeft(6);
            upper.add(actions).growX().padBottom(4).row();
            upper.add(containerScroll).growX().height(145);
            leftColumn.add(borderedPanel(upper)).growX().padBottom(8).row();
        }
        carryingTarget = new Label("", skin, "section");
        carryingTarget.setName("inventory-carried-target");
        carryingTarget.setEllipsis(true);
        Table lower = new Table();
        lower.add(carryingTarget).growX().pad(4).row();
        lower.add(scroll).grow();
        leftColumn.add(borderedPanel(lower)).grow();
        artwork = new Artwork(game.dayPalette(), party, game.staticDir.resolve("GUMPS.VGA"));
        center = new Table();
        center.top().pad(10);
        center.setBackground(color(0x303236ff));
        armor = new Label("", skin, "section");
        armor.setName("inventory-armor");
        Table heading = new Table();
        heading.add(artwork.background).size(76, 84).padRight(10);
        Table identity = new Table();
        identity.add(memberTitle).left().growX().minWidth(0).row();
        identity.add(armor).left().padTop(4);
        heading.add(identity).growX().minWidth(0);
        center.add(heading).growX().padBottom(8).row();
        center.add(equipment).growX().row();
        inspection = new ScrollPane(details, skin);
        inspection.setFadeScrollBars(false);
        inspection.setScrollingDisabled(true, false);
        center.add(inspection).grow().minHeight(50).padTop(8).row();
        secondary = button("Equip", "inventory-secondary", this::secondaryAction);
        if (!world.targeting()) center.add(secondary).growX().height(34).padTop(4);
        use = button("Use (U)", "inventory-use", this::useSelected);
        drop = button("Drop (D)", "inventory-drop", this::dropSelected);
        Label hint = new Label("Drag over Drop to place on the map", skin);
        hint.setWrap(true);
        hint.setAlignment(Align.center);
        body = new Table();
        body.defaults().top();
        buildRoster();
        body.add(roster).growY().padRight(12);
        body.add(leftColumn).grow().minWidth(160).prefWidth(288);

        body.add(center).width(300).padLeft(12).growY();
        getContentTable().add(body).grow().row();
        status.setAlignment(Align.center);
        status.setColor(Color.GOLD);
        getContentTable().add(status).growX().height(26).padTop(4).row();
        hint.setText(world.targeting() ? "Choose a target or press Esc to cancel."
                : "Drag to a companion, equipment slot or Drop    •    1–8 Party    •    E Empty bags    •    T Torch on map");
        getContentTable().add(hint).growX().padBottom(6);
        if (world.targeting()) {
            getButtonTable().add(button("Back to map (I)", "inventory-close", this::dismiss)).size(170, 38);
        } else {
            getButtonTable().defaults().height(38).padRight(8);
            getButtonTable().add(use).width(202);
            getButtonTable().add(drop).width(110);
            getButtonTable().add(button("Pool Gold (P)", "inventory-pool-gold", this::poolGold)).width(156);
            getButtonTable().add(button("Combine Items (C)", "inventory-combine-items", this::combineItems)).width(202);
            getButtonTable().add(button("Close", "inventory-close", this::dismiss)).width(108);
        }
        refresh();
    }

    private Drawable color(int rgba) {
        return skin.newDrawable("white", new Color(rgba));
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
            row.pad(6);
            row.add(icon(member)).size(36).padRight(6);
            Table info = new Table();
            Label name = new Label((memberRows.size() + 1) + "  " + memberName(member), skin, "section");
            name.setEllipsis(true);
            Label gold = new Label("", skin, "default-14");
            gold.setColor(new Color(0xffd679ff));
            gold.setEllipsis(true);
            info.add(name).growX().row();
            info.add(gold).growX().padTop(4);

            Image load = new Image(color(0xffffffff));
            load.setScaling(Scaling.stretch);
            load.setAlign(Align.left);
            loads.put(member, load);
            Table track = new Table();
            track.setBackground(tile);
            track.add(load).height(5).growX();
            info.row();
            info.add(track).growX().height(5).padTop(5);
            row.add(info).growX().minWidth(0);
            memberRows.put(member, row);
            goldLabels.put(member, gold);
            row.addListener(new ClickListener() {
                @Override
                public void clicked(InputEvent event, float x, float y) {
                    if (dragged == null && (entireParty || folder != null || member != inventory.holder)) {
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

        if (!entireParty && folder == null) positions.put(inventory.holder, scroll.getScrollY());
        entireParty = false;
        folder = null;
        inventory = new Inventory(inventory.records, member);
        selected = null;
        clicks.reset();
        restoreScroll = positions.getOrDefault(member, 0f);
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

        if (key >= Keys.NUM_1 && key <= Keys.NUM_8 && key - Keys.NUM_1 < party.size()) {
            selectMember(party.get(key - Keys.NUM_1));
            return true;
        }
        if (key == Keys.F && com.badlogic.gdx.scenes.scene2d.utils.UIUtils.ctrl()) {
            getStage().setKeyboardFocus(search);
            search.selectAll();
            return true;
        }
        if (world.targeting()) return true;
        switch (key) {
            case Keys.U:
                useSelected();
                break;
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


    boolean searching() {
        return getStage() != null && getStage().getKeyboardFocus() == search;
    }

    boolean searchKey(int key) {
        if (key != Keys.ESCAPE && key != Keys.ENTER && key != Keys.NUMPAD_ENTER) return false;
        if (key == Keys.ESCAPE) search.setText("");
        getStage().setKeyboardFocus(this);
        return true;
    }

    private Inventory ownerOf(ObjectEntry item) {
        if (item == null) return inventory;
        ObjectEntry owner = Inventory.outermost(item);
        return memberRows.containsKey(owner) ? new Inventory(inventory.records, owner) : inventory;
    }

    private void loot(boolean distribute) {
        if (dragged != null || world.targeting()) return;
        int taken = inventory.takeAll(openContainer, distribute ? party : List.of(inventory.holder));
        status.setText("Taken " + taken + "   •   Remaining " + openContainer.contents.size());
        refresh();
    }

    private void dropSelected() {
        if (dragged != null || !ownerOf(selected).carried(selected)) {
            return;
        }
        String error = world.dropNear(ownerOf(selected), selected);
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
            int w = inventory.weight(member), max = inventory.capacity(member);
            goldLabels.get(member).setText(String.format(Locale.ROOT, "%d gold   %.1f/%.0f st", coins, w / 10f, max / 10f));
            Image load = loads.get(member);
            float ratio = Math.min(1, w / (float) Math.max(1, max));
            load.setColor(ratio >= .95f ? Color.SALMON : ratio >= .8f ? Color.GOLD : Color.valueOf("69c593"));
            Table track = (Table) load.getParent();
            track.getCell(load).fill(ratio, 1).left();
            track.invalidate();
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


    private Category category(ObjectEntry item) {
        ShapeRecord info = inventory.record(item);
        if (UsecodeWorld.isFood(item)) return Category.Food;
        if (item.spellbook != null || item.shapeIndex == 340 || item.shapeIndex == SpellCatalog.REAGENT
                || item.shapeIndex == 797 || item.shapeIndex == 629 || item.shapeIndex == 630) return Category.Magic;
        if (info != null && info.armor >= 0) return Category.Armor;
        if (info != null && (info.damage >= 0 || info.ammunition != null)) return Category.Weapons;
        return Category.Misc;
    }

    private void refresh() {
        if (dismissed) return;
        hover.setVisible(false);
        updateRoster();
        float position = restoreScroll < 0 ? scroll.getScrollY() : restoreScroll;
        restoreScroll = -1;
        rows.clear();
        clicks.reset();
        if (folder != null && (!ownerOf(folder).carried(folder) || inventory.insideLocked(folder))) folder = null;
        scope.setText(folder != null ? "All bags" : entireParty ? "One member" : "Entire Party");
        sort.setText(byName ? "By type" : "Sort A–Z");
        tabs.forEach((c, tab) -> tab.getLabel().setColor(c == category ? Color.GOLD : Color.WHITE));
        List<ObjectEntry> items = new ArrayList<>();
        for (ObjectEntry member : entireParty ? party : List.of(inventory.holder)) {
            if (folder == null) items.addAll(inventory.visible(member));
        }
        if (folder != null) items.addAll(inventory.visible(folder));
        String query = search.getText().trim().toLowerCase(Locale.ROOT);
        items.removeIf(o -> (o.inventorySlot >= 0 && o.owner == inventory.holder && query.isEmpty())
                || category != Category.All && category(o) != category
                || !names.name(o).toLowerCase(Locale.ROOT).contains(query));
        Comparator<ObjectEntry> alpha = Comparator.comparing(names::name, String.CASE_INSENSITIVE_ORDER);
        items.sort(byName ? alpha : Comparator.comparing(this::category).thenComparing(alpha));
        carryingTarget.setText((folder != null ? names.name(folder) : entireParty ? "Entire Party" : "Carried")
                + "   •   " + items.size() + " items");
        grid(list, items, false);
        if (openContainer != null) grid(containerItems, new ArrayList<>(openContainer.contents), true);
        buildSlots();
        if (!rows.containsKey(selected) || !query.isEmpty() && !items.contains(selected)) {
            selected = items.isEmpty() ? null : items.get(0);
        }
        armor.setText("Armor  " + inventory.armorProtection());
        artwork.showArtwork(inventory.holder);
        updateSelectionTint();
        showDetails();
        invalidateHierarchy();
        validate();
        scroll.validate();
        scroll.setScrollY(position);
        scroll.updateVisualScroll();
    }

    private void grid(Table table, List<ObjectEntry> items, boolean loot) {
        table.clearChildren();
        table.top().left();
        if (items.isEmpty()) table.add(new Label(loot ? "Empty" : "No items", skin)).pad(12);
        int index = 0;
        for (ObjectEntry item : items) {
            Table cell = new Table();
            cell.setName("inventory-item-" + item.shapeIndex + "-" + item.frameIndex);
            cell.add(sprite(item, 44)).size(58);
            bind(cell, item, loot);
            table.add(cell).size(62).pad(2);
            if (++index % columns == 0) table.row();
        }
    }

    private Stack sprite(ObjectEntry item, float size) {
        Stack stack = new Stack();
        Table image = new Table();
        image.add(icon(item)).size(size);
        stack.add(image);
        int count = inventory.quantity(item);
        if (count > 1 || entireParty && item.inventorySlot >= 0) {
            Table corner = new Table().bottom().right();
            Label badge = new Label(count > 1 ? String.valueOf(count) : "E", skin, "section");
            badge.setColor(Color.GOLD);
            corner.add(badge).padRight(3);
            stack.add(corner);
        }
        stack.setTouchable(Touchable.disabled);
        return stack;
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


    private static final Slot[] LAYOUT = {
        Slot.NECK, Slot.HEAD, Slot.EARS,
        Slot.CLOAK, Slot.TORSO, Slot.BACKPACK,
        Slot.HAND, Slot.GLOVES, Slot.OTHER_HAND,
        Slot.FINGER, Slot.BELT, Slot.OTHER_FINGER,
        Slot.QUIVER, Slot.LEGS, Slot.BACK_WEAPON,
        Slot.USECODE, Slot.FEET, Slot.BACK_SHIELD
    };

    private ObjectEntry equipped(Inventory inv, Slot slot) {
        for (ObjectEntry item : inv.holder.contents) if (item.inventorySlot == slot.id) return item;
        return null;
    }

    private void buildSlots() {
        equipment.clearChildren();
        slots.clear();
        for (Slot slot : LAYOUT) {
            ObjectEntry item = equipped(inventory, slot);
            Table cell = new Table();
            slots.put(slot, cell);
            cell.setName("inventory-slot-" + slot.id);
            cell.setTouchable(Touchable.enabled);
            Label caption = new Label(slot.label, skin, "default-14");
            caption.setColor(item == null ? Color.LIGHT_GRAY : Color.GOLD);
            caption.setTouchable(Touchable.disabled);
            cell.add(caption).height(16).row();
            if (item != null) {
                cell.add(sprite(item, 32)).size(36);
                bind(cell, item, false);
            } else {
                cell.addListener(new ClickListener() {
                    @Override public void clicked(InputEvent event, float x, float y) {
                        if (!world.targeting() && inventory.carried(selected)) {
                            result(inventory.ready(selected, slot));
                        }
                    }
                });
            }
            equipment.add(cell).growX().uniformX().minWidth(0).height(56).pad(2);
            if (slots.size() % 3 == 0) equipment.row();
        }
    }

    private Slot slotAt(float x, float y) {
        Actor hit = getStage().hit(x, y, true);
        for (Slot slot : slots.keySet()) {
            if (hit != null && hit.isDescendantOf(slots.get(slot))) return slot;
        }
        return null;
    }

    private void bind(Table row, ObjectEntry item, boolean loot) {
        rows.put(item, row);
        row.setTouchable(Touchable.enabled);
        row.addListener(new ClickListener() {
            @Override public void enter(InputEvent event, float x, float y, int pointer, Actor from) {
                super.enter(event, x, y, pointer, from);
                if (pointer != -1 || dragged != null || dismissed) return;
                hover.setText(names.name(item) + "   •   " + location(item));
                hover.pack();
                hover.setSize(hover.getWidth() + 20, hover.getHeight() + 12);
                hover.setPosition(Math.max(0, Math.min(event.getStageX() + 10, getWidth() - hover.getWidth())),
                        Math.min(event.getStageY() + 18, getHeight() - hover.getHeight()));
                hover.setVisible(true);
                hover.toFront();
            }

            @Override public void exit(InputEvent event, float x, float y, int pointer, Actor to) {
                super.exit(event, x, y, pointer, to);
                hover.setVisible(false);
            }

            @Override public void clicked(InputEvent event, float x, float y) {
                if (dragged != null) return;
                if (world.targeting()) {
                    world.target(item);
                    return;
                }
                selected = item;
                status.setText("");
                if (clicks.twice(item, row, 0, 0)) activate(item, loot);
                else {
                    updateSelectionTint();
                    showDetails();
                }
            }
        });
        DragListener drag = new DragListener() {
            @Override
            public void dragStart(InputEvent event, float x, float y, int pointer) {
                clicks.reset();
                hover.setVisible(false);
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
                if (placingOnMap || !loot && drop.hit(point.x, point.y, true) != null) {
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
                    String error = world.dropAt(ownerOf(item), item, event.getStageX(), event.getStageY());
                    status.setText(error == null ? "" : error);
                    refresh();
                    return;
                }

                Slot slot = slotAt(event.getStageX(), event.getStageY());
                ObjectEntry target = dropTarget(event.getStageX(), event.getStageY());
                String error = null;
                if (slot != null && canEquip(item, slot)) {
                    error = inventory.ready(item, slot);
                } else if (target != null && target != item) {
                    Inventory recipient = ownerOf(target);
                    error = memberRows.containsKey(target) && loot
                            ? recipient.take(item) : recipient.store(item, target);
                } else if (slot != null) {
                    error = "That item cannot be equipped there.";
                }
                dragged = null;
                result(error);
            }
        };
        drag.setTapSquareSize(4);
        if (!world.targeting()) row.addListener(drag);
    }

    private boolean canEquip(ObjectEntry item, Slot slot) {
        return inventory.carried(item) && Equipment.slots(item, inventory.record(item)).contains(slot);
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

        Slot slot = slotAt(x, y);
        if (slot != null) {
            ObjectEntry worn = equipped(inventory, slot);
            return inventory.container(worn) && !canEquip(dragged, slot) ? worn : null;
        }
        for (Map.Entry<ObjectEntry, Table> entry : rows.entrySet()) {
            if (hit.isDescendantOf(entry.getValue())) {
                ObjectEntry item = entry.getKey();
                if (inventory.container(item)) return item;
                if (lootItem(item)) return openContainer;
                return folder != null ? folder : inventory.holder;
            }
        }
        if (hit.isDescendantOf(containerScroll) || containerTarget != null && hit.isDescendantOf(containerTarget)) {
            return openContainer;
        }
        if (hit.isDescendantOf(scroll)) {

            return folder == null ? inventory.holder : folder;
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
            entry.getValue().setBackground(entry.getKey() == selected ? selectionTint : tile);
        }
        for (Slot slot : slots.keySet()) {
            ObjectEntry worn = equipped(inventory, slot);
            slots.get(slot).setBackground(dragged != null && canEquip(dragged, slot) ? compatible
                    : worn != null && worn == selected ? selectionTint : tile);
        }
    }

    private void highlightTarget(ObjectEntry target) {
        updateSelectionTint();
        status.setText("");
        if (target == null || target == dragged) return;
        String error = ownerOf(target).storageError(dragged, target);
        Table dest = memberRows.containsKey(target) ? memberRows.get(target) : rows.get(target);
        if (dest != null) dest.setBackground(error == null ? compatible : invalid);
        if (error != null) status.setText(error);
        else if (memberRows.containsKey(target)) {
            int load = inventory.weight(target) + (Inventory.outermost(dragged) == target ? 0 : inventory.weight(dragged));
            status.setText(String.format(Locale.ROOT, "%s   %.1f / %.0f st", memberName(target), load / 10f, inventory.capacity(target) / 10f));
        }
    }


    private String itemMessage;

    @Override
    public boolean open() {
        return !dismissed;
    }

    @Override
    public void close(ObjectEntry item) {
        if (item == null || item == openContainer || item == folder || item == inventory.holder
                || entireParty && party.contains(item)) dismiss();
    }

    @Override
    public void say(ObjectEntry item, String text) {
        itemMessage = text;
        status.setText(text);
    }

    private void result(String error) {
        if (dismissed) return;
        status.setText(error != null ? error : itemMessage != null ? itemMessage : "");
        itemMessage = null;
        refresh();
    }

    private boolean lootItem(ObjectEntry item) {
        return openContainer != null && item != null && Inventory.outermost(item) == openContainer;
    }

    private void useSelected() {
        if (dragged == null && selected != null && !world.targeting()) activate(selected, lootItem(selected));
    }

    private ItemInteraction.Action action(ObjectEntry item, boolean loot) {
        boolean wand = item.shapeIndex == 629 || item.shapeIndex == 630 || item.shapeIndex == 771;
        return ItemInteraction.action(ownerOf(item), item, loot, wand);
    }

    private void activate(ObjectEntry item, boolean loot) {
        Inventory source = ownerOf(item);
        ItemInteraction.Action action = action(item, loot);
        switch (action) {
            case TAKE:
                result(inventory.take(item));
                return;
            case CONTAINER:
                folder = folder == item ? null : item;
                category = Category.All;
                search.setText("");
                scroll.setScrollY(0);
                result(null);
                return;
            case EQUIP:
                equip(source, item);
                return;
            default:
                result(world.activate(source, item, action));
        }
    }

    private void equip(Inventory source, ObjectEntry item) {
        List<Slot> options = Equipment.slots(item, source.record(item));
        result(source.readied(item) ? source.unready(item) : options.isEmpty()
                ? "This item cannot be equipped." : source.ready(item, options.get(0)));
    }

    private void secondaryAction() {
        if (selected == null || dragged != null || world.targeting()) return;
        Inventory source = ownerOf(selected);
        if (!source.carried(selected)) return;
        if (source.container(selected) && !source.readied(selected)) {
            int moved = 0;
            for (ObjectEntry item : new ArrayList<>(selected.contents)) {
                if (source.store(item, source.holder) == null) moved++;
            }
            result(moved + " items unpacked.");
        } else if (action(selected, false) == ItemInteraction.Action.EQUIP) {
            result(world.activate(source, selected, ItemInteraction.Action.SCRIPT));
        } else {
            equip(source, selected);
        }
    }

    private String verb(ObjectEntry item) {
        if (item == null) return "Use";
        switch (action(item, lootItem(item))) {
            case TAKE: return "Take";
            case TORCH: return item.shapeIndex == Inventory.LIT_TORCH ? "Extinguish" : "Light torch";
            case FOOD: return "Eat";
            case MAP: case SPELLBOOK: case CONTAINER: return "Open";
            case READ: return "Read";
            case UNLOCK: return "Unlock";
            case EQUIP: return ownerOf(item).readied(item) ? "Unequip" : "Equip";
            default:
                switch (item.shapeIndex) {
                    case 340: return "Drink";
                    case 627: return "Pick lock";
                    case 641: return "Unlock";
                    case 629: case 630: case 771: return "Cast";
                    default: return "Use";
                }
        }
    }

    private String location(ObjectEntry item) {
        if (lootItem(item)) return names.name(openContainer);
        Inventory source = ownerOf(item);
        String owner = memberName(source.holder);
        if (source.readied(item)) return owner + "  /  " + Slot.of(item.inventorySlot);
        return item.owner == source.holder ? owner : owner + "  /  " + names.name(item.owner);
    }

    private void showDetails() {
        details.clearChildren();
        details.top();
        details.defaults().growX().left();
        secondary.setVisible(false);
        use.setText(verb(selected) + " (U)");
        use.setDisabled(selected == null);
        drop.setDisabled(selected == null || lootItem(selected));
        if (selected == null) return;
        ObjectEntry item = selected;
        Inventory source = ownerOf(item);
        ShapeRecord shape = source.record(item);
        Label title = new Label(names.name(item), skin, "default-24");
        title.setColor(Color.GOLD);
        title.setWrap(true);
        details.add(title).padBottom(4).row();
        detail(location(item));
        detail(String.format(Locale.ROOT, "%.1f stones   •   Qty %d", source.weight(item) / 10f, source.quantity(item)));
        if (Inventory.isTorch(item)) {
            int seconds = item.quality * 5;
            detail(item.quality == 255 ? "Spent" : item.quality == 0 ? "Fresh torch   2:30–5:00"
                    : String.format(Locale.ROOT, "Burn time   ~%d:%02d", seconds / 60, seconds % 60));
        }
        if (shape == null) return;
        List<Slot> options = Equipment.slots(item, shape);
        ObjectEntry other = options.isEmpty() ? null : equipped(source, options.get(0));
        ShapeRecord old = other == item ? null : source.record(other);
        if (shape.damage >= 0) detail("Damage  " + shape.damage + difference(shape.damage, old == null ? -1 : old.damage));
        if (shape.armor >= 0) detail("Protection  " + shape.armor + difference(shape.armor, old == null ? -1 : old.armor));
        if (old != null && (shape.damage >= 0 || shape.armor >= 0)) detail("Equipped  " + names.name(other));
        if (!source.carried(item) || world.targeting()) return;
        if (source.container(item)) {
            secondary.setText(source.readied(item) ? "Unequip" : "Empty container");
            secondary.setVisible(source.readied(item) || !source.locked(item) && !item.contents.isEmpty());
        } else if (action(item, false) == ItemInteraction.Action.EQUIP) {
            secondary.setText("Use item");
            secondary.setVisible(world.hasScript(item));
        } else if (!options.isEmpty() && (source.readied(item) || shape.damage >= 0 || shape.readyType >= 0)) {
            secondary.setText(source.readied(item) ? "Unequip" : "Equip");
            secondary.setVisible(true);
        }
    }

    private String difference(int value, int old) {
        return old < 0 ? "" : String.format(Locale.ROOT, "  (%+d)", value - old);
    }

    private void detail(String text) {
        Label label = new Label(text, skin);
        label.setWrap(true);
        details.add(label).padBottom(5);
        details.row();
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
        stage.addActor(hover);
        centerOn(stage);
        stage.setScrollFocus(scroll);
    }


    void centerOn(Stage stage) {
        setBounds(0, 0, stage.getWidth(), stage.getHeight());
        float width = getWidth() - getPadLeft() - getPadRight();
        float partyWidth = Math.min(252, width * .215f);
        float gearWidth = Math.min(330, width * .292f);
        body.getCell(roster).width(partyWidth).padRight(12);
        body.getCell(center).width(gearWidth);
        columns = Math.max(1, (int) ((width - partyWidth - gearWidth - 64) / 66));
        refresh();
        validate();
    }

    void dismiss() {
        if (dismissed) {
            return;
        }
        dismissed = true;
        cancelDrag();
        hide(null);
        hover.remove();
        artwork.dispose();
        closed.run();
    }


    private static final class Artwork implements Disposable {
        private final Map<Integer, Frame> artwork = new HashMap<>();
        private final Image background = new Image();
        private Frame frame;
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

        Artwork(GameData.Palette palette, List<ObjectEntry> party, Path file) throws IOException {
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

            background.setScaling(Scaling.fit);
        }

        private void showArtwork(ObjectEntry member) {
            Frame next = artwork.get(gumpShape(member));
            if (frame == next) {
                return;
            }
            frame = next;
            background.setDrawable(new TextureRegionDrawable(frame.texture));
        }

        @Override
        public void dispose() {
            artwork.values().forEach(Frame::dispose);
            artwork.clear();
        }
    }
}
