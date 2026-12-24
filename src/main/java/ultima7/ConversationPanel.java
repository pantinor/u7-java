package ultima7;

import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.InputEvent;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.*;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.scenes.scene2d.utils.ClickListener;
import com.badlogic.gdx.scenes.scene2d.utils.TextureRegionDrawable;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Disposable;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import ultima7.GameData.Frame;

final class ConversationPanel extends Table implements Disposable {

    private static final int TOPIC_BUTTON_HEIGHT = 36;
    private static final int TOPIC_GAP = 8;
    private static final int TOPIC_AREA_HEIGHT = 4 * TOPIC_BUTTON_HEIGHT + 3 * TOPIC_GAP;

    private final Skin skin;
    private final Stage stage;
    private final UsecodeScheduler scripts;
    private final UsecodeWorld world;
    private final Table messages = new Table(), controls = new Table();
    private final Table header = new Table(), overview = new Table();
    private final Cell<Table> topRow;
    private final PartyOverview party;
    private final Label section, speakerName;
    private final Image logPortrait = new Image();
    private final ScrollPane transcript, topics;
    private final Label state;
    private final Label advanceHint;
    private final Cell<Label> hintRow;
    private final TextButton close;
    private final TextButton.TextButtonStyle buttonStyle;
    private final GameData.Palette palette;
    private final ArrayDeque<String> announcements = new ArrayDeque<>();
    private final Image portrait = new Image();
    private final List<byte[]> faces;
    private final Map<Integer, Texture> portraits = new HashMap<>();
    private Usecode.Session session;
    private Dialog bookPicker;
    private boolean automatic;
    private boolean open;
    private TextField number;
    private ObjectEntry target;
    private boolean scrollToLatest;

    ConversationPanel(GameData.Palette palette, Skin skin, Stage stage, Path staticDir, UsecodeScheduler scripts, UsecodeWorld world) throws IOException {
        this.skin = skin;
        this.stage = stage;
        this.scripts = scripts;
        scripts.onSpeech(this::announce);
        this.world = world;
        this.palette = palette;
        faces = GameDataLoader.readFlex(ByteBuffer.wrap(Files.readAllBytes(staticDir.resolve("FACES.VGA"))).order(ByteOrder.LITTLE_ENDIAN));
        setName("conversation-panel");
        pad(20);
        top();
        state = label("", "font14");
        state.setColor(1, .58f, .5f, 1);
        state.setWrap(true);
        party = new PartyOverview(skin, world, id -> portraitTexture(id, 0));
        overview.add(party).growX().minWidth(0).row();
        section = GameFrame.headingLabel(skin, "");
        overview.add(GameFrame.heading(skin, section)).growX().padTop(20).row();
        logPortrait.setScaling(com.badlogic.gdx.utils.Scaling.fit);
        overview.add(logPortrait).left();

        header.add(portrait);
        Table caption = new Table();
        speakerName = GameFrame.headingLabel(skin, "");
        speakerName.setName("conversation-speaker");
        caption.add(speakerName).left().row();
        advanceHint = label("Click the text or press Enter or Space", "medium16");
        advanceHint.setWrap(true);
        hintRow = caption.add(advanceHint).growX();
        header.add(caption).growX().padRight(8);
        buttonStyle = new TextButton.TextButtonStyle(skin.get(TextButton.TextButtonStyle.class));
        buttonStyle.font = skin.getFont("hud18");
        buttonStyle.fontColor = GameFrame.TEXT;
        buttonStyle.overFontColor = GameFrame.GOLD;
        buttonStyle.up = skin.newDrawable("default-round", new Color(0x58534dff));
        buttonStyle.over = skin.newDrawable("default-round", new Color(0x7a6a53ff));
        buttonStyle.down = skin.newDrawable("default-round-down", new Color(0x4a4238ff));
        close = button("Close", this::close);
        close.setName("conversation-close");
        header.add(close).size(86, 36).right();
        header.row();
        header.add(new Image(skin.newDrawable("white", GameFrame.BRASS))).colspan(3).height(1).growX().padTop(16);
        topRow = add(overview).growX().minWidth(0).padBottom(16);
        row();
        messages.top().defaults().growX().left();
        messages.setTouchable(Touchable.enabled);
        messages.addListener(new ClickListener() {
            @Override
            public void clicked(InputEvent event, float x, float y) {
                advanceText();
            }
        });
        transcript = new ScrollPane(messages, skin);
        transcript.setName("conversation-transcript");
        transcript.setFadeScrollBars(false);
        transcript.setScrollingDisabled(true, false);
        add(transcript).grow().minHeight(80);
        row();
        controls.top().defaults().growX().space(TOPIC_GAP);
        topics = new ScrollPane(controls, skin);
        topics.setName("conversation-topics");
        topics.setFadeScrollBars(false);
        topics.setScrollingDisabled(true, false);
        add(topics).growX();
        refresh();
    }

