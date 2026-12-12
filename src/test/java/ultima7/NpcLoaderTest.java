package ultima7;

import com.badlogic.gdx.graphics.g2d.Animation;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.utils.Array;
import com.badlogic.gdx.utils.GdxNativesLoader;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import ultima7.Constants.Frame;
import ultima7.Constants.ObjectEntry;
import ultima7.Constants.Record;
import static org.testng.Assert.*;

public class NpcLoaderTest {
    @BeforeClass public void natives() { GdxNativesLoader.load(); }

    private static void actor(ByteBuffer data, String name, int region, int x, int y, int lift,
            int shape, int frame, boolean used, boolean inventory, int health) {
        int start = data.position();
        data.position(start + 117);
        data.put(start, (byte) x);
        data.put(start + 1, (byte) y);
        data.putShort(start + 2, (short) (shape | frame << 10));
        data.putShort(start + 4, (short) (inventory ? 72 : 0));
        data.put(start + 6, (byte) region);
        data.putShort(start + 8, (short) (0x400 | lift << 12));
        data.put(start + 10, (byte) health);
        data.putShort(start + 14, (short) (used ? 56 : 0));
        data.putShort(start + 16, (short) 0x800e); // Original dead flag is ignored on a new game.
        data.put(start + 18, (byte) 18);
        data.put(start + 22, (byte) 15);
        byte[] bytes = name.getBytes(StandardCharsets.ISO_8859_1);
        for (int i = 0; i < Math.min(16, bytes.length); i++) data.put(start + 101 + i, bytes[i]);
    }

    @Test public void nestedInventoryDoesNotBecomeMapObjectsOrShiftTheNextNpc() {
        CollisionTestWorld world = new CollisionTestWorld();
        world.shape(1, true, false, 1, 1, 4);
        world.shape(2, false, false, 1, 1, 1).tfa[1] = Shapes.container;
        ByteBuffer data = ByteBuffer.allocate(400).order(ByteOrder.LITTLE_ENDIAN);
        data.putShort((short) 1).putShort((short) 1);
        actor(data, "Avatar", 100, 55, 166, 2, 1, 48, true, true, 18);
        data.put(new byte[]{2, 0, 0, // Readied inventory slot.
            12, 0, 0, 2, 0, 1, 0, 0, 0, 0, 0, 0, 0, // A nonempty bag.
            18, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, // Spellbook.
            1, // End bag.
            6, 0, 0, 1, 0, 0, 0, // Loose item, not a world object.
            1}); // End actor inventory.
        actor(data, "Second", 14, 9, 232, 0, 1, 16, true, false, 10);
        data.flip();
        List<NpcLoader.Npc> npcs = NpcLoader.read(data, world.records);
        assertEquals(npcs.size(), 2);
        NpcLoader.Npc first = npcs.get(0), second = npcs.get(1);
        assertEquals(first.x, 1079);
        assertEquals(first.y, 2214);
        assertEquals(first.lift, 2);
        assertEquals(first.frame, 48);
        assertEquals(first.status, 0x800e);
        assertFalse(first.dead);
        assertEquals(second.id, 1);
        assertEquals(second.name, "Second");
        assertEquals(second.x, 521);
        assertEquals(second.y, 488);
        assertEquals(second.frame, 16);
        assertEquals(second.schedule, 15);
        assertEquals(first.usecode, 0x400);
        assertEquals(second.usecode, 0x401, "Named actors use the original NPC function, not the stale saved word");
        assertEquals(first.properties[0], 18);
        assertEquals(first.properties[3], 18);
        assertTrue(first.met, "Avatar is always known");
        assertEquals(first.inventory.size(), 2);
        ObjectEntry bag = first.inventory.get(0);
        assertEquals(bag.inventorySlot, 0);
        assertEquals(bag.contents.size(), 1);
        assertSame(bag.contents.get(0).owner, bag);
        assertNull(bag.currentChunk);
        assertEquals(first.inventory.get(1).inventorySlot, -1, "A readied-slot tag applies only to the next item");
    }

