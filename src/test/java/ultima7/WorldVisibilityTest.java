package ultima7;

import com.badlogic.gdx.math.Rectangle;
import java.util.List;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import ultima7.Shapes.ShapeClass;
import static org.testng.Assert.*;

public class WorldVisibilityTest {
    private CollisionTestWorld world;
    private WorldVisibility visibility;

    @BeforeMethod
    public void createWorld() {
        world = new CollisionTestWorld();
        visibility = new WorldVisibility(world.collision);
    }

    @Test
    public void enteringAndLeavingABuildingCutsAwayWithoutChangingCollision() {
        world.shape(156, true, false, 4, 4, 1);
        ObjectEntry roof = world.object(156, 12, 12, 5);
        world.chunk(8, 10);
        visibility.update(8, 10, 0);
        assertEquals(visibility.getCutoffLift(), WorldVisibility.NO_CUTOFF);
        visibility.update(9, 10, 0);
        assertEquals(visibility.getCutoffLift(), 5);
        assertEquals(visibility.getDungeonLift(), 0, "A house is not a dungeon");
        assertEquals(world.collision.findWalkingLift(9, 10, 0, 4), 0);
        assertEquals(world.collision.lowestBlockedLift(9, 10, 4), 5);
        assertTrue(roof.currentChunk.objects.contains(roof));
        visibility.update(8, 10, 0);
        assertEquals(visibility.getCutoffLift(), WorldVisibility.NO_CUTOFF);
    }

    @Test
    public void upstairsChangesTheCutoffToTheNextFloorInsteadOfTheSupportingFloor() {
        world.shape(1, true, false, 2, 2, 1);
        world.object(1, 10, 10, 5);
        world.object(1, 10, 10, 11);
        visibility.update(10, 10, 0);
        assertEquals(visibility.getCutoffLift(), 5);
        visibility.update(10, 10, 6);
        assertEquals(visibility.getCutoffLift(), 11);
        assertEquals(world.collision.findWalkingLift(10, 10, 6, 4), 6);
        visibility.update(10, 10, 12);
        assertEquals(visibility.getCutoffLift(), WorldVisibility.NO_CUTOFF);
    }

    @Test
    public void roofProbeUsesSolidVolumesRatherThanNamesClassesOrOcclusionFlags() {
        world.shape(1, false, false, 1, 1, 1).occludes = true;
        world.object(1, 10, 10, 5);
        world.shape(2, true, false, 1, 1, 0);
        world.object(2, 10, 10, 6);
        world.shape(3, true, false, 1, 1, 1);
        world.object(3, 10, 10, 7);
        visibility.update(10, 10, 0);
        assertEquals(visibility.getCutoffLift(), 7);
        assertEquals(visibility.getDungeonLift(), 0);
    }

    @Test
    public void roofFootprintsRespectReflectionAcrossRegionBoundariesAndLiveEdits() {
        world.shape(1, true, false, 1, 4, 1);
        ObjectEntry roof = world.object(1, 256, 256, 5);
        world.chunk(255, 256);
        visibility.update(255, 256, 0);
        assertEquals(visibility.getCutoffLift(), WorldVisibility.NO_CUTOFF);
        roof.frameIndex = 32;
        visibility.update(255, 256, 0);
        assertEquals(visibility.getCutoffLift(), 5);
        roof.tz = 9;
        visibility.update(255, 256, 0);
        assertEquals(visibility.getCutoffLift(), 9);
        roof.currentChunk.objects.remove(roof);
        visibility.update(255, 256, 0);
        assertEquals(visibility.getCutoffLift(), WorldVisibility.NO_CUTOFF);
    }

    @Test
    public void lowFurnitureIsBelowTheFourLiftProbe() {
        world.shape(1, true, false, 1, 1, 3);
        world.object(1, 10, 10, 0);
        assertEquals(world.collision.lowestBlockedLift(10, 10, 0), 0);
        visibility.update(10, 10, 0);
        assertEquals(visibility.getCutoffLift(), WorldVisibility.NO_CUTOFF);
    }

