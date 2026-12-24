package ultima7;

import com.badlogic.gdx.Files;
import com.badlogic.gdx.Game;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Preferences;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.backends.lwjgl.LwjglApplication;
import com.badlogic.gdx.backends.lwjgl.LwjglApplicationConfiguration;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.scenes.scene2d.Stage;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;
import com.badlogic.gdx.utils.viewport.ScreenViewport;
import java.io.IOException;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import utils.FreeTypeSkin;

public class Ultima7 extends Game {

    public static final int SCREEN_WIDTH = 1456;
    public static final int SCREEN_HEIGHT = 912;
    public static final int MAP_VIEWPORT_DIM = 768;
    public static Skin SKIN;

    private static final String DIRECTORY_KEY = "staticDirectory";
    private Preferences settings;
    private Texture splash;
    private GameMusic music;
    private GameData game;

    public static void main(String[] args) {
        LwjglApplicationConfiguration cfg = new LwjglApplicationConfiguration();
        cfg.title = "Ultima7";
        cfg.width = SCREEN_WIDTH;
        cfg.height = SCREEN_HEIGHT;
        cfg.addIcon("data/ankh.png", Files.FileType.Classpath);
        new LwjglApplication(new Ultima7(), cfg);
    }

    @Override
    public void create() {
        SKIN = new FreeTypeSkin(Gdx.files.classpath("skin/uiskin.json"));
        splash = new Texture(Gdx.files.classpath("data/splash.png"));
        splash.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear);
        settings = Gdx.app.getPreferences("ultima7");
        Path directory = initialDirectory();
        music = new GameMusic(directory);
        showMenu(directory, "");
    }

    private Path initialDirectory() {
        Path fallback = GameDataLoader.STATIC_DIR;
        try {
            return Path.of(settings.getString(DIRECTORY_KEY, fallback.toString()));
        } catch (InvalidPathException ignored) {
            return fallback;
        }
    }

    private void showMenu(Path directory, String message) {
        Stage stage = new Stage(new ScreenViewport());
        replaceScreen(new StartScreen(this::startGame, directory, stage, SKIN, splash, message,
                java.nio.file.Files.isRegularFile(ENDING_FLAG) ? root -> playEnding(root, true) : null), null);
        music.menu();
    }

    private static final Path ENDING_FLAG = SaveGame.DIRECTORY.resolve("endgame.flg");

    private void playEnding(Path root, boolean replay) {
        if (!replay) {
            try {
                java.nio.file.Files.createDirectories(SaveGame.DIRECTORY);
                if (!java.nio.file.Files.exists(ENDING_FLAG)) java.nio.file.Files.createFile(ENDING_FLAG);
            } catch (IOException e) {
                Gdx.app.error("Ultima7", "Could not save ending unlock", e);
            }
        }
        music.stop();
        music.setDirectory(root);
        try {
            EndgameData ending = new EndgameData(root);
            replaceScreen(new EndgameScreen(ending, music, SKIN.getFont("medium24"), replay,
                    () -> showMenu(root, "")), null);
        } catch (IOException e) {
            Gdx.app.error("Ultima7", "Ending unavailable", e);
            showMenu(root, "Britannia is saved. Check ENDGAME.DAT.");
        }
    }

    private void startGame(Path root, Path path) throws IOException {
        SaveGame saved = path == null ? null : SaveGame.read(path);
        GameData loaded = saved == null ? GameDataLoader.newGame(root) : GameDataLoader.savedGame(root, saved);
        GameScreen next;
        try {
            next = new GameScreen(loaded, music, saved, save -> startGame(root, save),
                    outcome -> {
                        if (outcome == UsecodeWorld.Outcome.SAVED) playEnding(root, false);
                        else showMenu(root, "You returned to Earth.\nThe Guardian entered Britannia.");
                    });
        } catch (RuntimeException failure) {
            loaded.dispose();
            throw failure;
        }
        boolean fromMenu = game == null;
        music.stop();
        music.setDirectory(root);
        replaceScreen(next, loaded);
        if (fromMenu) {
            try {
                settings.putString(DIRECTORY_KEY, root.toString()).flush();
            } catch (RuntimeException failure) {
                Gdx.app.error("Ultima7", "Could not remember the STATIC directory", failure);
            }
        }
    }

    private void replaceScreen(Screen next, GameData nextGame) {
        Screen previous = getScreen();
        setScreen(next);
        if (previous != null) {
            previous.dispose();
        }
        if (game != null) {
            game.dispose();
        }
        game = nextGame;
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
        replaceScreen(null, null);
        music.dispose();
        splash.dispose();
        SKIN.dispose();
        SKIN = null;
    }
}
