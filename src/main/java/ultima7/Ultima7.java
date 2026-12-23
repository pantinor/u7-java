package ultima7;

import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import com.badlogic.gdx.Files;
import com.badlogic.gdx.Game;
import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.ScreenAdapter;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Group;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.Touchable;
import com.badlogic.gdx.scenes.scene2d.ui.Container;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
import com.badlogic.gdx.scenes.scene2d.ui.TextField;
import com.badlogic.gdx.scenes.scene2d.utils.ChangeListener;
import com.badlogic.gdx.utils.Align;
import com.badlogic.gdx.utils.viewport.ScreenViewport;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.assets.AssetManager;
import com.badlogic.gdx.assets.loaders.FileHandleResolver;
import com.badlogic.gdx.backends.lwjgl.LwjglApplication;
import com.badlogic.gdx.backends.lwjgl.LwjglApplicationConfiguration;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import utils.FreeTypeSkinLoader;

public class Ultima7 extends Game {

    public static final int SCREEN_WIDTH = 1456;
    public static final int SCREEN_HEIGHT = 912;

    public static final int MAP_VIEWPORT_DIM = 768;

    public static Skin SKIN;

    public static final FileHandleResolver CLASSPATH_RESOLVER = fileName -> Gdx.files.classpath(fileName);
    public static final AssetManager ASSETS = new AssetManager(CLASSPATH_RESOLVER);

    public static void main(String[] args) {

        LwjglApplicationConfiguration cfg = new LwjglApplicationConfiguration();
        cfg.title = "Ultima7";
        cfg.width = SCREEN_WIDTH;
        cfg.height = SCREEN_HEIGHT;
        cfg.addIcon("data/ankh.png", Files.FileType.Classpath);
        new LwjglApplication(new Ultima7(), cfg);

    }

    private GameData game;
    private GameMusic music;
    private Preferences settings;

    @Override
    public void create() {

        ASSETS.setLoader(Skin.class, new FreeTypeSkinLoader(CLASSPATH_RESOLVER));
        FreeTypeSkinLoader.FreeTypeSkinLoaderParameter skinParam = new FreeTypeSkinLoader.FreeTypeSkinLoaderParameter("skin/uiskin.atlas");
        ASSETS.load("skin/uiskin.json", Skin.class, skinParam);
        ASSETS.load("data/splash.png", Texture.class);
        ASSETS.finishLoading();
        SKIN = ASSETS.get("skin/uiskin.json", Skin.class);

        settings = Gdx.app.getPreferences("ultima7");
        Path directory = GameDataLoader.STATIC_DIR;
        try {
            directory = Path.of(settings.getString("staticDirectory", directory.toString()));
        } catch (InvalidPathException ignored) {
            // Keep the default editable if the stored path is invalid on this system.
        }
        music = new GameMusic(directory);
        showMenu(directory, "");
    }

    private void showMenu(Path directory, String message) {
        StartScreen menu = new StartScreen(this::startGame, directory, new Stage(new ScreenViewport()), SKIN,
                ASSETS.get("data/splash.png", Texture.class));
        menu.message.setText(message);
        com.badlogic.gdx.Screen previous = getScreen();
        setScreen(menu);
        if (previous != null) previous.dispose();
        if (game != null) game.dispose();
        game = null;
        music.menu();
    }

    private void startGame(Path root, Path path) throws IOException {
        SaveGame saved = path == null ? null : SaveGame.read(path);
        GameData loaded = saved == null ? GameDataLoader.newGame(root) : GameDataLoader.savedGame(root, saved);
        GameScreen screen;
        try {
            screen = new GameScreen(loaded, music, saved, save -> startGame(root, save),
                    outcome -> showMenu(root, outcome == UsecodeWorld.Outcome.SAVED
                            ? "The Black Gate is destroyed.\nBritannia is saved."
                            : "You returned to Earth.\nThe Guardian entered Britannia."));
        } catch (RuntimeException failure) {
            loaded.dispose();
            throw failure;
        }
        com.badlogic.gdx.Screen previous = getScreen();
        GameData old = game;
        music.stop();
        music.setDirectory(root);
        game = loaded;
        setScreen(screen);
        if (old == null) {
            try {
                settings.putString("staticDirectory", root.toString()).flush();
            } catch (RuntimeException failure) {
                Gdx.app.error("StartScreen", "Could not remember the STATIC directory", failure);
            }
        }
        previous.dispose();
        if (old != null) {
            old.dispose();
        }
    }

    static final class StartScreen extends ScreenAdapter {

        @FunctionalInterface
        interface Start {
            void open(Path directory, Path save) throws IOException;
        }

        private final Start startGame;
        private final TextField directory;
        private Path requestedDirectory;
        private SaveGameDialog saves;
        private final Stage stage;
        private final Group artwork = new Group();
        private final SplashTitle title;
        private final Label message;
        private boolean requested;
        private boolean loading;