    @Test
    public void caveBlacknessUsesCapFootprintsAndTheCeilingProjection() {
        cap(180, 2, 2);
        world.object(180, 16, 16, 5);
        visibility.update(15, 15, 0);
        assertEquals(visibility.getCutoffLift(), 5);
        assertEquals(visibility.getDungeonLift(), 5);
        assertEquals(visibility.dungeonLiftAt(15, 15), 5);
        assertEquals(visibility.dungeonLiftAt(16, 16), 5);
        assertEquals(visibility.dungeonLiftAt(14, 15), 0);
        // Roof projection shifts northwest by lift * 4 pixels: tile 15 begins at 100.
        assertFalse(visibility.isMasked(100, 100));
        assertFalse(visibility.isMasked(115.9f, 115.9f));
        assertTrue(visibility.isMasked(99.9f, 100));
        assertTrue(visibility.isMasked(116, 100));
        List<Rectangle> spans = visibility.maskedSpans(new Rectangle(92, 92, 32, 32));
        for (int y = 92; y < 124; y++) {
            for (int x = 92; x < 124; x++) {
                final float px = x + 0.5f;
                final float py = y + 0.5f;
                assertEquals(spans.stream().anyMatch(span -> span.contains(px, py)), visibility.isMasked(px, py),
                        "Drawing and picking must use the same dungeon mask");
            }
        }
        assertEquals(spans.size(), 6, "Adjacent black tiles merge into horizontal spans");
    }

    @Test
    public void standingOnACapAndLeavingACaveRestoreTheExterior() {
        cap(180, 2, 2);
        ObjectEntry ceiling = world.object(180, 16, 16, 5);
        visibility.update(15, 15, 0);
        assertEquals(visibility.getDungeonLift(), 5);
        visibility.update(15, 15, 6);
        assertEquals(visibility.getDungeonLift(), 0);
        visibility.update(14, 15, 0);
        assertEquals(visibility.getDungeonLift(), 0);
        assertTrue(visibility.maskedSpans(new Rectangle(0, 0, 100, 100)).isEmpty());
        visibility.update(15, 15, 0);
        ceiling.currentChunk.objects.remove(ceiling);
        visibility.update(15, 15, 0);
        assertEquals(visibility.getDungeonLift(), 0, "Coverage must not survive geometry edits");
    }

    @Test
    public void mountainFacesAndOrdinaryRoofsDoNotCreateDungeonCoverage() {
        world.shape(195, true, false, 4, 4, 5);
        world.object(195, 16, 16, 0);
        world.shape(156, true, false, 4, 4, 1).tfa[1] = ShapeClass.BUILDING.id;
        world.object(156, 16, 16, 5);
        visibility.update(15, 15, 0);
        assertEquals(visibility.getDungeonLift(), 0);
        assertFalse(Shapes.isEditorMarker(195));
        assertFalse(Shapes.isEditorMarker(156));
    }

    @Test
    public void ceilingCoverageRespectsReflectedFramesAndRegionBoundaries() {
        cap(180, 1, 4);
        ObjectEntry ceiling = world.object(180, 256, 256, 5);
        ceiling.frameIndex = 32;
        world.chunk(255, 256);
        visibility.update(255, 256, 0);
        assertEquals(visibility.getDungeonLift(), 5);
        assertEquals(visibility.dungeonLiftAt(253, 256), 5);
        assertEquals(visibility.dungeonLiftAt(256, 255), 0);
    }

    @Test
    public void invalidTilesAndMaximumLiftDoNotFindAnOverheadLevel() {
        world.chunk(0, 0);
        assertEquals(world.collision.lowestBlockedLift(-1, 0, 0), -1);
        assertEquals(world.collision.lowestBlockedLift(3072, 0, 0), -1);
        assertEquals(world.collision.lowestBlockedLift(0, 0, 256), -1);
        visibility.update(0, 0, 255);
        assertEquals(visibility.getCutoffLift(), WorldVisibility.NO_CUTOFF);
        assertEquals(visibility.getDungeonLift(), 0);
    }

    private ShapeRecord cap(int id, int xsize, int ysize) {
        ShapeRecord record = world.shape(id, true, false, xsize, ysize, 1);
        record.tfa[1] = ShapeClass.BUILDING.id;
        return record;
    }
}
