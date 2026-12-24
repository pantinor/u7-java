package ultima7;

import com.badlogic.gdx.utils.GdxNativesLoader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.testng.annotations.Test;
import ultima7.GameData.Frame;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import ultima7.Shapes.ShapeClass;
import static org.testng.Assert.*;

public class NpcSimulationTest {
    static byte[] timetable(int[][]... npcs) {
        int total = 0; for (int[][] list : npcs) total += list.length;
        ByteBuffer b = ByteBuffer.allocate(4 + (npcs.length + 1) * 2 + total * 4).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(npcs.length + 1).putShort((short) 0);
        int offset = 0; for (int[][] list : npcs) { offset += list.length; b.putShort((short) offset); }
        for (int[][] list : npcs) for (int[] e : list)
            b.put((byte) (e[0] | e[1] << 3)).put((byte) e[2]).put((byte) e[3]).put((byte) (e[3] / 256 * 12 + e[2] / 256));
        return b.array();
    }

    static final class Fixture implements AutoCloseable {
        final CollisionTestWorld data = new CollisionTestWorld();
        final List<Frame> allocated = new ArrayList<>();
        final ObjectEntry avatar, npc;
        final UsecodeWorld world;
        final NpcSimulation sim;

        Fixture(int x, int y, int type, byte[] timetable) {
            GdxNativesLoader.load();
            for (int cy = 0; cy < 8; cy++) for (int cx = 0; cx < 8; cx++) data.chunk(cx * 16, cy * 16);
            ShapeRecord r = data.shape(100, true, false, 1, 1, 4); r.tfa[1] = ShapeClass.HUMAN.id;
            r.frames = new Frame[64];
            for (int i = 0; i < r.frames.length; i++) { r.frames[i] = new Frame(i, 0, 0, 0, 0); allocated.add(r.frames[i]); }
            avatar = person(0, 8, 8, 31); npc = person(1, x, y, type);
            world = new UsecodeWorld(data.regions, data.records);
            sim = new NpcSimulation(data.collision, NpcSchedules.read(timetable), world);
        }
        ObjectEntry person(int id, int x, int y, int type) {
            ObjectEntry a = data.object(100, x, y, 0);
            a.npc = new NpcLoader.Npc(id, "Test", x, y, 0, 100, 0, true, false, 0, type);
            a.npc.properties[0] = 18; a.npc.properties[3] = 18;
            a.frame = data.records.get(100).frame(0); return a;
        }
        void run(double seconds) { for (int i = 0; i < Math.ceil(seconds * 20); i++) sim.act(.05f); }
        @Override public void close() {
            sim.close();
            for (Frame f : allocated) f.bi.dispose();
        }
    }

    @Test public void originalScheduleLayoutAndMidnightFallback() {
        NpcSchedules schedules = NpcSchedules.read(timetable(new int[][]{{2, 7, 1079, 2214}, {7, 14, 1100, 2200}}));
        assertTrue(schedules.entries(0).isEmpty());
        NpcSchedules.Entry e = schedules.at(1, 2);
        assertEquals(e.type, 7); assertEquals(e.x, 1079); assertEquals(e.y, 2214); assertEquals(e.lift, 0);
        assertEquals(schedules.at(1, 0).type, 14); assertEquals(schedules.at(1, 6).type, 7);
        assertNull(schedules.at(2, 0));
    }

    @Test public void invalidScheduleOffsetsAndTruncationAreRejected() {
        byte[] good = timetable(new int[][]{{2, 10, 10, 10}});
        byte[] truncated = java.util.Arrays.copyOf(good, good.length - 1);
        expectInvalid(truncated);
        byte[] bad = good.clone(); bad[4] = 1; expectInvalid(bad);
        bad = good.clone(); bad[bad.length - 1] = (byte) 144; expectInvalid(bad);
    }
    private void expectInvalid(byte[] bytes) {
        try { NpcSchedules.read(bytes); fail("Invalid timetable accepted"); } catch (IllegalArgumentException expected) { }
    }

    @Test public void walksAroundObstaclesAndMovesTheExistingObjectBetweenChunks() {
        try (Fixture f = new Fixture(12, 10, 11, timetable(new int[][]{{2, 10, 24, 10}}))) {
            f.data.shape(101, true, false, 1, 1, 6);
            for (int y = 6; y <= 13; y++) f.data.object(101, 16, y, 0);
            f.run(15);
            assertTrue(Math.max(Math.abs(ActorMotion.x(f.npc) - 24), Math.abs(ActorMotion.y(f.npc) - 10)) <= 3);
            assertSame(f.npc.currentChunk, f.data.chunk(24, 10));
            assertFalse(f.data.chunk(12, 10).objects.stream().anyMatch(o -> o == f.npc));
            assertEquals(f.npc.currentChunk.objects.stream().filter(o -> o == f.npc).count(), 1L);
            assertEquals(f.npc.frameIndex & 15, 0, "Arrival restores standing pose");
        }
    }

    @Test public void npcWalkFramesIncludeStandingBetweenStepsAndSupportReflections() {
        try (Fixture f = new Fixture(12, 10, 15, timetable(new int[0][]))) {
            ActorMotion motion = new ActorMotion(f.data.collision, f.npc);
            int[] expected = {49, 48, 50, 48};
            for (int i = 0; i < 4; i++) { assertTrue(motion.step(13 + i, 10, 0)); assertEquals(f.npc.frameIndex, expected[i]); }
            motion.stand(); assertEquals(f.npc.frameIndex, 48);
            // Original humanoids store only 0..31; east/west use bit-5 reflection.
            f.data.records.get(100).frames = java.util.Arrays.copyOf(f.data.records.get(100).frames, 32);
            assertTrue(motion.step(17, 10, 0)); assertEquals(f.npc.frameIndex, 49); assertNotNull(f.npc.frame);
            assertFalse(motion.frame(127));
            f.npc.frame.bi.dispose();
        }
    }

