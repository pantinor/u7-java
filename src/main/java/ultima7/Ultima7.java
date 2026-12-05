package ultima7;

import com.badlogic.gdx.Files;
import com.badlogic.gdx.Game;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.Screen;
import com.badlogic.gdx.backends.lwjgl.LwjglApplication;
import com.badlogic.gdx.backends.lwjgl.LwjglApplicationConfiguration;
import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.BitmapFont;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.graphics.g2d.freetype.FreeTypeFontGenerator;
import com.badlogic.gdx.scenes.scene2d.ui.Skin;

public class Ultima7 extends Game {

    public static final int SCREEN_WIDTH = 1088;
    public static final int SCREEN_HEIGHT = 912;

    public static final int MAP_VIEWPORT_DIM = 768;
    public static Texture backGround;

    public static Ultima7 mainGame;
    public static Skin skin;

    public static BitmapFont font;
    
    public static TextureRegion AVATAR_TEXTURE;
    
    public Screen testScreen = null;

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

        FreeTypeFontGenerator generator = new FreeTypeFontGenerator(Gdx.files.classpath("fonts/gnuolane.ttf"));
        FreeTypeFontGenerator.FreeTypeFontParameter parameter = new FreeTypeFontGenerator.FreeTypeFontParameter();

        parameter.size = 18;
        font = generator.generateFont(parameter);
        font.setColor(Color.BLACK);

        generator.dispose();

        skin = new Skin(Gdx.files.classpath("skin/uiskin.json"));
        skin.remove("default-font", BitmapFont.class);
        skin.add("default-font", font, BitmapFont.class);

        try {

            mainGame = this;

            backGround = new Texture(Gdx.files.classpath("data/frame.png"));

            Constants.init();
        } catch (Exception e) {
            e.printStackTrace();
        }

        System.out.println("Finished loading");
        
        setScreen(testScreen == null ? new GameScreen() : testScreen);
    }

}
