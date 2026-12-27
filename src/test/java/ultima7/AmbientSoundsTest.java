package ultima7;

import com.badlogic.gdx.audio.Sound;
import java.util.HashMap;
import java.util.Map;
import org.testng.annotations.Test;
import static org.mockito.Mockito.*;
import static org.testng.Assert.*;
import utils.AdlibEffect;

public class AmbientSoundsTest {
    @Test public void originalRecordsProduceAudibleBoundedLoops() {
        var bank = CombatSounds.loadBank(GameDataLoader.STATIC_DIR);
        for (int id : new int[]{11, 26, 48, 49, 50, 52, 53, 59, 77, 78, 79, 80, 81, 82, 104, 113, 114}) {
            byte[] pcm = AdlibEffect.renderLoop(bank.get(id));
            assertNotNull(pcm, "loop " + id);
            assertTrue(pcm.length < 12 * AdlibEffect.RATE);
            int peak = 0;
            for (int i = 1; i < pcm.length; i += 2) peak = Math.max(peak, Math.abs(pcm[i]));
            assertTrue(peak > 0, "silent loop " + id);
            if (id == 50 || id == 48 || id == 53) assertTrue(peak >= 14, "quiet water " + id);
        }
        assertNull(AdlibEffect.render(bank.get(82)));
        assertTrue(AdlibEffect.renderCall(bank.get(82)).length < 2 * AdlibEffect.RATE);
        assertNull(AdlibEffect.render(bank.get(50)));
        assertNull(AdlibEffect.renderLoop(null));
        assertNull(AdlibEffect.renderLoop(new byte[60]));
        for (int id : new int[]{17,18,19,54,55,56,57,58,61,85,103}) {
            assertNotNull(AdlibEffect.render(bank.get(id)), "effect " + id);
        }
    }

    @Test public void streamCrossesChunkBoundaryAndFadesWithoutDuplicateVoices() {
        CollisionTestWorld map = new CollisionTestWorld();
        map.shape(794, false, true, 1, 1, 0);
        map.object(794, 17, 5, 0);
        map.terrain(18, 5, 794);
        Sound stream = mock(Sound.class);
        when(stream.loop(anyFloat(), anyFloat(), anyFloat())).thenReturn(7L);
        try (var mixer = new AmbientSounds(map.collision, id -> id == 50 ? stream : null, id -> null, new java.util.Random(1))) {
            mixer.update(.2f, 9, 5, 0, 12, 0, false, false, false, 1);
            verify(stream).loop(.30f * (1 - 28 / 256f), 1, 8 / 24f);
            mixer.update(.2f, 22, 5, 0, 12, 0, false, false, false, .5f);
            verify(stream).setPan(eq(7L), floatThat(p -> Math.abs(p + 4 / 24f) < .00001f), eq(.30f * (1 - 7 / 256f) * .5f));
            mixer.update(.1f, 60, 5, 0, 12, 0, false, false, false, 1);
            mixer.update(.1f, 60, 5, 0, 12, 0, false, false, false, 1);
            verify(stream, never()).stop(7);
            mixer.update(.2f, 60, 5, 0, 12, 0, false, false, false, 1);
            verify(stream).stop(7);
            verify(stream).loop(anyFloat(), anyFloat(), anyFloat());
        }
        verify(stream).dispose();
    }

    @Test public void wildlifeWeatherMuteAndClock() {
        CollisionTestWorld map = new CollisionTestWorld();
        map.shape(252, false, false, 1, 1, 1);
        map.object(252, 8, 8, 0);
        Map<Integer, Sound> sounds = new HashMap<>();
        try (var mixer = new AmbientSounds(map.collision,
                id -> sounds.computeIfAbsent(id, k -> mock(Sound.class)),
                id -> sounds.computeIfAbsent(id, k -> mock(Sound.class)), new java.util.Random(1))) {
            mixer.update(6, 8, 8, 0, 20, 0, true, false, false, 1);
            mixer.update(6, 8, 8, 0, 21, 0, false, true, false, 1);
            verify(sounds.get(19)).play(.35f, 1, 0);
            mixer.update(6, 8, 8, 0, 6, 0, false, false, true, 1);
            verifyNoInteractions(sounds.get(61), sounds.get(82), sounds.get(85));
            mixer.update(6, 8, 8, 0, 6, 0, false, false, false, 1);
            verify(sounds.get(82)).play(eq(.75f), eq(1f), anyFloat());
            for (int i = 0; i < 5; i++) mixer.update(7, 8, 8, 0, 21, 0, false, false, true, 1);
            verify(sounds.get(61), atLeastOnce()).play(eq(.75f), eq(1f), anyFloat());
            mixer.update(1, 8, 8, 0, 21, WorldWeather.STORM, false, false, false, 1);
            verify(sounds.get(53)).loop(.25f, 1, 0);
            mixer.update(1, 8, 8, 0, 21, WorldWeather.STORM, false, false, false, 0);
            verify(sounds.get(53)).stop(0);
        }
    }

    @Test public void distantGateAndFrameSpecificWell() {
        CollisionTestWorld map = new CollisionTestWorld();
        map.shape(776, false, false, 1, 1, 0);
        map.shape(748, false, false, 1, 1, 0);
        map.object(776, 35, 8, 0);
        var well = map.object(748, 15, 8, 0);
        Sound gate = mock(Sound.class), wind = mock(Sound.class);
        try (var mixer = new AmbientSounds(map.collision,
                id -> id == 77 ? gate : id == 52 ? wind : null, id -> null, new java.util.Random(1))) {
            mixer.update(.2f, 11, 8, 0, 12, 0, false, false, false, 1);
            verifyNoInteractions(gate, wind);
            well.frameIndex = 1;
            mixer.update(.2f, 15, 8, 0, 12, 0, false, false, false, 1);
            verify(gate).loop(.8f * (1 - 177 / 256f), 1, 20 / 24f);
            verify(wind).loop(.6f, 1, 0);
            well.frameIndex = 0;
            mixer.update(.2f, 15, 8, 0, 12, 0, false, false, false, 1);
            verify(wind).stop(0);
        }
    }
}