    @Test public void pauseFreezesClockAndActionsWithoutResumeCatchup() {
        try (Fixture f = new Fixture(12, 10, 11, timetable(new int[][]{{2, 10, 25, 10}}))) {
            f.sim.pauseWhen(() -> true); f.run(20);
            assertEquals(ActorMotion.x(f.npc), 12); assertEquals(f.sim.gameMinutes(), 360);
            f.sim.pauseWhen(() -> false); f.run(1);
            assertTrue(ActorMotion.x(f.npc) < 20); assertEquals(f.sim.gameMinutes(), 360);
            f.run(5); assertTrue(f.sim.gameMinutes() >= 361);
        }
    }

    @Test public void periodChangeInterruptsOldWalkingAndUsecodeControlsRuntime() {
        try (Fixture f = new Fixture(12, 10, 11, timetable(new int[][]{{2, 11, 25, 10}, {3, 10, 12, 24}}))) {
            f.run(1); f.sim.setGameMinutes(540); f.run(15);
            assertEquals(f.world.intrinsic(0x1c, new Object[]{f.npc}, f.npc), 10);
            assertTrue(Math.max(Math.abs(ActorMotion.x(f.npc) - 12), Math.abs(ActorMotion.y(f.npc) - 24)) <= 3);
            f.world.intrinsic(0x1d, new Object[]{f.npc, 15}, f.npc);
            int x = ActorMotion.x(f.npc), y = ActorMotion.y(f.npc); f.run(5);
            assertEquals(ActorMotion.x(f.npc), x); assertEquals(ActorMotion.y(f.npc), y);
            assertEquals(f.world.intrinsic(0x38, new Object[0], f.npc), 9);
        }
    }

    @Test public void distantActorsReconcileWithoutSearchingAndActivateNearTheAvatar() {
        try (Fixture f = new Fixture(90, 90, 11, timetable(new int[][]{{2, 10, 110, 110}, {3, 11, 100, 100}}))) {
            f.run(1); assertEquals(ActorMotion.x(f.npc), 110); assertEquals(f.sim.lastPathNodes, 0);
            assertFalse(f.sim.state(f.npc).active);
            new ActorMotion(f.data.collision, f.avatar).move(100, 100, 0); f.run(1);
            assertTrue(f.sim.state(f.npc).active);
        }
    }

    private static NpcSimulation.State waitForSubmission(Fixture f) {
        var state = f.sim.state(f.npc);
        for (int i = 0; i < 120 && state.pending == null; i++) f.sim.act(.05f);
        assertNotNull(state.pending);
        return state;
    }

    private static void drainWorker(Fixture f, NpcSimulation.State state) throws InterruptedException {
        // Freeze game time so the live fallback cannot mask a failed worker search.
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (state.pending != null && System.nanoTime() < deadline) {
            Thread.sleep(1);
            f.sim.act(0);
        }
        assertNull(state.pending);
    }

    @Test public void distantNpcWalksIntoViewForANearbyShiftWithoutMovingAvatar() throws Exception {
        try (Fixture f = new Fixture(90, 90, 10, timetable(new int[][]{{2, 10, 90, 90}, {3, 10, 15, 12}}))) {
            f.sim.setGameMinutes(539);
            f.run(4);
            assertFalse(f.sim.state(f.npc).active);
            var s = waitForSubmission(f);
            assertTrue(s.pending.radius > 0);
            assertEquals(ActorMotion.x(f.npc), 90);
            drainWorker(f, s);
            assertNotNull(s.path);
            assertTrue(CombatAI.distance(f.avatar, f.npc) >= GameScreen.OFFSCREEN_RADIUS);
            assertTrue(ActorMotion.x(f.npc) < 90);
            f.run(12);
            assertFalse(s.travel);
            assertTrue(Math.abs(ActorMotion.x(f.npc) - 15) <= 3);
            assertTrue(Math.abs(ActorMotion.y(f.npc) - 12) <= 3);
            assertEquals(ActorMotion.x(f.avatar), 8);
            assertEquals(ActorMotion.y(f.avatar), 8);
        }
    }

    @Test public void scheduleChangeInvalidatesPendingApproach() {
        try (Fixture f = new Fixture(90, 90, 10, timetable(new int[][]{{2, 10, 15, 12}}))) {
            var s = waitForSubmission(f);
            f.sim.setSchedule(f.npc, NpcSimulation.WAIT);
            assertNull(s.pending);
            f.run(12);
            assertEquals(ActorMotion.x(f.npc), 90);
            assertEquals(ActorMotion.y(f.npc), 90);
            assertFalse(s.travel);
        }
    }

    @Test public void liveBlockerOverridesWorkerRouteAndTriggersReplan() throws Exception {
        try (Fixture f = new Fixture(12, 10, 10, timetable(new int[][]{{2, 10, 25, 10}}))) {
            var s = waitForSubmission(f);
            f.data.shape(101, true, false, 1, 1, 6);
            f.data.object(101, 13, 10, 0);
            drainWorker(f, s);
            assertEquals(ActorMotion.x(f.npc), 12);
            assertEquals(s.retries, 1);
            f.run(12);
            assertTrue(ActorMotion.x(f.npc) >= 22);
        }
    }

