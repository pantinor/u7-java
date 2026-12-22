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
import com.badlogic.gdx.scenes.scene2d.Stage;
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
        ASSETS.load("data/ankh.png", Texture.class);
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
        music.menu();
        setScreen(new StartScreen(this::startGame, directory, new Stage(new ScreenViewport()), SKIN,
                ASSETS.get("data/ankh.png", Texture.class)));
    }

    private void startGame(Path root, Path path) throws IOException {
        SaveGame saved = path == null ? null : SaveGame.read(path);
        GameData loaded = saved == null ? GameDataLoader.newGame(root) : GameDataLoader.savedGame(root, saved);
        GameScreen screen;
        try {
            screen = new GameScreen(loaded, music, saved, save -> startGame(root, save));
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
        private final Label message;
        private boolean requested;
        private boolean loading;

        StartScreen(Start startGame, Path initialDirectory, Stage stage, Skin skin, Texture ankh) {
            this.startGame = startGame;
            this.stage = stage;
            //this.stage.setDebugAll(true);
            Table menu = new Table();
            menu.setFillParent(true);
            menu.pad(20);
            stage.addActor(menu);

            Color gold = new Color(0xffd679ff);
            Label title = new Label("Ultima VII", new Label.LabelStyle(skin.getFont("title24"), gold));
            title.setFontScale(2);
            title.setAlignment(Align.center);
            menu.add(title).growX().padBottom(12).row();
            Table ornament = new Table();
            ornament.add(new Image(skin.newDrawable("white", gold))).size(96, 1);
            ornament.add(new Image(ankh)).size(48).padLeft(18).padRight(18);
            ornament.add(new Image(skin.newDrawable("white", gold))).size(96, 1);
            menu.add(ornament).padBottom(32).row();

            Table location = new Table();
            Label label = new Label("Ultima VII STATIC directory", skin, "default-16");
            label.setColor(gold);
            location.add(label).left().padBottom(6).row();
            directory = new TextField(initialDirectory.toString(), skin, "default-16");
            directory.setName("start-static-directory");
            directory.setOnlyFontChars(false);
            location.add(directory).growX().height(40);
            menu.add(location).growX().maxWidth(320).padBottom(24).row();

            message = new Label("", skin);
            message.setName("start-message");
            message.setWrap(true);
            message.setAlignment(Align.center);
            TextButton start = new TextButton("New Game", skin, "default-24");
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
            TextButton load = new TextButton("Load Game", skin, "default-24");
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
            menu.add(start).width(320).height(56).padBottom(12).row();
            menu.add(load).width(320).height(56).row();
            menu.add(message).growX().maxWidth(520).height(60).padTop(8);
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