    // Scripted speech shares the transcript without opening a modal session or pausing the clock.
    void announce(ObjectEntry speaker, String text) {
        if (open || text == null || text.isBlank()) {
            return;
        }
        boolean npc = speaker != null && speaker.npc != null;
        if (announcements.size() == 16) {
            announcements.removeFirst();
        }
        announcements.addLast(npc ? UsecodeWorld.name(speaker) + ": " + text : text);
        messages.clearChildren();
        for (String line : announcements) {
            message(line);
        }
        portrait.setDrawable(null);
        if (npc) {
            showPortrait(speaker, 0);
        }
        updateHeader();
        invalidateHierarchy();
        scrollToLatest = true;
    }

    boolean isOpen() {
        return open;
    }

    String heading() {
        if (!open) return "Party";
        return target != null && target.npc != null ? "Conversation" : "Interaction";
    }

    private void updateHeader() {
        if (open) {
            topRow.setActor(header);
            boolean hasPortrait = portrait.getDrawable() != null;
            header.getCell(portrait).size(hasPortrait ? 96 : 0).padRight(hasPortrait ? 16 : 0);
            hintRow.setActor(advanceHint.isVisible() ? advanceHint : null);
            String name = session == null ? "" : speakerLabel(session.speaker());
            speakerName.setText(name.isEmpty() ? speakerLabel(target) : name);
            return;
        }
        if (topRow.getActor() != overview) {
            topRow.setActor(overview);
            party.refresh();
        }
        boolean empty = !messages.hasChildren();
        section.setText(empty ? "Shortcuts" : "Messages");
        logPortrait.setDrawable(portrait.getDrawable());
        boolean hasPortrait = logPortrait.getDrawable() != null;
        overview.getCell(logPortrait).size(hasPortrait ? 72 : 0).padTop(hasPortrait ? 12 : 0);
        if (empty) {
            Table keys = new Table();
            keys.defaults().spaceRight(12).spaceBottom(14);
            shortcutRow(keys, "I", "Inventory", "Z", "Party stats");
            shortcutRow(keys, "B", "Spellbook", "T", "Torch");
            shortcutRow(keys, "E", "Open or close door", "Tab", "Highlight items");
            shortcutRow(keys, "Space", "Pause", "P", "Area view");
            shortcutRow(keys, "F2", "Save game", "F3", "Load game");
            shortcutRow(keys, "F5", "Quick save", "F9", "Quick load");
            messages.add(keys).growX();
        }
    }

    private void shortcutRow(Table keys, String left, String action, String right, String other) {
        shortcut(keys, left, action);
        shortcut(keys, right, other);
        keys.row();
    }

    private void shortcut(Table keys, String key, String action) {
        Label cap = new Label(key, new Label.LabelStyle(skin.getFont("medium16"), GameFrame.GOLD));
        cap.setAlignment(Align.center);
        cap.getStyle().background = skin.newDrawable("default-round", new Color(0x615951ff));
        keys.add(cap).size(56, 28);
        keys.add(label(action, "hud18")).left().growX().uniformX();
    }

    void start(ObjectEntry actor) {
        if (open && target == actor && session != null
                && session.waiting() != Usecode.Wait.DONE && session.waiting() != Usecode.Wait.ERROR) {
            return;
        }
        present(actor, scripts.interact(actor), false);
    }

    boolean targeting() {
        return open && session != null && session.waiting() == Usecode.Wait.TARGET;
    }

    ObjectEntry targetSource() {
        return targeting() ? target : null;
    }

    void selectTarget(Object result) {
        if (targeting() && session.selectTarget(result)) refresh();
    }

