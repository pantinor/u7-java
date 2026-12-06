package ultima7;

import com.badlogic.gdx.math.Rectangle;
import com.badlogic.gdx.utils.GdxNativesLoader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import ultima7.Constants.Chunk;
import ultima7.Constants.Frame;
import ultima7.Constants.ObjectEntry;
import ultima7.Constants.Record;
import static org.testng.Assert.*;

public class ObjectRenderingTest {
    private List<Record> savedRecords;
    private final List<Frame> frames = new ArrayList<>();

    @BeforeClass
    public void loadNatives() {
        GdxNativesLoader.load();
    }

    @BeforeMethod
    public void saveRecords() {
        savedRecords = new ArrayList<>(Constants.RECORDS);
        Constants.RECORDS.clear();
    }

    @AfterMethod
    public void restoreRecords() {
        Constants.RECORDS.clear();
        Constants.RECORDS.addAll(savedRecords);
        for (Frame frame : frames) {
            frame.bi.dispose();
        }
        frames.clear();
    }

    @Test
    public void treeInFrontOfTableIsDrawnAfterTableRegardlessOfInputOrder() {
        shape(1, 1, 1, 7);
        shape(2, 2, 1, 2);
        ObjectEntry tree = object(1, 10, 12, 0);
        tree.flat = true; // The previous loader marked every terrain object flat.
        ObjectEntry table = object(2, 10, 10, 0);
        assertOrdered(table, tree);
        assertFalse(tree.flat);
    }

    @Test
    public void wallInFrontOfShovelIsDrawnAfterShovel() {
        shape(1, 1, 1, 1);
        shape(2, 4, 1, 5);
        ObjectEntry shovel = object(1, 12, 10, 0);
        ObjectEntry wall = object(2, 13, 11, 0);
        assertOrdered(shovel, wall);
    }

    @Test
    public void liftedItemIsDrawnAfterTheSurfaceItRestsOn() {
        shape(1, 2, 2, 2);
        shape(2, 1, 1, 1);
        assertOrdered(object(1, 10, 10, 0), object(2, 10, 10, 2));
    }

    @Test
    public void northWallDoesNotCoverTheBodyPosedInFrontOfIt() {
        shape(1, 4, 1, 5);
        shape(2, 3, 4, 1);
        // Body 414/frame 26 at Trinsic overlaps the back wall's footprint,
        // but its anchor is two tiles farther south and must remain visible.
        assertOrdered(object(1, 1068, 2180, 0), object(2, 1066, 2182, 0));
    }

    @Test
    public void tallerObjectCanStillCoverSmallerObjectAtTheSameAnchor() {
        shape(1, 1, 1, 1);
        shape(2, 1, 1, 5);
        assertOrdered(object(1, 10, 10, 0), object(2, 10, 10, 0));
    }

    @Test
    public void dependenciesCrossChunkAndRegionBoundaries() {
        shape(1, 1, 1, 4);
        assertOrdered(object(1, 255, 255, 0), object(1, 256, 256, 0));
    }

    @Test
    public void ambiguousTreeWallOverlapUsesExultsDiagonalChunkTraversal() {
        shape(1, 1, 1, 7);
        shape(2, 1, 4, 5);
        // Northwest/southeast intervals disagree, so neither object supplies
        // a strict dependency. The east chunk must follow the west chunk.
        assertOrdered(object(1, 1023, 2263, 0), object(2, 1024, 2260, 0));
    }

    @Test
    public void flatGroundDecorationIsDrawnBeforeRaisedObjects() {
        shape(1, 1, 1, 0);
        shape(2, 1, 1, 5);
        assertOrdered(object(1, 10, 12, 0), object(2, 10, 10, 0));
    }

    @Test
    public void transitiveDependenciesAreDrawnOnce() {
        shape(1, 1, 1, 5);
        ObjectEntry back = object(1, 10, 10, 0);
        ObjectEntry middle = object(1, 10, 11, 0);
        ObjectEntry front = object(1, 10, 12, 0);
        List<ObjectEntry> order = ObjectRendering.orderObjects(Arrays.asList(front, back, middle, back), 0, null);
        assertEquals(order.size(), 3);
        assertSame(order.get(0), back);
        assertSame(order.get(1), middle);
        assertSame(order.get(2), front);
    }

    @Test
    public void objectsWithTheSameLocalCoordinatesInDifferentChunksRemainDistinct() {
        shape(1, 1, 1, 5);
        ObjectEntry a = object(1, 10, 10, 0);
        ObjectEntry b = object(1, 26, 10, 0);
        assertTrue(a.equals(b)); // Legacy ObjectEntry.equals ignores its owning chunk.
        assertEquals(ObjectRendering.orderObjects(Arrays.asList(a, b), 0, null).size(), 2);
    }

    @Test
    public void visibilityUsesSpriteBoundsInsteadOfTheAnchorTile() {
        shape(1, 1, 1, 7);
        ObjectEntry tree = object(1, 16, 16, 0);
        Rectangle canopy = new Rectangle(100, 80, 8, 8);
        assertEquals(ObjectRendering.orderObjects(Collections.singletonList(tree), 0, canopy).size(), 1);
        assertTrue(ObjectRendering.orderObjects(Collections.singletonList(tree), 0, new Rectangle(0, 0, 8, 8)).isEmpty());
    }