        StartScreen(Start startGame, Path initialDirectory, Stage stage, Skin skin, Texture splash) {
            this.startGame = startGame;
            this.stage = stage;
            splash.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
            Image background = new Image(splash);
            background.setName("start-splash");
            background.setTouchable(Touchable.disabled);
            artwork.setSize(splash.getWidth(), splash.getHeight());
            artwork.addActor(background);
            title = new SplashTitle(artwork);
            stage.addActor(artwork);

            // The gold frame spans (750, 607) to (1279, 910) from the top left of splash.png.
            // Keep the controls inside its corner ornaments, in the same coordinates as the art.
            Table menu = new Table();
            menu.setBounds(790, splash.getHeight() - 880, 448, 244);
            menu.padTop(16);
            artwork.addActor(menu);

            Color gold = new Color(0xffda91ff);
            var menuFont = skin.getFont("splashMenu");
            Label label = new Label("STATIC Directory", new Label.LabelStyle(menuFont, gold));
            Table heading = new Table();
            heading.add(new Image(skin.newDrawable("white", gold))).growX().height(1);
            heading.add(label).padLeft(16).padRight(16);
            heading.add(new Image(skin.newDrawable("white", gold))).growX().height(1);
            menu.add(heading).colspan(2).growX().padBottom(12).row();

            TextField.TextFieldStyle field = new TextField.TextFieldStyle(
                    skin.get("default-16", TextField.TextFieldStyle.class));
            field.font = skin.getFont("hud18");
            field.background = skin.newDrawable("textfield", new Color(0x515375ff));
            field.background.setPadding(3, 12, 3, 12);
            field.focusedBackground = skin.newDrawable("textfield", new Color(0x989dccff));
            field.focusedBackground.setPadding(field.background);
            directory = new TextField(initialDirectory.toString(), field);
            directory.setName("start-static-directory");
            directory.setOnlyFontChars(false);
            menu.add(directory).colspan(2).growX().height(46).padBottom(22).row();

            message = new Label("", skin);
            message.setName("start-message");
            message.setEllipsis(true);
            message.setAlignment(Align.center);

            TextButton.TextButtonStyle button = new TextButton.TextButtonStyle();
            button.font = menuFont;
            button.fontColor = gold;
            button.overFontColor = Color.WHITE;
            button.up = skin.newDrawable("default-round", new Color(0x534e85ff));
            button.over = skin.newDrawable("default-round", new Color(0x827fbaff));
            button.down = skin.newDrawable("default-round-down", new Color(0x504673ff));
            TextButton start = new TextButton("New Game", button);
            start.setName("start-new-game");
            start.addListener(new ChangeListener() {
                @Override
                public void changed(ChangeEvent event, Actor actor) {
                    requestedDirectory = selectedDirectory();
                    if (requestedDirectory == null) return;
                    message.setText("Loading Britannia...");
                    requested = true;
                }
            });
            TextButton load = new TextButton("Load Game", button);
            load.setName("load-existing-game");
            load.addListener(new ChangeListener() {
                @Override
                public void changed(ChangeEvent event, Actor actor) {
                    if (!requested && saves == null) {
                        Path root = selectedDirectory();
                        if (root == null) return;
                        saves = new SaveGameDialog(stage, skin, save -> startGame.open(root, save),
                                null, false, () -> saves = null);
                    }
                }
            });
            var trim = skin.newDrawable("white", new Color(0xc29354ff));
            menu.add(new Container<>(start).background(trim).pad(1).fill()).growX().uniformX().height(60).padRight(8);
            menu.add(new Container<>(load).background(trim).pad(1).fill()).growX().uniformX().height(60).padLeft(8).row();
            menu.add(message).colspan(2).growX().height(42).padTop(10);
        }

        private Path selectedDirectory() {
            String text = directory.getText().strip();
            try {
                Path root = Path.of(text);
                if (!text.isEmpty() && java.nio.file.Files.isRegularFile(root.resolve("INITGAME.DAT"))) {
                    message.setText("");
                    stage.setKeyboardFocus(null);
                    return root;
                }
                message.setText("Choose the Ultima VII STATIC folder containing INITGAME.DAT.");
            } catch (InvalidPathException invalid) {
                message.setText("Enter a valid path to the Ultima VII STATIC folder.");
            }
            stage.setKeyboardFocus(directory);
            directory.selectAll();
            return null;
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
            if (loading) {
                try {
                    startGame.open(requestedDirectory, null);
                    return;
                } catch (Exception failure) {
                    Gdx.app.error("StartScreen", "New game failed", failure);
                    message.setText("Unable to start a new game. Check the STATIC directory.\n" + failure.getMessage());
                    requested = loading = false;
                }
            }
            Gdx.gl.glClearColor(.055f, .075f, .11f, 1);
            Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT);
            stage.act(delta);
            stage.draw();

            loading = requested;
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
            title.dispose();
            stage.dispose();
        }
    }

    @Override
    public void pause() {
        super.pause();
        music.pause();
    }

    @Override
    public void resume() {
        super.resume();
        music.resume();
    }

    @Override
    public void dispose() {
        music.dispose();
        super.dispose();
        if (getScreen() != null) {
            getScreen().dispose();
        }
        if (game != null) {
            game.dispose();
        }
        ASSETS.dispose();
        SKIN = null;
    }

}