    Usecode.Session reading() {
        if (!open || session == null) return null;
        return session.waiting() == Usecode.Wait.BOOK || session.waiting() == Usecode.Wait.SIGN ? session : null;
    }

    void finishReading() {
        if (reading() != null) {
            session.advance();
            refresh();
        }
    }

    boolean requiresResponse() {
        return session != null && (session.arrestPending() || automatic && session.waiting() == Usecode.Wait.TEXT);
    }

    void present(ObjectEntry actor, Usecode.Session session, boolean automatic) {
        this.automatic = automatic;
        target = actor;
        number = null;
        open = true;
        this.session = session;
        refresh();
    }

    boolean choosingBook() {
        return bookPicker != null;
    }

    private void pickBook(int index) {
        if (choosingBook() && session.selectSpellbook(index)) {
            hideBookPicker();
            refresh();
        }
    }

    private void hideBookPicker() {
        if (bookPicker != null) {
            bookPicker.hide(null);
            bookPicker = null;
        }
    }

    private void showBookPicker() {
        int spell = session.purchaseSpell();
        bookPicker = new Dialog("", skin, "dialog");
        bookPicker.setName("merchant-books");
        bookPicker.setModal(true);
        bookPicker.setMovable(false);
        bookPicker.getTitleTable().setVisible(false);
        bookPicker.setBackground(skin.newDrawable("white", new Color(0x302e2bff)));
        bookPicker.pad(22);
        Table body = bookPicker.getContentTable();
        body.add(new Label("Learn " + SpellCatalog.NAMES[spell], skin, "default-24")).padBottom(14).row();
        Table rows = new Table();
        List<ObjectEntry> books = session.purchaseBooks();
        for (int i = 0; i < books.size(); i++) {
            int index = i;
            ObjectEntry book = books.get(i);
            boolean known = book.spellbook.knows(spell);
            String shortcut = i < 9 ? (i + 1) + ".   " : "";
            String text = shortcut + SpellCasting.bookLabel(book, i) + (known ? "   (already learned)" : "");
            TextButton option = button(text, () -> pickBook(index));
            option.setName("merchant-book-" + i);
            option.setDisabled(known);
            rows.add(option).growX().height(40).padBottom(5).row();
        }
        ScrollPane list = new ScrollPane(rows, skin);
        list.setScrollingDisabled(true, false);
        list.setFadeScrollBars(false);
        body.add(list).width(Math.min(420, stage.getWidth() - 60))
                .height(Math.min(45 * books.size(), stage.getHeight() * .55f)).row();
        TextButton cancel = button("Cancel", () -> pickBook(-1));
        cancel.setName("merchant-cancel");
        body.add(cancel).width(140).height(36).padTop(10);
        bookPicker.show(stage, null);
        stage.setScrollFocus(list);
    }

    void close() {
        if (requiresResponse()) {
            return;
        }
        if (choosingBook()) {
            pickBook(-1);
            return;
        }
        if (targeting()) {
            selectTarget(0);
            return;
        }
        if (automatic && UsecodeWorld.isBed(target) && session != null && session.waiting() == Usecode.Wait.NUMBER) {
            session.number(0);
            number = null;
            stage.setKeyboardFocus(null);
            refresh();
            return;
        }
        if (session != null && session.waiting() != Usecode.Wait.DONE) {
            session.interrupted();
        }
        endSession();
        refresh();
    }

    private void endSession() {
        hideBookPicker();
        open = false;
        automatic = false;
        session = null;
        target = null;
        number = null;
        if (stage.getScrollFocus() == transcript || stage.getScrollFocus() == topics) {
            stage.setScrollFocus(null);
        }
        if (stage.getKeyboardFocus() != null && stage.getKeyboardFocus().isDescendantOf(this)) {
            stage.setKeyboardFocus(null);
        }
    }

    void fit(Rectangle bounds) {
        if (bookPicker != null) bookPicker.setPosition(stage.getWidth() / 2, stage.getHeight() / 2, Align.center);
        if (getWidth() != bounds.width || getHeight() != bounds.height) {
            scrollToLatest = true;
        }
        setBounds(bounds.x, bounds.y, bounds.width, bounds.height);
        setVisible(bounds.width > 100 && bounds.height > 150);
        float limit = session != null && session.waiting() == Usecode.Wait.NUMBER
                ? Math.min(210, Math.max(120, bounds.height * .3f))
                : TOPIC_AREA_HEIGHT;
        float height = Math.min(limit, controls.getPrefHeight());
        if (getCell(topics).getPrefHeight() != height) {
            getCell(topics).height(height).padTop(height > 0 ? 16 : 0);
            invalidateHierarchy();
        }
    }

