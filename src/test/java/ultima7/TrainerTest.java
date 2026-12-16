package ultima7;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.GameData.ObjectEntry;
import ultima7.OriginalConversationTest.Fixture;
import static ultima7.OriginalConversationTest.settle;

/** Run Black Gate's own trainer conversations, including the shared GetStudent and CanTrain routines. */
public class TrainerTest {
    // Expected gains for the starting Avatar, including secondary increases from DexTrain.
    // NPC, replies after job, fee, points, strength, dexterity, intelligence, combat, magic.
    @DataProvider
    public Object[][] lessons() {
        return new Object[][]{
            {7, "train Yes Yes", 30, 1, 0, 1, 0, 1, 0},       // Sentri
            {20, "train No", 20, 1, 0, 0, 0, 2, 0},           // Markus asks if it is too costly
            {36, "train Yes", 45, 2, 0, 1, 0, 3, 0},          // Zella
            {49, "train Yes", 75, 3, 0, 1, 1, 1, 5},          // Denby
            {76, "train Yes", 60, 3, 0, 1, 1, 3, 0},          // Rayburt
            {94, "teacher Yes", 20, 3, 0, 2, 0, 4, 0},        // Karenna
            {95, "trainer Yes", 20, 2, 1, 0, 1, 0, 0},        // Jakher
            {104, "train Yes", 30, 2, 0, 2, 0, 2, 0},         // Bradman
            {115, "train Yes", 35, 2, 1, 0, 0, 2, 0},         // Penni
            {119, "potential demonstration Yes", 40, 2, 0, 0, 0, 3, 0}, // De Snel
            {159, "tutor Yes", 35, 2, 0, 0, 1, 0, 4},         // Jillian
            {161, "train Yes", 45, 3, 0, 2, 0, 4, 0},         // Chad
            {181, "train warrior Yes", 50, 3, 1, 1, 0, 3, 0}, // Inforlem
            {181, "train mage Yes", 50, 3, 0, 0, 2, 0, 5},
            {192, "train Yes", 45, 3, 2, 0, 0, 2, 0},         // Menion
            {205, "train Yes", 40, 3, 1, 0, 0, 3, 0},         // Zaksam
            {228, "train Yes", 35, 1, 0, 0, 1, 0, 0},         // Lucky
            {238, "Yes Yes", 45, 3, 0, 0, 2, 0, 5}            // Perrin
        };
    }

    private static final class Visit {
        final Fixture f;
        final ObjectEntry avatar, iolo;

        Visit(int id, int period) throws Exception {
            f = OriginalConversationTest.fixture(id);
            avatar = f.world.actor(-356);
            iolo = f.world.actor(-1);
            f.world.intrinsic(0x1e, new Object[]{iolo}, f.target);
            NpcSchedules schedules = NpcSchedules.load(GameDataLoader.STATIC_DIR.resolve("SCHEDULE.DAT"));
            f.target.currentChunk = f.map.chunk(0, 0);
            NpcSimulation sim = new NpcSimulation(f.map.collision, schedules, f.world);
            if (id == 94 || id == 95) {
                // The Minoc east crowd egg releases both teachers from their initial WAIT.
                f.flags[0x11f] = 1;
                assertEquals(sim.scheduleType(f.target), NpcSimulation.WAIT);
                var egg = f.code.start(0x6c9, new ObjectEntry(), Usecode.EGG_PROXIMITY, f.flags, f.world);
                assertEquals(egg.waiting(), Usecode.Wait.DONE, egg.error());
                assertEquals(sim.scheduleType(f.target), NpcSimulation.LOITER);
                sim.setGameMinutes(0);
                sim.act(0);
            }
            sim.setGameMinutes(period * 180);
            sim.act(0);
            assertEquals(sim.scheduleType(f.target), schedules.at(id, period).type, f.target.npc.name);
        }

        int gold() {
            return (int) f.world.intrinsic(0x28, new Object[]{-357, 644, -359, -359}, f.target);
        }

        void setGold(int amount) {
            int change = amount - gold();
            if (change != 0) f.world.intrinsic(change > 0 ? 0x2c : 0x2b,
                    new Object[]{Math.abs(change), 644, -359, -359, 1}, f.target);
            assertEquals(gold(), amount);
        }

        void set(ObjectEntry actor, int stat, int value) {
            int delta = value - f.world.actorProperties(actor)[stat];
            f.world.intrinsic(0x21, new Object[]{actor, stat, delta}, f.target);
        }

        Usecode.Session choose(String replies) {
            Usecode.Session session = f.start();
            settle(session);
            for (String answer : ("job " + replies).split(" ")) {
                assertTrue(session.choices().contains(answer), f.target.npc.name + " expected " + answer + " in " + session.choices());
                session.choose(answer);
                settle(session);
            }
            return session;
        }

        void refuse(String replies) {
            int[] before = f.world.actorProperties(avatar);
            int coins = gold();
            choose(replies + " Avatar");
            assertEquals(f.world.actorProperties(avatar), before);
            assertEquals(gold(), coins);
        }
    }

