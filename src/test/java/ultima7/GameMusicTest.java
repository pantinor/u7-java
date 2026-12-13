package ultima7;

import java.nio.file.Files;
import java.nio.file.Path;
import javax.sound.midi.*;
import static org.mockito.Mockito.*;
import org.testng.SkipException;
import org.testng.annotations.Test;
import static org.testng.Assert.*;

public class GameMusicTest {
    @Test
    public void playsMenuAndShutsDownWithoutASoundCard() throws Exception {
        String dir = System.getProperty("ultima7.staticDir");
        if (dir == null) throw new SkipException("Set ultima7.staticDir to original data");
        Synthesizer synth = mock(Synthesizer.class);
        Receiver receiver = mock(Receiver.class);
        when(synth.getReceiver()).thenReturn(receiver);
        GameMusic music = new GameMusic(Path.of(dir)) {
            @Override Synthesizer synthesizer() { return synth; }
        };
        try {
            assertEquals(music.volume(), .2f);
            music.menu();
            verify(receiver, timeout(5000).atLeastOnce()).send(argThat(message ->
                    message instanceof ShortMessage && ((ShortMessage) message).getCommand() == ShortMessage.NOTE_ON),
                    anyLong());
            assertEquals(music.track(), 3);
            music.pause();
            music.setVolume(.5f);
            music.resume();
            music.play(10, false);
            verify(receiver, timeout(3000).atLeast(3)).send(any(SysexMessage.class), anyLong());
            assertEquals(music.track(), 10);
            music.setVolume(0);
            verify(receiver, timeout(3000).atLeastOnce()).send(argThat(m -> m instanceof SysexMessage
                    && m.getLength() == 8 && m.getMessage()[5] == 0 && m.getMessage()[6] == 0), anyLong());
            music.setVolume(.5f);
            verify(receiver, timeout(3000).atLeast(3)).send(argThat(m -> m instanceof SysexMessage
                    && m.getLength() == 8 && m.getMessage()[6] == 64), anyLong());
            music.stop();
        } finally {
            music.dispose();
        }
        verify(synth, timeout(3000)).close();
        assertEquals(music.track(), -1);
    }

    @Test
    public void readsOriginalScores() throws Exception {
        String dir = System.getProperty("ultima7.staticDir");
        if (dir == null) throw new SkipException("Set ultima7.staticDir to original data");
        byte[] menu = Files.readAllBytes(Path.of(dir, "INTRORDM.DAT"));
        for (int i = 0; i < 6; i++) assertTrue(GameMusic.read(menu, i).getTickLength() > 0);
        byte[] music = Files.readAllBytes(Path.of(dir, "MT32MUS.DAT"));
        for (int i = 0; i < 64; i++) {
            Sequence score = GameMusic.read(music, i);
            if (i < 4 || i == 50 || i == 51 || i >= 60) assertNull(score);
            else if (i == 49) assertEquals(score.getTickLength(), 0L); // Tempo-only placeholder.
            else assertTrue(score.getTickLength() > 0, "Track " + i);
        }
    }
}
