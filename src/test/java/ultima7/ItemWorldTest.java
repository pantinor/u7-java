package ultima7;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.GameData.ObjectEntry;
import ultima7.NpcSimulationTest.Fixture;

public class ItemWorldTest {
    private static class Scene implements AutoCloseable, UsecodeWorld.Gumps {
        final Fixture f = new Fixture(15, 8, NpcSimulation.WAIT, NpcSimulationTest.timetable(new int[0][]));
        public void close() { f.close(); }
        final List<String> lines = new ArrayList<>();
        final UsecodeScheduler scripts;
        boolean open = true;

        Scene() throws Exception {
            for (int id : new int[]{157, 159, 292, 377, 509, 662, 779, 785, 873}) {
                f.data.shape(id, false, false, 1, 1, 1).frames = f.data.records.get(100).frames;
            }
            byte[] flags = new byte[2048];
            flags[0x3b] = 1;
            scripts = new UsecodeScheduler(new Usecode(Path.of(TestGameData.directory(), "USECODE")),
                    flags, f.world, f.data.collision, (o, s) -> fail("Unexpected prompt " + s.waiting() + s.error()),
                    line -> {
                        assertFalse(line.contains("failed") || line.contains("not implemented"), line);
                        lines.add(line);
                    });
            f.world.gumps = this;
        }

        public boolean open() { return open; }
        public void close(ObjectEntry item) { open = false; }
        public void say(ObjectEntry item, String text) { lines.add("Inventory " + text); }

        Object call(int id, Object... args) {
            return f.world.intrinsic(id, args, f.avatar);
        }

        ObjectEntry place(int shape, int x, int y) {
            ObjectEntry item = (ObjectEntry) call(0x24, shape);
            assertEquals(call(0x26, List.of(x, y, 0)), 1);
            return item;
        }
    }

    @Test public void watchAndFishingUseOriginalScripts() throws Exception {
        try (Scene s = new Scene()) {
            var watch = s.place(159, 9, 8);
            var use = s.scripts.interact(watch);
            assertEquals(use.waiting(), Usecode.Wait.DONE, use.error());
            assertTrue(s.lines.get(0).matches("Inventory .*\\d+:\\d\\d.*"), s.lines.toString());
            var rod = s.place(662, 10, 8);
            s.f.data.shape(550, false, true, 1, 1, 0);
            s.f.data.terrain(11, 8, 550);
            assertEquals(s.call(0x90, ItemInteraction.tile(11, 8, 0)), 1);
            assertEquals(s.call(0x90, List.of(11, 8, 3)), 1);
            assertEquals(s.call(0x90, ItemInteraction.target(rod)), 0);
            assertEquals(s.call(0x90, List.of(-1, 8)), 0);
            // The rod rolls 1..10 against the nearby fish count.
            for (int i = 0; i < 10; i++) s.place(509, 11 + i, 8);
            use = s.scripts.interact(rod);
            assertFalse(s.open);
            assertTrue(use.selectTarget(ItemInteraction.tile(11, 8, 0)), use.error());
            assertEquals(use.waiting(), Usecode.Wait.DONE, use.error());
            assertTrue(s.f.data.chunk(9, 8).objects.stream()
                    .anyMatch(o -> o.shapeIndex == 377 && o.frameIndex == 12 && o.tx == 9 && o.ty == 8));
            s.f.run(1);
            use = s.scripts.interact(rod);
            assertTrue(use.selectTarget(ItemInteraction.tile(12, 8, 0)));
            assertEquals(use.waiting(), Usecode.Wait.DONE, use.error());
            assertTrue(s.lines.toString().contains("cannot reach"), s.lines.toString());
        }
    }

    @Test public void scriptedSeating() throws Exception {
        for (int shape : new int[]{292, 873}) try (Scene s = new Scene()) {
            var f = s.f;
            s.call(0x1e, f.npc);
            var chair = s.place(shape, 10, 9);
            // BG indexes the sorted alternative seats by party position, including the Avatar.
            s.place(shape, 11, 9);
            s.place(shape, 13, 9);
            var use = s.scripts.interact(chair);
            assertEquals(use.waiting(), Usecode.Wait.DONE, use.error());
            f.run(2);
            assertEquals(ActorMotion.x(f.avatar), 10, s.lines.toString());
            assertEquals(ActorMotion.y(f.avatar), 8);
            assertEquals(f.avatar.frameIndex, 10);
            assertEquals(ActorMotion.x(f.npc), 13, s.lines.toString());
            assertEquals(f.npc.frameIndex, 10);
            new ActorMotion(f.data.collision, f.avatar).step(9, 8, 0);
            f.run(.2);
            assertEquals(f.sim.scheduleType(f.npc), NpcSimulation.FOLLOW);
        }
    }

