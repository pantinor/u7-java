package ultima7;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.headless.mock.graphics.MockGraphics;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.utils.GdxNativesLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import org.testng.annotations.Test;
import ultima7.GameData.ObjectEntry;
import ultima7.Shapes.ShapeClass;
import static org.mockito.Mockito.*;
import static org.testng.Assert.*;
import static ultima7.ActorMotion.x;
import static ultima7.ActorMotion.y;

public class EggEncounterTest {
    private WorldCollision map;
    private UsecodeWorld world;
    private NpcSimulation sim;
    private UsecodeScheduler scripts;
    private ObjectEntry avatar;

    private void enter(int tx, int ty) {
        assertTrue(new ActorMotion(map, avatar).move(tx, ty, 0));
        scripts.update(0, 12);
    }

    private ObjectEntry spawned(int shape, int tx, int ty) {
        var items = map.chunkAt(tx / 16, ty / 16).objects.stream()
                .filter(o -> o.temporary && o.shapeIndex == shape && x(o) == tx && y(o) == ty).toList();
        assertEquals(items.size(), 1, "Shape " + shape + " at " + tx + "," + ty);
        return items.get(0);
    }

    private void bind(GameData game) throws Exception {
        bind(game, false);
    }

    private void bind(GameData game, boolean advanceText) throws Exception {
        map = new WorldCollision(game.regions, game.records);
        world = new UsecodeWorld(game.regions, game.records);
        sim = new NpcSimulation(map, NpcSchedules.load(game.staticDir.resolve("SCHEDULE.DAT")), world);
        scripts = new UsecodeScheduler(new Usecode(game.staticDir.resolve("USECODE")), game.flags, world, map,
                (actor, session) -> {
                    if (!advanceText) fail("Unexpected dialogue");
                    while (session.waiting() == Usecode.Wait.TEXT) session.advance();
                    assertEquals(session.waiting(), Usecode.Wait.DONE);
                }, line -> {});
        avatar = world.actor(-356);
    }

    private ObjectEntry egg(CollisionTestWorld data, int tx, int word, int first, int second) {
        var egg = data.object(275, tx, 8, 0);
        egg.egg = new GameData.EggData(word, 100, first, second);
        return egg;
    }

    private void bind(NpcSimulationTest.Fixture f) throws Exception {
        avatar = f.avatar;
        world = f.world;
        map = f.data.collision;
        sim = f.sim;
        for (int id : new int[]{275, 915, 895, 3, 807}) {
            f.data.shape(id, false, false, 1, 1, 0).frames = f.data.records.get(100).frames;
        }
        scripts = new UsecodeScheduler(new Usecode(UsecodeTest.function(1, 0, 0, "", new int[0], 0x25)),
                new byte[4], world, map, (a, s) -> fail(), line -> fail(line));
    }

    @Test public void ambrosiaWeatherRearmsAfterLeavingTheChunkCache() throws Exception {
        try (var f = new NpcSimulationTest.Fixture(24, 24, NpcSimulation.WAIT, NpcSimulationTest.timetable(new int[0][]))) {
            bind(f);
            // Ambrosia's outer zone starts continuous sparkles. The inner zone replaces them for ten minutes.
            var outer = egg(f.data, 80, 0x7c28, WorldWeather.SPARKLE, 0);
            var inner = egg(f.data, 59, 0x5028, 10 << 8 | WorldWeather.SPARKLE, 0);
            enter(59, 8);
            assertEquals(world.weather.type(), WorldWeather.SPARKLE);
            enter(8, 8);
            assertEquals(inner.egg.typeWord & EggActivation.HATCHED, 0);
            assertEquals(outer.egg.typeWord & EggActivation.HATCHED, 0);
            enter(100, 8);
            assertEquals(world.weather.type(), WorldWeather.SPARKLE);
            enter(79, 8);
            int minute = world.gameMinutes();
            world.weather.update(minute + 9, avatar);
            assertEquals(world.weather.type(), WorldWeather.SPARKLE);
            world.weather.update(minute + 10, avatar);
            assertEquals(world.weather.type(), WorldWeather.CLEAR);
        }
    }