    @Test public void navigationUsesOnlyFixedGeometryAndRespectsChunkEdges() {
        var data = new CollisionTestWorld();
        data.shape(101, true, false, 2, 1, 6);
        data.shape(102, false, true, 1, 1, 0);
        var wall = data.object(101, 16, 8, 0);
        wall.fixed = true;
        data.terrain(14, 9, 102);
        data.object(101, 13, 8, 0); // Movable obstruction, checked at execution.
        var map = new NavigationMap(data.collision);
        var request = new NpcTaskExecutor.Request(1, 11, 8, 0, 18, 8, 0, 0, 1, 1, 4, 0, 0, 0);
        // Changes after construction cannot leak into a running search.
        data.chunk(16, 8).objects.clear();
        data.terrain(14, 9, 0);
        assertEquals(map.walkingLift(request, 14, 8, 0, 15, 8), -1);
        assertEquals(map.walkingLift(request, 14, 8, 0, 15, 7), -1);
        assertEquals(map.walkingLift(request, 14, 8, 0, 14, 9), -1);
        assertEquals(map.walkingLift(request, 11, 8, 0, 12, 8), 0);
        var route = NpcPathfinder.calculate(map, request);
        assertNotNull(route);
        assertTrue(route.stream().anyMatch(step -> step.y != 8));
        assertEquals(route.get(route.size() - 1).x, 18);
    }

    @Test public void partyMembersFollowAndLeaveTheirDailyJobsAlone() {
        try (Fixture f = new Fixture(25, 10, 11, timetable(new int[][]{{2, 10, 30, 30}, {3, 10, 40, 40}}))) {
            f.world.intrinsic(0x1e, new Object[]{f.npc}, f.npc); f.run(8);
            assertEquals(f.sim.scheduleType(f.npc), 31);
            assertTrue(Math.max(Math.abs(ActorMotion.x(f.npc) - 8), Math.abs(ActorMotion.y(f.npc) - 8)) <= 3);
            f.sim.setGameMinutes(540); f.run(1); assertEquals(f.sim.scheduleType(f.npc), 31);
            f.world.intrinsic(0x1f, new Object[]{f.npc}, f.npc); f.run(15);
            assertEquals(f.sim.scheduleType(f.npc), 10);
            assertTrue(Math.abs(ActorMotion.x(f.npc) - 40) <= 3);
        }
    }

    @Test public void dismissalReturnsOnlySelectedCompanionToScheduleOrOriginalHome() {
        byte[] times = timetable(new int[][]{{0, 14, 20, 20}, {3, 10, 88, 80}}, new int[0][]);
        try (Fixture f = new Fixture(10, 8, 11, times)) {
            ObjectEntry other = f.person(2, 72, 65, NpcSimulation.WAIT);
            var world = new UsecodeWorld(f.data.regions, f.data.records);
            var sim = new NpcSimulation(f.data.collision, NpcSchedules.read(times), world);
            sim.setGameMinutes(10 * 60);
            var controls = new CombatControls(world, sim, new PlayerMovement(f.data.collision, 4, f.avatar),
                    f.data.collision, message -> fail(message));
            world.setFlag(f.npc, 6, true);
            world.setFlag(other, 6, true);
            world.guardMember(other);
            assertTrue(new ActorMotion(f.data.collision, other).move(9, 9, 0));
            controls.select(other);
            controls.move(15, 15);
            assertNotNull(controls.order(other));
            f.data.shape(101, true, false, 1, 1, 6);
            f.data.object(101, 88, 80, 0);
            world.dismissCompanion(f.npc);
            assertEquals(world.partyMembers(), List.of(f.avatar, other));
            assertSame(controls.member, other);
            assertTrue(other.npc.guarded);
            assertNotNull(controls.order(other));
            assertEquals(ActorMotion.x(other), 9);
            assertEquals(ActorMotion.y(other), 9);
            world.dismissCompanion(other);
            assertEquals(world.partyMembers(), List.of(f.avatar));
            assertEquals(ActorMotion.x(f.avatar), 8);
            assertEquals(ActorMotion.y(f.avatar), 8);
            assertSame(controls.member, f.avatar);
            assertNull(controls.order(other));
            assertFalse(other.npc.guarded);
            assertEquals(sim.scheduleType(f.npc), 10);
            assertEquals(Math.max(Math.abs(ActorMotion.x(f.npc) - 88), Math.abs(ActorMotion.y(f.npc) - 80)), 1);
            assertEquals(sim.scheduleType(other), NpcSimulation.WAIT);
            assertEquals(ActorMotion.x(other), 72);
            assertEquals(ActorMotion.y(other), 65);
            sim.act(.1f);
            assertFalse(world.isParty(other));
            world.setFlag(other, 6, true);
            assertEquals(sim.scheduleType(other), NpcSimulation.FOLLOW);
        }
    }

    @Test public void dismissalUnequipsOnlyInvisibilityRingsAndKeepsThemInInventory() {
        try (Fixture f = new Fixture(10, 8, 11, timetable(new int[0][]))) {
            ObjectEntry left = new ObjectEntry(), right = new ObjectEntry();
            left.owner = right.owner = f.npc;
            left.shapeIndex = right.shapeIndex = 296;
            left.inventorySlot = Equipment.Slot.FINGER.id;
            right.inventorySlot = Equipment.Slot.OTHER_FINGER.id;
            f.npc.contents.addAll(List.of(left, right));
            f.world.setFlag(f.npc, 6, true);
            assertEquals(f.world.objectFlags(f.npc) & 1L, 1L);
            f.world.dismissCompanion(f.npc);
            assertEquals(f.world.objectFlags(f.npc) & 1L, 0L);
            assertEquals(f.npc.contents, List.of(left, right));
            for (ObjectEntry ring : f.npc.contents) {
                assertSame(ring.owner, f.npc);
                assertEquals(ring.inventorySlot, -1);
            }

            f.world.setFlag(f.npc, 6, true);
            left.shapeIndex = 297; // Protection
            left.inventorySlot = Equipment.Slot.FINGER.id;
            right.inventorySlot = Equipment.Slot.OTHER_FINGER.id;
            f.world.intrinsic(0x1f, new Object[]{f.npc}, f.npc);
            assertEquals(left.inventorySlot, Equipment.Slot.FINGER.id);
            assertEquals(right.inventorySlot, -1);
            assertEquals(f.npc.contents, List.of(left, right));
        }
    }

