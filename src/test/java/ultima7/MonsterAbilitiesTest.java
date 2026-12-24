package ultima7;

import java.nio.file.Files;
import java.util.Random;
import org.testng.annotations.Test;
import ultima7.GameData.ObjectEntry;
import ultima7.NpcSimulationTest.Fixture;
import ultima7.Shapes.ShapeClass;
import static org.testng.Assert.*;
import static ultima7.ActorMotion.x;
import static ultima7.ActorMotion.y;

public class MonsterAbilitiesTest {
    // Use original combat, shape-class, and loot data with a flat, unobstructed test arena.
    private Fixture arena() throws Exception {
        return arena((actor, session) -> fail("Unexpected dialogue"));
    }

    private Fixture arena(java.util.function.BiConsumer<ObjectEntry, Usecode.Session> dialogue) throws Exception {
        Fixture f = new Fixture(55, 55, NpcSimulation.WAIT, NpcSimulationTest.timetable(new int[0][]));
        for (var frame : f.allocated) frame.pixels.put(0, (byte) 1);
        byte[] tfa = Files.readAllBytes(GameDataLoader.STATIC_DIR.resolve("TFA.DAT"));
        for (int i = 1; i < 1024; i++) {
            if (i == 100) continue;
            int kind = tfa[3*i+1] & 15;
            boolean npc = kind == ShapeClass.MONSTER.id || kind == ShapeClass.HUMAN.id;
            var shape = f.data.shape(i, npc, false, 1, 1, npc ? 4 : 0);
            shape.tfa[1] = kind;
            shape.frames = f.data.records.get(100).frames;
        }
        Equipment.load(GameDataLoader.STATIC_DIR, f.data.records);
        MonsterData.load(GameDataLoader.STATIC_DIR.resolve("MONSTERS.DAT"), f.data.records);
        byte[] flags = new byte[2048];
        flags[0x3b] = 1;
        new UsecodeScheduler(new Usecode(GameDataLoader.STATIC_DIR.resolve("USECODE")),
                flags, f.world, f.data.collision, dialogue, line -> fail(line));
        return f;
    }

    private ObjectEntry spawn(Fixture f, int shape) {
        var actor = f.world.spawnNear(f.avatar, shape, CombatAI.EVIL, false);
        assertNotNull(actor, "Shape " + shape);
        return actor;
    }

    private static Random rolls(int... values) {
        return new Random(1) {
            int i;
            @Override public int nextInt(int bound) {
                int result = values[i++];
                assertTrue(result >= 0 && result < bound);
                return result;
            }
            @Override public boolean nextBoolean() { return false; }
        };
    }

    @Test public void originalRecordsAndNaturalAttacks() throws Exception {
        try (var f = arena()) {
            var raw = Files.readAllBytes(GameDataLoader.STATIC_DIR.resolve("MONSTERS.DAT"));
            for (int p = 1; p < raw.length; p += 25) {
                int shape = (raw[p] & 255) | (raw[p+1] & 255) << 8;
                var monster = f.data.records.get(shape).monster;
                assertNotNull(monster);
                assertEquals(monster.splits, shape == 529);
                assertEquals(monster.noBody, (raw[p+9] & 16) != 0);
                assertEquals(monster.deathSafe, (raw[p+6] & 8) != 0);
                assertEquals(monster.powerSafe, (raw[p+6] & 4) != 0);
                assertEquals(monster.silent, (raw[p+12] & 32) != 0);
                assertEquals(monster.bloodless, (raw[p+12] & 64) != 0);
                var template = new ObjectEntry();
                template.shapeIndex = shape;
                template.npc = MonsterSpawner.actor(20000, shape, 0, 0, 0, 0, null, monster);
                Random random = new Random(shape);
                monster.initialize(template.npc, random);
                assertEquals(template.npc.properties[5], template.npc.properties[2]);
                assertEquals(template.npc.properties[6], template.npc.properties[2]);
                monster.equip(template, f.world.inventoryFor(template), random);
                if (monster.category == 5) assertEquals(template.npc.attackMode, 3);
            }
            for (int shape : new int[]{504, 505}) {
                var beast = spawn(f, shape);
                var stats = f.world.combatStats(beast, 7);
                assertEquals(stats.shot.sprite, 857);
                assertEquals(stats.type, 1);
                assertEquals(stats.reach, 12);
                assertNull(stats.shot.release());
                assertEquals(f.world.intrinsic(0x88, new Object[]{beast, 14}, beast), 1);
                assertEquals(f.sim.scriptedCombat.damage(beast, 0, 10, 1, false), 0);
                f.world.applyCombatDamage(beast, 200);
                assertNotNull(beast.body);
                assertTrue(beast.body.currentChunk.objects.stream().anyMatch(o -> o.shapeIndex == 912));
                assertFalse(beast.body.contents.stream().anyMatch(item -> item.shapeIndex == 857));
            }
            assertEquals(f.world.combatStats(spawn(f, 524), 6).shot.sprite, 807);
            assertTrue((f.world.combatStats(spawn(f, 530)).powers & 8) != 0);
            var ghost = spawn(f, 299);
            f.world.applyCombatDamage(ghost, 200);
            assertNull(ghost.body);
            assertNull(ghost.currentChunk);
        }
    }

