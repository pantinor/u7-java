package ultima7;

import java.util.ArrayList;
import java.util.List;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import static org.mockito.Mockito.*;
import ultima7.GameData.EggData;
import ultima7.GameData.ObjectEntry;

public class WorldEventsTest {
    private static final class Scene {
        final byte[] flags = new byte[4];
        final List<String> lines = new ArrayList<>();
        final ObjectEntry avatar, egg, npc;
        final UsecodeScheduler scripts;
        final UsecodeWorld world;

        Scene() throws Exception {
            CollisionTestWorld data = new CollisionTestWorld();
            data.shape(1, false, false, 1, 1, 4);
            data.shape(275, false, false, 1, 1, 0);
            avatar = data.object(1, 5, 5, 0);
            avatar.npc = new NpcLoader.Npc(0, "Avatar", 5, 5, 0, 1, 0, true, false, 0, 15);
            npc = data.object(1, 6, 5, 0);
            npc.npc = new NpcLoader.Npc(1, "Neighbor", 6, 5, 0, 1, 0, true, false, 0, 15);
            egg = data.object(275, 8, 5, 0);
            // Store event number in flag zero and increment the invocation count.
            Usecode code = new Usecode(UsecodeTest.function(1, 0, 0, "", new int[0],
                    0x48, 0x43, 0, 0, 0x42, 1, 0, 0x13, 0x09, 0x43, 1, 0, 0x25));
            world = new UsecodeWorld(data.regions, data.records);
            scripts = new UsecodeScheduler(code, flags, world, data.collision,
                    (actor, session) -> fail("Unexpected conversation"), lines::add);
        }
    }

    @Test
    public void weatherEggAndScriptsShareTheSameState() throws Exception {
        Scene s = new Scene();
        s.egg.egg = new EggData(8 | 2 << 4 | 3 << 10, 100, 2 << 8 | WorldWeather.STORM, 0);
        s.scripts.update(0, 12);
        assertEquals(s.world.intrinsic(0x44, new Object[0], s.avatar), WorldWeather.STORM);
        s.world.weather.update(s.world.gameMinutes() + 2, s.avatar);
        assertEquals(s.world.weather.type(), WorldWeather.CLEAR);
        s.world.intrinsic(0x45, new Object[]{WorldWeather.FOG}, s.avatar);
        assertEquals(s.world.weather.type(), WorldWeather.FOG);
        s.scripts.schedule(s.avatar, List.of(0x5a, 255), 1);
        s.scripts.update(.1, 12);
        assertEquals(s.world.weather.type(), WorldWeather.CLEAR);
    }

    @Test
    public void musicEggAndScheduledTracksUseOriginalLoopFlags() throws Exception {
        Scene s = new Scene();
        GameMusic music = mock(GameMusic.class);
        s.scripts.setMusic(music);
        s.egg.egg = new EggData(2 | 2 << 4 | 3 << 10, 100, 256 + 10, 0);
        s.scripts.update(0, 12);
        verify(music).play(10, true);
        s.avatar.tx = 2;
        s.scripts.schedule(s.avatar, List.of(0x54, 11, 0, 0x54, 256 + 12), 1);
        s.scripts.update(.1, 12);
        verify(music).endLoop(10);
        verify(music).play(11, false);
        s.scripts.update(.2, 12);
        verify(music).play(12, true);
    }

    @Test
    public void proximityIsDistinctFromClickAndDoesNotRepeatEveryFrame() throws Exception {
        Scene s = new Scene();
        s.scripts.interact(s.npc);
        assertEquals(s.flags[0], Usecode.DOUBLE_CLICK);
        s.scripts.update(9, 12);
        assertEquals(s.flags[1], 1);
        s.scripts.update(10, 12);
        assertEquals(s.flags[0], Usecode.NPC_PROXIMITY);
        s.scripts.update(10.1, 12);
        assertEquals(s.flags[1], 2);
    }

    @Test
    public void eggFiresOnEntryAndResetsOnlyWhenAllowed() throws Exception {
        for (int extra : new int[]{0, 0x8000, 0x8100}) {
            Scene s = new Scene();
            s.egg.egg = new EggData(5 | 2 << 4 | 1 << 10 | extra, 100, 0, 1);
            s.scripts.update(0, 12);
            assertEquals(s.flags[1], 0);
            s.avatar.tx = 7;
            s.scripts.update(1, 12);
            assertEquals(s.flags[0], Usecode.EGG_PROXIMITY);
            s.avatar.tx = 8;
            s.scripts.update(2, 12);
            assertEquals(s.flags[1], 1);
            s.avatar.tx = 6;
            s.scripts.update(3, 12);
            s.avatar.tx = 7;
            s.scripts.update(4, 12);
            assertEquals(s.flags[1], extra == 0x8000 ? 2 : 1);
        }
    }

    @Test
    public void nightAndProbabilityGateActivation() throws Exception {
        Scene s = new Scene();
        s.egg.egg = new EggData(5 | 0x80, 100, 0, 1);
        s.scripts.update(0, 12);
        assertEquals(s.flags[1], 0);
        s.egg.egg = new EggData(5 | 2 << 4, 0, 0, 1);
        s.avatar.tx = 8;
        s.scripts.update(1, 23);
        assertEquals(s.flags[1], 0);
    }

    @Test
    public void replacementPreservesProtectedCommandsAndDelaysCallback() throws Exception {
        Scene s = new Scene();
        s.scripts.schedule(s.avatar, List.of(0x52, "cancelled"), 1);
        s.scripts.schedule(s.avatar, List.of(0x23, 0x52, "protected"), 1);
        s.scripts.schedule(s.avatar, List.of(0x27, 3, 0x55, 1), 1);
        s.scripts.update(.1, 12);
        assertEquals(s.lines.size(), 1);
        assertTrue(s.lines.get(0).endsWith("protected"));
        s.scripts.update(.39, 12);
        assertEquals(s.flags[1], 0);
        s.scripts.update(.41, 12);
        assertEquals(s.flags[0], Usecode.INTERNAL);
        assertEquals(s.flags[1], 1);
        assertFalse(s.scripts.controls(s.avatar));
    }
}