    @Test public void oldSaveDropsDistantContinuousDustAndRearmsWeatherEggs() throws Exception {
        try (var f = new NpcSimulationTest.Fixture(24, 24, NpcSimulation.WAIT, NpcSimulationTest.timetable(new int[0][]))) {
            bind(f);
            var outer = egg(f.data, 89, 0x7e28, WorldWeather.SPARKLE, 0);
            var inner = egg(f.data, 68, 0x5228, 10 << 8 | WorldWeather.SPARKLE, 0);
            var once = egg(f.data, 90, 0x0328, WorldWeather.FOG, 0);
            world.weather.set(WorldWeather.SPARKLE, 0, world.gameMinutes(), outer);
            scripts.restore(new SaveGame(), new ObjectEntry[]{outer, inner, once});
            assertEquals(world.weather.type(), WorldWeather.CLEAR);
            assertEquals(outer.egg.typeWord & EggActivation.HATCHED, 0);
            assertEquals(inner.egg.typeWord & EggActivation.HATCHED, 0);
            assertTrue((once.egg.typeWord & EggActivation.HATCHED) != 0);
            world.weather.set(WorldWeather.SPARKLE, 10, world.gameMinutes(), inner);
            scripts.restore(new SaveGame(), new ObjectEntry[]{outer, inner});
            assertEquals(world.weather.type(), WorldWeather.SPARKLE);
        }
    }

    @Test public void removingItemFromPedestalTriggersOriginOnlyAfterSuccessfulMove() throws Exception {
        try (var f = new NpcSimulationTest.Fixture(24, 24, NpcSimulation.WAIT, NpcSimulationTest.timetable(new int[0][]))) {
            bind(f);
            enter(8, 8);
            map.record(915).weight = 1;
            var inventory = world.inventoryFor(avatar);
            var pedestal = egg(f.data, 10, 0x8465, 15, 1);
            pedestal.tz = 2;
            var item = f.data.object(915, 10, 8, 2);
            assertNotNull(inventory.moveOnMap(item, map, 50, 50, 0));
            assertFalse(scripts.eggPending(pedestal));
            assertNull(inventory.store(item, avatar));
            assertTrue(scripts.eggPending(pedestal));
            scripts.update(1, 12);
            assertFalse(scripts.eggPending(pedestal));
            var second = f.data.object(915, 10, 8, 2);
            assertNull(inventory.moveOnMap(second, map, 8, 9, 0));
            assertTrue(scripts.eggPending(pedestal));
        }
    }

    @Test public void placementAndPickup() throws Exception {
        try (var f = new NpcSimulationTest.Fixture(24, 24, NpcSimulation.WAIT, NpcSimulationTest.timetable(new int[0][]))) {
            bind(f);
            map.record(915).weight = 1;
            map.record(915).tfa[1] = ShapeClass.QUANTITY.id;
            egg(f.data, 9, 1 | EggActivation.ONCE, 4, 915);
            egg(f.data, 10, 10 | (6 << 4), 0, 0);
            egg(f.data, 20, 1 | (7 << 4), 4, 895);
            var outside = egg(f.data, 21, 1 | (7 << 4), 4, 895);
            scripts.update(0, 12);
            var item = spawned(915, 9, 8);
            assertEquals(item.quality, 1);
            assertTrue((world.objectFlags(item) & (1L << 18)) != 0);
            var inventory = world.inventoryFor(avatar);
            assertNull(inventory.pickup(item));
            assertFalse(item.temporary);
            assertTrue(scripts.place(inventory.create(915, 0, 0), 10, 8, 4));
            assertFalse(map.chunkAt(1, 0).objects.stream().anyMatch(o -> o.temporary));
            assertNull(inventory.drop(item, map, 10, 8, 0));
            var field = spawned(895, 20, 8);
            assertEquals(outside.egg.typeWord & EggActivation.HATCHED, 0);
            enter(90, 90);
            assertNull(field.currentChunk);
            assertNotNull(item.currentChunk);
            enter(8, 8);
            assertFalse(map.chunkAt(0, 0).objects.stream().anyMatch(o -> o.temporary));
        }
    }

    @Test public void repeatingDirectionalTrap() throws Exception {
        try (var f = new NpcSimulationTest.Fixture(24, 24, NpcSimulation.WAIT, NpcSimulationTest.timetable(new int[0][]))) {
            bind(f);
            var weapon = map.record(3);
            weapon.damage = 5;
            weapon.projectile = 807;
            weapon.weaponRange = 12;
            weapon.weaponUse = 3;
            egg(f.data, 6, 6 | (2 << 4) | (3 << 10), 3, 2 | (5 << 8));
            scripts.update(0, 12);
            assertEquals(sim.combat.projectiles.size(), 1);
            var shot = sim.combat.projectiles.get(0);
            assertEquals(shot.endX, 18);
            assertEquals(shot.endY, 8);
            scripts.update(.99, 12);
            assertEquals(sim.combat.projectiles.size(), 1);
            scripts.update(1, 12);
            assertEquals(sim.combat.projectiles.size(), 2);
            assertTrue(new ActorMotion(map, avatar).move(90, 90, 0));
            scripts.update(2, 12);
            assertEquals(sim.combat.projectiles.size(), 2);
        }
    }

