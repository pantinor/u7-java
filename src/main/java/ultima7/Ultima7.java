package ultima7;

import java.io.IOException;
import java.nio.file.Path;
import com.badlogic.gdx.Files;
import com.badlogic.gdx.Game;
import com.badlogic.gdx.ScreenAdapter;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.scenes.scene2d.Actor;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.Image;
import com.badlogic.gdx.scenes.scene2d.ui.CheckBox;
import com.badlogic.gdx.scenes.scene2d.ui.Label;
import com.badlogic.gdx.scenes.scene2d.ui.Table;
import com.badlogic.gdx.scenes.scene2d.ui.TextButton;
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
    private final GameMusic music = new GameMusic(Path.of(Constants.STATICDIR));

    @Override
    public void create() {

        ASSETS.setLoader(Skin.class, new FreeTypeSkinLoader(CLASSPATH_RESOLVER));
        FreeTypeSkinLoader.FreeTypeSkinLoaderParameter skinParam = new FreeTypeSkinLoader.FreeTypeSkinLoaderParameter("skin/uiskin.atlas");
        ASSETS.load("skin/uiskin.json", Skin.class, skinParam);
        ASSETS.load("data/ankh.png", Texture.class);
        ASSETS.finishLoading();
        SKIN = ASSETS.get("skin/uiskin.json", Skin.class);

        try {
            SKIN.add("music-note", GameDataLoader.musicNote(Path.of(Constants.STATICDIR)));
        } catch (IOException | RuntimeException e) {
            Gdx.app.error("Music", "Using text control because the note icon is unavailable", e);
        }
        music.menu();
        setScreen(new StartScreen(this::startGame, new Stage(new ScreenViewport()), SKIN, ASSETS.get("data/ankh.png", Texture.class), music));
    }

    private void startGame(Path path) throws IOException {
        Path root = Path.of(Constants.STATICDIR);
        SaveGame saved = path == null ? null : SaveGame.read(path);
        GameData loaded = saved == null ? GameDataLoader.newGame(root) : GameDataLoader.savedGame(root, saved);
        GameScreen screen;
        try {
            screen = new GameScreen(loaded, music, saved, this::startGame);
        } catch (RuntimeException failure) {
            loaded.dispose();
            throw failure;
        }
        com.badlogic.gdx.Screen previous = getScreen();
        GameData old = game;
        music.stop();
        game = loaded;
        setScreen(screen);
        previous.dispose();
        if (old != null) old.dispose();
    }

    static final class StartScreen extends ScreenAdapter {

        private final SaveGameDialog.Load startGame;
        private SaveGameDialog saves;
        private final Stage stage;
        private final Label message;
        private boolean requested;
        private boolean loading;

        StartScreen(SaveGameDialog.Load startGame, Stage stage, Skin skin, Texture ankh, GameMusic music) {
            this.startGame = startGame;
            this.stage = stage;
            Table menu = new Table();
            menu.setFillParent(true);
            menu.pad(20);
            stage.addActor(menu);
            addMusicToggle(skin, music);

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

            message = new Label("", skin);
            message.setName("start-message");
            message.setWrap(true);
            message.setAlignment(Align.center);
            TextButton start = new TextButton("New Game", skin, "default-24");
            start.setName("start-new-game");
            start.addListener(new ChangeListener() {
                @Override
                public void changed(ChangeEvent event, Actor actor) {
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
                        saves = new SaveGameDialog(stage, skin, startGame, null, false, () -> saves = null);
                    }
                }
            });
            menu.add(start).width(320).height(56).padBottom(12).row();
            menu.add(load).width(320).height(56).row();
            menu.add(message).growX().maxWidth(520).height(60).padTop(8);
        }

        private void addMusicToggle(Skin skin, GameMusic music) {
            Texture note = skin.optional("music-note", Texture.class);
            CheckBox toggle = new CheckBox(note == null ? " Music" : "", skin, "radio");
            toggle.getImageCell().size(21);
            toggle.getImage().setScaling(com.badlogic.gdx.utils.Scaling.fit);
            if (note != null) {
                Image icon = new Image(note);
                icon.setName("music-note");
                toggle.add(icon).padLeft(8).size(note.getWidth() * 3, note.getHeight() * 3);
            }
            toggle.setName("music-enabled");
            toggle.setChecked(music.enabled());
            toggle.addListener(new ChangeListener() {
                @Override
                public void changed(ChangeEvent event, Actor actor) {
                    music.setEnabled(toggle.isChecked());
                }
            });
            Table corner = new Table();
            corner.setFillParent(true);
            corner.bottom().right().padRight(24).padBottom(12);
            Table panel = new Table();
            panel.setBackground(skin.newDrawable("white", new Color(0x303236ff)));
            panel.add(toggle).pad(8, 12, 8, 12);
            corner.add(panel);
            stage.addActor(corner);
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
                    startGame.open(null);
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
            if (saves != null) saves.dispose();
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