    @Test(dataProvider = "lessons")
    public void originalLesson(int id, String replies, int fee, int points, int str, int dex, int intel,
            int combat, int magic) throws Exception {
        int period = id == 228 ? 4 : 3;
        Visit v = new Visit(id, period);
        v.setGold(fee);
        v.set(v.avatar, 7, points);
        int[] expected = v.f.world.actorProperties(v.avatar);
        int[] other = v.f.world.actorProperties(v.iolo);
        expected[0] += str;
        expected[1] += dex;
        expected[2] += intel;
        expected[3] += str;
        expected[4] += combat;
        expected[6] += magic;
        expected[7] = 0;
        v.choose(replies + " Avatar");
        assertEquals(v.gold(), 0);
        assertEquals(v.f.world.actorProperties(v.avatar), expected);
        assertEquals(v.f.world.actorProperties(v.iolo), other);

        Visit companion = new Visit(id, period);
        companion.setGold(100);
        companion.set(companion.iolo, 7, points);
        int[] avatarBefore = companion.f.world.actorProperties(companion.avatar);
        int[] ioloBefore = companion.f.world.actorProperties(companion.iolo);
        companion.choose(replies + " Iolo");
        assertEquals(companion.gold(), 100 - (id == 104 ? fee / 2 : fee));
        int[] trained = companion.f.world.actorProperties(companion.iolo);
        assertEquals(trained[7], 0);
        assertEquals(trained[0], ioloBefore[0] + str);
        assertEquals(trained[1], ioloBefore[1] + dex);
        assertEquals(trained[2], ioloBefore[2] + intel);
        assertEquals(trained[3], ioloBefore[3] + str);
        assertEquals(trained[4] > ioloBefore[4], combat > 0);
        assertEquals(trained[6] > ioloBefore[6], magic > 0);
        assertEquals(trained[8], ioloBefore[8]);
        assertEquals(companion.f.world.actorProperties(companion.avatar), avatarBefore);

        Visit denied = new Visit(id, period);
        denied.setGold(fee - 1);
        denied.set(denied.avatar, 7, points);
        denied.refuse(replies);
        denied.setGold(fee);
        denied.set(denied.avatar, 7, points - 1);
        denied.refuse(replies);
        denied.set(denied.avatar, 7, points);
        for (int stat : new int[]{0, 1, 2, 4, 6}) denied.set(denied.avatar, stat, 30);
        denied.refuse(replies);
    }

    @Test(dataProvider = "lessons")
    public void originalHoursAndCancellation(int id, String replies, int fee, int points, int str,
            int dex, int intel, int combat, int magic) throws Exception {
        Visit v = new Visit(id, id == 228 ? 4 : 3);
        v.setGold(100);
        int[] before = v.f.world.actorProperties(v.avatar);
        v.choose(replies + " Nobody");
        assertEquals(v.gold(), 100);
        assertEquals(v.f.world.actorProperties(v.avatar), before);

        // Some scripts have no schedule condition, including Jillian's always-true time test.
        // Chad refuses at the tavern. Inforlem checks the clock instead of his schedule.
        Visit late = new Visit(id, id == 161 ? 6 : 0);
        if (id == 104 || id == 119 || id == 159 || id == 238) {
            assertTrue(late.choose(replies).choices().contains("Avatar"));
        } else {
            var session = late.choose(replies.split(" ")[0]);
            assertFalse(session.choices().contains("Yes"));
            assertFalse(session.choices().contains("warrior"));
            assertFalse(session.choices().contains("mage"));
        }
    }

    @Test public void minocTeachersWaitForMurderDiscovery() throws Exception {
        for (int id : new int[]{94, 95}) {
            Visit v = new Visit(id, 3);
            v.f.flags[0x11f] = 0;
            Usecode.Session session = v.f.start();
            settle(session);
            session.choose("job");
            settle(session);
            assertTrue(session.choices().contains("murders"));
            assertFalse(session.choices().contains(id == 94 ? "teacher" : "trainer"));
            assertEquals(v.f.flags[0x11f], 1);
        }
    }

    @Test public void freeTrainingStillRequiresExperienceWithAnEmptyPurse() throws Exception {
        Visit v = new Visit(7, 3);
        v.choose("join");
        v.setGold(0);
        v.set(v.avatar, 7, 0);
        v.refuse("train Yes");
        v.set(v.avatar, 7, 1);
        int dexterity = v.f.world.actorProperties(v.avatar)[1];
        v.choose("train Yes Avatar");
        assertEquals(v.f.world.actorProperties(v.avatar)[1], dexterity + 1);
        assertEquals(v.f.world.actorProperties(v.avatar)[7], 0);
        assertEquals(v.gold(), 0);
    }

    @Test public void zellaSkipsCappedDexterityAndChargesOnlyOnePoint() throws Exception {
        Visit v = new Visit(36, 3);
        v.setGold(45);
        v.set(v.avatar, 1, 30);
        v.set(v.avatar, 4, 29);
        v.set(v.avatar, 7, 2);
        v.choose("train Yes Avatar");
        int[] stats = v.f.world.actorProperties(v.avatar);
        assertEquals(stats[1], 30);
        assertEquals(stats[4], 30);
        assertEquals(stats[7], 1);
        assertEquals(v.gold(), 0);
    }
}
