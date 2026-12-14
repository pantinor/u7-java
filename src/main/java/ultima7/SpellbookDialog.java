package ultima7;

import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.*;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.utils.Scaling;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.util.List;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;

final class SpellbookDialog extends Dialog {

    private static final Color GOLD = new Color(0xffd679ff);
    private static final Color GREEN = new Color(0xace2abff);
    private static final Color RED = new Color(0xff9788ff);
    private final Skin skin;
    private final SpellCasting magic;
    private final Runnable closed;
    private final ShapeRecord[] icons = new ShapeRecord[8];
    private final Table circles = new Table(), spells = new Table(), details = new Table();
    private final Label status;
    private final TextButton cast, bookmark, supplies;
    private int selected;
    private boolean ingredients, targeting, dismissed;
    private ObjectEntry supplyOwner;

    SpellbookDialog(GameData game, Skin skin, SpellCasting magic, Runnable closed) throws IOException {
        super("", skin, "dialog");
        this.magic = magic;
        this.skin = skin;
        this.closed = closed;
        supplyOwner = magic.inventory.holder;
        selected = magic.book.spellbook.bookmark;
        if (selected < 0) {
            selected = 0;
            for (int id = 0; id < 72; id++) {
                if (magic.book.spellbook.knows(id) && SpellCatalog.description(id) != null) {
                    selected = id;
                    break;
                }
            }
        }
        setName("spellbook");
        setModal(true);
        setMovable(false);
        getTitleTable().setVisible(false);
        setBackground(skin.newDrawable("white", new Color(0x282824ff)));
        pad(20);
        List<byte[]> gumps = GameDataLoader.readFlex(ByteBuffer.wrap(Files.readAllBytes(game.staticDir.resolve("GUMPS.VGA"))).order(ByteOrder.LITTLE_ENDIAN));
        try {
            for (int i = 0; i < icons.length; i++) {
                byte[] bytes = gumps.get(33 + i);
                icons[i] = new ShapeRecord(33 + i, 0, bytes.length, bytes);
                icons[i].createTextures(game.dayPalette());
            }
        } catch (RuntimeException ex) {
            disposeIcons();
            throw ex;
        }
        Table body = getContentTable();
        int[] stats = magic.world.actorProperties(magic.inventory.holder);
        body.add(heading("Spellbook")).left();
        body.add(new Label("Avatar     Mana " + stats[5] + " / " + stats[6] + "     Level " + SpellCasting.level(stats[8]), skin, "section")).colspan(2).right().row();
        for (Table panel : new Table[]{circles, spells, details}) {
            panel.top().pad(10);
            panel.setBackground(skin.newDrawable("white", new Color(0x373732ff)));
        }
        body.add(circles).width(154).height(492).padTop(14);
        body.add(spells).width(354).height(492).pad(14, 10, 0, 10);
        body.add(details).width(388).height(492).padTop(14).row();
        status = new Label("", skin);
        status.setName("spell-status");
        status.setWrap(true);
        body.add(status).colspan(3).growX().height(44).row();
        cast = button("Cast", "spell-cast", this::cast);
        bookmark = button("Bookmark", "spell-bookmark", () -> {
            Spellbook book = magic.book.spellbook;
            book.bookmark = book.bookmark == selected ? -1 : selected;
            refresh();
        });
        supplies = button("Reagents", "spell-reagents", () -> {
            ingredients = !ingredients;
            targeting = false;
            refresh();
        });
        for (TextButton action : new TextButton[]{cast, bookmark, supplies, button("Close", "spell-close", this::dismiss)}) {
            getButtonTable().add(action).width(200).height(40).pad(4);
        }
        refresh();
    }

    private Label heading(String text) {
        Label label = new Label(text, skin, "default-24");
        label.setColor(GOLD);
        return label;
    }

    private TextButton button(String text, String name, Runnable action) {
        return bind(new TextButton(text, skin), name, action);
    }