    @Test public void dismissedCompanionWalksAwayThenFinishesDistantTripOffscreen() {
        try (Fixture f = new Fixture(10, 8, 11, timetable(new int[][]{{0, 10, 110, 8}}))) {
            f.world.intrinsic(0x1e, new Object[]{f.npc}, f.npc);
            f.world.intrinsic(0x1f, new Object[]{f.npc}, f.npc);
            f.world.intrinsic(0x1d, new Object[]{f.npc, 11}, f.npc);
            f.run(2);
            assertTrue(ActorMotion.x(f.npc) > 10 && ActorMotion.x(f.npc) < 56);
            f.run(30);
            assertTrue(Math.abs(ActorMotion.x(f.npc) - 110) <= 3);
            assertEquals(f.sim.scheduleType(f.npc), 10);
        }
    }

    @Test public void waitHereCancelsTravelAndLaterLoiterIsLocal() {
        try (Fixture f = new Fixture(10, 8, 11, timetable(new int[][]{{0, 10, 110, 8}}))) {
            f.world.intrinsic(0x1e, new Object[]{f.npc}, f.npc);
            f.world.intrinsic(0x1f, new Object[]{f.npc}, f.npc);
            f.world.intrinsic(0x1d, new Object[]{f.npc, 15}, f.npc);
            f.sim.setGameMinutes(540);
            f.run(10);
            assertEquals(f.sim.scheduleType(f.npc), 15);
            assertEquals(ActorMotion.x(f.npc), 10);
            assertEquals(ActorMotion.y(f.npc), 8);
            f.sim.setSchedule(f.npc, 11);
            assertEquals(f.sim.scheduleType(f.npc), 11);
        }
    }

    @Test public void joinedPartyFormsStaggeredRowsAndTurnsWithAvatar() {
        try (Fixture f = new Fixture(5, 11, 15, timetable(new int[0][]))) {
            ObjectEntry[] party = {f.npc, f.person(2, 11, 11, 15), f.person(3, 3, 13, 15),
                    f.person(4, 8, 13, 15), f.person(5, 13, 13, 15)};
            UsecodeWorld world = new UsecodeWorld(f.data.regions, f.data.records);
            NpcSimulation sim = new NpcSimulation(f.data.collision, NpcSchedules.read(timetable(new int[0][])), world);
            for (ObjectEntry member : party) world.intrinsic(0x1e, new Object[]{member}, member);
            for (int i = 0; i < 40; i++) sim.act(.05f);
            int[] lateral = {-2, 2, -4, 0, 4};
            for (int i = 0; i < party.length; i++) {
                assertEquals(ActorMotion.x(party[i]), 8 + lateral[i]);
                assertEquals(ActorMotion.y(party[i]), i < 2 ? 10 : 12);
            }
            ActorMotion avatar = new ActorMotion(f.data.collision, f.avatar);
            for (int x = 9; x <= 24; x++) {
                assertTrue(avatar.step(x, 8, 0));
                sim.act(PlayerMovement.STEP_SECONDS);
            }
            for (int i = 0; i < 40; i++) sim.act(.05f);
            for (int i = 0; i < party.length; i++) {
                assertEquals(ActorMotion.x(party[i]), i < 2 ? 22 : 20);
                assertEquals(ActorMotion.y(party[i]), 8 + lateral[i]);
            }
        }
    }

    @Test public void companionsKeepUpAtAvatarSpeedAndReactToTurnsWithoutAnIdleDelay() {
        try (Fixture f = new Fixture(12,10,15,timetable(new int[0][]))) {
            f.world.intrinsic(0x1e,new Object[]{f.npc},f.npc);
            f.run(2);
            ActorMotion avatar = new ActorMotion(f.data.collision,f.avatar);
            for (Direction direction : new Direction[]{Direction.EAST,Direction.SOUTH,Direction.WEST}) {
                for (int n = 0; n < 20; n++) {
                    int x = ActorMotion.x(f.avatar) + direction.dx, y = ActorMotion.y(f.avatar) + direction.dy;
                    int z = avatar.walkingLift(ActorMotion.x(f.avatar),ActorMotion.y(f.avatar),f.avatar.tz,x,y,null);
                    assertTrue(avatar.step(x,y,z));
                    f.run(PlayerMovement.STEP_SECONDS);
                    assertTrue(Math.max(Math.abs(ActorMotion.x(f.npc)-x),Math.abs(ActorMotion.y(f.npc)-y)) <= 3,
                            "Companion must keep pace while walking and turning");
                }
            }
            f.run(.5);
            assertTrue(Math.max(Math.abs(ActorMotion.x(f.npc)-ActorMotion.x(f.avatar)),Math.abs(ActorMotion.y(f.npc)-ActorMotion.y(f.avatar))) <= 2);
            assertEquals(f.npc.frameIndex & 15,0,"Companion stands when caught up");
        }
    }

