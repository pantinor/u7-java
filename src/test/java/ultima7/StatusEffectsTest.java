package ultima7;

import com.badlogic.gdx.Input.Keys;
import java.util.Random;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.GameData.ObjectEntry;
import ultima7.NpcSimulationTest.Fixture;

public class StatusEffectsTest {
    private Fixture fixture() {
        return new Fixture(9, 8, NpcSimulation.COMBAT, NpcSimulationTest.timetable(new int[0][]));
    }

    @Test public void recoveryShortcutsAllowInspectionAndLoadOnly() {
        for (int key : new int[]{Keys.I, Keys.Z, Keys.F3, Keys.F9}) assertTrue(GameScreen.recoveryShortcut(key));
        for (int key : new int[]{Keys.F2, Keys.F5, Keys.G, Keys.B, Keys.S, Keys.T, Keys.UP})
            assertFalse(GameScreen.recoveryShortcut(key));
    }

    @Test public void avatarCountdownPausesAndRecoveryIsAnnouncedOnce() {
        try (Fixture f = fixture()) {
            var notices = new java.util.ArrayList<String>();
            var status = new AvatarStatus(f.avatar, f.world, f.sim, notices::add);
            f.world.setFlag(f.avatar, StatusEffects.PARALYSIS, true);
            var timer = f.world.effects.snapshot(f.avatar);
            timer.remaining[StatusEffects.PARALYSIS] = 2.25;
            f.world.effects.restore(f.avatar, timer);
            assertEquals(status.update(), "Paralyzed  3s");
            f.sim.pauseWhen(() -> true);
            f.run(3);
            assertEquals(status.update(), "Paralyzed  3s");
            assertTrue(f.world.cannotAct(f.avatar, false));
            f.sim.pauseWhen(() -> false);
            f.run(1);
            assertEquals(status.update(), "Paralyzed  2s");
            f.run(1.5);
            assertEquals(status.update(), "");
            assertFalse(f.world.cannotAct(f.avatar, false));
            assertEquals(status.update(), "");
            assertEquals(notices, java.util.List.of("The Avatar is no longer paralyzed."));
        }
    }

    @Test public void timedSleepAndCuresReportIndependentRecoveries() {
        try (Fixture f = fixture()) {
            var notices = new java.util.ArrayList<String>();
            var status = new AvatarStatus(f.avatar, f.world, f.sim, notices::add);
            f.world.setFlag(f.avatar, 1, true);
            f.world.setFlag(f.avatar, StatusEffects.PARALYSIS, true);
            f.sim.restoreWake(f.avatar, f.sim.elapsedSeconds() + 1.5);
            assertTrue(status.update().contains("Asleep  2s"));
            f.run(2);
            assertTrue(status.update().startsWith("Paralyzed"));
            assertEquals(notices, java.util.List.of("The Avatar woke up."));
            assertTrue(f.world.cannotAct(f.avatar, false));
            f.world.setFlag(f.avatar, StatusEffects.PARALYSIS, false);
            f.world.setFlag(f.avatar, StatusEffects.POISON, true);
            f.world.setFlag(f.avatar, StatusEffects.CHARM, true);
            f.world.setFlag(f.avatar, StatusEffects.CURSE, true);
            String effects = status.update();
            assertTrue(effects.contains("Poisoned") && effects.contains("Charmed") && effects.contains("Cursed"));
            for (int bit : new int[]{StatusEffects.POISON, StatusEffects.CHARM, StatusEffects.CURSE})
                f.world.setFlag(f.avatar, bit, false);
            assertEquals(status.update(), "");
            assertEquals(notices.size(), 5);
        }
    }

    @Test public void unconsciousnessHasNoFakeDeadlineOrRecoveryOnDeath() {
        try (Fixture f = fixture()) {
            var notices = new java.util.ArrayList<String>();
            var status = new AvatarStatus(f.avatar, f.world, f.sim, notices::add);
            f.world.applyCombatDamage(f.avatar, f.world.health(f.avatar));
            assertEquals(status.update(), "Unconscious");
            f.world.recoverConsciousness(f.avatar);
            f.sim.act(.05f);
            status.update();
            assertEquals(notices, java.util.List.of("The Avatar regained consciousness."));
            f.world.setFlag(f.avatar, StatusEffects.PARALYSIS, true);
            status.update();
            f.world.applyCombatDamage(f.avatar, 100);
            assertEquals(status.update(), "");
            assertEquals(notices.size(), 1);
        }
    }

    private void weapon(Fixture f, ObjectEntry actor, int points, int powers) {
        f.data.shape(101, false, false, 1, 1, 1);
        byte[] bytes = new byte[22];
        bytes[0] = 1;
        bytes[1] = 101;
        bytes[7] = (byte) points;
        bytes[9] = 1;
        bytes[12] = (byte) powers;
        Equipment.read(bytes, 21, f.data.records, 2);
        ObjectEntry item = new ObjectEntry();
        item.owner = actor;
        item.shapeIndex = 101;
        item.inventorySlot = Equipment.Slot.HAND.id;
        actor.contents.add(item);
    }

    private final CombatResolver high = new CombatResolver(new Random() {
        @Override public int nextInt(int bound) { return bound - 1; }
    });

    private String apply(Fixture f, int damage) {
        return high.applyPowers(f.world, f.avatar, f.npc, f.world.combatStats(f.avatar),
                f.world.combatStats(f.npc), damage);
    }