    @Test public void unusedAndDeadSlotsKeepTheirIdsButDoNotAppearInTheWorld() {
        CollisionTestWorld world = new CollisionTestWorld();
        Record person = world.shape(1, true, false, 1, 1, 4);
        person.frames = new Frame[]{new Frame(0, 1, 1)};
        try {
            ByteBuffer data = ByteBuffer.allocate(4 + 4 * 117).order(ByteOrder.LITTLE_ENDIAN);
            data.putShort((short) 4).putShort((short) 0);
            actor(data, "Avatar", 0, 1, 1, 0, 1, 0, true, false, 18);
            actor(data, "Unused", 0, 2, 1, 0, 1, 0, false, false, 18);
            actor(data, "Dead", 0, 3, 1, 0, 1, 0, true, false, -7);
            actor(data, "Alive", 0, 4, 1, 0, 1, 0, true, false, -6);
            data.flip();
            List<NpcLoader.Npc> npcs = NpcLoader.read(data, world.records);
            world.chunk(1, 1);
            ObjectEntry scenery = world.object(0, 5, 1, 0);
            assertEquals(NpcLoader.populate(world.regions, world.records, npcs), 2);
            assertEquals(NpcLoader.populate(world.regions, world.records, npcs), 2, "Reloading must not duplicate actors");
            List<ObjectEntry> placed = world.chunk(1, 1).objects;
            assertEquals(placed.size(), 3);
            assertSame(placed.get(0), scenery);
            assertEquals(placed.get(1).npc.id, 0);
            assertEquals(placed.get(2).npc.id, 3);
            assertEquals(world.collision.findWalkingLift(4, 1, 0, 4), -1, "Characters use their solid footprint");
        } finally { person.frames[0].bi.dispose(); }
    }

    @Test public void reflectedPoseTransposesPixelsAndHotspotWithoutChangingTheSource() {
        Record shape = new Record(1, 0, 0, new byte[0]);
        Frame original = new Frame(0, -1, 3, 1, 0); // 3x2, with signed extents.
        shape.frames = new Frame[]{original};
        original.pixels.put(new byte[]{1, 2, 3, 4, 5, 6});
        Frame reflected = shape.frame(32);
        try {
            assertSame(shape.frame(32), reflected, "Reuse reflected geometry and pixels");
            assertEquals(reflected.width, 2);
            assertEquals(reflected.height, 3);
            assertEquals(reflected.xleft, 1);
            assertEquals(reflected.xright, 0);
            assertEquals(reflected.yabove, 3);
            assertEquals(reflected.ybelow, -1);
            assertEquals(reflected.pixels.array(), new byte[]{1, 4, 2, 5, 3, 6});
            assertEquals(original.pixels.array(), new byte[]{1, 2, 3, 4, 5, 6});
        } finally { original.bi.dispose(); reflected.bi.dispose(); }
    }

    @Test public void charactersKeepTheirSavedPoseEvenWhenTheShapeHasAnAnimation() {
        List<Record> saved = new java.util.ArrayList<>(Constants.RECORDS);
        Frame first = new Frame(0, 1, 1), second = new Frame(1, 1, 1);
        try {
            Record record = new Record(0, 0, 0, new byte[0]);
            record.frames = new Frame[]{first, second};
            record.anim = new Animation<>(1, new Array<>(new TextureRegion[]{new TextureRegion(), new TextureRegion()}), Animation.PlayMode.LOOP);
            Constants.RECORDS.clear(); Constants.RECORDS.add(record);
            ObjectEntry actor = new ObjectEntry(); actor.frameIndex = 1;
            actor.npc = new NpcLoader.Npc(7, "Actor", 0, 0, 0, 0, 1, true, false, 0, 0);
            assertSame(ObjectRendering.frameFor(actor, 0), second);
            assertSame(ObjectRendering.frameFor(actor, 10), second);
            actor.npc = null;
            assertSame(ObjectRendering.frameFor(actor, 0), first, "Ordinary scenery still animates");
        } finally {
            Constants.RECORDS.clear(); Constants.RECORDS.addAll(saved);
            first.bi.dispose(); second.bi.dispose();
        }
    }

    @Test public void truncatedRecordsAndUnterminatedInventoriesAreRejected() {
        CollisionTestWorld world = new CollisionTestWorld();
        for (byte[] bytes : Arrays.asList(new byte[]{1, 0}, new byte[]{1, 0, 0, 0})) {
            try { NpcLoader.read(ByteBuffer.wrap(bytes), world.records); fail("Truncated input must be rejected"); }
            catch (IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("Truncated")); }
        }
        ByteBuffer data = ByteBuffer.allocate(121).order(ByteOrder.LITTLE_ENDIAN);
        data.putShort((short) 1).putShort((short) 0);
        actor(data, "Actor", 0, 0, 0, 0, 0, 0, true, true, 18);
        data.flip();
        try { NpcLoader.read(data, world.records); fail("Missing inventory terminator"); }
        catch (IllegalArgumentException expected) { assertTrue(expected.getMessage().contains("Unterminated")); }
    }
}