    private <T extends Button> T bind(T button, String name, Runnable action) {
        button.setName(name);
        button.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                if (!dismissed && !button.isDisabled()) {
                    action.run();
                }
            }
        });
        return button;
    }

    private ImageButton spellButton(GameData.Frame frame, int id) {
        // Keep black lettering inside the artwork. Trim only trailing blank rows and columns.
        int width = 0, height = 0;
        for (int y = 0; y < frame.height; y++) {
            for (int x = 0; x < frame.width; x++) {
                int pixel = frame.bi.getPixel(x, y);
                if ((pixel & 255) == 0 || (pixel >>> 8) == 0) {
                    continue;
                }
                width = Math.max(width, x + 1);
                height = y + 1;
            }
        }
        TextureRegion icon = width == 0 ? frame.texture : new TextureRegion(frame.texture, 0, 0, width, height);
        ImageButton.ImageButtonStyle style = new ImageButton.ImageButtonStyle(skin.get(TextButton.TextButtonStyle.class));
        style.imageUp = new TextureRegionDrawable(icon);
        ImageButton button = new ImageButton(style);
        button.getImage().setScaling(Scaling.fit);
        button.getImageCell().size(icon.getRegionWidth() * 2, icon.getRegionHeight() * 2).padLeft(8).padRight(10);
        return bind(button, "spell-" + id, () -> select(id));
    }

    private void select(int id) {
        selected = Math.floorMod(id, 72);
        targeting = ingredients = false;
        refresh();
    }

    private void refresh() {
        circles.clearChildren();
        spells.clearChildren();
        details.clearChildren();
        Spellbook book = magic.book.spellbook;
        int circle = selected / 8;
        int[] counts = magic.counts(magic.inventory.holder);
        int[] stats = magic.world.actorProperties(magic.inventory.holder);
        circles.add(heading("Circle")).padBottom(8).row();
        for (int i = 0; i < 9; i++) {
            int page = i;
            TextButton b = button(SpellCatalog.CIRCLES[i], "circle-" + i, () -> select(page * 8));
            if (i == circle) {
                b.getLabel().setColor(GOLD);
            } else if (book.circles[i] == 0) {
                b.getLabel().setColor(Color.GRAY);
            }
            circles.add(b).growX().height(42).padBottom(5).row();
        }
        spells.add(heading(circle == 0 ? "Linear spells" : SpellCatalog.CIRCLES[circle] + " circle")).colspan(2).padBottom(8).row();
        for (int i = 0; i < 8; i++) {
            int id = circle * 8 + i;
            boolean known = book.knows(id);
            ImageButton b = spellButton(icons[i].frames[circle], id);
            if (!known) {
                b.getImage().setColor(Color.GRAY);
            }
            Label label = new Label(SpellCatalog.NAMES[id], skin);
            b.add(label).expandX().left();
            label.setColor(!known ? Color.GRAY : book.bookmark == id ? GOLD : SpellCasting.mixes(id, counts) == 0 ? RED : stats[5] < circle ? Color.SKY : Color.WHITE);
            if (id == selected) {
                b.setColor(new Color(0xffda92ff));
            }
            spells.add(b).growX().height(47).padBottom(5);
            int mixes = SpellCasting.mixes(id, counts);
            String amount = !known || SpellCatalog.description(id) == null ? "-"
                    : circle == 0 ? "*" : Integer.toString(mixes);
            spells.add(new Label(amount, skin)).width(44).padLeft(6).row();
        }
        String reason = magic.blocked(selected, counts);
        cast.setDisabled(reason != null || targeting || ingredients);
        bookmark.setDisabled(!book.knows(selected) || targeting || ingredients);
        bookmark.setText(book.bookmark == selected ? "Clear bookmark" : "Bookmark");
        supplies.setText(ingredients ? "Back to spell" : "Reagents");
        status.setText(reason == null ? "Ready to cast.  Use arrows to browse and 1–8 to select." : reason);
        if (targeting) {
            details.add(heading("Choose a target")).padBottom(8).row();
            for (ObjectEntry member : magic.world.partyMembers()) {
                TextButton target = button(member.npc.id == 0 ? "Avatar" : UsecodeWorld.name(member),
                        "spell-target-" + member.npc.id, () -> commit(member));
                target.setDisabled(magic.world.isDead(member));
                details.add(target).growX().height(36).padBottom(4).row();
            }
            details.add(button("Cancel", "spell-cancel", () -> select(selected))).height(36).row();
            status.setText("Esc cancels without spending mana or reagents.");
        } else if (ingredients) {
            showSupplies();
        } else {
            showSpell(counts, stats);
        }
        invalidateHierarchy();
    }

    private void showSpell(int[] counts, int[] stats) {
        int circle = selected / 8;
        details.add(heading(SpellCatalog.NAMES[selected])).colspan(3).row();
        details.add(new Label(magic.scripts.incantation(selected), skin, "section")).colspan(3).padBottom(10).row();
        String description = SpellCatalog.description(selected);
        Label text = new Label(description == null ? "Casting for this spell is unavailable." : description, skin);
        text.setWrap(true);
        details.add(text).colspan(3).growX().height(52).row();
        details.add(new Label("Mana cost " + circle + "      Required level " + circle, skin)).colspan(3).left().row();
        details.add(new Label("Reagents", skin, "section")).colspan(3).left().padTop(10).row();
        if (circle == 0) {
            details.add(new Label("None required", skin)).colspan(3).left().row();
        }
        for (int i = 0; i < 8; i++) {
            if ((SpellCatalog.RECIPES[selected] & (1 << i)) == 0) {
                continue;
            }
            ingredient(i);
            Label count = new Label(counts[i] + " / 1", skin);
            count.setColor(counts[i] == 0 ? RED : GREEN);
            details.add(count).right().row();
        }
        int available = circle == 0 ? Integer.MAX_VALUE : Math.min(stats[5] / circle, SpellCasting.mixes(selected, counts));
        String value = magic.blocked(selected, counts) != null ? "0" : circle == 0 ? "Unlimited" : Integer.toString(available);
        details.add(new Label("Available casts   " + value, skin, "section")).colspan(3).left().padTop(10).row();
    }

    private void ingredient(int frame) {
        Image image = new Image(magic.inventory.records.get(SpellCatalog.REAGENT).frame(frame).texture);
        image.setScaling(Scaling.fit);
        details.add(image).size(27).padRight(6);
        details.add(new Label(SpellCatalog.INGREDIENTS[frame], skin)).left().expandX();
    }

    private void showSupplies() {
        List<ObjectEntry> party = magic.world.partyMembers();
        int[] totals = new int[8];
        details.add(heading("Reagents")).colspan(3).padBottom(6).row();
        Table members = new Table();
        members.defaults().uniformX().growX().height(30).space(6);
        int column = 0;
        int[] own = null;
        for (ObjectEntry member : party) {
            int[] counts = magic.counts(member);
            if (member == supplyOwner) {
                own = counts;
            }
            int total = 0;
            for (int i = 0; i < 8; i++) {
                totals[i] += counts[i];
                total += counts[i];
            }
            String memberName = member.npc.id == 0 ? "Avatar" : UsecodeWorld.name(member);
            TextButton inspect = button(memberName + "  (" + total + ")",
                    "spell-supplies-" + member.npc.id, () -> {
                        supplyOwner = member;
                        refresh();
                    });
            if (member == supplyOwner) {
                inspect.setColor(GOLD);
            }
            members.add(inspect);
            if (++column % 2 == 0) {
                members.row();
            }
        }
        if (column % 2 != 0) {
            members.add();
        }
        if (own == null) {
            own = new int[8];
        }
        String name = supplyOwner.npc.id == 0 ? "Avatar" : UsecodeWorld.name(supplyOwner);
        details.add(new Label(name + " / Party", skin, "section")).colspan(3).right().row();
        for (int i = 0; i < 8; i++) {
            ingredient(i);
            details.add(new Label(own[i] + " / " + totals[i], skin)).right().row();
        }
        if (party.size() > 8) {
            ScrollPane pane = new ScrollPane(members, skin);
            pane.setScrollingDisabled(true, false);
            details.add(pane).colspan(3).growX().height(138).padTop(8).row();
        } else {
            details.add(members).colspan(3).growX().padTop(8).row();
        }
        details.add(button("Pool Reagents", "spell-pool", () -> {
            int moved = magic.inventory.poolReagents(party);
            supplyOwner = magic.inventory.holder;
            refresh();
            status.setText("Transferred " + moved + " reagents to the Avatar.");
        })).colspan(3).growX().height(38).padTop(8);
        status.setText("Pool accessible reagents into the Avatar's inventory up to carrying capacity.");
    }

    private void cast() {
        if (cast.isDisabled()) {
            return;
        }
        if (SpellCatalog.targeted(selected)) {
            targeting = true;
            refresh();
        } else {
            commit(null);
        }
    }

    private void commit(ObjectEntry target) {
        String error = magic.cast(selected, target);
        if (error == null) {
            dismiss();
        } else {
            status.setText(error);
        }
    }

    void keyDown(int key) {
        if (key == Keys.ESCAPE) {
            if (targeting || ingredients) {
                select(selected);
            } else {
                dismiss();
            }
        } else if (key == Keys.LEFT) {
            select(selected - 8);
        } else if (key == Keys.RIGHT) {
            select(selected + 8);
        } else if (key == Keys.UP) {
            select(selected - 1);
        } else if (key == Keys.DOWN) {
            select(selected + 1);
        } else if (key >= Keys.NUM_1 && key <= Keys.NUM_8) {
            select(selected / 8 * 8 + key - Keys.NUM_1);
        } else if (key == Keys.ENTER || key == Keys.NUMPAD_ENTER) {
            cast();
        }
    }

    void open(Stage stage) {
        show(stage, null);
        centerOn(stage);
    }

    void centerOn(Stage stage) {
        setPosition(Math.round((stage.getWidth() - getWidth()) / 2), Math.round((stage.getHeight() - getHeight()) / 2));
    }

    private void disposeIcons() {
        for (ShapeRecord shape : icons) {
            if (shape != null) {
                shape.dispose();
            }
        }
    }

    void dismiss() {
        if (dismissed) {
            return;
        }
        dismissed = true;
        hide(null);
        disposeIcons();
        closed.run();
    }
}
