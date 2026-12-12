package ultima7;

import java.nio.file.Path;
import com.badlogic.gdx.Files;
import com.badlogic.gdx.Game;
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

    @Override
    public void create() {

        ASSETS.setLoader(Skin.class, new FreeTypeSkinLoader(CLASSPATH_RESOLVER));
        FreeTypeSkinLoader.FreeTypeSkinLoaderParameter skinParam = new FreeTypeSkinLoader.FreeTypeSkinLoaderParameter("skin/uiskin.atlas");
        ASSETS.load("skin/uiskin.json", Skin.class, skinParam);
        ASSETS.finishLoading();
        SKIN = ASSETS.get("skin/uiskin.json", Skin.class);

        try {
            game = GameDataLoader.load(Path.of(Constants.STATICDIR), Path.of(Constants.GAMEDATDIR));
            setScreen(new GameScreen(game));
        } catch (Exception e) {
            e.printStackTrace();
        }

    }

    @Override
    public void dispose() {
        super.dispose();
        if (getScreen() != null) {
            getScreen().dispose();
        }
        if (game != null) game.dispose();
        ASSETS.dispose();
        SKIN = null;
    }

}