    @Test public void despawnRetiresNestedScriptsAndKeepsTransferredItems() throws Exception {
        try (var f = new NpcSimulationTest.Fixture(24, 24, NpcSimulation.WAIT, NpcSimulationTest.timetable(new int[0][]))) {
            bind(f);
            var creature = f.data.object(100, 12, 12, 0);
            var bag = new ObjectEntry();
            var scroll = new ObjectEntry();
            var kept = new ObjectEntry();
            creature.contents.add(bag);
            bag.owner = creature;
            bag.contents.add(scroll);
            scroll.owner = bag;
            bag.contents.add(kept);
            kept.owner = bag;
            scripts.schedule(scroll, java.util.List.of(0x23, 0x55, 1), 10);
            scripts.schedule(kept, java.util.List.of(0x23, 0x55, 1), 10);
            scripts.enqueue(scroll, 1, Usecode.INTERNAL);
            scripts.enqueue(avatar, 1, Usecode.INTERNAL, scroll);
            Inventory.detach(kept);
            avatar.contents.add(kept);
            kept.owner = avatar;
            world.despawn(creature);
            assertNull(scroll.owner);
            assertFalse(scripts.scheduled(scroll));
            assertTrue(scripts.scheduled(kept));

            var visited = new java.util.BitSet();
            visited.set(avatar.objectId = 1);
            visited.set(kept.objectId = 2);
            visited.set(scroll.objectId = 3); // Verify cancellation independently of the save filter.
            var saved = new SaveGame.Scripts();
            scripts.capture(saved, visited);
            assertTrue(saved.events.isEmpty());
            assertEquals(saved.tasks.size(), 1);
            assertEquals(saved.tasks.get(0).target, kept.objectId);

            visited.clear(scroll.objectId);
            scripts.schedule(scroll, java.util.List.of(0x55, 1), 10);
            scripts.schedule(avatar, java.util.List.of(0x23, java.util.List.of(scroll)), 10);
            scripts.enqueue(scroll, 1, Usecode.INTERNAL);
            scripts.enqueue(avatar, 1, Usecode.INTERNAL, scroll);
            scripts.enqueue(kept, 1, Usecode.INTERNAL);
            saved = new SaveGame.Scripts();
            scripts.capture(saved, visited);
            assertEquals(saved.events.size(), 1);
            assertEquals(saved.events.get(0)[0], kept.objectId);
            assertEquals(saved.tasks.size(), 1);
            assertEquals(saved.tasks.get(0).target, kept.objectId);
        }
    }

    @Test public void isleOfFireGolemDespawnAndSave() throws Exception {
        GdxNativesLoader.load();
        var graphics = Gdx.graphics;
        GL20 gl = Gdx.gl, gl20 = Gdx.gl20;
        GameData game = null, copy = null;
        Path path = Files.createTempFile("golem", ".sav");
        try {
            Gdx.graphics = new MockGraphics();
            Gdx.gl = Gdx.gl20 = mock(GL20.class, withSettings().stubOnly());
            game = GameDataLoader.newGame(Path.of(TestGameData.directory()));
            bind(game, true);
            var move = new PlayerMovement(map, 4, avatar);
            move.setPosition(2464, 1709, 0);
            sim.teleportCompanions();
            ObjectEntry golem = null, scroll = null;
            for (int ty = 1709; ty >= 1672; ty--) {
                move.setPosition(2464, ty, 0);
                for (int i = 0; i < 3; i++) sim.act(.05f);
                if (ty == 1694) {
                    golem = world.actors().stream().filter(o -> o.shapeIndex == 1015 && o.npc.spawnEgg != null
                            && x(o.npc.spawnEgg) == 2485 && y(o.npc.spawnEgg) == 1738).findFirst().orElseThrow();
                    scroll = golem.contents.stream().filter(o -> o.shapeIndex == 797 && o.quality == 244)
                            .findFirst().orElseThrow();
                    assertTrue(scripts.scheduled(scroll));
                }
            }
            assertNull(golem.currentChunk);
            assertTrue(golem.contents.isEmpty());
            assertNull(scroll.owner);
            assertFalse(scripts.scheduled(scroll));
            SaveGame.capture(game, world, sim, scripts, "Golem", null).write(path);
            var save = SaveGame.read(path);
            copy = GameDataLoader.savedGame(game.staticDir, save);
            bind(copy);
            save.restore(world, sim, scripts);
            assertEquals(x(avatar), 2464);
            assertEquals(y(avatar), 1672);
            SaveGame.capture(copy, world, sim, scripts, "Reloaded", null);
        } finally {
            if (copy != null) copy.dispose();
            if (game != null) game.dispose();
            Gdx.graphics = graphics;
            Gdx.gl = gl;
            Gdx.gl20 = gl20;
            Files.deleteIfExists(path);
        }
    }

