package ultima7;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.testng.annotations.Test;
import static org.testng.Assert.*;

public class UsecodeTest {
    private final Usecode.World noWorld = (id, args, caller) -> { throw new UnsupportedOperationException("Unsupported game action"); };

    @Test public void menuSuspendsAndResumesAtTheSameInstruction() {
        // Add two answers, call select_from_menu(), echo the result, then return.
        byte[] bytes = function(0x900, 0, 1, "name\0job\0", new int[0],
                0x1d,0,0, 0x1d,5,0, 0x1e,2,0, 0x39,5,0,1,
                0x38,10,0,0, 0x12,0,0, 0x2f,0,0, 0x33, 0x25);
        Usecode.Session s = new Usecode(bytes).start(0x900, 123, new byte[4], noWorld);
        assertEquals(s.waiting(), Usecode.Wait.CHOICE);
        assertEquals(s.choices(), Arrays.asList("job", "name"), "ARRC pops arguments in original order");
        s.advance(); s.choose("missing");
        assertEquals(s.waiting(), Usecode.Wait.CHOICE);
        s.choose("job");
        assertEquals(s.waiting(), Usecode.Wait.TEXT);
        assertEquals(s.transcript(), Arrays.asList("> job", "job"));
        s.advance(); assertEquals(s.waiting(), Usecode.Wait.DONE);
    }

    @Test public void converseAsksAgainOnEachLoopAndMatchesOnlyOneCase() {
        // With two duplicate CMPS cases, only the first is taken in a given loop.
        byte[] bytes = function(0x900, 0, 0, "topic\0first\0wrong\0", new int[0],
                0x1d,0,0, 0x39,5,0,1,
                0x04,28,0,
                0x1d,0,0, 0x07,1,0,4,0, 0x1c,6,0,0x33,
                0x1d,0,0, 0x07,1,0,4,0, 0x1c,12,0,0x33,
                0x40, 0x06,225,255, 0x25);
        Usecode.Session s = new Usecode(bytes).start(0x900, 0, new byte[4], noWorld);
        for (int i = 0; i < 2; i++) {
            assertEquals(s.waiting(), Usecode.Wait.CHOICE, s.error());
            s.choose("topic"); assertEquals(s.waiting(), Usecode.Wait.TEXT, s.error());
            assertEquals(s.transcript().get(s.transcript().size() - 1), "first");
            s.advance();
        }
    }

    @Test public void nestedFunctionsReceiveArgumentsAndRestoreTheStack() {
        byte[] caller = function(0x900, 0, 1, "", new int[]{0x901},
                0x1f,7,0, 0x1f,3,0, 0x24,0,0, 0x12,0,0, 0x2f,0,0, 0x33,0x25);
        byte[] callee = function(0x901, 2, 0, "", new int[0], 0x21,0,0,0x21,1,0,0x0a,0x2d);
        Usecode.Session s = new Usecode(join(caller, callee)).start(0x900, 0, new byte[4], noWorld);
        assertEquals(s.waiting(), Usecode.Wait.TEXT, s.error());
        assertEquals(s.transcript().get(0), "4");
        s.advance(); assertEquals(s.waiting(), Usecode.Wait.DONE);
    }

    @Test public void numericPromptsEnforceRangeAndStepAndResumeWithTheValue() {
        byte[] bytes = function(0x900, 0, 1, "", new int[0],
                0x1f,4,0,0x1f,2,0,0x1f,10,0,0x1f,0,0, // reverse intrinsic arguments: default, step, max, min
                0x38,12,0,4,0x12,0,0,0x2f,0,0,0x33,0x25);
        Usecode.Session s = new Usecode(bytes).start(0x900, 0, new byte[4], noWorld);
        assertEquals(s.waiting(), Usecode.Wait.NUMBER); assertEquals(s.initial(), 4);
        assertFalse(s.number(-2)); assertFalse(s.number(12)); assertFalse(s.number(3));
        assertTrue(s.number(6)); assertEquals(s.waiting(), Usecode.Wait.TEXT);
        assertEquals(s.transcript().get(1), "6");
    }

    @Test public void globalFlagsSurviveNewSessions() {
        byte[] bytes = function(0x900, 0, 1, "", new int[0], 0x42,2,0,0x44,1,0x09,0x12,0,0,
                0x21,0,0,0x43,2,0,0x2f,0,0,0x33,0x25);
        byte[] flags = new byte[4]; Usecode code = new Usecode(bytes);
        assertEquals(code.start(0x900, 0, flags, noWorld).transcript().get(0), "1");
        assertEquals(code.start(0x900, 0, flags, noWorld).transcript().get(0), "2");
    }

    @Test public void unknownIntrinsicReachesWorldWithItsFullId() {
        byte[] bytes = function(0x900, 0, 0, "", new int[0], 0x39,0x09,0x01,0,0x25);
        int[] received = {-1};
        Usecode.Session session = new Usecode(bytes).start(0x900, 123, new byte[4],
                (id, args, caller) -> received[0] = id);
        assertEquals(session.waiting(), Usecode.Wait.DONE);
        assertEquals(received[0], 0x109); // Truncating to a byte would dispatch clear_answers.
    }

    @Test public void unsupportedActionsAndRunawayScriptsStopWithoutFreezing() {
        Usecode.Session unsupported = new Usecode(function(0x900, 0, 0, "", new int[0],0x39,255,0,0,0x25))
                .start(0x900, 0, new byte[4], noWorld);
        assertEquals(unsupported.waiting(), Usecode.Wait.ERROR);
        assertTrue(unsupported.error().contains("0900"));
        Usecode.Session loop = new Usecode(function(0x900,0,0,"",new int[0],0x06,253,255)).start(0x900,0,new byte[4],noWorld);
        assertEquals(loop.waiting(), Usecode.Wait.ERROR); assertTrue(loop.error().contains("instruction limit"));
    }

    @Test(expectedExceptions = IllegalArgumentException.class) public void truncatedArchiveIsRejected() {
        new Usecode(new byte[]{0,4,100,0,1});
    }

    @Test public void valuesFollowUsecodeTruthAndActorIdentityRules() {
        assertTrue(Usecode.truth(Arrays.asList(0)), "Nonempty arrays are true even if their first element is zero");
        assertTrue(Usecode.truth(""), "Usecode string values are true");
        assertFalse(Usecode.truth(java.util.Collections.emptyList()));
        GameData.ObjectEntry first = new GameData.ObjectEntry(), second = new GameData.ObjectEntry();
        assertFalse(Usecode.equal(first, second), "Actor references compare identity, not coordinates");
        assertTrue(Usecode.equal(first, Arrays.asList(first)));
    }

    static byte[] function(int id, int args, int locals, String text, int[] externs, int... code) {
        byte[] strings = text.getBytes(StandardCharsets.ISO_8859_1);
        ByteBuffer b = ByteBuffer.allocate(12 + strings.length + externs.length * 2 + code.length).order(ByteOrder.LITTLE_ENDIAN);
        b.putShort((short) id).putShort((short) (b.capacity() - 4)).putShort((short) strings.length).put(strings);
        b.putShort((short) args).putShort((short) locals).putShort((short) externs.length);
        for (int ex : externs) b.putShort((short) ex);
        for (int op : code) b.put((byte) op);
        return b.array();
    }
    static byte[] join(byte[]... values) {
        ByteArrayOutputStream b = new ByteArrayOutputStream(); for (byte[] bytes : values) b.writeBytes(bytes); return b.toByteArray();
    }
}
