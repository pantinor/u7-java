package ultima7;

import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.NpcSimulationTest.Fixture;

public class CombatControlsTest {
    private Fixture fixture() {
        return new Fixture(16, 8, NpcSimulation.COMBAT, NpcSimulationTest.timetable(new int[0][]));
    }

    private CombatControls controls(Fixture f) {
        var movement = new PlayerMovement(f.data.collision, 4, f.avatar);
        var controls = new CombatControls(f.world, f.sim, movement, f.data.collision, message -> fail(message));
        return controls;
    }

    private void hostile(Fixture f) {
        f.world.intrinsic(0x3d, new Object[]{f.npc, CombatAI.EVIL}, f.npc);
    }

    @Test public void explorationWalkDetoursRedirectsAndStopsAtDestination() {
        try (Fixture f = fixture()) {
            var controls = controls(f);
            f.data.shape(101, true, false, 1, 1, 5);
            f.data.object(101, 10, 8, 0);
            controls.move(14, 8);
            assertTrue(controls.stepAvatar());
            controls.move(12, 8);
            for (int i = 0; i < 20 && controls.order(f.avatar) != null; i++) {
                controls.stepAvatar();
                assertFalse(ActorMotion.x(f.avatar) == 10 && ActorMotion.y(f.avatar) == 8);
            }
            assertFalse(controls.active);
            assertNull(controls.order(f.avatar));
            assertEquals(ActorMotion.x(f.avatar), 12);
            assertEquals(ActorMotion.y(f.avatar), 8);
            assertFalse(controls.stepAvatar());
            controls.move(18, 8);
            controls.cancel(f.avatar);
            assertFalse(controls.stepAvatar());
        }
    }

    @Test public void manualAndInterfacePausesAreIndependent() {
        try (Fixture f = fixture()) {
            var controls = controls(f);
            controls.togglePause();
            f.sim.pauseWhen(() -> true);
            f.run(1);
            f.sim.pauseWhen(() -> false);
            f.run(1);
            assertTrue(controls.paused());
            assertEquals(f.sim.elapsedSeconds(), 0.0);
            controls.togglePause();
            f.run(1);
            assertTrue(f.sim.elapsedSeconds() > .9);
            assertFalse(controls.active);
        }
    }

    @Test public void dangerStartsCombatAndInjuryWarnsWithoutPausing() {
        try (Fixture f = fixture()) {
            var warnings = new java.util.ArrayList<String>();
            var controls = new CombatControls(f.world, f.sim, new PlayerMovement(f.data.collision, 4, f.avatar),
                    f.data.collision, warnings::add);
            hostile(f);
            f.run(.5);
            assertTrue(controls.active);
            assertFalse(controls.paused());
            assertSame(controls.engagedOpponent(), f.npc);
            assertTrue(controls.stepAvatar());
            f.world.intrinsic(0x21, new Object[]{f.avatar, 3, -14}, f.avatar);
            f.run(.2);
            assertEquals(warnings, java.util.List.of("Avatar is critically injured"));
            assertFalse(controls.paused());
            f.world.applyCombatDamage(f.npc, 100);
            f.run(.6);
            assertFalse(controls.active);
            assertNull(controls.engagedOpponent());
        }
    }

    @Test public void distantMoveDisengagesUntilCancelled() {
        try (Fixture f = fixture()) {
            var controls = controls(f);
            hostile(f);
            f.run(.2);
            controls.move(8, 19);
            f.run(.6);
            assertTrue(controls.retreating());
            assertNull(controls.engagedOpponent());
            assertTrue(controls.stepAvatar());
            controls.clearSelection();
            f.run(.6);
            assertFalse(controls.retreating());
            assertSame(controls.engagedOpponent(), f.npc);
        }
    }

    @Test public void retreatReleasesCompanionWhenTimeResumes() {
        try (Fixture f = fixture()) {
            var companion = f.person(2, 9, 8, NpcSimulation.FOLLOW);
            var world = new UsecodeWorld(f.data.regions, f.data.records);
            var sim = new NpcSimulation(f.data.collision, NpcSchedules.read(NpcSimulationTest.timetable(new int[0][])), world);
            world.setFlag(companion, 6, true);
            world.intrinsic(0x3d, new Object[]{f.npc, CombatAI.EVIL}, f.npc);
            var controls = new CombatControls(world, sim, new PlayerMovement(f.data.collision, 4, f.avatar),
                    f.data.collision, message -> fail(message));
            sim.act(.1f);
            assertSame(sim.state(companion).opponent, f.npc);
            controls.togglePause();
            controls.move(8, 19);
            sim.act(.1f);
            assertSame(sim.state(companion).opponent, f.npc);
            controls.togglePause();
            for (int i = 0; i < 6; i++) sim.act(.1f);
            assertNull(sim.state(companion).opponent);
            assertNull(controls.engagedOpponent());
        }
    }

    @Test public void oneOrderPerMemberAndResumeFollowing() {
        try (Fixture f = fixture()) {
            f.world.setFlag(f.npc, 6, true);
            var controls = controls(f);
            controls.togglePause();
            controls.move(20, 5);
            controls.move(10, 10);
            controls.select(f.npc);
            controls.move(14, 12);
            assertEquals(controls.order(f.avatar).x, 10);
            assertEquals(controls.order(f.npc).x, 14);
            f.run(1);
            assertFalse(controls.stepAvatar());
            assertEquals(ActorMotion.x(f.avatar), 8);
            assertEquals(ActorMotion.x(f.npc), 16);
            controls.togglePause();
            for (int i = 0; i < 40; i++) {
                f.run(.1);
                controls.stepAvatar();
            }
            assertEquals(ActorMotion.x(f.avatar), 10);
            assertEquals(ActorMotion.y(f.avatar), 10);
            assertNull(controls.order(f.npc));
            f.run(3);
            assertTrue(CombatAI.distance(f.avatar, f.npc) < 4);
        }
    }

    @Test public void singleClickEngageAndRevalidate() {
        try (Fixture f = fixture()) {
            var controls = controls(f);
            hostile(f);
            controls.togglePause();
            controls.select(f.npc);
            assertSame(controls.target, f.npc);
            assertSame(controls.order(f.avatar).target, f.npc);
            assertFalse(controls.stepAvatar());
            controls.togglePause();
            for (int i = 0; i < 16; i++) {
                f.run(.1);
                controls.stepAvatar();
            }
            assertEquals(CombatAI.distance(f.avatar, f.npc), 1);
            assertTrue(ActorMotion.x(f.avatar) > 8);
            f.world.setFlag(f.npc, 0, true);
            f.run(.1);
            assertNull(controls.order(f.avatar));
            assertNull(controls.target);
        }
    }

    @Test public void cancellingOrLeavingCombatDropsQueuedOrders() {
        try (Fixture f = fixture()) {
            var controls = controls(f);
            controls.togglePause();
            controls.move(20, 15);
            controls.cancel(f.avatar);
            assertNull(controls.order(f.avatar));
            controls.move(17, 12);
            controls.reset();
            assertFalse(controls.paused());
            assertNull(controls.order(f.avatar));
            assertFalse(controls.stepAvatar());
        }
    }
}