    private ObjectEntry[] orrery() {
        ObjectEntry[] frames = new ObjectEntry[9];
        for (int cy = 1408 / 16; cy <= 1430 / 16; cy++) {
            for (int cx = 2880 / 16; cx <= 2902 / 16; cx++) {
                for (ObjectEntry item : map.chunkAt(cx, cy).objects) {
                    if (item.shapeIndex != 988) continue;
                    assertNull(frames[item.frameIndex], "Duplicate orrery frame " + item.frameIndex);
                    frames[item.frameIndex] = item;
                }
            }
        }
        for (ObjectEntry item : frames) assertNotNull(item);
        return frames;
    }

    private void checkOrrery() {
        ObjectEntry sun = orrery()[8];
        enter(2881, 1424);
        ObjectEntry[] first = orrery();
        assertSame(first[8], sun);
        assertEquals(x(first[0]), 2893);
        assertEquals(y(first[0]), 1417);
        var center = java.util.List.of(2891, 1420, 0);
        for (int state = 1; state <= 9; state++) {
            world.intrinsic(0x63, new Object[]{center, state}, null);
            assertSame(orrery()[8], sun);
        }
        ObjectEntry[] aligned = orrery();
        assertEquals(x(aligned[7]), 2890);
        assertEquals(y(aligned[7]), 1410);
        world.intrinsic(0x63, new Object[]{center, 10}, null);
        assertSame(orrery()[7], aligned[7]);
        enter(2800, 1424);
        enter(2881, 1424);
        assertEquals(x(orrery()[0]), 2893);
    }

    @Test public void sphereDestructionRemovesPreviouslyVisitedMoongatesOnReturn() throws Exception {
        GdxNativesLoader.load();
        var graphics = Gdx.graphics;
        GL20 gl = Gdx.gl, gl20 = Gdx.gl20;
        GameData game = null;
        try {
            Gdx.graphics = new MockGraphics();
            Gdx.gl = Gdx.gl20 = mock(GL20.class, withSettings().stubOnly());
            game = GameDataLoader.newGame(Path.of(TestGameData.directory()));
            bind(game, true);
            var gates = new Moongates(game.regions, map, game.flags);
            var britain = gates.getGates().stream().filter(o -> x(o) == 1233 && y(o) == 1311).findFirst().orElseThrow();
            var cleanup = map.chunkAt(1232 / 16, 1312 / 16).objects.stream()
                    .filter(o -> o.egg != null && o.egg.data2 == 0x6e0).findFirst().orElseThrow();
            game.flags[4] = 0;
            enter(1231, 1314);
            assertTrue(gates.getGates().contains(britain));
            assertTrue((cleanup.egg.typeWord & EggActivation.HATCHED) != 0);
            enter(1023, 2435);
            game.flags[4] = 1;
            enter(1231, 1314);
            assertNull(cleanup.currentChunk);
            assertNull(britain.currentChunk);
            gates.arrived(1233, 1311, 0);
            assertNull(gates.step(new PlayerMovement(map, 4, avatar)));
            assertNull(gates.destinationFor(britain));
            assertFalse(gates.contains(britain, 1233, 1311, 0));
            assertEquals(gates.getGates().size(), 9);
            assertTrue(gates.getGates().stream().anyMatch(o -> o.egg.data2 == 0x6f9));
        } finally {
            if (game != null) game.dispose();
            Gdx.graphics = graphics;
            Gdx.gl = gl;
            Gdx.gl20 = gl20;
        }
    }

