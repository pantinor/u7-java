package ultima7;

import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.GameData.EggData;
import ultima7.GameData.ObjectEntry;
import ultima7.NpcSimulationTest.Fixture;
import static ultima7.ActorMotion.x;
import static ultima7.ActorMotion.y;

public class TeleportEggTest {
    private Fixture fixture() {
        var f = new Fixture(12, 10, NpcSimulation.WAIT, NpcSimulationTest.timetable(new int[0][]));
        f.data.shape(275, false, false, 1, 1, 0);
        return f;
    }

    private UsecodeScheduler scheduler(Fixture f) throws Exception {
        return new UsecodeScheduler(new Usecode(UsecodeTest.function(1, 0, 0, "", new int[0], 0x25)),
                new byte[4], f.world, f.data.collision, (actor, session) -> fail("Unexpected dialogue"), line -> fail(line));
    }

    private ObjectEntry pad(Fixture f, int x, int y, int z, int word, int data1, int data2) {
        ObjectEntry egg = f.data.object(275, x, y, z);
        egg.frameIndex = 5;
        egg.egg = new EggData(word, 100, data1, data2);
        return egg;
    }

    @Test public void walkingThroughPortalCancelsRouteAndStopsReturnLoop() throws Exception {
        try (Fixture f = fixture()) {
            f.world.setFlag(f.npc, 6, true);
            var scripts = scheduler(f);
            var player = new PlayerMovement(f.data.collision, 4, f.avatar);
            var controls = new CombatControls(f.world, f.sim, player, f.data.collision, message -> fail(message));
            pad(f, 9, 8, 0, 0x8027, 255, 80 | 75 << 8);
            pad(f, 80, 75, 0, 0x8027, 255, 9 | 8 << 8);
            controls.move(14, 8);
            assertTrue(controls.stepAvatar());
            scripts.update(0, 12);
            assertEquals(x(f.avatar), 80);
            assertEquals(y(f.avatar), 75);
            assertEquals(player.getX(), 80);
            assertNull(controls.order(f.avatar));
            assertEquals(CombatAI.distance(f.npc, f.avatar), 1);
            assertFalse(controls.stepAvatar());
            scripts.update(.1, 12);
            assertEquals(x(f.avatar), 80);
            assertTrue(player.tryMove(Direction.EAST));
            scripts.update(.2, 12);
            assertTrue(player.tryMove(Direction.WEST));
            scripts.update(.3, 12);
            assertEquals(player.getX(), 9);
        }
    }

    @Test public void exactLiftAndOneShotWithWaitingCompanion() throws Exception {
        try (Fixture f = fixture()) {
            f.world.setFlag(f.npc, 6, true);
            f.sim.setSchedule(f.npc, NpcSimulation.WAIT);
            var scripts = scheduler(f);
            pad(f, 10, 8, 1, 0x8927, 255, 60 | 50 << 8);
            scripts.update(0, 12);
            assertEquals(x(f.avatar), 8);
            var motion = new ActorMotion(f.data.collision, f.avatar);
            assertTrue(motion.move(8, 8, 1));
            scripts.update(.1, 12);
            assertEquals(x(f.avatar), 60);
            assertEquals(x(f.npc), 12);
            assertTrue(motion.move(10, 8, 1));
            scripts.update(.2, 12);
            assertEquals(x(f.avatar), 10);
        }
    }

    @Test public void partyTriggerResolvesLocalMarkerAndPreservesElevation() throws Exception {
        try (Fixture f = fixture()) {
            f.world.setFlag(f.npc, 6, true);
            var scripts = scheduler(f);
            pad(f, 12, 10, 0, 0x17, 3, 0);
            ObjectEntry marker = pad(f, 68, 16, 2, 9, 3, 0);
            marker.frameIndex = 6;
            scripts.update(0, 12);
            assertEquals(x(f.avatar), 68);
            assertEquals(y(f.avatar), 16);
            assertEquals(f.avatar.tz, 2);
        }
    }

    @Test public void missingLinkAndOutOfMapDestinationDoNotMoveOrConsume() throws Exception {
        try (Fixture f = fixture()) {
            var scripts = scheduler(f);
            var missing = pad(f, 8, 8, 0, 0x27, 7, 0);
            var invalid = pad(f, 8, 8, 0, 0x27, 0xffff, 0);
            pad(f, 280, 8, 0, 9, 7, 0).frameIndex = 6;
            scripts.update(0, 12);
            assertEquals(x(f.avatar), 8);
            assertEquals(missing.egg.typeWord, 0x27);
            assertEquals(invalid.egg.typeWord, 0x27);
        }
    }
}
