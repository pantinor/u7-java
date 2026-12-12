package ultima7;

import com.badlogic.gdx.utils.GdxNativesLoader;
import org.testng.annotations.*;
import ultima7.Constants.Direction;
import ultima7.GameData.Frame;
import ultima7.GameData.ShapeRecord;
import ultima7.GameData.ObjectEntry;
import static org.testng.Assert.*;

public class PlayerMovementTest {
    private CollisionTestWorld world;
    private ShapeRecord shape;
    private ObjectEntry avatar;
    private PlayerMovement movement;

    @BeforeClass public void natives() { GdxNativesLoader.load(); }

    @BeforeMethod public void world() {
        world = new CollisionTestWorld();
        shape = world.shape(1, true, false, 1, 1, 4);
        shape.frames = new Frame[32];
        for (int i = 0; i < shape.frames.length; i++) shape.frames[i] = new Frame(i, 1, 1);
        for (int y = 14; y <= 16; y++) for (int x = 14; x <= 16; x++) world.chunk(x, y);
        avatar = world.object(1, 15, 15, 0);
        avatar.frameIndex = 32;
        avatar.npc = new NpcLoader.Npc(0, "Avatar", 15, 15, 0, 1, 32, true, false, 0, 0);
        movement = new PlayerMovement(world.collision, 4, avatar);
    }

    @AfterMethod public void dispose() {
        for (int index : new int[]{32, 33, 34, 48, 49, 50}) shape.frame(index).bi.dispose();
        for (Frame frame : shape.frames) frame.bi.dispose();
    }

    @DataProvider public Object[][] directions() {
        return new Object[][]{{Direction.NORTH, 0}, {Direction.NORTH_EAST, 0},
            {Direction.EAST, 48}, {Direction.SOUTH_EAST, 48}, {Direction.SOUTH, 16},
            {Direction.SOUTH_WEST, 16}, {Direction.WEST, 32}, {Direction.NORTH_WEST, 32}};
    }

    @Test(dataProvider = "directions")
    public void eightMovementDirectionsUseExultsFourFacingSets(Direction direction, int standing) {
        movement.press(direction);
        assertTrue(movement.step());
        assertEquals(avatar.frameIndex, standing + 1);
        assertSame(avatar.frame, shape.frame(standing + 1));
        movement.release(direction);
        assertEquals(avatar.frameIndex, standing);
        assertEquals(movement.getFrame(), standing);
    }

    @Test public void successfulStepsAlternateFeetAndReleaseStandsWithoutChangingFacing() {
        movement.press(Direction.EAST);
        for (int frame : new int[]{49, 50, 49, 50}) {
            assertTrue(movement.step());
            assertEquals(avatar.frameIndex, frame);
        }
        movement.release(Direction.EAST);
        assertEquals(avatar.frameIndex, 48);
        assertFalse(movement.step());
        assertEquals(avatar.frameIndex, 48);
    }

    @Test public void actorDoesNotCollideWithItsOwnOverlappingFootprint() {
        shape.dims = new int[]{2, 2, 4};
        assertEquals(world.collision.findWalkingLift(14, 15, 0, 4), -1, "Public world probes still see the Avatar");
        assertTrue(movement.tryMove(Direction.WEST), "The moving actor must ignore its own volume");
        assertEquals(movement.getX(), 14);
        assertEquals(avatar.tx, 14);
        assertEquals(avatar.frameIndex, 33);
    }

    @Test public void blockedStepsStopTheWalkCycleAndPreserveTheWorldPosition() {
        assertTrue(movement.tryMove(Direction.EAST));
        world.shape(2, true, false, 1, 1, 5);
        world.object(2, 17, 15, 0);
        assertFalse(movement.tryMove(Direction.EAST));
        assertEquals(movement.getX(), 16);
        assertEquals(avatar.tx, 0);
        assertEquals(avatar.currentChunk.cx, 1);
        assertEquals(avatar.frameIndex, 48);
    }

    @Test public void steppingOntoSupportUpdatesTheActorsLift() {
        world.shape(2, true, false, 1, 1, 1);
        world.object(2, 16, 15, 0);
        assertTrue(movement.tryMove(Direction.EAST));
        assertEquals(movement.getLift(), 1);
        assertEquals(avatar.tz, 1);
    }

    @Test public void walkingAndTeleportingTransferTheSameActorBetweenChunksAndRegions() {
        ObjectEntry other = world.object(1, 15, 15, 0);
        other.frameIndex = 32; // Deliberately equal by ObjectEntry.equals; removal must use identity.
        world.chunk(256, 256);
        movement.setPosition(256, 256, 6);
        assertTrue(world.chunk(15, 15).objects.stream().anyMatch(e -> e == other));
        assertFalse(world.chunk(15, 15).objects.stream().anyMatch(e -> e == avatar));
        assertEquals(world.chunk(256, 256).objects.stream().filter(e -> e == avatar).count(), 1L);
        assertSame(avatar.currentChunk, world.chunk(256, 256));
        assertEquals(avatar.tx, 0);
        assertEquals(avatar.ty, 0);
        assertEquals(avatar.tz, 6);
        assertEquals(avatar.frameIndex, 32);
        movement.setPosition(256, 256, 6);
        assertEquals(world.chunk(256, 256).objects.stream().filter(e -> e == avatar).count(), 1L);
    }

    @Test public void teleportsStopTheWalkPoseAndRetainFacing() {
        assertTrue(movement.tryMove(Direction.EAST));
        movement.setPosition(15, 15, 0);
        assertEquals(avatar.frameIndex, 48);
        movement.clearInput();
        assertFalse(movement.step());
    }

    @Test public void mouseReleaseDeadZoneAndClearingInputReturnToStanding() {
        movement.aim(30, 0);
        movement.setMouseWalking(true);
        assertTrue(movement.step());
        assertEquals(avatar.frameIndex, 49);
        movement.aim(0, 0);
        assertEquals(avatar.frameIndex, 48);
        movement.aim(30, 0);
        assertTrue(movement.step());
        movement.setMouseWalking(false);
        assertEquals(avatar.frameIndex, 48);
        movement.press(Direction.SOUTH);
        assertTrue(movement.step());
        movement.clearInput();
        assertEquals(avatar.frameIndex, 16);
        assertFalse(movement.step());
    }

    @Test public void invalidTeleportsCannotDetachOrMoveTheAvatar() {
        for (int x : new int[]{-1, 3072, 2048}) {
            try { movement.setPosition(x, 15, 0); fail("Invalid position"); }
            catch (IllegalArgumentException expected) { assertEquals(movement.getX(), 15); }
        }
        assertSame(avatar.currentChunk, world.chunk(15, 15));
        assertTrue(avatar.currentChunk.objects.stream().anyMatch(e -> e == avatar));
    }
}
