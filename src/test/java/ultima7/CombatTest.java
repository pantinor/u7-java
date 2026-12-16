package ultima7;

import java.util.ArrayList;
import java.util.Random;
import org.testng.annotations.Test;
import ultima7.GameData.ObjectEntry;
import ultima7.NpcSimulationTest.Fixture;
import static org.testng.Assert.*;

public class CombatTest {
    private Fixture fixture() {
        return new Fixture(10, 8, 15, NpcSimulationTest.timetable(new int[0][]));
    }

    private static void add(Fixture f, ObjectEntry actor, int property, int value) {
        f.world.intrinsic(0x21, new Object[]{actor, property, value}, actor);
    }

    @Test public void d30MatchesEveryFaceAndChanceBounds() {
        for (int difference = -40; difference <= 40; difference++) {
            int hits = 0;
            for (int roll = 0; roll < 30; roll++) {
                if (CombatResolver.wins(roll, 40 + difference, 40)) hits++;
            }
            assertEquals(hits, CombatResolver.winningFaces(40 + difference, 40));
        }
        assertEquals(CombatResolver.winningFaces(20, 20), 16);
        assertEquals(CombatResolver.winningFaces(10, 20), 6);
        assertFalse(CombatResolver.wins(0, 100, 1));
        assertTrue(CombatResolver.wins(29, 1, 100));
        assertFalse(CombatResolver.wins(13, 20, 20));
        assertTrue(CombatResolver.wins(14, 20, 20));
    }

    @Test public void liveStatsApplyCharmMightCurseAndProtectionInOrder() {
        try (Fixture f = fixture()) {
            add(f, f.avatar, 1, 12);
            add(f, f.avatar, 2, 10);
            add(f, f.avatar, 4, 20);
            for (int flag : new int[]{2, 3, 9, 12}) f.world.setFlag(f.avatar, flag, true);
            var stats = f.world.combatStats(f.avatar);
            assertEquals(stats.strength, 30);
            assertEquals(stats.dexterity, 19);
            assertEquals(stats.intelligence, 15);
            assertEquals(stats.combat, 31);
            assertEquals(stats.defense, 34);
            f.world.setFlag(f.avatar, 7, true);
            stats = f.world.combatStats(f.avatar);
            assertEquals(stats.defense, 4);
            assertEquals(stats.dexterity, 0);
            assertFalse(stats.canAct);
        }
    }

    @Test public void opposedEffectsUseTheCorrectDefendingAttribute() {
        try (Fixture f = fixture()) {
            add(f, f.avatar, 2, 15);
            add(f, f.avatar, 4, 40);
            var a = f.world.combatStats(f.avatar);
            assertEquals(a.combat, 30);
            // Seed 42 gives face 20. Increase strength so that only mental effects win.
            add(f, f.npc, 0, 12);
            var d = f.world.combatStats(f.npc);
            for (var effect : CombatResolver.Effect.values()) {
                boolean success = new CombatResolver(new Random(42)).effectSucceeds(effect, a, d);
                assertEquals(success, effect != CombatResolver.Effect.POISON && effect != CombatResolver.Effect.PARALYSIS);
            }
        }
    }

    @Test public void simulationPauseReadinessCarryAndCleanup() {
        try (Fixture f = fixture()) {
            CombatSystem combat = f.sim.combat;
            add(f, f.avatar, 1, 20);
            combat.enter(f.avatar);
            f.run(.2);
            combat.enter(f.avatar);
            assertFalse(combat.ready(f.avatar));
            f.sim.pauseWhen(() -> true);
            f.run(2);
            assertFalse(combat.ready(f.avatar));
            f.sim.pauseWhen(() -> false);
            f.run(.2);
            assertTrue(combat.ready(f.avatar));
            f.world.setFlag(f.avatar, 7, true);
            assertFalse(combat.ready(f.avatar));
            f.world.setFlag(f.avatar, 7, false);
            try {
                combat.resolve(f.avatar, f.avatar);
                fail("Self-target should be rejected");
            } catch (IllegalStateException expected) {
                assertTrue(combat.ready(f.avatar));
            }
            combat.resolve(f.avatar, f.npc);
            assertFalse(combat.ready(f.avatar));
            f.run(.2);
            assertTrue(combat.ready(f.avatar));
            combat.leave(f.avatar);
            assertFalse(combat.ready(f.avatar));
            assertEquals(f.world.health(f.npc), 18);
        }
    }