    @Test public void occupiedChairAndRotatedChair() throws Exception {
        try (Scene s = new Scene()) {
            var chair = s.place(873, 14, 8);
            chair.frameIndex = 1;
            s.call(0x46, -356, chair);
            assertFalse(s.f.sim.resting());
            assertTrue(s.lines.get(0).contains("occupied"));
            s.call(0x3e, -1, List.of(22, 8));
            s.call(0x46, -356, chair);
            s.f.run(3);
            assertEquals(s.call(0x18, -356), List.of(15, 8, 0));
            assertEquals(s.f.avatar.frameIndex, 58);
            var f = s.f;
            s.call(0x1e, f.npc);
            var resumed = new NpcSimulation(f.data.collision,
                    NpcSchedules.read(NpcSimulationTest.timetable(new int[0][])), f.world);
            assertEquals(resumed.scheduleType(f.avatar), 16);
            resumed.setSchedule(f.npc, 16);
            assertTrue(new ActorMotion(f.data.collision, f.avatar).step(16, 8, 0));
            resumed.act(.05f);
            assertEquals(resumed.scheduleType(f.npc), NpcSimulation.FOLLOW);
        }
    }

    @Test public void moveItemActorAndParty() throws Exception {
        try (Scene s = new Scene()) {
            var f = s.f;
            var item = s.place(159, 9, 8);
            Inventory.detach(item);
            item.owner = f.npc;
            f.npc.contents.add(item);
            assertEquals(s.call(0x3e, item, List.of(-1, 10)), 0);
            assertSame(item.owner, f.npc);
            assertEquals(s.call(0x3e, item, List.of(21, 10, 2)), 1);
            assertNull(item.owner);
            assertFalse(f.npc.contents.contains(item));
            assertEquals(s.call(0x18, item), List.of(21, 10, 2));
            s.call(0x3f, f.npc);
            assertTrue(f.npc.hidden);
            assertEquals(s.call(0x3e, -1, List.of(18, 10)), 1);
            assertFalse(f.npc.hidden);
            assertEquals(f.sim.state(f.npc).ax, 18);
            s.call(0x1e, f.npc);
            assertEquals(s.call(0x3e, -356, List.of(30, 30)), 1);
            assertEquals(s.call(0x18, -1), List.of(18, 10, 0));
            assertEquals(s.call(0x3e, -357, List.of(50, 50)), 1);
            assertEquals(s.call(0x18, -356), List.of(50, 50, 0));
            assertTrue(Math.abs(ActorMotion.x(f.npc) - 50) <= 8);
        }
    }

    @Test public void environmentScriptsAndSound() throws Exception {
        try (Scene s = new Scene()) {
            var f = s.f;
            assertEquals(s.call(0x62), 0);
            f.data.shape(200, true, false, 1, 1, 1);
            f.data.object(200, 8, 8, 5);
            assertEquals(s.call(0x62), 1);
            assertEquals(s.call(0x5a), 0);
            f.avatar.shapeIndex = 989;
            assertEquals(s.call(0x5a), 1);
            f.avatar.shapeIndex = 100;
            List<Integer> sounds = new ArrayList<>();
            f.sim.combat.onSound(sounds::add);
            s.call(0x0f, 2);
            s.call(0x86, 62, f.avatar);
            s.call(1, f.avatar, List.of(0x23, 0x58, 7));
            assertEquals(s.call(0x79, f.avatar), 1);
            assertFalse(s.scripts.controls(f.avatar));
            f.run(.5);
            assertEquals(s.call(0x79, f.avatar), 0);
            assertEquals(sounds, List.of(2, 62, 7));
        }
    }

    @Test public void orbWalksToGate() throws Exception {
        try (Scene s = new Scene()) {
            var orb = s.place(785, 8, 9);
            s.f.data.chunk(519, 491);
            List<Integer> sounds = new ArrayList<>();
            s.f.sim.combat.onSound(sounds::add);
            var use = s.scripts.interact(orb);
            assertEquals(use.waiting(), Usecode.Wait.TARGET, use.error());
            assertTrue(use.selectTarget(ItemInteraction.tile(10, 8, 0)));
            assertEquals(use.waiting(), Usecode.Wait.DONE, use.error());
            assertTrue(s.f.sim.resting(), s.lines.toString());
            assertTrue(s.f.data.chunk(10, 8).objects.stream().anyMatch(o -> o.shapeIndex == 157 && o.quality == 2), s.lines.toString());
            s.f.run(3);
            assertFalse(s.f.sim.resting());
            assertFalse(s.open);
            // The original script sometimes knocks the Avatar back instead.
            if (sounds.contains(62)) assertTrue(s.f.world.health(s.f.avatar) < 18);
            else assertEquals(s.call(0x18, -356), List.of(519, 491, 0), sounds + " " + s.lines);
        }
    }

    @Test public void blockedOrbPathClosesGate() throws Exception {
        try (Scene s = new Scene()) {
            var orb = s.place(785, 8, 9);
            var use = s.scripts.interact(orb);
            assertTrue(use.selectTarget(ItemInteraction.tile(11, 8, 0)));
            assertTrue(s.f.sim.resting());
            s.f.data.shape(221, true, false, 1, 1, 6);
            s.f.data.object(221, 9, 8, 0);
            s.f.run(4);
            assertFalse(s.f.sim.resting());
            assertEquals(s.call(0x18, -356), List.of(8, 8, 0));
            assertFalse(s.f.data.chunk(11, 8).objects.stream().anyMatch(o -> o.shapeIndex == 157));
            assertTrue(s.lines.stream().noneMatch(line -> line.contains("cannot reach")));
        }
    }
}