    @Test public void goToMovesOnlyJoinedCompanionsAndResetsTheirPaths() {
        try (Fixture f = new Fixture(25, 10, 15, timetable(new int[0][]))) {
            ObjectEntry second = f.person(2, 27, 12, 15);
            ObjectEntry waiting = f.person(3, 12, 12, 15);
            ObjectEntry occupied = f.person(4, 95, 95, 15);
            UsecodeWorld world = new UsecodeWorld(f.data.regions, f.data.records);
            NpcSimulation sim = new NpcSimulation(f.data.collision, NpcSchedules.read(timetable(new int[0][])), world);
            world.intrinsic(0x1e, new Object[]{f.npc}, f.npc);
            world.intrinsic(0x1e, new Object[]{second}, second);
            for (int i = 0; i < 10; i++) sim.act(.05f);
            new PlayerMovement(f.data.collision, 4, f.avatar).setPosition(96, 96, 0);
            sim.teleportCompanions();
            for (ObjectEntry member : new ObjectEntry[]{f.npc, second}) {
                int x = ActorMotion.x(member), y = ActorMotion.y(member);
                assertEquals(Math.max(Math.abs(x - 96), Math.abs(y - 96)), 1);
                assertFalse(x == ActorMotion.x(occupied) && y == ActorMotion.y(occupied));
                assertEquals(sim.scheduleType(member), NpcSimulation.FOLLOW);
            }
            assertFalse(ActorMotion.x(f.npc) == ActorMotion.x(second) && ActorMotion.y(f.npc) == ActorMotion.y(second));
            assertEquals(ActorMotion.x(waiting), 12);
            assertEquals(ActorMotion.y(waiting), 12);
            for (int i = 0; i < 40; i++) sim.act(.05f);
            assertTrue(Math.abs(ActorMotion.x(f.npc) - 96) <= 2);
            assertTrue(Math.abs(ActorMotion.x(second) - 96) <= 2);
        }
    }

    @Test public void companionSpacingUsesJoinOrderRatherThanNpcNumber() {
        try (Fixture f = new Fixture(25,10,15,timetable(new int[0][]))) {
            ObjectEntry laterNpcNumber = f.person(8,25,12,15);
            UsecodeWorld world = new UsecodeWorld(f.data.regions, f.data.records);
            NpcSimulation sim = new NpcSimulation(f.data.collision,NpcSchedules.read(timetable(new int[0][])),world);
            world.intrinsic(0x1e,new Object[]{laterNpcNumber},laterNpcNumber);
            world.intrinsic(0x1e,new Object[]{f.npc},f.npc);
            for (int n = 0; n < 160; n++) sim.act(.05f);
            for (ObjectEntry member : new ObjectEntry[]{laterNpcNumber,f.npc})
                assertTrue(Math.max(Math.abs(ActorMotion.x(member)-8),Math.abs(ActorMotion.y(member)-8)) <= 2,
                        "First companions have the same close spacing regardless of NPC ID");
            assertFalse(ActorMotion.x(laterNpcNumber)==ActorMotion.x(f.npc)&&ActorMotion.y(laterNpcNumber)==ActorMotion.y(f.npc),"Companions do not overlap");
        }
    }

    @Test public void companionFallsInLineInCorridorThenReturnsToFlank() {
        try (Fixture f = new Fixture(6, 8, 15, timetable(new int[0][]))) {
            f.data.shape(101, true, false, 1, 1, 6);
            for (int x = 3; x <= 16; x++) {
                f.data.object(101, x, 7, 0);
                f.data.object(101, x, 9, 0);
            }
            f.world.intrinsic(0x1e, new Object[]{f.npc}, f.npc);
            ActorMotion avatar = new ActorMotion(f.data.collision, f.avatar);
            for (int x = 9; x <= 24; x++) {
                assertTrue(avatar.step(x, 8, 0));
                f.run(PlayerMovement.STEP_SECONDS);
                if (x <= 16) {
                    assertEquals(ActorMotion.y(f.npc), 8);
                    assertTrue(x - ActorMotion.x(f.npc) <= 3);
                }
            }
            f.run(.5);
            assertEquals(ActorMotion.x(f.npc), 22);
            assertEquals(ActorMotion.y(f.npc), 6);
        }
    }

    @Test public void companionsStillPathAroundWallsWhenDirectFollowingIsBlocked() {
        try (Fixture f = new Fixture(25,10,15,timetable(new int[0][]))) {
            f.data.shape(101,true,false,1,1,6);
            for (int y = 0; y <= 12; y++) f.data.object(101,16,y,0);
            f.world.intrinsic(0x1e,new Object[]{f.npc},f.npc);
            f.run(12);
            assertTrue(Math.max(Math.abs(ActorMotion.x(f.npc)-8),Math.abs(ActorMotion.y(f.npc)-8)) <= 2,"Companion navigates around the end of a wall");
        }
    }

