package ultima7;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.ScreenAdapter;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.Texture.TextureFilter;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.PixmapPacker;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator.FreeTypeFontParameter;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Container;
import com.badlogic.gdx.scenes.scene2d.ui.Cell;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.scenes.scene2d.ui.Stack;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.Array;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.function.Consumer;

final class StartScreen extends ScreenAdapter {

    @FunctionalInterface
    interface Start {

        void open(Path directory, Path save) throws IOException;
    }

    private static final String TITLE = "Ultima VII";
    private static final String SUBTITLE = "The Black Gate and the Forge of Virtue";
    private static final Color GOLD = new Color(0xffda91ff);

    private final Start startGame;
    private final Consumer<Path> replay;
    private Container<TextButton> replayButton;
    private Cell<Stack> footer;
    private boolean footerShown;
    private final Stage stage;
    private final Skin skin;
    private final Group artwork = new Group();
    private final TextField directory;
    private final Label message;
    private SaveGameDialog saves;
    private Path pendingGame;
    private boolean loadingShown;

    StartScreen(Start startGame, Path initialDirectory, Stage stage, Skin skin, Texture splash, String notice) {
        this(startGame, initialDirectory, stage, skin, splash, notice, null);
    }

    StartScreen(Start startGame, Path initialDirectory, Stage stage, Skin skin, Texture splash, String notice,
            Consumer<Path> replay) {
        this.startGame = startGame;
        this.replay = replay;
        this.stage = stage;
        this.skin = skin;

        artwork.setSize(splash.getWidth(), splash.getHeight());
        Image background = new Image(splash);
        background.setName("start-splash");
        background.setTouchable(Touchable.disabled);
        artwork.addActor(background);
        addTitles();

        directory = directoryField(initialDirectory);
        message = new Label(notice, skin);
        message.setName("start-message");
        message.setFontScale(.9f);
        message.setWrap(true);
        message.setAlignment(Align.center);
        artwork.addActor(menu());
        stage.addActor(artwork);
    }

    private Table menu() {

        Table menu = new Table();

        // The painted opening is centered at (1014, 768) from the top left.
        // Keep the controls clear of the corner ornaments and both center tips.
        menu.setBounds(849, artwork.getHeight() - 840, 330, 144);

        Table heading = new Table();
        var rule = skin.newDrawable("white", GOLD);
        Label label = new Label("STATIC Directory", new Label.LabelStyle(skin.getFont("medium24"), GOLD));
        label.setName("start-directory-label");
        label.setFontScale(.88f);
        heading.add(new Image(rule)).growX().height(1);
        heading.add(label).padLeft(16).padRight(16);
        heading.add(new Image(rule)).growX().height(1);
        menu.add(heading).colspan(2).growX().height(24).padBottom(4).row();
        menu.add(directory).colspan(2).growX().height(30).padBottom(8).row();

        TextButton.TextButtonStyle style = new TextButton.TextButtonStyle();
        style.font = skin.getFont("medium24");
        style.fontColor = GOLD;
        style.overFontColor = Color.WHITE;
        style.up = skin.newDrawable("default-round", new Color(0x624d43ff));
        style.over = skin.newDrawable("default-round", new Color(0x947357ff));
        style.down = skin.newDrawable("default-round-down", new Color(0x49392fff));
        menu.add(button("New Game", "start-new-game", style, this::newGame)).growX().uniformX().height(35).padRight(5);
        menu.add(button("Load Game", "load-existing-game", style, this::loadGame)).growX().uniformX().height(35).padLeft(5).row();
        Stack bottom = new Stack(message);
        if (replay != null) {
            replayButton = button("Replay Ending", "start-replay", style, root -> Gdx.app.postRunnable(() -> replay.accept(root)));
            directory.addListener(new ChangeListener() {
                @Override public void changed(ChangeEvent event, Actor actor) {
                    if (pendingGame == null) message.setText("");
                }
            });
            bottom.add(replayButton);
        }
        footer = menu.add(bottom).colspan(2).growX().height(0);
        updateFooter();
        return menu;
    }

