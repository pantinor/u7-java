package editor;

import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.InputListener;
import com.badlogic.gdx.scenes.scene2d.ui.*;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.utils.Scaling;
import java.util.Arrays;
import java.util.Comparator;
import java.util.function.Consumer;
import ultima7.ChunkPalette;
import ultima7.GameData.ObjectEntry;
import ultima7.Shapes;
import ultima7.Shapes.ShapeClass;
import editor.IregLayer.Item;

final class ObjectProperties extends Dialog {

    private final Skin ui;
    private final ChunkPalette art;
    private final ChunkMap map;
    private final IregLayer layer;
    private final Consumer<ObjectEntry> commit;
    private final int depth;
    private final Item draft;
    private final TextField shape, frame, x, y, lift, value;
    private final Label title, error;
    private final Image preview = new Image();
    private final Table fields;
    private final List<String> contents;
    private final ScrollPane inventory;
    private final Label count;
    private final TextButton editItem, removeItem;
    private int visibleRows;
    private float stageHeight;
    private final CheckBox take, invisible, temporary;
    private ShapeClass displayed;

    ObjectProperties(Skin skin, ChunkPalette art, ChunkMap map, IregLayer layer,
            ObjectEntry object, int depth, Consumer<ObjectEntry> commit) {
        super(depth > 0 ? "Container item" : object.fixed ? "Fixed object   /   IFIX" : "Movable object   /   IREG", skin, "dialog");
        this.ui = skin;
        this.art = art;
        this.map = map;
        this.layer = layer;
        this.depth = depth;
        this.commit = commit;
        setBackground(skin.newDrawable("white", Color.valueOf("152839")));
        padTop(38);
        getTitleLabel().setColor(Color.GOLD);
        getTitleTable().padLeft(14);
        draft = object instanceof Item ? ((Item) object).copy() : null;
        shape = number(object.shapeIndex);
        frame = number(object.frameIndex);
        x = number(ChunkPalette.tileX(object));
        y = number(ChunkPalette.tileY(object));
        lift = number(object.tz);
        value = number(0);
        title = new Label("", skin);
        title.setColor(Color.GOLD);
        title.setEllipsis(true);
        error = new Label("", skin);
        error.setColor(Color.SALMON);
        error.setWrap(true);
        fields = new Table(skin);
        List.ListStyle style = new List.ListStyle(skin.get("default-16", List.ListStyle.class));
        style.selection = skin.newDrawable("white", Color.valueOf("285675"));
        style.selection.setTopHeight(3);
        style.selection.setBottomHeight(3);
        style.selection.setLeftWidth(8);
        style.background = skin.newDrawable("white", Color.valueOf("0d1c29"));
        contents = new List<>(style);
        inventory = new ScrollPane(contents, skin);
        inventory.setScrollingDisabled(true, false);
        inventory.setFadeScrollBars(false);
        inventory.setFlickScroll(false);
        inventory.setOverscroll(false, false);
        inventory.addListener(new InputListener() {
            @Override
            public void enter(InputEvent e, float x, float y, int pointer, Actor from) {
                // Dialog.hide restores focus before the fade ends. Don't take it back.
                Actor focus = getStage().getScrollFocus();
                if (focus != null && focus.isDescendantOf(ObjectProperties.this)) {
                    getStage().setScrollFocus(inventory);
                }
            }
        });
        count = new Label("", skin);
        count.setColor(Color.GOLD);
        editItem = action("Edit item", () -> child(contents.getSelectedIndex()));
        removeItem = action("Remove", () -> {
            if (draft.children.isEmpty()) {
                return;
            }
            int i = contents.getSelectedIndex();
            draft.children.remove(i);
            draft.updateContents();
            listContents(Math.min(i, draft.children.size() - 1));
        });
        take = new CheckBox(" Okay to take", skin);
        invisible = new CheckBox(" Invisible", skin);
        temporary = new CheckBox(" Temporary", skin);
        Table body = getContentTable();
        body.pad(12, 20, 6, 20);
        Table header = new Table(skin);
        preview.setScaling(Scaling.fit);
        header.add(preview).size(64).padRight(16);
        Table identity = new Table(skin);
        identity.add(title).width(420).left().row();
        SelectBox<String> choices = new SelectBox<>(skin, "default-16");
        Integer[] ids = Arrays.stream(art.shapes()).filter(id -> draft == null || id == draft.shapeIndex
                || IregLayer.placeable(art.kind(id)) && !Shapes.isEditorMarker(id))
                .boxed().sorted(Comparator.comparing(ObjectProperties::name)).toArray(Integer[]::new);
        String[] names = new String[ids.length];
        int current = 0;
        for (int i = 0; i < ids.length; i++) {
            names[i] = name(ids[i]) + "   #" + ids[i];
            if (ids[i] == object.shapeIndex) {
                current = i;
            }
        }
        choices.setItems(names);
        choices.setMaxListCount(8);
        choices.setSelectedIndex(current);
        choices.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                if (shape.getText().equals(ids[choices.getSelectedIndex()].toString())) {
                    return;
                }
                frame.setText("0");
                shape.setText(ids[choices.getSelectedIndex()].toString());
            }
        });
        identity.add(choices).size(420, 30).padTop(4);
        header.add(identity).left();
        body.add(header).row();
        Table position = new Table(skin);
        position.defaults().left().padRight(8);
        for (String caption : new String[]{"Shape", "Frame", depth == 0 ? "World X" : "Bag X",
            depth == 0 ? "World Y" : "Bag Y", "Lift"}) {
            position.add(caption);
        }
        position.row();
        for (TextField input : new TextField[]{shape, frame, x, y, lift}) {
            position.add(input).size(94, 32);
        }
        body.add(position).padTop(6).row();
        body.add(fields).width(510).minHeight(60).padTop(8).row();
        body.add(error).width(510).height(36).row();
        getButtonTable().defaults().size(130, 34).pad(4);
        button(new TextButton("Cancel", ui, "editor"), false)
                .button(new TextButton("Apply", ui, "emphasis"), true).key(Keys.ESCAPE, false);
        getButtonTable().padBottom(10);
        ChangeListener update = new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                if (actor == shape && !shape.getText().isEmpty()) {
                    int i = Arrays.asList(ids).indexOf(Integer.valueOf(shape.getText()));
                    if (i >= 0) {
                        choices.setSelectedIndex(i);
                    }
                }
                refresh();
            }
        };
        shape.setProgrammaticChangeEvents(true);
        frame.setProgrammaticChangeEvents(true);
        shape.addListener(update);
        frame.addListener(update);
        refresh();
    }

    private TextField number(int n) {
        TextField field = new TextField(Integer.toString(n), ui);
        field.setTextFieldFilter(new TextField.TextFieldFilter.DigitsOnlyFilter());
        field.setMaxLength(4);
        return field;
    }

    private static int read(TextField field, String name, int min, int max) {
        if (!field.getText().isEmpty()) {
            int n = Integer.parseInt(field.getText());
            if (n >= min && n <= max) {
                return n;
            }
        }
        throw new IllegalArgumentException(name + " must be " + min + " to " + max + ".");
    }

    private static String name(int id) {
        return Shapes.SHAPE_NAMES.getOrDefault(id, "Shape " + id).replace('_', ' ');
    }

    private int shapeId() {
        int id = read(shape, "Shape", 0, 1023);
        if (Arrays.binarySearch(art.shapes(), id) < 0) {
            throw new IllegalArgumentException("Choose an object shape ID.");
        }
        return id;
    }

    private int frameId(int id) {
        int f = read(frame, "Frame", 0, 63);
        int last = art.frames(id) - 1;
        if ((f & 31) > last) {
            throw new IllegalArgumentException("Frame must be 0 to " + last
                    + " or reflected frame 32 to " + (32 + last) + ".");
        }
        return f;
    }

    private void refresh() {
        try {
            int id = shapeId();
            ShapeClass kind = art.kind(id);
            if (displayed != kind) {
                displayed = kind;
                showFields(kind);
            }
            int f = frameId(id);
            ChunkPalette.Sprite sprite = art.sprite(id, f);
            preview.setDrawable(new TextureRegionDrawable(sprite.image));
            title.setText(name(id) + "    /    " + sprite.width + " x " + sprite.depth + "    /    Height " + sprite.height);
            error.setText("");
        } catch (IllegalArgumentException e) {
            title.setText("Check shape and frame");
            preview.setDrawable(null);
            error.setText(e.getMessage());
        }
    }

    private void showFields(ShapeClass kind) {
        fields.clearChildren();
        fields.top().left();
        if (draft == null) {
            fields.add("IFIX stores the shape, frame, position and lift.").padTop(14);
            return;
        }
        boolean same = draft.kind == kind;
        if (!IregLayer.placeable(kind) && !same) {
            fields.add("This shape needs a specialized record.").padTop(14);
            return;
        }
        boolean stack = kind == ShapeClass.QUANTITY;
        boolean flags = kind == ShapeClass.QUALITY_FLAGS;
        boolean container = kind == ShapeClass.CONTAINER;
        Table row = new Table(ui);
        row.defaults().padRight(12);
        fields.add(row).left().padTop(6).row();
        if (kind == ShapeClass.SPELLBOOK || kind == ShapeClass.VIRTUE_STONE) {
            row.add("Special data is preserved when moving this object.");
            return;
        }
        if (!flags) {
            row.add(stack ? "Quantity" : "Quality");
            value.setText(Integer.toString(stack ? (same ? draft.quantity() : 1) : (same ? draft.quality : 0)));
            row.add(value).size(68, 30);
        }
        if (flags || container || stack) {
            take.setChecked(same && draft.flag(stack ? 128 : 8));
            row.add(take);
        }
        if (flags || container) {
            invisible.setChecked(same && draft.flag(1));
            row.add(invisible);
        }
        if (!container) {
            temporary.setChecked(same && draft.data.length == 10 && (draft.data[6] & 1) != 0);
            row.add(temporary);
        }
        if (!container) {
            return;
        }
        fields.add(count).left().padTop(10).padBottom(4).row();
        fields.add(inventory).size(500, 60).left().row();
        Table buttons = new Table(ui);
        buttons.defaults().size(120, 28).padRight(8);
        buttons.add(action("Add item", () -> child(-1)));
        buttons.add(editItem);
        buttons.add(removeItem);
        fields.add(buttons).left().padTop(6);
        listContents(0);
    }

    private TextButton action(String label, Runnable task) {
        TextButton b = new TextButton(label, ui, "editor");
        b.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                task.run();
            }
        });
        return b;
    }

    private void listContents(int selected) {
        String[] items = new String[draft.children.size()];
        for (int i = 0; i < items.length; i++) {
            Item item = draft.children.get(i);
            items[i] = (i + 1) + ".  " + name(item.shapeIndex) + "  #" + item.shapeIndex
                    + (item.container() ? "   (" + item.children.size() + " inside)"
                    : item.kind == ShapeClass.QUANTITY ? "   x " + item.quantity() : "   frame " + item.frameIndex);
        }
        count.setText("Contents   /   " + items.length + (items.length == 1 ? " item" : " items"));
        contents.setItems(items);
        editItem.setDisabled(items.length == 0);
        removeItem.setDisabled(items.length == 0);
        if (items.length > 0) {
            contents.setSelectedIndex(selected);
        }
        visibleRows = 0;
    }

    @Override
    public void act(float delta) {
        super.act(delta);
        if (getStage() == null) {
            return;
        }
        boolean resizeList = inventory.getParent() == fields
                && (visibleRows == 0 || stageHeight != getStage().getHeight());
        if (resizeList) {
            stageHeight = getStage().getHeight();
            float row = contents.getItemHeight();
            int rows = Math.max(2, Math.min(12, draft.children.size()));
            fields.getCell(inventory).height(rows * row);
            fields.invalidateHierarchy();
            float overflow = Math.max(0, getPrefHeight() + 20 - stageHeight);
            visibleRows = Math.max(1, rows - (int) Math.ceil(overflow / row));
            if (visibleRows != rows) {
                fields.getCell(inventory).height(visibleRows * row);
                fields.invalidateHierarchy();
            }
        }
        if (Math.abs(getHeight() - getPrefHeight()) > .5f) {
            float center = getY() + getHeight() / 2;
            pack();
            setY(Math.max(0, Math.min(center - getHeight() / 2, getStage().getHeight() - getHeight())));
        }
        if (resizeList) {
            inventory.validate();
            float row = contents.getItemHeight();
            inventory.setScrollY(Math.max(0, contents.getSelectedIndex() - visibleRows + 1) * row);
            inventory.updateVisualScroll();
        }
    }

    private void child(int index) {
        if (depth >= 64) {
            error.setText("Container depth limit reached.");
            return;
        }
        if (index >= draft.children.size()) {
            return;
        }
        Item source = index < 0 ? layer.create(null, 644, 0, 255, 255, 0) : draft.children.get(index);
        new ObjectProperties(ui, art, map, layer, source, depth + 1, edited -> {
            if (index < 0) {
                draft.children.add((Item) edited);
            } else {
                draft.children.set(index, (Item) edited);
            }
            draft.updateContents();
            listContents(index < 0 ? draft.children.size() - 1 : index);
        }).show(getStage());
    }

    @Override
    protected void result(Object answer) {
        if (!Boolean.TRUE.equals(answer)) {
            return;
        }
        try {
            int id = shapeId(), f = frameId(id);
            int tx = read(x, "X", 0, depth == 0 ? map.width * 16 - 1 : 255);
            int ty = read(y, "Y", 0, depth == 0 ? map.height * 16 - 1 : 255);
            int z = read(lift, "Lift", 0, 15);
            if (draft == null) {
                commit.accept(new FixedLayer.Item(tx, ty, z, id, f));
                return;
            }
            Item item = layer.create(draft, id, f, tx, ty, z);
            if (item.kind == ShapeClass.QUANTITY) {
                int count = read(value, "Quantity", 1, 127);
                if (count != item.quantity()) {
                    item.setQuality(count);
                }
                item.setFlag(128, take.isChecked());
            } else if (item.kind != ShapeClass.QUALITY_FLAGS && item.kind != ShapeClass.SPELLBOOK
                    && item.kind != ShapeClass.VIRTUE_STONE) {
                item.setQuality(read(value, "Quality", 0, 255));
            }
            if (item.hasFlags()) {
                item.setFlag(8, take.isChecked());
                item.setFlag(1, invisible.isChecked());
            }
            if (item.data.length == 6 && temporary.isChecked()) {
                Item extended = new Item(tx, ty, item.kind, Arrays.copyOf(item.data, 10));
                extended.prefix = item.prefix;
                item = extended;
            }
            if (item.data.length == 10) {
                item.data[6] = (byte) (item.data[6] & ~1 | (temporary.isChecked() ? 1 : 0));
            }
            if (item.container() && !draft.container()) {
                item.updateContents();
            }
            commit.accept(item);
        } catch (IllegalArgumentException e) {
            error.setText(e.getMessage());
            cancel();
        }
    }
}