    private ObjectEntry equip(ObjectEntry actor, int shape, Equipment.Slot slot) {
        ObjectEntry item = new ObjectEntry();
        item.shapeIndex = shape;
        item.owner = actor;
        item.inventorySlot = slot.id;
        actor.contents.add(item);
        return item;
    }

    @Test public void originalRecordOffsetsAndNormalResolution() throws Exception {
        try (Fixture f = fixture()) {
            var records = f.data.records;
            f.data.shape(101, false, false, 1, 1, 1);
            f.data.shape(102, false, false, 1, 1, 1);
            byte[] monsters = new byte[26];
            monsters[0] = 1;
            monsters[1] = 100;
            monsters[7] = 0x30;
            monsters[9] = 0x52;
            monsters[11] = 1;
            monsters[12] = 8;
            MonsterData.decode(monsters, records);
            assertEquals(records.get(100).monster.damage, 5);
            byte[] defense = new byte[11];
            defense[0] = 1;
            defense[1] = 101;
            defense[3] = 3;
            defense[5] = 2;
            Equipment.read(defense, 10, records, 1);
            byte[] attack = new byte[22];
            attack[0] = 1;
            attack[1] = 102;
            attack[7] = 10;
            attack[8] = 1;
            attack[9] = 1;
            Equipment.read(attack, 21, records, 2);
            equip(f.avatar, 102, Equipment.Slot.HAND);
            ObjectEntry worn = equip(f.npc, 101, Equipment.Slot.TORSO);
            var d = f.world.combatStats(f.npc);
            assertEquals(d.armor, 6);
            assertEquals(d.immunity, 10);
            var resolver = new CombatResolver(new Random(42));
            var result = resolver.resolve(f.world.combatStats(f.avatar), d);
            assertEquals(result.attack, 3);
            assertEquals(result.winningFaces, 30);
            assertEquals(result.strengthRoll, 3);
            assertEquals(result.pointsRoll, 4);
            assertEquals(result.absorption, 1);
            assertEquals(result.damage, 12);
            attack[12] = (byte) 128;
            Equipment.read(attack, 21, records, 2);
            assertEquals(resolver.resolve(f.world.combatStats(f.avatar), d).damage, 0);
            records.get(102).noDamage = false;
            records.get(102).damageType = 1;
            assertEquals(resolver.resolve(f.world.combatStats(f.avatar), d).damage, 0);
            worn.inventorySlot = -1;
            assertEquals(f.world.combatStats(f.npc).armor, 3);
            records.get(102).damageType = 3;
            result = resolver.resolve(f.world.combatStats(f.avatar), d);
            assertEquals(result.strengthRoll, 0);
            assertEquals(result.absorption, 0);
            assertEquals(result.damage, 0);
        }
    }

    @Test public void seededMissConsumesActionAndTracesWithoutApplyingHealthChanges() {
        try (Fixture f = fixture()) {
            var log = new ArrayList<String>();
            CombatSystem combat = new CombatSystem(f.world, new Random(0), log::add);
            add(f, f.avatar, 1, 30);
            combat.enter(f.avatar);
            combat.update(.2);
            var result = combat.resolve(f.avatar, f.npc);
            assertFalse(result.hit);
            assertEquals(result.damage, 0);
            assertEquals(log.size(), 1);
            assertTrue(log.get(0).contains("chance=16/30 roll=0 miss"));
            assertFalse(combat.ready(f.avatar));
            assertEquals(f.world.health(f.npc), 18);
        }
    }
}
