package ultima7;

import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import java.util.function.IntFunction;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.*;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.scenes.scene2d.utils.Drawable;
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
    private static final Color UNKNOWN_ICON = new Color(0x828996ff);
    private final Drawable rowNormal, rowHover, outline;
    private static final Color GREEN = new Color(0xace2abff);
    private static final Color RED = new Color(0xff9788ff);
    private final Skin skin;
    private final Table tabs = new Table();
    private final List<ObjectEntry> books;
    private final int[] selections;
    private int active;
    private SpellCasting magic;
    private final Runnable closed;
    private final ShapeRecord[] icons = new ShapeRecord[8];
    private final Table circles = new Table(), spells = new Table(), details = new Table();
    private final Label status;
    private final Table casterHeader = new Table();
    private final IntFunction<Texture> portraits;
    private final TextButton cast, supplies, combatSpell;
    private int selected;
    private boolean ingredients, targeting, dismissed;
    private ObjectEntry supplyOwner;
    private CombatControls tactics;

    SpellbookDialog(GameData game, Skin skin, Inventory inventory, UsecodeWorld world, UsecodeScheduler scripts,
            List<ObjectEntry> books, IntFunction<Texture> portraits, Runnable closed) throws IOException {
        super("", skin, "dialog");
        this.books = books;
        this.portraits = portraits;
        magic = new SpellCasting(inventory, world, scripts, books.get(0));
        selections = new int[books.size()];
        for (int i = 0; i < books.size(); i++) {
            selections[i] = initialSpell(books.get(i).spellbook);
        }
        this.skin = skin;
        rowNormal = skin.newDrawable("white", new Color(0x373732ff));
        rowHover = skin.newDrawable("white", new Color(0x494944ff));
        outline = skin.newDrawable("white", Color.CYAN);
        this.closed = closed;
        supplyOwner = magic.inventory.holder;
        selected = selections[0];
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
        body.add(heading("Spellbook")).left();
        body.add(casterHeader).colspan(2).right().row();
        body.add(tabs).colspan(3).growX().height(34).padTop(8).row();
        for (Table panel : new Table[]{circles, spells, details}) {
            panel.top().pad(10);
            panel.setBackground(skin.newDrawable("white", new Color(0x373732ff)));
        }
        body.add(circles).width(188).height(492).padTop(14);
        body.add(spells).width(190).height(492).pad(14, 10, 0, 10);
        body.add(details).width(518).height(492).padTop(14).row();
        status = new Label("", skin);
        status.setName("spell-status");
        status.setWrap(true);
        body.add(status).colspan(3).growX().height(44).row();
        cast = button("Cast", "spell-cast", this::cast);
        supplies = button("Reagents", "spell-reagents", () -> {
            ingredients = !ingredients;
            targeting = false;
            refresh();
        });
        combatSpell = button("Set Combat Spell", "spell-combat", () -> {
            Spellbook book = magic.book.spellbook;
            book.bookmark = book.combatSpell() == selected ? -1 : selected;
            refresh();
        });
        for (TextButton action : new TextButton[]{cast, combatSpell, supplies, button("Close", "spell-close", this::dismiss)}) {
            getButtonTable().add(action).width(200).height(40).pad(4);
        }
    }

    private static int initialSpell(Spellbook book) {
        if (book.combatSpell() >= 0) {
            return book.combatSpell();
        }
        for (int id = 0; id < 72; id++) {
            if (book.knows(id) && SpellCatalog.supported(id)) {
                return id;
            }
        }
        return 0;
    }

    private void switchBook(int index) {
        selections[active] = selected;
        active = Math.floorMod(index, books.size());
        magic = new SpellCasting(magic.inventory, magic.world, magic.scripts, books.get(active));
        supplyOwner = magic.inventory.holder;
        casterHeader.clearChildren();
        Texture face = portraits.apply(supplyOwner.npc.id);
        if (face != null) {
            Image image = new Image(face);
            image.setName("spell-caster-portrait");
            image.setScaling(Scaling.fit);
            casterHeader.add(image).size(48).padRight(12);
        }
        int[] stats = magic.world.actorProperties(supplyOwner);
        Label caster = new Label(magic.casterName() + "     Mana " + stats[5] + " / " + stats[6]
                + "     Level " + Progression.level(stats[8]), skin, "section");
        caster.setName("spell-caster");
        casterHeader.add(caster);
        tabs.clearChildren();
        tabs.left();
        int start = Math.max(0, Math.min(active - 1, books.size() - 4));
        for (int i = start; i < Math.min(start + 4, books.size()); i++) {
            int slot = i;
            TextButton tab = button(SpellCasting.bookLabel(books.get(i), i), "spell-tab-" + i, () -> switchBook(slot));
            if (i == active) {
                tab.setColor(GOLD);
                tab.setDisabled(true);
            }
            tabs.add(tab).width(178).growY().padRight(6);
        }
        if (books.size() > 1) {
            tabs.add(new Label("PgUp / PgDn", skin)).expandX().right();
        }
        select(selections[active]);
    }

    private Label heading(String text) {
        Label label = new Label(text, skin, "default-24");
        label.setColor(GOLD);
        return label;
    }

    private TextButton button(String text, String name, Runnable action) {
        TextButton button = new TextButton(text, skin);
        onPress(button, name, action);
        return button;
    }

    private void onPress(Button button, String name, Runnable action) {
        button.setName(name);
        button.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                if (!dismissed && !button.isDisabled()) {
                    action.run();
                }
            }
        });
    }

    private Table spellRow(GameData.Frame frame, int id) {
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
        Table row = new Table();
        row.setName("spell-" + id);
        row.setTouchable(Touchable.enabled);
        Image image = new Image(icon) {
            @Override
            public void draw(Batch batch, float parentAlpha) {
                super.draw(batch, parentAlpha);
                if (id != selected) {
                    return;
                }
                // Draw outside the cropped artwork, independent of the icon tint.
                float previous = batch.getPackedColor();
                batch.setColor(1, 1, 1, parentAlpha);
                float x = getX() + getImageX(), y = getY() + getImageY();
                float w = getImageWidth(), h = getImageHeight();
                outline.draw(batch, x - 2, y - 2, w + 4, 2);
                outline.draw(batch, x - 2, y + h, w + 4, 2);
                outline.draw(batch, x - 2, y, 2, h);
                outline.draw(batch, x + w, y, 2, h);
                batch.setPackedColor(previous);
            }
        };
        if (!magic.book.spellbook.knows(id)) {
            image.setColor(UNKNOWN_ICON);
        }
        image.setTouchable(Touchable.disabled);
        row.add(image).size(icon.getRegionWidth() * 2, icon.getRegionHeight() * 2);
        if (magic.book.spellbook.combatSpell() == id) {
            Label mark = new Label("Auto", skin);
            mark.setColor(GOLD);
            mark.setName("spell-auto-" + id);
            row.add(mark).padLeft(8);
        }
        row.setBackground(rowNormal);
        row.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                select(id);
            }

            @Override
            public void enter(InputEvent event, float x, float y, int pointer, Actor from) {
                if (id != selected) {
                    row.setBackground(rowHover);
                }
            }

            @Override
            public void exit(InputEvent event, float x, float y, int pointer, Actor to) {
                row.setBackground(rowNormal);
            }
        });
        return row;
    }

    private void select(int id) {
        selected = Math.floorMod(id, 72);
        targeting = ingredients = false;
        refresh();
    }

    private enum SpellState {
        UNKNOWN(0x252522ff, "Not learned in this book"),
        UNSUPPORTED(0x484846ff, "Learned, casting not yet supported"),
        MISSING(0x603636ff, "Missing reagents"),
        LOW_MANA(0x304b63ff, "Not enough mana"),
        BLOCKED(0x484846ff, "Cannot cast"),
        READY(0x373732ff, "Ready to cast");

        final Color background;
        final String label;

        SpellState(int rgba, String label) {
            background = new Color(rgba);
            this.label = label;
        }
    }

    void queueWith(CombatControls controls) {
        tactics = controls;
        cast.setText("Queue cast");
    }

    private SpellState spellState(int id, int[] counts, int mana) {
        if (!magic.book.spellbook.knows(id)) {
            return SpellState.UNKNOWN;
        }
        if (!SpellCatalog.supported(id) || !magic.scripts.hasSpell(id)) {
            return SpellState.UNSUPPORTED;
        }
        if (SpellCasting.mixes(id, counts) == 0) {
            return SpellState.MISSING;
        }
        if (mana < id / 8) {
            return SpellState.LOW_MANA;
        }
        return magic.blocked(id, counts) == null ? SpellState.READY : SpellState.BLOCKED;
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
        for (int i = 0; i < 8; i++) {
            int id = circle * 8 + i;
            spells.add(spellRow(icons[i].frames[circle], id)).grow().spaceBottom(2).row();
        }
        String reason = magic.blocked(selected, counts);
        cast.setDisabled(reason != null || targeting || ingredients);
        int chosen = book.combatSpell();
        combatSpell.setText(chosen == selected ? "Clear Combat Spell" : "Set Combat Spell");
        combatSpell.setDisabled(targeting || ingredients || !SpellCatalog.offensive(selected)
                || !book.knows(selected) || !magic.scripts.hasSpell(selected));
        supplies.setText(ingredients ? "Back to spell" : "Reagents");
        status.setText(reason == null ? "Ready to cast.  Use arrows to browse and 1–8 to select." : reason);
        if (chosen >= 0 && !ingredients) {
            ObjectEntry owner = Inventory.outermost(magic.book);
            SpellCasting activeBook = magic.world.combatBook(owner);
            boolean equipped = activeBook != null && activeBook.book == magic.book;
            String hint = equipped ? (activeBook.readyForCombat() ? "Auto-cast ready" : "Auto-cast unavailable")
                    : activeBook == null ? "Equip this book in either hand to auto-cast"
                            : "The book in the weapon hand takes priority";
            status.setText("Combat spell   " + SpellCatalog.NAMES[chosen] + "     •     " + hint);
        }
        if (targeting && SpellCatalog.offensive(selected)) {
            showOpponents();
        } else if (targeting) {
            showPartyTargets();
        } else if (ingredients) {
            showSupplies();
        } else {
            showSpell(counts, stats, reason);
        }
        invalidateHierarchy();
    }

    private void showPartyTargets() {
        details.add(heading("Choose a target for " + SpellCatalog.NAMES[selected])).padBottom(12).row();
        boolean revive = selected == SpellCatalog.RESURRECT;
        List<ObjectEntry> targets = revive ? magic.world.deadPartyNear(magic.inventory.holder) : magic.world.partyMembers();
        Table grid = new Table().top();
        grid.defaults().uniformX().growX().minWidth(0).height(86).space(8);
        Button.ButtonStyle style = new Button.ButtonStyle();
        style.up = skin.newDrawable("default-round", new Color(0x48453fff));
        style.over = skin.newDrawable("default-round", new Color(0x82704eff));
        style.down = skin.newDrawable("default-round-down", new Color(0x695331ff));
        style.disabled = skin.newDrawable("default-round", new Color(0x30302fff));
        for (ObjectEntry member : targets) {
            Button target = new Button(style);
            onPress(target, "spell-target-" + member.npc.id, () -> commit(member));
            target.setDisabled(!revive && magic.world.isDead(member));
            PartyOverview.Member card = new PartyOverview.Member(skin, member, portraits.apply(member.npc.id), selected);
            card.update(magic.world);
            target.pad(10);
            target.add(card).grow().minWidth(0);
            grid.add(target);
            if (grid.getChildren().size % 2 == 0) grid.row();
        }
        if (targets.size() % 2 != 0) grid.add();
        if (targets.size() > 8) {
            ScrollPane scroll = new ScrollPane(grid, skin);
            scroll.setScrollingDisabled(true, false);
            details.add(scroll).grow().row();
        } else {
            details.add(grid).grow().row();
        }
        Table actions = new Table();
        if (selected == SpellCatalog.AWAKEN) {
            actions.add(button("Other target", "spell-other-target", this::aimOnMap)).size(150, 36).padRight(8);
        }
        actions.add(button("Cancel", "spell-cancel", () -> select(selected))).size(132, 36);
        details.add(actions).padTop(12).row();
        status.setText(targets.isEmpty() ? "No fallen companions nearby. Place their body on the ground."
                : "Esc cancels without spending mana or reagents.");
    }

    private void showOpponents() {
        details.add(heading("Choose an opponent")).padBottom(8).row();
        ObjectEntry caster = magic.inventory.holder;
        Table rows = new Table().top();
        for (ObjectEntry foe : magic.opponents()) {
            int dx = ActorMotion.x(foe) - ActorMotion.x(caster), dy = ActorMotion.y(foe) - ActorMotion.y(caster);
            String direction = (dy < 0 ? "N" : dy > 0 ? "S" : "") + (dx < 0 ? "W" : dx > 0 ? "E" : "");
            int distance = CombatAI.distance(caster, foe);
            String label = UsecodeWorld.name(foe) + "    " + distance + (distance == 1 ? " tile " : " tiles ") + direction
                    + "    HP " + magic.world.health(foe);
            rows.add(button(label, "spell-target-" + foe.npc.id, () -> commit(foe))).growX().height(36).padBottom(4).row();
        }
        if (rows.getChildren().size == 0) {
            rows.add(new Label("No visible opponents in range.", skin));
        }
        ScrollPane scroll = new ScrollPane(rows, skin);
        scroll.setScrollingDisabled(true, false);
        details.add(scroll).grow().row();
        details.add(button("Cancel", "spell-cancel", () -> select(selected))).height(36).row();
        status.setText("Range   " + SpellCatalog.COMBAT_RANGE + " tiles.   Esc cancels without spending mana or reagents.");
    }

    private void showSpell(int[] counts, int[] stats, String reason) {
        int circle = selected / 8;
        details.add(heading(SpellCatalog.NAMES[selected])).colspan(3).row();
        details.add(new Label(magic.scripts.incantation(selected), skin, "section")).colspan(3).padBottom(10).row();
        SpellState state = spellState(selected, counts, stats[5]);
        Label availability = new Label(state == SpellState.BLOCKED ? reason : state.label, skin);
        availability.setName("spell-availability");
        availability.setAlignment(com.badlogic.gdx.utils.Align.center);
        Label.LabelStyle style = new Label.LabelStyle(availability.getStyle());
        style.background = skin.newDrawable("white", state.background);
        availability.setStyle(style);
        details.add(availability).colspan(3).growX().height(28).padBottom(6).row();
        Label text = new Label(SpellCatalog.DESCRIPTIONS[selected], skin);
        text.setName("spell-description");
        text.setWrap(true);
        details.add(text).colspan(3).growX().minHeight(52).padBottom(8).row();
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
        String value = reason != null ? "0" : circle == 0 ? "Unlimited" : Integer.toString(available);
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
            status.setText("Transferred " + moved + " reagents to " + magic.casterName() + ".");
        })).colspan(3).growX().height(38).padTop(8);
        status.setText("Pool accessible reagents into " + magic.casterName() + "'s inventory up to carrying capacity.");
    }

    java.util.function.BiConsumer<SpellCasting, Integer> chooseWorldTarget;

    private void aimOnMap() {
        dismiss();
        chooseWorldTarget.accept(magic, selected);
    }

    private void cast() {
        if (cast.isDisabled()) {
            return;
        }
        if (SpellCatalog.worldTarget(selected)) {
            aimOnMap();
        } else if (SpellCatalog.targeted(selected)) {
            targeting = true;
            refresh();
        } else {
            commit(null);
        }
    }

    private void commit(ObjectEntry target) {
        if (tactics != null && tactics.paused()) {
            tactics.queueSpell(magic, selected, target);
            dismiss();
            return;
        }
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
        } else if (books.size() > 1 && (key == Keys.PAGE_UP || key == Keys.PAGE_DOWN)) {
            switchBook(active + (key == Keys.PAGE_UP ? -1 : 1));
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

    void open(Stage stage, int initial) {
        switchBook(initial);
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
