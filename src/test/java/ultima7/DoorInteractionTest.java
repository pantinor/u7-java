package ultima7;

import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import ultima7.GameData.Frame;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import static org.mockito.Mockito.mock;
import static org.testng.Assert.*;

public class DoorInteractionTest {
    private CollisionTestWorld world;
    private DoorInteraction doors;

    @BeforeMethod
    public void createWorld() {
        world = new CollisionTestWorld();
        doorShape(270, 4, 1);
        doorShape(376, 1, 4);
        doorShape(432, 4, 1);
        doorShape(433, 1, 4);
        doors = new DoorInteraction(world.collision, null);
    }

    @Test
    public void openingAndClosingSwapsThePanelAndClearsTheDoorway() {
        ObjectEntry door = world.object(270, 10, 10, 0);
        assertEquals(world.collision.findWalkingLift(8, 10, 0, 4), -1);
        assertEquals(doors.toggleNearest(8, 11, 0, 4), DoorInteraction.Result.OPENED);
        assertEquals(door.shapeIndex, 376);
        assertEquals(door.frameIndex, 1);
        assertSame(door.frame, world.records.get(376).frames[1]);
        assertEquals(world.collision.findWalkingLift(8, 10, 0, 4), 0);
        assertEquals(world.collision.findWalkingLift(10, 9, 0, 4), -1);
        assertEquals(doors.toggleNearest(8, 11, 0, 4), DoorInteraction.Result.CLOSED);
        assertEquals(door.shapeIndex, 270);
        assertEquals(door.frameIndex, 0);
        assertEquals(world.collision.findWalkingLift(8, 10, 0, 4), -1);
    }

    @Test
    public void verticalDoorsKeepTheirOriginalStyleAndHinge() {
        ObjectEntry door = world.object(376, 10, 10, 0);
        door.frameIndex = 8;
        assertEquals(doors.toggleNearest(11, 8, 0, 4), DoorInteraction.Result.OPENED);
        assertEquals(door.shapeIndex, 270);
        assertEquals(door.frameIndex, 9);
        assertEquals(door.tx, 10);
        assertEquals(door.ty, 10);
        assertEquals(world.collision.findWalkingLift(10, 8, 0, 4), 0);
        assertEquals(doors.toggleNearest(11, 8, 0, 4), DoorInteraction.Result.CLOSED);
        assertEquals(door.shapeIndex, 376);
        assertEquals(door.frameIndex, 8);
    }

    @Test
    public void ordinaryAndMagicLocksCannotBeBypassedByToggle() {
        ObjectEntry door = world.object(270, 10, 10, 0);
        for (int frame : new int[]{2, 6, 10, 14, 18}) {
            door.frameIndex = frame;
            assertEquals(doors.toggleNearest(8, 11, 0, 4), DoorInteraction.Result.LOCKED);
            assertEquals(door.frameIndex, frame);
        }
        for (int frame : new int[]{3, 7, 11, 15, 19}) {
            door.frameIndex = frame;
            assertEquals(doors.toggleNearest(8, 11, 0, 4), DoorInteraction.Result.MAGIC_LOCKED);
            assertEquals(door.frameIndex, frame);
        }
        assertEquals(door.shapeIndex, 270);
        assertEquals(world.collision.findWalkingLift(8, 10, 0, 4), -1);
    }

    @Test
    public void doorCannotCloseOnTheWalker() {
        ObjectEntry door = world.object(270, 10, 10, 0);
        assertEquals(doors.toggleNearest(8, 11, 0, 4), DoorInteraction.Result.OPENED);
        assertEquals(doors.toggleNearest(8, 10, 0, 4), DoorInteraction.Result.BLOCKED);
        assertEquals(door.shapeIndex, 376);
        assertEquals(door.frameIndex, 1);
    }

    @Test
    public void doorCannotCloseThroughFurniture() {
        ObjectEntry door = world.object(270, 10, 10, 0);
        assertEquals(doors.toggleNearest(8, 11, 0, 4), DoorInteraction.Result.OPENED);
        world.shape(1, true, false, 1, 1, 2);
        world.object(1, 8, 10, 0);
        assertEquals(doors.toggleNearest(8, 11, 0, 4), DoorInteraction.Result.BLOCKED);
        assertEquals(door.frameIndex, 1);
    }

    @Test
    public void doorCannotSwingIntoTheWalker() {
        ObjectEntry door = world.object(270, 10, 10, 0);
        assertEquals(doors.toggleNearest(10, 9, 0, 4), DoorInteraction.Result.BLOCKED);
        assertEquals(door.frameIndex, 0);
    }

    @Test
    public void doorsCanBeReachedAcrossRegionBoundaries() {
        ObjectEntry door = world.object(270, 256, 20, 0);
        assertEquals(doors.toggleNearest(254, 21, 0, 4), DoorInteraction.Result.OPENED);
        assertEquals(door.shapeIndex, 376);
    }

    @Test
    public void distantDoorsAndDoorsOnAnotherFloorAreNotToggled() {
        ObjectEntry door = world.object(270, 10, 10, 0);
        assertEquals(doors.toggleNearest(8, 15, 0, 4), DoorInteraction.Result.NO_DOOR);
        assertEquals(doors.toggleNearest(8, 11, 5, 4), DoorInteraction.Result.NO_DOOR);
        assertEquals(door.frameIndex, 0);
    }

    @Test
    public void secondDoorPairAlsoOpensAndCloses() {
        ObjectEntry door = world.object(432, 10, 10, 0);
        assertEquals(doors.toggleNearest(8, 11, 0, 4), DoorInteraction.Result.OPENED);
        assertEquals(door.shapeIndex, 433);
        assertEquals(doors.toggleNearest(8, 11, 0, 4), DoorInteraction.Result.CLOSED);
        assertEquals(door.shapeIndex, 432);
    }

    private void doorShape(int shape, int xs, int ys) {
        ShapeRecord record = world.shape(shape, true, false, xs, ys, 5);
        record.tfa[1] = 1 << 5;
        record.frames = new Frame[20];
        for (int i = 0; i < record.frames.length; i++) {
            record.frames[i] = mock(Frame.class);
        }
    }
}