    @Test
    public void triggerMarkersAreHiddenWhileVisiblePortalEffectsRemain() {
        shape(Shapes.EGG, 1, 1, 1);
        shape(Shapes.TRAP, 1, 1, 0);
        shape(157, 1, 1, 5);
        Constants.RECORDS.get(157).tfa[1] = Shapes.hatchable;
        ObjectEntry music = object(Shapes.EGG, 10, 10, 0);
        music.frameIndex = 2;
        ObjectEntry usecode = object(Shapes.EGG, 11, 10, 0);
        usecode.frameIndex = 7;
        ObjectEntry launcher = object(Shapes.TRAP, 10, 11, 0);
        launcher.frameIndex = 2;
        ObjectEntry portal = object(157, 12, 10, 0);
        List<ObjectEntry> order = ObjectRendering.orderObjects(Arrays.asList(music, usecode, launcher, portal), 0, null);
        assertEquals(order.size(), 1);
        assertSame(order.get(0), portal);
    }

    @Test
    public void visibleBlackGateAndMoongatesAreNotHiddenAsDebugTriggers() {
        List<ObjectEntry> gates = new ArrayList<>();
        for (int shape : new int[]{305, 776, 777}) {
            shape(shape, 1, 1, 5);
            Constants.RECORDS.get(shape).tfa[1] = Shapes.hatchable;
            gates.add(object(shape, 10 + gates.size(), 10, 0));
        }
        assertEquals(ObjectRendering.orderObjects(gates, 0, null).size(), 3);
    }

    @Test
    public void pickingSelectsTheForemostOpaquePixelAndPassesThroughHoles() {
        shape(1, 1, 1, 1);
        shape(2, 1, 1, 1);
        ObjectEntry back = object(1, 10, 10, 0);
        ObjectEntry front = object(2, 10, 10, 0);
        int pixel = 30 * back.frame.width + 20;
        back.frame.pixels.put(pixel, (byte) 7);
        List<ObjectEntry> drawn = Arrays.asList(back, front);
        assertSame(ObjectRendering.pickObject(drawn, 59.5f, 53.5f, 0), back);
        front.frame.pixels.put(pixel, (byte) 0); // Black is opaque, too.
        assertSame(ObjectRendering.pickObject(drawn, 59.5f, 53.5f, 0), front);
        Constants.RECORDS.get(2).tfa[1] = 0x80;
        assertSame(ObjectRendering.pickObject(drawn, 59.5f, 53.5f, 0), back);
        assertNull(ObjectRendering.pickObject(drawn, 0, 0, 0));
    }

    private void assertOrdered(ObjectEntry back, ObjectEntry front) {
        for (List<ObjectEntry> input : Arrays.asList(Arrays.asList(back, front), Arrays.asList(front, back))) {
            List<ObjectEntry> order = ObjectRendering.orderObjects(input, 0, null);
            assertEquals(order.size(), 2);
            assertSame(order.get(0), back);
            assertSame(order.get(1), front);
        }
    }

    @Test
    public void cutawayFiltersUpperObjectsBeforeSortingAndPickingButKeepsTallGroundObjects() {
        shape(156, 4, 4, 1);
        shape(195, 4, 4, 5);
        shape(1, 1, 1, 1);
        ObjectEntry roof = object(156, 10, 10, 5);
        ObjectEntry mountainFace = object(195, 10, 10, 0);
        ObjectEntry upstairsItem = object(1, 10, 10, 6);
        roof.frame.pixels.put(0, (byte) 7);
        List<ObjectEntry> objects = Arrays.asList(roof, mountainFace, upstairsItem);
        assertEquals(ObjectRendering.orderObjects(objects, 0, null).size(), 3, "Outside shows roofs and mountains");
        List<ObjectEntry> cutaway = ObjectRendering.orderObjects(objects, 0, null, 5);
        assertEquals(cutaway.size(), 1);
        assertSame(cutaway.get(0), mountainFace, "Use base lift, not object height, for cutaways");
        int roofX = (10 + 1) * 8 - 1 - 5 * 4 - roof.frame.xleft;
        int roofY = (10 + 1) * 8 - 1 - 5 * 4 - roof.frame.yabove;
        assertSame(ObjectRendering.pickObject(ObjectRendering.orderObjects(objects, 0, null), roofX, roofY, 0), roof);
        assertNull(ObjectRendering.pickObject(cutaway, roofX, roofY, 0), "Hidden roofs must not intercept clicks");
    }

    private void shape(int number, int xsize, int ysize, int zsize) {
        Record record = new Record(number, 0, 0, new byte[0]);
        record.dims = new int[]{xsize, ysize, zsize};
        Frame frame = new Frame(0, 16, 48, 64, 8);
        frames.add(frame);
        record.frames = new Frame[]{frame};
        while (Constants.RECORDS.size() <= number) {
            Constants.RECORDS.add(null);
        }
        Constants.RECORDS.set(number, record);
    }

    private ObjectEntry object(int shape, int x, int y, int z) {
        ObjectEntry object = new ObjectEntry();
        object.shapeIndex = shape;
        object.tx = x % 16;
        object.ty = y % 16;
        object.tz = z;
        object.currentChunk = new Chunk(x / 256, y / 256, x / 16 % 16, y / 16 % 16, 0, null);
        object.frame = Constants.RECORDS.get(shape).frames[0];
        return object;
    }
}
