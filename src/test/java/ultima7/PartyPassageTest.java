package ultima7;

import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.NpcSimulationTest.Fixture;
import static ultima7.ActorMotion.x;
import static ultima7.ActorMotion.y;

public class PartyPassageTest {
    private Fixture fixture(int x) {
        return new Fixture(x, 8, NpcSimulation.WAIT, NpcSimulationTest.timetable(new int[0][]));
    }

    private void corridor(Fixture f) {
        f.data.shape(101, true, false, 1, 1, 5);
        for (int x = 5; x <= 23; x++) {
            f.data.object(101, x, 7, 0);
            f.data.object(101, x, 9, 0);
        }
    }

    @Test public void idleNeighborStepsAsideBeforeSwapping() {
        try (Fixture f = fixture(9)) {
            var player = new PlayerMovement(f.data.collision, 4, f.avatar);
            assertTrue(player.tryMove(Direction.EAST));
            assertEquals(x(f.avatar), 9);
            assertEquals(x(f.npc), 9);
            assertEquals(Math.abs(y(f.npc) - 8), 1);
        }
    }

    @Test public void rightClickCanEndOnFollowerAcrossChunkBoundary() {
        try (Fixture f = fixture(16)) {
            corridor(f);
            f.world.setFlag(f.npc, 6, true);
            var player = new PlayerMovement(f.data.collision, 4, f.avatar);
            var controls = new CombatControls(f.world, f.sim, player, f.data.collision, reason -> fail(reason));
            controls.move(16, 8);
            for (int i = 0; i < 7; i++) {
                assertTrue(controls.stepAvatar());
                assertEquals(x(f.npc), 16, "Path search must not move a companion");
            }
            assertEquals(x(f.avatar), 15);
            assertTrue(controls.stepAvatar());
            assertNull(controls.order(f.avatar));
            assertEquals(player.getX(), 16);
            assertEquals(x(f.avatar), 16);
            assertEquals(x(f.npc), 15);
            assertSame(f.npc.currentChunk, f.data.chunk(15, 8));
            assertSame(f.avatar.currentChunk, f.data.chunk(16, 8));
            assertFalse(f.npc.currentChunk.objects.stream().anyMatch(o -> o == f.avatar));
            assertFalse(f.avatar.currentChunk.objects.stream().anyMatch(o -> o == f.npc));
        }
    }

    @Test public void rightClickWalksThroughTwoFollowersInSingleFile() {
        try (Fixture f = fixture(9)) {
            corridor(f);
            var other = f.person(2, 10, 8, NpcSimulation.FOLLOW);
            var world = new UsecodeWorld(f.data.regions, f.data.records);
            var sim = new NpcSimulation(f.data.collision, NpcSchedules.read(NpcSimulationTest.timetable(new int[0][])), world);
            world.setFlag(f.npc, 6, true);
            world.setFlag(other, 6, true);
            var player = new PlayerMovement(f.data.collision, 4, f.avatar);
            var controls = new CombatControls(world, sim, player, f.data.collision, reason -> fail(reason));
            controls.move(14, 8);
            for (int i = 0; i < 20 && controls.order(f.avatar) != null; i++) {
                controls.stepAvatar();
                sim.act(.1f);
                assertNotEquals(x(f.avatar), x(f.npc));
                assertNotEquals(x(f.avatar), x(other));
                assertNotEquals(x(f.npc), x(other));
            }
            assertEquals(player.getX(), 14);
            assertNull(controls.order(f.avatar));
        }
    }

    @Test public void checksAgainWhenFollowerFallsAsleepAfterPlanning() {
        try (Fixture f = fixture(10)) {
            corridor(f);
            f.world.setFlag(f.npc, 6, true);
            var controls = new CombatControls(f.world, f.sim, new PlayerMovement(f.data.collision, 4, f.avatar),
                    f.data.collision, reason -> fail(reason));
            controls.move(12, 8);
            assertTrue(controls.stepAvatar());
            f.world.setFlag(f.npc, 1, true);
            assertFalse(controls.stepAvatar());
            assertEquals(x(f.avatar), 9);
            assertEquals(x(f.npc), 10);
        }
    }

    @Test public void earlierCompanionCanPassLaterOneButCannotPushAvatar() {
        try (Fixture f = fixture(9)) {
            corridor(f);
            var other = f.person(2, 10, 8, NpcSimulation.FOLLOW);
            var world = new UsecodeWorld(f.data.regions, f.data.records);
            var sim = new NpcSimulation(f.data.collision, NpcSchedules.read(NpcSimulationTest.timetable(new int[0][])), world);
            world.setFlag(f.npc, 6, true);
            world.setFlag(other, 6, true);
            assertFalse(sim.state(other).motion.step(9, 8, 0));
            assertFalse(sim.state(f.npc).motion.step(8, 8, 0));
            assertTrue(sim.state(f.npc).motion.step(10, 8, 0));
            assertEquals(x(other), 9);
            assertEquals(x(f.npc), 10);
            assertEquals(x(f.avatar), 8);
        }
    }

    @Test public void neverDisplaceHostileSeatedOrWallBlockedActors() {
        try (Fixture f = fixture(9)) {
            var player = new PlayerMovement(f.data.collision, 4, f.avatar);
            f.world.intrinsic(0x3d, new Object[]{f.npc, CombatAI.EVIL}, f.npc);
            assertFalse(player.tryMove(Direction.EAST));
            f.world.intrinsic(0x3d, new Object[]{f.npc, CombatAI.GOOD}, f.npc);
            f.npc.frameIndex = 10;
            assertFalse(player.tryMove(Direction.EAST));
            f.npc.frameIndex = 0;
            f.data.shape(101, true, false, 1, 1, 5);
            f.data.object(101, 9, 8, 0);
            assertFalse(player.tryMove(Direction.EAST));
            assertEquals(x(f.avatar), 8);
            assertEquals(x(f.npc), 9);
            assertEquals(y(f.npc), 8);
        }
    }
}