    @Test public void alagnersHouseAfterAnEarlierVisit() throws Exception {
        GdxNativesLoader.load();
        var graphics = Gdx.graphics;
        GL20 gl = Gdx.gl, gl20 = Gdx.gl20;
        GameData game = null;
        try {
            Gdx.graphics = new MockGraphics();
            Gdx.gl = Gdx.gl20 = mock(GL20.class, withSettings().stubOnly());
            game = GameDataLoader.newGame(Path.of(TestGameData.directory()));
            game.flags[0x3b] = 1;
            bind(game, true);
            var tracks = new java.util.ArrayList<Integer>();
            world.voice = tracks::add;
            var victim = map.chunkAt(2234 / 16, 1913 / 16).objects.stream()
                    .filter(o -> o.shapeIndex == 867 && x(o) == 2234 && y(o) == 1913).findFirst().orElseThrow();
            enter(2232, 1915);
            assertEquals(victim.tz, 6);
            assertFalse(tracks.contains(3));
            enter(2170, 1915);
            game.flags[343] = 1;
            enter(2232, 1910);
            assertEquals(victim.tz, 1);
            assertEquals(game.flags[404], 1);
            assertFalse(tracks.contains(3));
            enter(2232, 1915);
            enter(2232, 1910);
            enter(2232, 1915);
            assertEquals(java.util.Collections.frequency(tracks, 3), 1);
        } finally {
            if (game != null) game.dispose();
            Gdx.graphics = graphics;
            Gdx.gl = gl;
            Gdx.gl20 = gl20;
        }
    }

    @Test public void originalEncountersAndSave() throws Exception {
        GdxNativesLoader.load();
        var graphics = Gdx.graphics;
        GL20 gl = Gdx.gl, gl20 = Gdx.gl20;
        GameData game = null, copy = null;
        Path path = Files.createTempFile("encounter", ".sav");
        try {
            Gdx.graphics = new MockGraphics();
            Gdx.gl = Gdx.gl20 = mock(GL20.class, withSettings().stubOnly());
            game = GameDataLoader.newGame(Path.of(TestGameData.directory()));
            game.flags[0x3b] = 1;
            bind(game);
            for (var member : world.partyMembers()) if (member != avatar) world.setFlag(member, 6, false);
            checkOrrery();
            enter(2051, 918);
            var lead = spawned(915, 2051, 918);
            enter(511, 1354);
            assertNull(lead.currentChunk);
            assertEquals(spawned(902, 511, 1354).frameIndex, 9);
            enter(2793, 1017);
            spawned(895, 2793, 1017);
            enter(2802, 2776);
            spawned(900, 2803, 2778);
            enter(2746, 954);
            spawned(768, 2747, 954);
            assertTrue(map.record(768).isSolid());
            // Find a walkable tile outside the field footprint for the summoner.
            var motion = new ActorMotion(map, avatar);
            boolean clear = false;
            for (int ty = 946; ty <= 962 && !clear; ty++) {
                for (int tx = 2738; tx <= 2754; tx++) {
                    int z = motion.footprintLift(tx, ty, 0, avatar.frameIndex, null);
                    if (z >= 0 && map.findWalkingLift(tx + 1, ty, z, 5) == z) {
                        clear = motion.move(tx, ty, z);
                        break;
                    }
                }
            }
            assertTrue(clear, "Missing room for summoner");
            var ally = world.spawnNear(avatar, 528, CombatAI.GOOD, false);
            assertNotNull(ally, "Summon at " + x(avatar) + "," + y(avatar) + "," + avatar.tz);
            SaveGame.capture(game, world, sim, scripts, "Eggs", null).write(path);
            var save = SaveGame.read(path);
            copy = GameDataLoader.savedGame(game.staticDir, save);
            bind(copy);
            save.restore(world, sim, scripts);
            var restored = save.object(ally.objectId);
            assertNull(restored.npc.spawnEgg);
            assertEquals(world.combatAlignment(restored), CombatAI.GOOD);
            assertSame(world.actor(-restored.npc.id), restored);
            var field = spawned(768, 2747, 954);
            enter(2802, 2776);
            assertNull(field.currentChunk);
            assertNull(restored.currentChunk);
            assertFalse(map.chunkAt(2803 / 16, 2778 / 16).objects.stream().anyMatch(o -> o.temporary && o.shapeIndex == 900));
            enter(2746, 954);
            spawned(768, 2747, 954);
            enter(2131, 1671);
            assertTrue(sim.combat.projectiles.isEmpty());
            enter(2132, 1671);
            assertEquals(sim.combat.projectiles.size(), 4);
            for (var p : sim.combat.projectiles) {
                assertSame(p.target, avatar);
                assertEquals(p.actor.egg.type(), 6);
                assertEquals(p.shot.sprite, 807);
            }
            for (int i = 0; i < 60 && !sim.combat.projectiles.isEmpty(); i++) sim.combat.animate(.05, sim, map);
            assertTrue(sim.combat.projectiles.isEmpty());
        } finally {
            if (copy != null) copy.dispose();
            if (game != null) game.dispose();
            Gdx.graphics = graphics;
            Gdx.gl = gl;
            Gdx.gl20 = gl20;
            Files.deleteIfExists(path);
        }
    }
}