    private void updateFooter() {
        boolean notice = !message.getText().isEmpty();
        if (replayButton != null) replayButton.setVisible(!notice);
        boolean show = notice || replayButton != null;
        if (show != footerShown) {
            footerShown = show;
            footer.height(show ? 36 : 0).padTop(show ? 7 : 0);
            footer.getTable().invalidateHierarchy();
        }
    }

    private TextField directoryField(Path initialDirectory) {
        var style = new TextField.TextFieldStyle(skin.get("default-16", TextField.TextFieldStyle.class));
        style.font = skin.getFont("hud18");
        style.background = skin.newDrawable("textfield", new Color(0x515375ff));
        style.background.setPadding(3, 12, 3, 12);
        style.focusedBackground = skin.newDrawable("textfield", new Color(0x989dccff));
        style.focusedBackground.setPadding(style.background);
        TextField field = new TextField(initialDirectory.toString(), style);
        field.setName("start-static-directory");
        field.setOnlyFontChars(false);
        return field;
    }

    private Container<TextButton> button(String text, String name, TextButton.TextButtonStyle style, Consumer<Path> action) {
        TextButton button = new TextButton(text, style);
        button.getLabel().setFontScale(.88f);
        button.setName(name);
        button.addListener(new ChangeListener() {
            @Override
            public void changed(ChangeEvent event, Actor actor) {
                if (pendingGame != null || saves != null) {
                    return;
                }
                Path root = selectedDirectory();
                if (root != null) {
                    action.accept(root);
                }
            }
        });
        var trim = skin.newDrawable("white", new Color(0xc29354ff));
        return new Container<>(button).background(trim).pad(1).fill();
    }

    private void newGame(Path root) {
        pendingGame = root;
        message.setText("Loading Britannia...");
    }

    private void loadGame(Path root) {
        saves = new SaveGameDialog(stage, skin, save -> startGame.open(root, save), () -> saves = null);
    }

    private Path selectedDirectory() {
        String text = directory.getText().strip();
        try {
            Path root = Path.of(text);
            if (!text.isEmpty() && Files.isRegularFile(root.resolve("INITGAME.DAT"))) {
                message.setText("");
                stage.setKeyboardFocus(null);
                return root;
            }
            message.setText("Choose the Ultima VII STATIC folder\ncontaining INITGAME.DAT.");
        } catch (InvalidPathException invalid) {
            message.setText("Enter a valid path to the Ultima VII STATIC folder.");
        }
        stage.setKeyboardFocus(directory);
        directory.selectAll();
        return null;
    }

    private void addTitles() {
        if (!skin.has("splashTitle", BitmapFont.class)) {
            skin.add("splashTitle", createTitleFont());
        }
        BitmapFont font = skin.getFont("splashTitle");
        Label title = new Label(TITLE, new Label.LabelStyle(font, Color.WHITE));
        title.setFontScale(780 / title.getPrefWidth(), 126 / font.getCapHeight());
        title.setSize(780, 126);
        addLine(title, "start-title", 119);

        Label subtitle = new Label(SUBTITLE, new Label.LabelStyle(skin.getFont("splashSubtitle"), new Color(0xd4e2ffff)));
        subtitle.setFontScale(.84f);
        subtitle.pack();
        addLine(subtitle, "start-subtitle", 226);
    }

    private void addLine(Label line, String name, int centerY) {
        line.setName(name);
        line.setTouchable(Touchable.disabled);
        line.setPosition(936, artwork.getHeight() - centerY, Align.center);
        artwork.addActor(line);
    }

