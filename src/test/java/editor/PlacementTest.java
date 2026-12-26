package editor;

import editor.FixedTool.Placement;
import org.testng.annotations.Test;
import ultima7.Shapes.ShapeClass;
import static org.testng.Assert.*;

public class PlacementTest {
    @Test
    public void terrainStructuresAndInteractiveObjectsUseDifferentLayers() {
        assertEquals(FixedTool.automatic(180, ShapeClass.BUILDING), Placement.IFIX);
        assertEquals(FixedTool.automatic(180, ShapeClass.UNUSABLE), Placement.IFIX);
        for (ShapeClass kind : new ShapeClass[]{ShapeClass.QUALITY, ShapeClass.QUANTITY,
                ShapeClass.HAS_HP, ShapeClass.QUALITY_FLAGS, ShapeClass.CONTAINER, ShapeClass.SPELLBOOK}) {
            assertEquals(FixedTool.automatic(800, kind), Placement.IREG);
        }
    }

    @Test
    public void specializedRecordsAreNeverSilentlyPlacedAsScenery() {
        for (ShapeClass kind : new ShapeClass[]{ShapeClass.HUMAN, ShapeClass.MONSTER,
                ShapeClass.HATCHABLE, ShapeClass.VIRTUE_STONE, ShapeClass.BARGE}) {
            assertNull(FixedTool.automatic(800, kind));
        }
        assertNull(FixedTool.automatic(607, ShapeClass.QUALITY));
    }
}