    private void trapFollower(Fixture f) {
        f.data.shape(101, true, false, 1, 1, 6);
        int x = ActorMotion.x(f.npc), y = ActorMotion.y(f.npc);
        for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++) {
            if (dx != 0 || dy != 0) f.data.object(101, x + dx, y + dy, 0);
        }
        f.world.setFlag(f.npc, 6, true);
    }

    @Test public void strandedFollowerEntersFromOffscreenAfterThreeFailures() {
        try (Fixture f = new Fixture(40, 8, 15, timetable(new int[0][]))) {
            trapFollower(f);
            var s = f.sim.state(f.npc);
            int failures = 0, previous = 32;
            boolean entered = false;
            for (int i = 0; i < 240; i++) {
                f.sim.act(.05f);
                assertTrue(f.sim.lastPathNodes <= NpcSimulation.PATH_BUDGET);
                failures = Math.max(failures, s.retries);
                int distance = CombatAI.distance(f.avatar, f.npc);
                if (!entered && (ActorMotion.x(f.npc) != 40 || ActorMotion.y(f.npc) != 8)) {
                    assertEquals(failures, 3);
                    assertTrue(distance >= GameScreen.OFFSCREEN_RADIUS);
                    entered = true;
                } else if (entered) {
                    assertTrue(Math.abs(distance - previous) <= 1, "Walk into view one step at a time");
                }
                previous = distance;
            }
            assertTrue(entered);
            assertTrue(previous <= 2);
        }
    }

    @Test public void trappedVisibleFollowerStaysPutAndWaitCancelsAnOffscreenApproach() {
        try (Fixture f = new Fixture(18, 8, 15, timetable(new int[0][]))) {
            trapFollower(f);
            f.run(8);
            assertEquals(ActorMotion.x(f.npc), 18);
            assertEquals(ActorMotion.y(f.npc), 8);
        }
        try (Fixture f = new Fixture(40, 8, 15, timetable(new int[0][]))) {
            trapFollower(f);
            var s = f.sim.state(f.npc);
            for (int i = 0; i < 100 && (s.search == null || !s.search.fromOffscreen); i++) f.sim.act(.05f);
            assertTrue(s.search != null && s.search.fromOffscreen);
            f.sim.setSchedule(f.npc, NpcSimulation.WAIT);
            f.run(5);
            assertEquals(ActorMotion.x(f.npc), 40);
            assertEquals(ActorMotion.y(f.npc), 8);
        }
    }

    @Test public void sealedRoomUsesNearbyFreeTileOnlyForAbleFollowers() {
        try (Fixture f = new Fixture(90, 8, 15, timetable(new int[0][]))) {
            trapFollower(f);
            for (int i = 0; i <= 16; i++) {
                f.data.object(101, 16, i, 0);
                f.data.object(101, i, 16, 0);
            }
            f.world.setFlag(f.npc, StatusEffects.PARALYSIS, true);
            f.run(3);
            assertEquals(ActorMotion.x(f.npc), 90);
            f.world.setFlag(f.npc, StatusEffects.PARALYSIS, false);
            f.run(8);
            int distance = CombatAI.distance(f.avatar, f.npc);
            assertTrue(distance > 0 && distance <= 2);
        }
    }

    @Test public void pathfindingAndEventWorkStayWithinPerFrameBudgets() {
        try (Fixture f = new Fixture(12, 10, 11, timetable(new int[][]{{2, 10, 30, 30}}))) {
            f.data.shape(101, true, false, 1, 1, 6);
            for (int y = 0; y < 64; y++) f.data.object(101, 20, y, 0);
            NpcPathfinder search = new NpcPathfinder(f.data.collision, new ActorMotion(f.data.collision, f.npc), 30, 10, 0, 0);
            while (!search.done) assertTrue(search.advance(7) <= 7);
            assertTrue(search.expanded <= NpcPathfinder.MAX_NODES);
            for (int i = 0; i < 200; i++) {
                f.sim.act(.05f);
                assertTrue(f.sim.lastEvents <= NpcSimulation.EVENT_BUDGET); assertTrue(f.sim.lastPathNodes <= NpcSimulation.PATH_BUDGET);
            }
        }
    }

    @Test public void seatsUseChairFacingAndSleepUsesBeds() {
        try (Fixture f = new Fixture(12, 10, 16, timetable(new int[0][]))) {
            f.data.shape(873, false, false, 1, 1, 1);
            ObjectEntry chair = f.data.object(873, 14, 10, 0); chair.frameIndex = 1;
            f.run(8); assertEquals(ActorMotion.x(f.npc), 15); assertEquals(f.npc.frameIndex, 58);
            f.data.shape(696, true, false, 2, 1, 1); f.data.object(696, 18, 10, 0);
            f.sim.setSchedule(f.npc, 14); f.run(8);
            assertEquals(f.npc.frameIndex & 15, 13); assertEquals(f.world.intrinsic(0x88, new Object[]{f.npc, 1}, f.npc), 1);
            f.sim.setSchedule(f.npc, 10); f.run(1);
            assertEquals(f.npc.frameIndex & 15, 0); assertEquals(f.world.intrinsic(0x88, new Object[]{f.npc, 1}, f.npc), 0);
        }
    }

    @Test public void occupiedBedChecksEntireFootprint() throws Exception {
        try (Fixture f = new Fixture(12, 7, 15, timetable(new int[0][]))) {
            f.data.shape(696, true, false, 5, 3, 1);
            ObjectEntry bed = f.data.object(696, 15, 8, 0);
            List<String> messages = new ArrayList<>();
            new UsecodeScheduler(new Usecode(UsecodeTest.function(1, 0, 0, "", new int[0], 0x25)),
                    new byte[0], f.world, f.data.collision, (actor, session) -> fail(), messages::add);
            f.world.intrinsic(0x77, new Object[]{bed}, bed);
            assertFalse(f.sim.resting());
            assertTrue(messages.get(0).contains("occupied"));
            assertEquals(ActorMotion.x(f.avatar), 8);
        }
    }

    @Test public void magicalSleepExpiresWithoutSkippingHours() {
        try (Fixture f = new Fixture(12, 10, 15, timetable(new int[0][]))) {
            f.world.setFlag(f.avatar, 1, true);
            f.world.setFlag(f.npc, 1, true);
            f.run(4);
            assertTrue(f.world.cannotAct(f.avatar, false));
            assertEquals(f.avatar.frameIndex & 15, 13);
            f.world.setFlag(f.npc, 1, false);
            assertFalse(f.world.cannotAct(f.npc, false));
            f.run(7);
            assertFalse(f.world.cannotAct(f.avatar, false));
            assertEquals(f.avatar.frameIndex & 15, 0);
            assertEquals(f.sim.gameMinutes(), 362);
        }
    }

    @Test public void originalBedScripts() throws Exception {
        String directory = TestGameData.directory();
        for (int hours : new int[]{8, 0, 4, -1}) {
            try (Fixture f = new Fixture(8, 10, 15, timetable(new int[0][]))) {
                for (int shape : new int[]{696, 583, 1011}) {
                    f.data.shape(shape, true, false, shape == 696 ? 5 : 3,
                            shape == 696 ? 3 : shape == 583 ? 1 : 5, 1).frames = f.data.records.get(100).frames;
                }
                ObjectEntry bed = f.data.object(hours == 4 ? 583 : 696, 15, 8, 0);
                if (hours != 4) bed.frameIndex = 3;
                byte[] flags = new byte[2048];
                flags[0x3b] = 1;
                if (hours >= 0) f.world.setFlag(f.npc, 6, true);
                f.world.intrinsic(0x21, new Object[]{f.npc, 9, 9 - f.world.actorProperties(f.npc)[9]}, f.npc);
                f.world.intrinsic(0x21, new Object[]{f.npc, 3, -8}, f.npc);
                f.world.intrinsic(0x21, new Object[]{f.avatar, 3, -16}, f.avatar);
                f.world.intrinsic(0x21, new Object[]{f.avatar, 9, 18 - f.world.actorProperties(f.avatar)[9]}, f.avatar);
                int[] prompts = {0};
                UsecodeScheduler scripts = new UsecodeScheduler(new Usecode(Path.of(directory, "USECODE")),
                        flags, f.world, f.data.collision, (actor, session) -> {
                    for (int i = 0; i < 20 && session.waiting() != Usecode.Wait.DONE; i++) {
                        if (session.waiting() == Usecode.Wait.NUMBER) {
                            prompts[0]++;
                            assertEquals(session.initial(), 8);
                            assertEquals(f.avatar.frameIndex & 15, 13);
                            assertTrue(session.number(hours));
                        } else if (session.waiting() == Usecode.Wait.TEXT) session.advance();
                        else fail(session.waiting() + " " + session.error());
                    }
                    assertEquals(session.waiting(), Usecode.Wait.DONE);
                }, line -> fail(line));
                if (hours == 4) {
                    Usecode.Session unroll = scripts.interact(bed);
                    assertEquals(unroll.waiting(), Usecode.Wait.DONE, unroll.error());
                    f.run(3);
                    assertEquals(bed.shapeIndex, 1011);
                    assertEquals(bed.frameIndex, 17);
                }
                // Check the bed cure before the first independent poison pulse at five seconds.
                f.world.setFlag(f.avatar, 8, true);
                Usecode.Session start = scripts.interact(bed);
                assertEquals(start.waiting(), Usecode.Wait.DONE, start.error());
                assertTrue(f.sim.resting());
                f.run(2);
                if (hours != 0) assertEquals(f.sim.darkness(), 1f);
                f.run(2.8);
                assertEquals(prompts[0], hours < 0 ? 0 : 1);
                assertFalse(f.sim.resting());
                assertFalse(f.world.cannotAct(f.avatar, false));
                assertEquals(f.avatar.frameIndex & 15, 0);
                int slept = (f.sim.gameMinutes() - 360) / 60;
                if (hours < 0) assertTrue(slept >= 6 && slept <= 15);
                else {
                    assertEquals(slept, hours);
                    assertEquals(f.sim.scheduleType(f.npc), NpcSimulation.FOLLOW);
                }
                assertEquals(f.world.actorProperties(f.avatar)[3], Math.min(18, 2 + slept * 2));
                assertEquals(f.world.actorProperties(f.avatar)[9], 18 - slept);
                assertEquals(f.world.actorProperties(f.npc)[3], 10, "Hungry companions receive no healing");
                assertEquals(f.world.objectFlags(f.avatar) & 256, hours == 0 ? 256L : 0L);
                assertEquals(bed.frameIndex, hours == 4 ? 0 : 3);
                assertEquals(bed.shapeIndex, hours == 4 ? 583 : 696);
                assertEquals(f.sim.darkness(), 0f);
            }
        }
    }

    @Test public void originalGameScheduleFileLoads() throws Exception {
        String directory = TestGameData.directory();
        NpcSchedules schedules = NpcSchedules.read(Files.readAllBytes(Path.of(directory, "SCHEDULE.DAT")));
        int total = 0; for (int id = 1; id < 256; id++) total += schedules.entries(id).size();
        assertTrue(total > 200); assertNotNull(schedules.at(1, 2));
    }

    @Test public void unlockedDoorsCanBeUsedButLockedDoorsBlockTheRoute() {
        try (Fixture f = new Fixture(10, 12, 11, timetable(new int[][]{{2, 10, 10, 4}}))) {
            ShapeRecord closed = f.data.shape(270, true, false, 4, 1, 6);
            ShapeRecord open = f.data.shape(376, true, false, 1, 4, 6);
            closed.tfa[1] = open.tfa[1] = (1 << 5) | ShapeClass.QUALITY.id;
            closed.frames = open.frames = f.data.records.get(100).frames;
            f.data.shape(101, true, false, 1, 1, 6);
            for (int x = 0; x < 128; x++) if (x < 9 || x > 12) f.data.object(101, x, 9, 0);
            ObjectEntry door = f.data.object(270, 12, 9, 0); door.frameIndex = 2;
            f.run(6); assertTrue(ActorMotion.y(f.npc) > 9, "Locked door is not bypassed");
            door.frameIndex = 0; f.run(20);
            assertEquals(door.shapeIndex, 376); assertEquals(door.frameIndex, 1);
            assertTrue(ActorMotion.y(f.npc) <= 7, "NPC opens door and walks through");
        }
    }

    @Test public void dynamicBlockersAreRecheckedAndVisibleFailuresDoNotTeleport() {
        try (Fixture f = new Fixture(12, 10, 11, timetable(new int[][]{{2, 10, 25, 10}}))) {
            f.data.shape(101, true, false, 1, 1, 6);
            f.run(.6);
            NpcSimulation.State s = f.sim.state(f.npc);
            int x = ActorMotion.x(f.npc), y = ActorMotion.y(f.npc);
            for (int dy = -1; dy <= 1; dy++) for (int dx = -1; dx <= 1; dx++)
                if (dx != 0 || dy != 0) f.data.object(101, x + dx, y + dy, 0);
            f.run(20);
            assertEquals(ActorMotion.x(f.npc), x); assertEquals(ActorMotion.y(f.npc), y);
            assertTrue(s.active, "Visible trapped NPC remains active for retries");
        }
    }

    @Test public void blockedOffscreenTravelStillReachesTheScheduledBed() {
        try (Fixture f = new Fixture(46, 8, 11, timetable(new int[][]{{0, 14, 11, 9}}))) {
            f.data.shape(101, true, false, 1, 1, 6);
            for (int y = 7; y <= 9; y++) for (int x = 45; x <= 47; x++) {
                if (x != 46 || y != 8) f.data.object(101, x, y, 0);
            }
            f.data.shape(1011, true, false, 1, 2, 1);
            var bed = f.data.object(1011, 11, 8, 0);
            f.run(20);
            assertSame(f.sim.state(f.npc).furniture, bed);
            assertTrue(f.world.asleep(f.npc));
            assertEquals(f.npc.frameIndex, 13);
        }
    }

    @Test public void diagonalCornersAndRotatedCreatureFootprintsAreRespected() {
        try (Fixture f = new Fixture(12, 10, 15, timetable(new int[0][]))) {
            f.data.shape(101, true, false, 1, 1, 6); f.data.object(101, 13, 10, 0);
            ActorMotion motion = new ActorMotion(f.data.collision, f.npc);
            assertFalse(motion.step(13, 11, 0), "Cannot cut a blocked diagonal corner");
            f.data.records.get(100).dims = new int[]{2, 1, 4};
            f.data.object(101, 11, 11, 0);
            assertFalse(motion.step(12, 11, 0), "Whole creature footprint must fit");
        }
    }

    @Test public void paralysisAndPartyFlagChangesControlTheSameRuntime() {
        try (Fixture f = new Fixture(12, 10, 11, timetable(new int[][]{{2, 10, 25, 10}}))) {
            f.world.intrinsic(0x89, new Object[]{f.npc, 7}, f.npc); f.run(5);
            assertEquals(ActorMotion.x(f.npc), 12);
            f.world.intrinsic(0x8a, new Object[]{f.npc, 7}, f.npc); f.run(5);
            assertTrue(ActorMotion.x(f.npc) > 12);
            f.world.intrinsic(0x89, new Object[]{f.npc, 6}, f.npc);
            assertEquals(f.sim.scheduleType(f.npc), 31);
        }
    }

    @Test public void occupiedChairIsNotSharedAndWorkstationsAreApproached() {
        try (Fixture f = new Fixture(12, 10, 16, timetable(new int[0][]))) {
            f.data.shape(873, false, false, 1, 1, 1);
            ObjectEntry chair = f.data.object(873, 14, 10, 0); chair.frameIndex = 1;
            f.person(2, 15, 10, 15); // Already occupying the chair's sitting tile.
            // The roster is intentionally loaded once; construct the runtime after adding the actor.
            UsecodeWorld world = new UsecodeWorld(f.data.regions, f.data.records);
            NpcSimulation sim = new NpcSimulation(f.data.collision, NpcSchedules.read(timetable(new int[0][])), world);
            for (int i = 0; i < 100; i++) sim.act(.05f);
            assertNotEquals(f.npc.frameIndex & 15, 10);
            f.data.shape(991, true, false, 2, 2, 2); f.data.object(991, 20, 14, 0);
            sim.setSchedule(f.npc, 13);
            for (int i = 0; i < 300; i++) sim.act(.05f);
            assertTrue(ActorMotion.x(f.npc) >= 18 && ActorMotion.y(f.npc) >= 12, "Smith approaches the anvil");
            assertNotNull(sim.state(f.npc).station);
        }
    }

    @Test public void simultaneousNpcSearchesShareTheirBudgetAndAllGetUpdates() {
        try (Fixture f = new Fixture(12, 10, 1, timetable(new int[0][]))) {
            for (int id = 2; id <= 40; id++) f.person(id, 10 + id % 8 * 3, 14 + id / 8 * 3, 1);
            UsecodeWorld world = new UsecodeWorld(f.data.regions, f.data.records);
            NpcSimulation sim = new NpcSimulation(f.data.collision, NpcSchedules.read(timetable(new int[0][])), world);
            java.util.Set<ObjectEntry> moved = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            for (int tick = 0; tick < 500; tick++) {
                sim.act(.05f);
                assertTrue(sim.lastEvents <= NpcSimulation.EVENT_BUDGET); assertTrue(sim.lastPathNodes <= NpcSimulation.PATH_BUDGET);
                for (ObjectEntry a : world.actors()) if (a.npc.id > 0 && (ActorMotion.x(a) != a.npc.x || ActorMotion.y(a) != a.npc.y)) moved.add(a);
            }
            assertTrue(moved.size() >= 35, "NPC searches receive fair slices of the shared budget");
        }
    }
}
