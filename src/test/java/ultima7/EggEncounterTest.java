package ultima7;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.backends.headless.mock.graphics.MockGraphics;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.utils.GdxNativesLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import org.testng.annotations.Test;
import ultima7.GameData.ObjectEntry;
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
        map = new WorldCollision(game.regions, game.records);
        world = new UsecodeWorld(game.regions, game.records);
        sim = new NpcSimulation(map, NpcSchedules.load(game.staticDir.resolve("SCHEDULE.DAT")), world);
        scripts = new UsecodeScheduler(new Usecode(game.staticDir.resolve("USECODE")), game.flags, world, map,
                (actor, session) -> fail("Unexpected dialogue"), line -> {});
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

    @Test public void placementAndPickup() throws Exception {
        try (var f = new NpcSimulationTest.Fixture(24, 24, NpcSimulation.WAIT, NpcSimulationTest.timetable(new int[0][]))) {
            bind(f);
            map.record(915).weight = 1;
            map.record(915).tfa[1] = Shapes.quantity;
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
            scripts.update(.49, 12);
            assertEquals(sim.combat.projectiles.size(), 1);
            scripts.update(.5, 12);
            assertEquals(sim.combat.projectiles.size(), 2);
            assertTrue(new ActorMotion(map, avatar).move(90, 90, 0));
            scripts.update(1, 12);
            assertEquals(sim.combat.projectiles.size(), 2);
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
