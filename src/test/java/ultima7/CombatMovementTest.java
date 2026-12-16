package ultima7;

import org.testng.annotations.Test;
import ultima7.GameData.ObjectEntry;
import ultima7.NpcSimulationTest.Fixture;
import static org.testng.Assert.*;

public class CombatMovementTest {
    private static Fixture encounter(int x) {
        Fixture f = new Fixture(x, 8, NpcSimulation.COMBAT, NpcSimulationTest.timetable(new int[0][]));
        align(f.world, f.npc, CombatAI.EVIL);
        return f;
    }

    private static void align(UsecodeWorld world, ObjectEntry actor, int alignment) {
        world.intrinsic(0x3d, new Object[]{actor, alignment}, actor);
    }

    private static void run(NpcSimulation sim, int ticks) {
        for (int i = 0; i < ticks; i++) {
            sim.act(.05f);
            assertTrue(sim.lastPathNodes <= NpcSimulation.PATH_BUDGET);
            assertTrue(sim.lastEvents <= NpcSimulation.EVENT_BUDGET);
        }
    }

    @Test public void alignmentPairsFollowExult() {
        boolean[][] expected = {
            {false, false, false, false}, {false, false, true, true},
            {false, true, false, true}, {false, true, true, false}
        };
        for (int a = 0; a < 4; a++) for (int b = 0; b < 4; b++) {
            assertEquals(CombatAI.enemies(a, b), expected[a][b]);
        }
    }

    @Test public void pursuitReplansAndStopsAdjacentWithoutDamage() {
        try (Fixture f = encounter(21)) {
            run(f.sim, 12);
            assertSame(f.sim.state(f.npc).opponent, f.avatar);
            int x = ActorMotion.x(f.npc);
            assertTrue(x < 21);
            f.sim.pauseWhen(() -> true);
            run(f.sim, 20);
            assertEquals(ActorMotion.x(f.npc), x);
            f.sim.pauseWhen(() -> false);
            assertTrue(new ActorMotion(f.data.collision, f.avatar).move(12, 13, 0));
            run(f.sim, 70);
            assertEquals(CombatAI.distance(f.avatar, f.npc), 1);
            assertEquals(f.world.health(f.avatar), 18);
            align(f.world, f.npc, CombatAI.GOOD);
            run(f.sim, 12);
            assertNull(f.sim.state(f.npc).opponent);
        }
    }

    @Test public void sightRangeWallsInvisibilityAndDisengagement() {
        try (Fixture f = encounter(29)) {
            f.run(1);
            assertNull(f.sim.state(f.npc).opponent);
            ActorMotion avatar = new ActorMotion(f.data.collision, f.avatar);
            assertTrue(avatar.move(12, 8, 0));
            f.data.shape(101, true, false, 1, 1, 5);
            ObjectEntry wall = f.data.object(101, 18, 8, 0);
            f.run(1);
            assertNull(f.sim.state(f.npc).opponent);
            wall.currentChunk.objects.remove(wall);
            f.world.setFlag(f.avatar, 0, true);
            f.run(1);
            assertNull(f.sim.state(f.npc).opponent);
            f.world.setFlag(f.avatar, 0, false);
            f.run(1);
            assertSame(f.sim.state(f.npc).opponent, f.avatar);
            assertTrue(avatar.move(60, 8, 0));
            f.run(1);
            assertNull(f.sim.state(f.npc).opponent);
            assertFalse(f.sim.state(f.npc).walking);
        }
    }

    @Test public void criticallyHurtActorRetreatsUnlessBerserk() {
        try (Fixture f = encounter(11)) {
            f.world.intrinsic(0x21, new Object[]{f.npc, 3, -16}, f.npc);
            run(f.sim, 20);
            assertTrue(f.sim.state(f.npc).fleeing);
            assertTrue(CombatAI.distance(f.avatar, f.npc) > 3);
            f.npc.npc.attackMode = 3;
            run(f.sim, 60);
            assertFalse(f.sim.state(f.npc).fleeing);
            assertEquals(CombatAI.distance(f.avatar, f.npc), 1);
        }
    }

    @Test public void interruptedNpcResumesDailyScheduleWhenThreatDisappears() {
        try (Fixture f = new Fixture(22, 8, NpcSimulation.LOITER, NpcSimulationTest.timetable(new int[0][]))) {
            ObjectEntry other = f.person(2, 16, 8, NpcSimulation.COMBAT);
            UsecodeWorld world = new UsecodeWorld(f.data.regions, f.data.records);
            NpcSimulation sim = new NpcSimulation(f.data.collision,
                    NpcSchedules.read(NpcSimulationTest.timetable(new int[0][])), world);
            align(world, f.npc, CombatAI.GOOD);
            align(world, other, CombatAI.EVIL);
            run(sim, 20);
            assertSame(sim.state(f.npc).opponent, other);
            assertEquals(sim.scheduleType(f.npc), NpcSimulation.COMBAT);
            align(world, other, CombatAI.NEUTRAL);
            run(sim, 20);
            assertNull(sim.state(f.npc).opponent);
            assertEquals(sim.scheduleType(f.npc), NpcSimulation.LOITER);
            assertEquals(sim.state(f.npc).ax, 22);
        }
    }

    @Test public void companionChangesTargetsThenResumesFormation() {
        try (Fixture f = new Fixture(9, 8, NpcSimulation.WAIT, NpcSimulationTest.timetable(new int[0][]))) {
            ObjectEntry first = f.person(2, 12, 8, NpcSimulation.COMBAT);
            ObjectEntry second = f.person(3, 17, 8, NpcSimulation.COMBAT);
            UsecodeWorld world = new UsecodeWorld(f.data.regions, f.data.records);
            NpcSimulation sim = new NpcSimulation(f.data.collision,
                    NpcSchedules.read(NpcSimulationTest.timetable(new int[0][])), world);
            align(world, first, CombatAI.EVIL);
            align(world, second, CombatAI.EVIL);
            world.setFlag(f.npc, 6, true);
            run(sim, 15);
            assertSame(sim.state(f.npc).opponent, first);
            assertEquals(sim.scheduleType(f.npc), NpcSimulation.COMBAT);
            world.setFlag(first, 0, true);
            run(sim, 15);
            assertSame(sim.state(f.npc).opponent, second);
            align(world, second, CombatAI.NEUTRAL);
            run(sim, 80);
            assertNull(sim.state(f.npc).opponent);
            assertEquals(sim.scheduleType(f.npc), NpcSimulation.FOLLOW);
            assertTrue(CombatAI.distance(f.avatar, f.npc) <= 4);
        }
    }
}
