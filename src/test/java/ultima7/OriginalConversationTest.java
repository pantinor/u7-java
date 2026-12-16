package ultima7;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.testng.annotations.Test;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import static org.testng.Assert.*;

public class OriginalConversationTest {
    // External reference: https://wiki.ultimacodex.com/wiki/Ultima_VII_transcript
    // Fixtures are short identifiers/phrases; all full dialogue comes from local USECODE.
    static Fixture fixture(int npc) throws Exception {
        String directory = TestGameData.directory();
        Path root = Path.of(directory);
        Usecode usecode = new Usecode(root.resolve("USECODE"));
        List<ShapeRecord> records = new java.util.ArrayList<>();
        byte[] tfa = Files.readAllBytes(root.resolve("TFA.DAT"));
        byte[] weights = Files.readAllBytes(root.resolve("WGTVOL.DAT"));
        for (int i = 0; i < tfa.length / 3; i++) {
            ShapeRecord record = new ShapeRecord(i, 0, 0, new byte[0]); record.setShapeInfo(tfa); records.add(record);
            if (i * 2 < weights.length) record.weight = weights[i * 2] & 255;
        }
        List<NpcLoader.Npc> npcs = NpcLoader.loadInitial(root.resolve("INITGAME.DAT"), records);
        CollisionTestWorld world = new CollisionTestWorld();
        ObjectEntry target = null;
        ObjectEntry avatar = null;
        for (NpcLoader.Npc n : npcs) {
            if (!n.used || n.dead) continue;
            ObjectEntry object = new ObjectEntry(); object.npc = n; object.tx = n.x; object.ty = n.y;
            object.tz = n.lift; object.shapeIndex = n.shape; object.frameIndex = n.frame;
            world.chunk(0, 0).objects.add(object);
            if (n.id == npc) target = object;
            if (n.id == 0) avatar = object;
        }
        assertNotNull(target);
        byte[] flags = Files.readAllBytes(root.resolveSibling("GAMEDAT").resolve("FLAGINIT"));
        return new Fixture(usecode, new UsecodeWorld(world.regions, new Inventory(records,avatar)), target, flags, world);
    }

    @Test public void sentriTrainsAvatarUsingEarnedPoints() throws Exception {
        Fixture f = fixture(7);
        ObjectEntry avatar = f.world.actor(-356);
        f.world.intrinsic(0x21, new Object[]{avatar, 8, 800}, f.target);
        int[] before = f.world.actorProperties(avatar);
        Usecode.Session session = f.start();
        settle(session);
        for (String reply : List.of("job", "join")) {
            session.choose(reply);
            settle(session);
        }
        assertTrue(f.world.isParty(f.target));
        Object[] coins = {-357, 644, -359, -359};
        Object gold = f.world.intrinsic(0x28, coins, f.target);
        for (String reply : List.of("train", "Yes", "Avatar")) {
            assertTrue(session.choices().contains(reply), session.choices().toString());
            if (reply.equals("Avatar")) assertFalse(session.choices().contains("Sentri"));
            session.choose(reply);
            settle(session);
        }
        int[] after = f.world.actorProperties(avatar);
        assertEquals(f.world.intrinsic(0x28, coins, f.target), gold);
        assertEquals(after[7], before[7] - 1);
        assertEquals(after[4], before[4] + 1);
        assertEquals(after[1], before[1] + 1);
        assertEquals(after[8], before[8]);
    }

    @Test public void petreNameJobAndFarewellFollowOriginalScript() throws Exception {
        Fixture f = fixture(11);
        Usecode.Session session = f.start();
        settle(session);
        if (session.choices().contains("Yes")) { session.choose("Yes"); settle(session); }
        assertEquals(session.waiting(), Usecode.Wait.CHOICE, session.error());
        assertTrue(session.choices().contains("name"));
        session.choose("name"); settle(session);
        assertTrue(String.join(" ", session.transcript()).contains("I am called Petre"));
        session.choose("job"); settle(session);
        assertTrue(String.join(" ", session.transcript()).contains("stables caretaker"));
        assertTrue(session.choices().contains("stables"));
        session.choose("bye"); settle(session);
        assertEquals(session.waiting(), Usecode.Wait.DONE, session.error());
        assertTrue(String.join(" ", session.transcript()).contains("Goodbye"));
    }

    @Test public void originalCharacterConversations() throws Exception {
        for (int id : new int[]{1, 12, 23}) {
            Fixture f = fixture(id); Usecode.Session session = f.start();
            settle(session);
            for (int n = 0; n < 10 && !session.choices().isEmpty() && !session.choices().contains("name"); n++) {
                String answer = session.choices().contains("Yes") ? "Yes" : session.choices().get(0);
                session.choose(answer); settle(session);
            }
            if (session.choices().contains("name")) { session.choose("name"); settle(session); }
            if (session.choices().contains("job")) { session.choose("job"); settle(session); }
            String transcript = String.join(" ", session.transcript());
            if (id == 1) assertTrue(transcript.contains("legendary heroes"), "Iolo's original job response");
            if (id == 23) assertTrue(transcript.contains("Lord British"), "Lord British's original name response");
            if (session.choices().contains("bye")) { session.choose("bye"); settle(session); }
            assertEquals(session.waiting(), Usecode.Wait.DONE, session.error());
        }
    }

    @Test public void meetingPetrePersistsBetweenConversations() throws Exception {
        Fixture f = fixture(11);
        Usecode.Session first = f.start(); settle(first);
        first.choose("Yes"); settle(first); first.choose("name"); settle(first); first.choose("bye"); settle(first);
        Usecode.Session again = f.start(); settle(again);
        assertEquals(again.waiting(), Usecode.Wait.CHOICE, again.error());
        assertFalse(again.choices().contains("Yes"), "He remembers the initial introduction");
        assertTrue(String.join(" ", again.transcript()).contains("Petre asks"));
    }

    @Test public void refusingPetresOpeningQuestionEndsTheConversation() throws Exception {
        Usecode.Session session = fixture(11).start(); settle(session);
        assertTrue(session.choices().contains("No"));
        session.choose("No"); settle(session);
        assertEquals(session.waiting(), Usecode.Wait.DONE, session.error());
        assertFalse(session.transcript().isEmpty());
    }

    static void settle(Usecode.Session session) {
        for (int n = 0; n < 100 && session.waiting() == Usecode.Wait.TEXT; n++) session.advance();
        assertNotEquals(session.waiting(), Usecode.Wait.ERROR, session.error());
    }

    static final class Fixture {
        final CollisionTestWorld map;
        final Usecode code; final UsecodeWorld world; final ObjectEntry target; final byte[] flags;
        Fixture(Usecode code, UsecodeWorld world, ObjectEntry target, byte[] flags, CollisionTestWorld map) {
            this.map = map;
            this.code = code; this.world = world; this.target = target; this.flags = flags;
        }
        Usecode.Session start() { return code.start(target.npc.usecode, target, flags, world); }
    }
}