    @Test public void actualStrikeDrainsManaWithoutDamage() {
        try (Fixture f = fixture()) {
            for (GameData.Frame frame : f.allocated) frame.pixels.put(0, (byte) 1);
            f.world.intrinsic(0x3d, new Object[]{f.npc, CombatAI.EVIL}, f.npc);
            f.world.intrinsic(0x21, new Object[]{f.npc, 1, 30}, f.npc);
            f.world.intrinsic(0x21, new Object[]{f.avatar, 6, 10}, f.avatar);
            f.world.intrinsic(0x21, new Object[]{f.avatar, 5, 10}, f.avatar);
            assertTrue(f.world.actorProperties(f.avatar)[5] > 0);
            weapon(f, f.npc, 12, 128 | 32);
            f.run(2);
            assertEquals(f.world.actorProperties(f.avatar)[5], 0);
            assertEquals(f.world.health(f.avatar), 18);
        }
    }

    @Test public void magebaneOnlyRemovesMarkedSpells() {
        try (Fixture f = fixture()) {
            weapon(f, f.avatar, 0, 32);
            f.data.shape(102, false, false, 1, 1, 1).readySpell = true;
            ObjectEntry bag = new ObjectEntry(), spell = new ObjectEntry();
            bag.owner = f.npc;
            bag.shapeIndex = 101;
            f.npc.contents.add(bag);
            spell.owner = bag;
            spell.shapeIndex = 102;
            bag.contents.add(spell);
            assertEquals(apply(f, 0), "Magebane");
            assertTrue(bag.contents.isEmpty());
            assertTrue(f.npc.contents.contains(bag));
            assertTrue((f.world.objectFlags(f.npc) & (1L << 31)) != 0);
        }
    }

    @Test public void immunityBitsBlockSpecificPowersEvenOnBestRoll() throws Exception {
        try (Fixture f = fixture()) {
            weapon(f, f.avatar, 4, 31);
            assertEquals(apply(f, 0), "");
            byte[] monster = new byte[26];
            monster[0] = 1;
            monster[1] = 100;
            monster[7] = 4;
            MonsterData.decode(monster, f.data.records);
            assertEquals(apply(f, 1), "Poisoned");
            monster[7] = 0;
            monster[3] = monster[4] = 3;
            monster[5] = 1;
            MonsterData.decode(monster, f.data.records);
            assertEquals(apply(f, 1), "");
            monster[5] = 0;
            MonsterData.decode(monster, f.data.records);
            assertEquals(apply(f, 1), "Poisoned");
        }
    }

    @Test public void ringsAreEquipmentOnlyAndCharmRestoresAllegiance() {
        try (Fixture f = fixture()) {
            weapon(f, f.avatar, 0, 2);
            f.world.intrinsic(0x3d, new Object[]{f.npc, CombatAI.EVIL}, f.npc);
            ObjectEntry ring = new ObjectEntry();
            ring.owner = f.npc;
            ring.shapeIndex = 297;
            ring.inventorySlot = Equipment.Slot.OTHER_FINGER.id;
            f.npc.contents.add(ring);
            assertEquals(apply(f, 0), "");
            assertEquals(f.world.rawFlags(f.npc) & 512, 0L);
            ring.inventorySlot = -1;
            assertEquals(apply(f, 0), "Charmed");
            assertEquals(f.world.combatAlignment(f.npc), CombatAI.GOOD);
            f.world.effects.update(121);
            assertEquals(f.world.combatAlignment(f.npc), CombatAI.EVIL);
        }
    }

    @Test public void pauseRefreshCureAndExpiry() {
        try (Fixture f = fixture()) {
            f.world.setFlag(f.avatar, 7, true);
            f.world.setFlag(f.avatar, 8, true);
            f.sim.pauseWhen(() -> true);
            f.run(6);
            assertEquals(f.world.effects.snapshot(f.avatar).poisonIn, 5.0);
            f.sim.pauseWhen(() -> false);
            f.run(4);
            f.world.setFlag(f.avatar, 8, true);
            assertEquals(f.world.effects.snapshot(f.avatar).poisonIn, 1, .001);
            f.run(1.1);
            assertTrue(f.world.effects.snapshot(f.avatar).poisonIn > 9);
            f.world.setFlag(f.avatar, 8, false);
            assertTrue(f.world.cannotAct(f.avatar, false));
            f.world.effects.update(121);
            assertFalse(f.world.cannotAct(f.avatar, false));
            assertNull(f.world.effects.snapshot(f.avatar));
        }
    }

    @Test public void poisonUsesDamageResistanceAndDrainRequiresHumanShape() throws Exception {
        try (Fixture f = fixture()) {
            weapon(f, f.avatar, 0, 64);
            byte[] monster = new byte[26];
            monster[0] = 1;
            monster[1] = 100;
            monster[12] = 8;
            MonsterData.decode(monster, f.data.records);
            f.world.poisonPulse(f.npc, 2);
            assertEquals(f.world.health(f.npc), 18);
            monster[12] = 0;
            monster[11] = 8;
            MonsterData.decode(monster, f.data.records);
            f.world.poisonPulse(f.npc, 2);
            assertEquals(f.world.health(f.npc), 14);
            assertEquals(high.resolve(f.world.combatStats(f.avatar), f.world.combatStats(f.npc)).damage, 14);
            f.data.records.get(100).tfa[1] = 0;
            assertEquals(high.resolve(f.world.combatStats(f.avatar), f.world.combatStats(f.npc)).damage, 0);
        }
    }
}