    @Test public void lichUsesChargesThenSwitchesSpells() throws Exception {
        try (var f = arena()) {
            var lich = spawn(f, 354);
            var inventory = f.world.inventoryFor(lich);
            for (int remaining = 2; remaining > 0; remaining--) {
                var attack = f.world.combatStats(lich, 5);
                assertEquals(attack.shot.weapon.num, 397);
                assertEquals(attack.usecode, 0x689);
                var wand = lich.contents.stream().filter(item -> item.shapeIndex == 397).findFirst().orElseThrow();
                assertEquals(wand.quality, remaining);
                attack.shot.release();
                MonsterAbilities.readySpell(lich, inventory, null);
            }
            assertNotEquals(f.world.combatStats(lich, 5).shot.weapon.num, 397);
            var gazer = spawn(f, 511);
            f.world.magebane(gazer);
            var eye = f.world.combatStats(gazer, 5);
            assertEquals(eye.shot.sprite, 408);
            assertTrue((eye.powers & 16) != 0);
        }
    }

    @Test public void originalSpecialDeaths() throws Exception {
        var callers = new java.util.ArrayList<ObjectEntry>();
        try (var f = arena((actor, session) -> callers.add(actor))) {
            var dragon = spawn(f, 504);
            f.world.inventoryFor(dragon).addLoot(dragon, 1, 797, 241, 4);
            f.world.applyCombatDamage(dragon, 200);
            assertTrue(callers.contains(dragon));
            var hook = spawn(f, 506);
            f.world.applyCombatDamage(hook, 200);
            f.run(.1);
            assertTrue(callers.contains(f.avatar));
        }
    }

    @Test public void scriptedSummonAndClone() throws Exception {
        try (var f = arena()) {
            f.world.intrinsic(0x47, new Object[]{505}, f.avatar);
            var ally = f.world.actor(-MonsterSpawner.FIRST_ID);
            assertEquals(f.world.combatAlignment(ally), CombatAI.GOOD);
            assertEquals(ally.shapeIndex, 505);
            f.world.intrinsic(0x4d, new Object[]{ally}, f.avatar);
            var copy = f.world.actor(-MonsterSpawner.FIRST_ID - 1);
            assertEquals(copy.shapeIndex, ally.shapeIndex);
            assertEquals(f.world.combatAlignment(copy), CombatAI.GOOD);
            assertFalse(f.world.isParty(copy));
            assertEquals(f.world.health(copy), f.world.health(ally));
            assertEquals(f.world.combatStats(copy, 5).shot.sprite, 857);
        }
    }

    @Test public void drakeFiresInSimulation() throws Exception {
        try (var f = arena()) {
            var drake = spawn(f, 505);
            assertTrue(new ActorMotion(f.data.collision, drake).move(15, 8, 0));
            for (int i = 0; i < 100 && f.sim.combat.projectiles.isEmpty(); i++) f.run(.05);
            assertFalse(f.sim.combat.projectiles.isEmpty());
            var shot = f.sim.combat.projectiles.get(0);
            assertSame(shot.actor, drake);
            assertSame(shot.target, f.avatar);
            assertEquals(shot.shot.sprite, 857);
        }
    }

    @Test public void splitOnlyOnSurvivingNonFireHit() throws Exception {
        try (var f = arena()) {
            var slime = spawn(f, 529);
            f.world.intrinsic(0x21, new Object[]{slime, 0, 20}, slime);
            f.world.intrinsic(0x21, new Object[]{slime, 3, 20}, slime);
            assertEquals(f.sim.scriptedCombat.damage(slime, 0, 1, 1, false), 2);
            assertEquals(f.world.actors().size(), 3);
            f.world.applyCombatDamage(slime, 1);
            var other = f.world.actors().stream().filter(o -> o.shapeIndex == 529 && o != slime).findFirst().orElseThrow();
            assertEquals(f.world.health(other), f.world.health(slime));
            assertEquals(f.world.combatAlignment(other), CombatAI.EVIL);
            assertEquals(CombatAI.distance(slime, other), 1);
            f.world.applyCombatDamage(slime, 100);
            assertEquals(f.world.actors().size(), 3);
            assertNull(slime.body);
            assertFalse(other.currentChunk.objects.stream().anyMatch(o -> o.shapeIndex == 912));
        }
    }

    @Test public void teleportInvisibilityAndSummon() throws Exception {
        try (var f = arena()) {
            var mage = spawn(f, 154);
            var map = f.data.collision;
            assertTrue(new ActorMotion(map, mage).move(14, 8, 0));
            assertTrue(MonsterAbilities.act(f.world, map, mage, f.avatar, false, rolls(0, 0, 0, 20, 8, 0)));
            assertEquals(x(mage), 11);
            assertEquals(y(mage), 8);
            assertTrue(map.chunkAt(0, 0).objects.stream().anyMatch(o -> o.shapeIndex == 895 && x(o) == 14));
            assertTrue(MonsterAbilities.act(f.world, map, mage, f.avatar, false, rolls(44, 0)));
            assertFalse(f.sim.validOpponent(f.avatar, mage));
            assertTrue(MonsterAbilities.act(f.world, map, mage, f.avatar, false, rolls(44, 0, 0)));
            var skeletons = f.world.actors().stream().filter(o -> o.shapeIndex == 528).toList();
            assertEquals(skeletons.size(), 2);
            for (var actor : skeletons) {
                assertEquals(f.world.combatAlignment(actor), CombatAI.EVIL);
                assertNull(actor.npc.spawnEgg);
            }
            assertTrue(new ActorMotion(map, f.avatar).move(110, 110, 0));
            f.run(5);
            assertFalse(map.chunkAt(0, 0).objects.stream().anyMatch(o -> o.shapeIndex == 895));
            assertNull(mage.currentChunk);
            assertNull(skeletons.get(0).currentChunk);
        }
    }
}
