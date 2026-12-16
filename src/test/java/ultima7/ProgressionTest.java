package ultima7;

import java.util.ArrayList;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.GameData.ObjectEntry;
import ultima7.NpcSimulationTest.Fixture;

public class ProgressionTest {
    private Fixture encounter() {
        return new Fixture(10, 10, 15, NpcSimulationTest.timetable(new int[0][]));
    }

    @Test public void blackGatePartyRewardRunsThroughOriginalUsecode() throws Exception {
        // Invoke the original party XP routine with a 201 half-point quest reward.
        byte[] caller = UsecodeTest.function(0x7ffe, 0, 0, "", new int[]{0x911},
                0x1f, 201, 0, 0x24, 0, 0, 0x25);
        byte[] original = java.nio.file.Files.readAllBytes(GameDataLoader.STATIC_DIR.resolve("USECODE"));
        var code = new Usecode(UsecodeTest.join(original, caller));
        try (Fixture f = encounter()) {
            f.world.intrinsic(0x1e, new Object[]{f.npc}, f.npc);
            var notices = new ArrayList<String>();
            f.world.onProgress(notices::add);
            var session = code.start(0x7ffe, f.npc, new byte[0], f.world);
            assertEquals(session.waiting(), Usecode.Wait.DONE, session.error());
            assertEquals(notices.size(), 2);
            for (ObjectEntry actor : f.world.partyMembers()) {
                assertEquals(f.world.actorProperties(actor)[8], 100);
                assertEquals(f.world.actorProperties(actor)[7], 3);
            }
        }
    }

    @Test public void questRewardsCrossMultipleThresholdsAndRespectCaps() {
        try (Fixture f = encounter()) {
            var notices = new ArrayList<String>();
            f.world.onProgress(notices::add);
            f.world.intrinsic(0x21, new Object[]{-356, 8, 199}, f.npc);
            assertEquals(f.world.actorProperties(f.avatar)[8], 99);
            assertEquals(Progression.level(99), 1);
            f.world.intrinsic(0x21, new Object[]{-356, 8, 602}, f.npc);
            int[] stats = f.world.actorProperties(f.avatar);
            assertEquals(stats[8], 400);
            assertEquals(Progression.level(stats[8]), 4);
            assertEquals(stats[7], 9);
            assertTrue(notices.get(1).contains("level 4"));
            assertTrue(notices.get(1).contains("+9 training"));
            f.world.intrinsic(0x21, new Object[]{-356, 8, -20}, f.npc);
            f.world.intrinsic(0x21, new Object[]{-356, 7, -10}, f.npc);
            assertEquals(f.world.actorProperties(f.avatar), stats);
            f.world.intrinsic(0x21, new Object[]{-356, 7, 245}, f.npc);
            f.world.intrinsic(0x21, new Object[]{-356, 8, 2000000}, f.npc);
            assertEquals(f.world.actorProperties(f.avatar)[8], 999999);
            assertEquals(f.world.actorProperties(f.avatar)[7], 255);
            assertEquals(notices.size(), 3);
        }
    }

    @Test public void firstDefeatCreditsOnlyAttackerEvenWhenFinishedLater() {
        try (Fixture f = encounter()) {
            f.npc.npc.spawnEgg = new ObjectEntry();
            f.world.applyCombatDamage(f.avatar, f.npc, 17);
            assertEquals(f.world.actorProperties(f.avatar)[8], 0);
            f.world.applyCombatDamage(f.avatar, f.npc, 1);
            assertEquals(f.world.actorProperties(f.avatar)[8], 9);
            assertEquals(f.world.actorProperties(f.npc)[8], 0);
            f.world.applyCombatDamage(f.avatar, f.npc, 30);
            assertTrue(f.world.isDead(f.npc));
            assertEquals(f.world.actorProperties(f.avatar)[8], 9);
        }
    }

    @Test public void sleepingOpponentGivesNoExperience() {
        try (Fixture f = encounter()) {
            f.world.setFlag(f.npc, 1, true);
            f.world.applyCombatDamage(f.avatar, f.npc, 30);
            assertEquals(f.world.actorProperties(f.avatar)[8], 0);
        }
    }

    @Test public void combatCountsTraitsAndDirectGearBeforeDeath() throws Exception {
        try (Fixture f = encounter()) {
            byte[] monster = new byte[26];
            monster[0] = 1;
            monster[1] = 100;
            monster[3] = 3; // two protections
            monster[7] = 0x24; // armor 2, power protection 8
            monster[9] = 0x36; // damage 3, reach bonus 2
            monster[10] = MonsterData.FLY;
            monster[11] = 3;
            monster[12] = 1;
            MonsterData.decode(monster, f.data.records);
            var gear = f.data.shape(101, false, false, 1, 1, 1);
            byte[] weapon = new byte[22];
            weapon[0] = 1;
            weapon[1] = 101;
            weapon[7] = 5;
            weapon[8] = 6; // exploding, unblockable
            weapon[9] = (8 << 3) | 7; // ranged, auto-hit
            weapon[12] = 3; // two powers
            Equipment.read(weapon, 21, f.data.records, 2);
            gear.armor = 2;
            gear.armorImmunity = 3;
            ObjectEntry item = new ObjectEntry();
            item.shapeIndex = 101;
            item.owner = f.npc;
            f.npc.contents.add(item);
            ObjectEntry nested = new ObjectEntry();
            nested.shapeIndex = 101;
            nested.owner = item;
            item.contents.add(nested);
            f.world.applyCombatDamage(f.avatar, f.npc, 30);
            // Base 18, monster 18, weapon 25, armor 2, two distinct immunities.
            assertEquals(f.world.actorProperties(f.avatar)[8], 32);
        }
    }
}