    @Override
    public void draw(Batch batch, float parentAlpha) {
        // Measure wrapping with the current panel size before finding the end.
        validate();
        if (scrollToLatest) {
            transcript.validate();
            transcript.setScrollPercentY(1);
            transcript.updateVisualScroll();
            scrollToLatest = false;
        }
        super.draw(batch, parentAlpha);
    }

    private void advanceText() {
        if (session != null && session.waiting() == Usecode.Wait.TEXT) {
            session.advance();
            refresh();
        }
    }

    boolean keyDown(int key) {
        if (!open) {
            return false;
        }
        if (choosingBook()) {
            if (key == Keys.ESCAPE) pickBook(-1);
            else if (key >= Keys.NUM_1 && key <= Keys.NUM_9) pickBook(key - Keys.NUM_1);
            return true;
        }
        if (key == Keys.ESCAPE) {
            close();
            return true;
        }
        if (number != null) {
            if (key == Keys.ENTER || key == Keys.NUMPAD_ENTER) {
                submitNumber();
                return true;
            }
            return false;
        }
        if (key == Keys.ENTER || key == Keys.SPACE) {
            if (session == null || session.waiting() == Usecode.Wait.DONE || session.waiting() == Usecode.Wait.ERROR) {
                close();
            } else {
                advanceText();
            }
            return true;
        }
        if (key >= Keys.NUM_1 && key <= Keys.NUM_9 && session != null) {
            int index = key - Keys.NUM_1;
            if (index < session.choices().size()) {
                choose(session.choices().get(index));
            }
            return true;
        }
        return false;
    }

    private Label label(String text, String font) {
        return new Label(text, new Label.LabelStyle(skin.getFont(font), GameFrame.TEXT));
    }

