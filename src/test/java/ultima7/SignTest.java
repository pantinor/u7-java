package ultima7;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.testng.SkipException;
import org.testng.annotations.Test;
import ultima7.GameData.ObjectEntry;
import static org.testng.Assert.*;

public class SignTest {
    @Test public void runeLigaturesAndBlankLinesUseSignRulesRatherThanBookMarkers() {
        SignText sign = new SignText(49, Arrays.asList("(e|ki*'s|+r", "", 0, ",reet|)l"));
        assertEquals(sign.lines, Arrays.asList("THE KING'S EAR", "", "", "STREET EEL"));
        assertEquals(new SignText(50, "one").lines, Arrays.asList("ONE"));
        assertEquals(SignText.area(51), new int[]{0,4,232,96});
        assertEquals(SignText.area(55), new int[]{48,30,146,118});
    }

    @Test public void signIntrinsicSuspendsBeforeFollowingUsecodeAndPreservesLineOrder() {
        byte[] code = UsecodeTest.function(379, 1, 0, "one\0two\0", new int[0],
                0x1d,4,0, 0x1d,0,0, 0x1e,2,0, // [one,two]
                0x1f,49,0, 0x39,0x32,0,2,
                0x1f,7,0, 0x43,2,0, 0x25);
        byte[] flags = new byte[4];
        Usecode.Session s = new Usecode(code).start(379,new ObjectEntry(),flags,(id,args,caller) -> 0);
        assertEquals(s.waiting(), Usecode.Wait.SIGN, s.error());
        assertEquals(s.sign().gump,49); assertEquals(s.sign().lines,Arrays.asList("ONE","TWO"));
        assertTrue(s.transcript().isEmpty()); assertEquals(flags[2],0,"Code after the modal sign waits for dismissal");
        s.advance(); assertEquals(s.waiting(),Usecode.Wait.DONE,s.error()); assertEquals(flags[2],7);
    }

    @Test public void consecutiveSignDisplaysResumeAtTheCorrectInstruction() {
        byte[] code = UsecodeTest.function(379,1,0,"first\0second\0",new int[0],
                0x1d,0,0, 0x1f,49,0, 0x39,0x32,0,2,
                0x1d,6,0, 0x1f,51,0, 0x39,0x32,0,2, 0x25);
        Usecode.Session s = new Usecode(code).start(379,new ObjectEntry(),new byte[4],(id,args,caller) -> 0);
        assertEquals(s.waiting(),Usecode.Wait.SIGN); assertEquals(s.sign().lines.get(0),"FIRST");
        s.advance(); assertEquals(s.waiting(),Usecode.Wait.SIGN); assertEquals(s.sign().gump,51);
        assertEquals(s.sign().lines.get(0),"SECOND"); s.advance(); assertEquals(s.waiting(),Usecode.Wait.DONE);
    }

    @Test public void originalSignTombstoneAndPlaqueTextsAreReadFromUsecode() throws Exception {
        String directory = System.getProperty("ultima7.staticDir");
        if (directory == null) throw new SkipException("Set ultima7.staticDir to original game data");
        Path root = Path.of(directory); Usecode code = new Usecode(root.resolve("USECODE"));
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
        for (int shape : new int[]{379,715,820}) {
            int readable = 0;
            for (int quality = 0; quality < 256; quality++) {
                // Plaque 48 starts a timed story sequence instead of displaying sign text.
                if (shape == 820 && quality == 48) continue;
                ObjectEntry item = new ObjectEntry(); item.shapeIndex = shape; item.quality = quality;
                Usecode.Session s = code.start(shape,item,flags.clone(),world);
                for (int n = 0; s.waiting() == Usecode.Wait.TEXT && n < 32; n++) s.advance();
                assertNotEquals(s.waiting(),Usecode.Wait.ERROR,"Shape " + shape + " quality " + quality + ": " + s.error());
                if (s.waiting() == Usecode.Wait.SIGN) {
                    readable++; assertEquals(s.sign().gump,shape == 379 ? 49 : shape == 715 ? 50 : 51);
                    assertFalse(s.sign().lines.isEmpty()); s.advance();
                    assertEquals(s.waiting(),Usecode.Wait.DONE,s.error());
                }
            }
            assertTrue(readable >= 200,"Original sign variants for shape " + shape);
        }
    }
}