    private static BitmapFont createTitleFont() {
        FreeTypeFontGenerator generator = new FreeTypeFontGenerator(Gdx.files.classpath("fonts/ultima.ttf"));
        FreeTypeFontParameter params = new FreeTypeFontParameter();
        params.characters = TITLE;
        params.size = 246;
        params.spaceX = 9;
        params.borderWidth = 3.5f;
        params.shadowOffsetY = 5;
        params.color = Color.RED;
        params.borderColor = Color.GREEN;
        params.shadowColor = new Color(0x000000bb);
        params.packer = new PixmapPacker(1024, 1024, Pixmap.Format.RGBA8888, 2, false);
        try {
            var data = generator.generateData(params);
            data.getGlyph(' ').xadvance = 36;
            BitmapFont.Glyph cap = data.getGlyph('U');
            TITLE.chars().distinct().filter(c -> c != ' ').forEach(c -> {
                BitmapFont.Glyph glyph = data.getGlyph((char) c);
                Pixmap page = params.packer.getPages().get(glyph.page).getPixmap();
                shade(page, glyph, cap);
            });
            Array<TextureRegion> pages = new Array<>();
            params.packer.updateTextureRegions(pages, TextureFilter.Linear, TextureFilter.Linear, false);
            BitmapFont font = new BitmapFont(data, pages, false);
            font.setOwnsTexture(true);
            return font;
        } finally {
            params.packer.dispose();
            generator.dispose();
        }
    }

    private static void shade(Pixmap page, BitmapFont.Glyph glyph, BitmapFont.Glyph cap) {
        ByteBuffer pixels = page.getPixels().duplicate().order(ByteOrder.BIG_ENDIAN);
        Color face = new Color(), edge = new Color();
        Color blue = new Color(0x142471ff), silver = new Color(0xf1f8ffff);
        int offset = cap.yoffset + cap.height - glyph.yoffset - glyph.height;
        for (int y = 0; y < glyph.height; y++) {
            float t = Math.max(0, Math.min(1, (offset + y) / (cap.height - 10f)));
            face.set(0x000008ff).lerp(blue, t * (.45f + .55f * t));
            float highlight = Math.max(0, 1 - Math.abs(y - 3) / 10f);
            float distance = Math.abs(2 * t - 1);
            edge.set(0x4564adff).lerp(silver, Math.max(highlight, distance * distance * distance));
            int index = ((glyph.srcY + y) * page.getWidth() + glyph.srcX) * 4;
            for (int x = 0; x < glyph.width; x++, index += 4) {
                int mask = pixels.getInt(index);
                if ((mask & 255) == 0) {
                    continue;
                }
                float fill = (mask >>> 24) / 255f, rim = (mask >>> 16 & 255) / 255f;
                pixels.putInt(index, Color.rgba8888(
                        face.r * fill + edge.r * rim, face.g * fill + edge.g * rim,
                        face.b * fill + edge.b * rim, (mask & 255) / 255f));
            }
        }
    }

    @Override
    public void show() {
        Gdx.input.setInputProcessor(stage);
    }

    @Override
    public void resize(int width, int height) {
        stage.getViewport().update(width, height, true);
        float scale = Math.min(stage.getWidth() / artwork.getWidth(), stage.getHeight() / artwork.getHeight());
        artwork.setScale(scale);
        artwork.setPosition((stage.getWidth() - artwork.getWidth() * scale) / 2,
                (stage.getHeight() - artwork.getHeight() * scale) / 2);
    }

    @Override
    public void render(float delta) {
        if (loadingShown) {
            Path root = pendingGame;
            pendingGame = null;
            loadingShown = false;
            try {
                startGame.open(root, null);
                return;
            } catch (IOException | RuntimeException failure) {
                Gdx.app.error("StartScreen", "New game failed", failure);
                message.setText("Unable to start a new game.\nCheck the STATIC directory.");
            }
        }
        Gdx.gl.glClearColor(.055f, .075f, .11f, 1);
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
        updateFooter();
        stage.act(delta);
        stage.draw();
        loadingShown = pendingGame != null;
    }

    @Override
    public void hide() {
        if (Gdx.input.getInputProcessor() == stage) {
            Gdx.input.setInputProcessor(null);
        }
    }

    @Override
    public void dispose() {
        if (saves != null) {
            saves.dispose();
        }
        stage.dispose();
    }
}