    private TextButton button(String text, Runnable action) {
        TextButton button = new TextButton(text, buttonStyle);
        button.getLabel().setWrap(true);
        button.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent e, Actor actor) {
                action.run();
            }
        });
        return button;
    }

    private void message(String text) {
        Label body = label(text, text.startsWith("> ") ? "bold24" : "font24");
        if (text.startsWith("> ")) body.setColor(GameFrame.GOLD);
        body.setWrap(true);
        body.setAlignment(Align.topLeft);
        messages.add(body).growX().padBottom(16);
        messages.row();
    }

    private void choose(String text) {
        session.choose(text);
        refresh();
    }

    private void submitNumber() {
        try {
            if (session.number(Integer.parseInt(number.getText()))) {
                stage.setKeyboardFocus(null);
                number = null;
                refresh();
                return;
            }
        } catch (NumberFormatException ignored) {
        }
        state.setText("Invalid amount (" + session.minimum() + "–" + session.maximum() + ", step " + session.step() + ").");
    }

    private void refresh() {
        // Batch speech until the next prompt. Keep manual advance as a fallback
        // for unusually long or looping scripts so they cannot block the UI.
        for (int i = 0; i < 64 && session != null && session.waiting() == Usecode.Wait.TEXT; i++) {
            session.advance();
        }
        announcements.clear();
        messages.clearChildren();
        controls.clearChildren();
        portrait.setDrawable(null);
        state.setText("");
        advanceHint.setVisible(session != null && session.waiting() == Usecode.Wait.TEXT);
        close.setVisible(open && !requiresResponse());
        if (open && session == null) {
            message("This character has no conversation script.");
        } else if (open) {
            for (int n = 0; n < session.transcript().size(); n++) {
                String text = session.transcript().get(n);
                Object speaker = session.speakerAt(n);
                if (!text.startsWith("> ") && world.faceActor(speaker) != target) {
                    String name = speakerLabel(speaker);
                    if (!name.isEmpty()) {
                        messages.add(label(name, "medium16")).growX().padBottom(3);
                        messages.row();
                    }
                }
                message(text);
            }
            if (session.speaker() != target || target == null || target.npc != null) {
                showPortrait(session.speaker(), session.faceFrame());
            }
            switch (session.waiting()) {
                case SPELLBOOK:
                    showBookPicker();
                    break;
                case TARGET:
                    message("Choose a target on the map or press I for inventory. Escape cancels.");
                    break;
                case CHOICE:
                    int index = 0;
                    for (String choice : session.choices()) {
                        String shortcut = index < 9 ? (index + 1) + ". " : "";
                        TextButton option = button(shortcut + choice, () -> choose(choice));
                        option.setName("conversation-choice-" + choice);
                        controls.add(option).growX().uniformX().minWidth(0).minHeight(TOPIC_BUTTON_HEIGHT);
                        if (++index % 2 == 0) {
                            controls.row();
                        }
                    }
                    if (index % 2 != 0) {
                        controls.add().growX().uniformX().minWidth(0);
                    }
                    break;
                case NUMBER:
                    Label prompt = label("Amount (" + session.minimum() + "–" + session.maximum() + ")", "medium16");
                    controls.add(prompt).growX();
                    controls.row();
                    number = new TextField(Integer.toString(session.initial()), skin);
                    number.setName("conversation-number");
                    number.setTextFieldFilter(new TextField.TextFieldFilter.DigitsOnlyFilter());
                    controls.add(number).growX().height(36);
                    controls.row();
                    controls.add(state).growX();
                    controls.row();
                    controls.add(button("Confirm", this::submitNumber)).growX().height(36);
                    controls.row();
                    stage.setKeyboardFocus(number);
                    number.selectAll();
                    break;
                case ERROR:
                    message("This conversation reached a game action that is not supported yet.\n" + session.error());
                    break;
                case DONE:
                    if (automatic) {
                        // Release the game without clearing the lines we just displayed.
                        endSession();
                        close.setVisible(false);
                    } else {
                        message("Conversation ended.");
                    }
                    break;
                default:
                    break;
            }
        }
        updateHeader();
        invalidateHierarchy();
        scrollToLatest = true;
        topics.setScrollY(0);
        topics.updateVisualScroll();
    }

    private String speakerLabel(Object speaker) {
        // These usecode portrait numbers are independent of the NPC roster.
        if (speaker instanceof Number) {
            int face = Math.abs(Usecode.integer(speaker));
            if (face == 277) return "The Guardian";
            if (face == 284) return "The Time Lord";
        }
        ObjectEntry actor = world.faceActor(speaker);
        return actor != null && actor.npc != null ? UsecodeWorld.name(actor) : "";
    }

    private void showPortrait(Object speaker, int frame) {
        ObjectEntry actor = world.actor(speaker);
        int shape = actor != null && actor.npc != null ? actor.npc.id : Math.abs(Usecode.integer(speaker));
        if (shape == 356) {
            shape = 0;
        }
        Texture texture = portraitTexture(shape, frame);
        if (texture != null) {
            portrait.setDrawable(new TextureRegionDrawable(new TextureRegion(texture)));
            portrait.setScaling(com.badlogic.gdx.utils.Scaling.fit);
        }
    }

    Texture portraitTexture(int shape, int frame) {
        if (shape < 0 || shape >= faces.size() || faces.get(shape) == null || faces.get(shape).length == 0) {
            return null;
        }
        int key = shape << 16 | frame & 65535;
        Texture texture = portraits.get(key);
        if (texture == null) {
            byte[] data = faces.get(shape);
            ShapeRecord face = new ShapeRecord(shape, 0, data.length, data);
            face.decodeFrames();
            try {
                if (frame < 0 || frame >= face.frames.length) {
                    return null;
                }
                Frame image = face.frames[frame];
                for (int y = 0; y < image.height; y++) {
                    for (int x = 0; x < image.width; x++) {
                        image.bi.drawPixel(x, y, palette.rgb(image.pixels.get(y * image.width + x) & 255));
                    }
                }
                texture = new Texture(image.bi);
                portraits.put(key, texture);
            } finally {
                for (Frame image : face.frames) {
                    image.bi.dispose();
                }
            }
        }
        return texture;
    }

    @Override
    public void dispose() {
        endSession();
        for (Texture texture : portraits.values()) {
            texture.dispose();
        }
        portraits.clear();
        remove();
    }
}
