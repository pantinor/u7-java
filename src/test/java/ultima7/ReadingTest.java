package ultima7;

import java.util.Arrays;
import java.util.List;
import java.util.ArrayList;
import java.nio.file.Files;
import java.nio.file.Path;
import org.testng.SkipException;
import org.testng.annotations.Test;
import ultima7.GameData.ObjectEntry;
import static org.testng.Assert.*;

public class ReadingTest {
    @Test public void originalMarkersWrappingAndPageLimitsArePreserved() {
        List<String> pages = ReadingView.paginate("one two three~four*five~~six", 7, 2, String::length);
        assertEquals(pages, Arrays.asList("one two\nthree", "four", "five\n", "six"));
        for (String page : pages) for (String line : page.split("\n")) assertTrue(line.length() <= 7);
        assertEquals(ReadingView.paginate("abcdefghijk", 4, 2, String::length), Arrays.asList("abcd\nefgh", "ijk"));
        assertEquals(ReadingView.paginate("last*", 10, 2, String::length), Arrays.asList("last"));
    }

    @Test public void bookModeCollectsHelperTextAndUsesItemQualityInsteadOfDialogue() {
        byte[] script = UsecodeTest.function(642, 1, 0, "first*second\0", new int[]{0x900},
                0x3e, 0x39,0x55,0,1, // book_mode(item)
                0x1c,0,0, 0x33, // SAY goes into book text without a dialogue pause
                0x24,0,0, 0x25);
        byte[] helper = UsecodeTest.function(0x900, 0, 0, "third\0", new int[0], 0x1c,0,0,0x33,0x25);
        ObjectEntry book = new ObjectEntry(); book.shapeIndex = 642;
        Usecode.Session session = new Usecode(UsecodeTest.join(script, helper)).start(642, book, new byte[4],
                (id,args,caller) -> { throw new IllegalStateException("Unexpected world action " + id); });
        assertEquals(session.waiting(), Usecode.Wait.BOOK, session.error());
        assertEquals(session.bookText(), "first*second~third"); assertTrue(session.transcript().isEmpty()); assertFalse(session.isScroll());
        session.advance(); assertEquals(session.waiting(), Usecode.Wait.DONE);
        book.shapeIndex = 797;
        session = new Usecode(UsecodeTest.join(script, helper)).start(642, book, new byte[4], (id,args,caller) -> 0);
        assertTrue(session.isScroll());
    }

    @Test public void originalBookAndScrollVariantsUseOriginalScriptsWithoutUnsupportedActions() throws Exception {
        String directory = System.getProperty("ultima7.staticDir");
        if (directory == null) throw new SkipException("Set ultima7.staticDir to original game data");
        Path root = Path.of(directory);
        Usecode code = new Usecode(root.resolve("USECODE"));
        byte[] tfa = Files.readAllBytes(root.resolve("TFA.DAT"));
        List<GameData.ShapeRecord> records = new ArrayList<>();
        for (int i = 0; i < tfa.length / 3; i++) {
            GameData.ShapeRecord info = new GameData.ShapeRecord(i,0,0,new byte[0]); info.setShapeInfo(tfa); records.add(info);
        }
        CollisionTestWorld data = new CollisionTestWorld(); ObjectEntry avatar = new ObjectEntry();
        avatar.npc = new NpcLoader.Npc(0,"Avatar",1,1,0,721,0,true,false,0,31); avatar.npc.properties[0] = 18;
        data.chunk(0,0).objects.add(avatar);
        ConversationWorld world = new ConversationWorld(data.regions, new Inventory(records,avatar));
        byte[] flags = Files.readAllBytes(root.resolveSibling("GAMEDAT").resolve("FLAGINIT"));
        int maps = 0;
        for (int shape : new int[]{642,797}) {
            int readable = 0; String first = null;
            for (int quality = 0; quality < 256; quality++) {
                ObjectEntry item = new ObjectEntry(); item.shapeIndex = shape; item.quality = quality;
                Usecode.Session session = code.start(shape,item,flags.clone(),world);
                for (int n = 0; session.waiting() == Usecode.Wait.TEXT && n < 32; n++) session.advance();
                assertNotEquals(session.waiting(),Usecode.Wait.ERROR,"Shape " + shape + " quality " + quality + ": " + session.error());
                if (session.mapRequested()) maps++;
                if (session.waiting() == Usecode.Wait.BOOK) {
                    readable++; assertEquals(session.isScroll(),shape == 797);
                    assertFalse(session.bookText().isEmpty());
                    if (quality == 1) first = session.bookText();
                    if (quality == 2) assertNotEquals(session.bookText(),first,"Quality chooses the document's contents");
                    session.advance(); assertEquals(session.waiting(),Usecode.Wait.DONE);
                }
            }
            assertTrue(readable >= 200,"Original readable variants for shape " + shape);
        }
        assertTrue(maps > 0,"The special map book still requests the original map");
    }
}
