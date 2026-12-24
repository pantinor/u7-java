package ultima7;

import java.nio.file.Files;
import java.nio.file.Path;
import org.testng.SkipException;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import static org.mockito.Mockito.*;
import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.backends.headless.mock.graphics.MockGraphics;
import java.nio.IntBuffer;

public class EndgameTest {
    @Test public void playsThroughCreditsAndReturnsToMenu() throws Exception {
        var graphics = Gdx.graphics;
        var gl = Gdx.gl;
        var gl20 = Gdx.gl20;
        var files = Gdx.files;
        var app = Gdx.app;
        var input = Gdx.input;
        var audio = Gdx.audio;
        try {
            com.badlogic.gdx.utils.GdxNativesLoader.load();
            Gdx.graphics = new MockGraphics();
            Gdx.files = new com.badlogic.gdx.backends.headless.HeadlessFiles();
            Gdx.app = mock(com.badlogic.gdx.Application.class);
            Gdx.input = mock(com.badlogic.gdx.Input.class);
            Gdx.audio = mock(com.badlogic.gdx.Audio.class);
            var sound = mock(com.badlogic.gdx.audio.Sound.class);
            when(Gdx.audio.newSound(any())).thenReturn(sound);
            Gdx.gl = Gdx.gl20 = mock(GL20.class, withSettings().stubOnly());
            when(Gdx.gl.glGenBuffer()).thenReturn(1);
            when(Gdx.gl.glCreateShader(anyInt())).thenReturn(1);
            when(Gdx.gl.glCreateProgram()).thenReturn(2);
            doAnswer(call -> call.<IntBuffer>getArgument(2).put(0,1))
                    .when(Gdx.gl).glGetShaderiv(anyInt(), eq(GL20.GL_COMPILE_STATUS), any());
            doAnswer(call -> call.<IntBuffer>getArgument(2).put(0,1))
                    .when(Gdx.gl).glGetProgramiv(anyInt(), eq(GL20.GL_LINK_STATUS), any());
            var music = mock(GameMusic.class);
            when(music.effectsVolume()).thenReturn(.8f);
            var done = mock(Runnable.class);
            var data = new EndgameData(Path.of(TestGameData.directory()));
            var font = new com.badlogic.gdx.graphics.g2d.BitmapFont();
            var screen = new EndgameScreen(data, music, font, false, done);
            try {
                screen.show();
                screen.resize(1456, 912);
                for (int i = 0; i < 135; i++) screen.render(1);
                verify(music).ending(1);
                verify(music).ending(2);
                verify(sound, times(3)).play(.8f);
                verify(music).credits();
                verifyNoInteractions(done);
                screen.render(500);
                verify(done).run();
            } finally {
                screen.dispose();
                font.dispose();
            }
        } finally {
            Gdx.graphics = graphics;
            Gdx.gl = gl;
            Gdx.gl20 = gl20;
            Gdx.files = files;
            Gdx.app = app;
            Gdx.input = input;
            Gdx.audio = audio;
        }
    }

    @Test public void originalEndingAssets() throws Exception {
        Path root = Path.of(System.getProperty("u7.static", GameDataLoader.STATIC_DIR.toString()));
        if (!Files.exists(root.resolve("ENDGAME.DAT"))) throw new SkipException("Original game not installed");
        EndgameData data = new EndgameData(root);
        int[] counts = {204, 51, 8};
        for (int i = 0; i < 3; i++) {
            var movie = data.movies.get(i);
            assertEquals(movie.frames.length, counts[i]);
            assertTrue(java.util.Arrays.stream(movie.frames).anyMatch(frame -> !java.util.Arrays.equals(movie.frames[0], frame)));
            assertNotNull(GuardianSpeech.decode(data.voices.get(i)));
        }
        assertTrue(data.cards[8].contains("Serpent Isle"));
        assertTrue(data.credits.stream().anyMatch(line -> line.contains("RICHARD GARRIOTT")));
        byte[] score = Files.readAllBytes(root.resolve("ENDSCORE.XMI"));
        for (int track = 1; track <= 2; track++)
            assertTrue(GameMusic.read(score, track).getTickLength() > 120);
        assertTrue(GameMusic.read(Files.readAllBytes(root.resolve("INTRORDM.DAT")), 4).getTickLength() > 0);
    }
}
