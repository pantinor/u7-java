package ultima7;

import com.badlogic.gdx.math.Vector3;
import org.testng.annotations.BeforeMethod;
import org.testng.annotations.Test;
import ultima7.GameData.ObjectEntry;
import static org.testng.Assert.*;

public class WorldCollisionTest {
    private CollisionTestWorld world;

    @BeforeMethod
    public void createWorld() {
        world = new CollisionTestWorld();
    }

    @Test
    public void grabRequiresReachBeforeDraggingAndAgainAtPickup() {
        world.shape(1, true, false, 1, 1, 4);
        world.shape(2, false, false, 1, 1, 1).weight = 1;
        ObjectEntry avatar = world.object(1, 13, 8, 0);
        Inventory inventory = new Inventory(world.records, avatar);
        ObjectEntry far = world.object(2, 19, 8, 0);
        assertFalse(inventory.canGrab(far, world.collision));
        assertNull(far.owner);
        assertTrue(far.currentChunk.objects.contains(far));

        ObjectEntry nearby = world.object(2, 18, 8, 0);
        assertTrue(inventory.canGrab(nearby, world.collision));
        nearby.tz = 6;
        assertFalse(inventory.canGrab(nearby, world.collision));
        nearby.tz = 0;
        nearby.fixed = true;
        assertFalse(inventory.canGrab(nearby, world.collision));
        nearby.fixed = false;
        world.shape(3, true, false, 1, 1, 5);
        ObjectEntry wall = world.object(3, 16, 8, 0);
        assertFalse(inventory.canGrab(nearby, world.collision));
        Inventory.detach(wall);
        assertTrue(inventory.canGrab(nearby, world.collision));
        assertNull(inventory.pickup(nearby));
        assertSame(nearby.owner, avatar);
        assertFalse(inventory.canGrab(nearby, world.collision));
    }

    @Test
    public void moveAcrossChunksAndOntoSurfacePreservesObjectAndContents() {
        world.shape(1, true, false, 1, 1, 4);
        world.shape(2, false, false, 1, 1, 1).weight = 1;
        world.shape(3, true, false, 1, 1, 3);
        ObjectEntry avatar = world.object(1, 14, 8, 0);
        Inventory inventory = new Inventory(world.records, avatar);
        ObjectEntry bag = world.object(2, 15, 8, 0);
        ObjectEntry child = inventory.create(2, 0, 0);
        assertTrue(inventory.transfer(child, bag));
        var original = bag.currentChunk;
        world.object(3, 17, 8, 0);
        assertNull(inventory.moveOnMap(bag, world.collision, 16, 8, 0));
        assertFalse(original.objects.contains(bag));
        assertSame(bag.currentChunk, world.chunk(16, 8));
        assertEquals(ActorMotion.x(bag), 16);
        assertEquals(bag.tz, 0);
        assertNull(inventory.moveOnMap(bag, world.collision, 17, 8, 0));
        assertEquals(bag.tz, 3);
        assertSame(child.owner, bag);
        assertEquals(bag.currentChunk.objects.stream().filter(o -> o == bag).count(), 1L);
    }

    @Test
    public void cratesSnapToTheSelectedTopAndRequireClearanceAcrossBothTiles() {
        world.shape(1, true, false, 1, 1, 4);
        world.shape(Shapes.CRATE, true, false, 2, 1, 1).weight = 1;
        world.shape(3, true, false, 1, 1, 1);
        Inventory inventory = new Inventory(world.records, world.object(1, 13, 8, 0));
        ObjectEntry base = world.object(Shapes.CRATE, 16, 8, 0);
        ObjectEntry upper = world.object(Shapes.CRATE, 13, 10, 0);
        ObjectEntry cargo = inventory.create(3, 0, 0);
        assertTrue(inventory.transfer(cargo, upper));
        ObjectEntry obstruction = world.object(3, 15, 8, 1);
        assertNotNull(inventory.stackCrate(upper, base, world.collision));
        assertEquals(ActorMotion.y(upper), 10);
        Inventory.detach(obstruction);
        assertNull(inventory.stackCrate(upper, base, world.collision));
        assertNull(upper.owner);
        assertEquals(ActorMotion.x(upper), 16);
        assertEquals(ActorMotion.y(upper), 8);
        assertEquals(upper.tz, 1);
        assertSame(cargo.owner, upper);
        ObjectEntry carried = inventory.create(Shapes.CRATE, 0, 0);
        assertTrue(inventory.transfer(carried, inventory.holder));
        assertNotNull(inventory.stackCrate(carried, base, world.collision));
        assertSame(carried.owner, inventory.holder);
        assertNull(inventory.stackCrate(carried, upper, world.collision));
        assertEquals(carried.tz, 2);
    }

    @Test
    public void invalidMapReleasesLeaveTheItemInPlace() {
        world.shape(1, true, false, 1, 1, 4);
        world.shape(2, false, false, 1, 1, 1).weight = 11;
        world.shape(3, true, false, 1, 1, 6);
        ObjectEntry avatar = world.object(1, 13, 8, 0);
        avatar.npc = new NpcLoader.Npc(0, "Avatar", 13, 8, 0, 1, 0, true, false, 0, 0);
        avatar.npc.properties[0] = 1;
        Inventory inventory = new Inventory(world.records, avatar);
        ObjectEntry item = world.object(2, 14, 8, 0);
        var original = item.currentChunk;
        world.object(3, 16, 8, 0);
        assertNotNull(inventory.moveOnMap(item, world.collision, 16, 8, 0));
        assertNotNull(inventory.moveOnMap(item, world.collision, 17, 8, 0));
        assertNotNull(inventory.moveOnMap(item, world.collision, 7, 8, 0));
        assertTrue(inventory.transfer(inventory.create(2, 0, 0), item));
        assertFalse(inventory.canGrab(item, world.collision));
        assertNotNull(inventory.moveOnMap(item, world.collision, 15, 8, 0));
        assertSame(item.currentChunk, original);
        assertTrue(original.objects.contains(item));
        assertEquals(ActorMotion.x(item), 14);
        assertEquals(ActorMotion.y(item), 8);
        assertEquals(item.tz, 0);
    }

    @Test
    public void reachUsesNearestEdgeAndIgnoresLooseObjects() {
        world.shape(1, true, false, 1, 1, 4);
        world.shape(2, true, false, 3, 1, 2).weight = 1;
        world.shape(3, true, false, 1, 1, 4).weight = 1;
        ObjectEntry avatar = world.object(1, 4, 5, 0);
        ObjectEntry table = world.object(2, 11, 5, 0);
        ObjectEntry obstacle = world.object(3, 6, 5, 0);
        assertTrue(world.collision.canReach(avatar, table));
        obstacle.fixed = true;
        assertFalse(world.collision.canReach(avatar, table));
        table.frameIndex = 32;
        Inventory.detach(obstacle);
        assertFalse(world.collision.canReach(avatar, table));
    }

    @Test
    public void grassIsWalkableButWaterAndSolidTerrainAreNot() {
        world.chunk(5, 5);
        assertEquals(world.collision.findWalkingLift(5, 5, 0, 4), 0);
        world.shape(1, true, true, 1, 1, 0);
        world.terrain(5, 5, 1);
        assertEquals(world.collision.findWalkingLift(5, 5, 0, 4), -1);
        world.shape(2, true, false, 1, 1, 0);
        world.terrain(5, 5, 2);
        assertEquals(world.collision.findWalkingLift(5, 5, 0, 4), -1);
    }

    @Test
    public void treeBlocksItsTrunkInsteadOfItsCanopy() {
        world.shape(1, true, false, 1, 1, 7);
        world.object(1, 8, 8, 0);
        assertEquals(world.collision.findWalkingLift(8, 8, 0, 4), -1);
        assertEquals(world.collision.findWalkingLift(7, 8, 0, 4), 0);
    }

    @Test
    public void sceneryWithoutSolidVolumeDoesNotBlock() {
        world.shape(1, false, false, 3, 3, 7);
        world.object(1, 8, 8, 0);
        world.shape(2, true, false, 1, 1, 0);
        world.object(2, 8, 8, 0);
        assertEquals(world.collision.findWalkingLift(8, 8, 0, 4), 0);
    }

    @Test
    public void walkerCanStepOntoAOneLiftObjectAndBackDown() {
        world.shape(1, true, false, 2, 2, 1);
        world.object(1, 8, 8, 0);
        assertEquals(world.collision.findWalkingLift(7, 7, 0, 4), 1);
        assertEquals(world.collision.findWalkingLift(6, 7, 1, 4), 0);
    }

    @Test
    public void twoLiftRiseAndLongDropsAreBlocked() {
        world.shape(1, true, false, 1, 1, 2);
        world.object(1, 8, 8, 0);
        assertEquals(world.collision.findWalkingLift(8, 8, 0, 4), -1);
        assertEquals(world.collision.findWalkingLift(7, 8, 2, 4), -1);
    }

    @Test
    public void headroomAllowsWalkingUnderHighRoofsButNotLowOnes() {
        world.shape(1, true, false, 1, 1, 2);
        ObjectEntry ceiling = world.object(1, 8, 8, 4);
        assertEquals(world.collision.findWalkingLift(8, 8, 0, 4), 0);
        ceiling.tz = 3;
        assertEquals(world.collision.findWalkingLift(8, 8, 0, 4), -1);
    }

    @Test
    public void waterCanBeCrossedOnASolidBridge() {
        world.shape(1, true, true, 1, 1, 0);
        world.terrain(8, 8, 1);
        world.shape(2, true, false, 1, 1, 1);
        world.object(2, 8, 8, 0);
        assertEquals(world.collision.findWalkingLift(8, 8, 0, 4), 1);
    }

    @Test
    public void existingRaisedSupportKeepsTheWalkerAtItsLift() {
        world.shape(1, true, false, 1, 1, 3);
        world.object(1, 8, 8, 0);
        assertEquals(world.collision.findWalkingLift(8, 8, 3, 4), 3);
    }

    @Test
    public void solidFootprintsExtendAcrossChunkAndRegionBoundaries() {
        world.shape(1, true, false, 2, 2, 5);
        world.object(1, 256, 256, 0);
        assertEquals(world.collision.findWalkingLift(255, 255, 0, 4), -1);
        assertEquals(world.collision.findWalkingLift(256, 255, 0, 4), -1);
        assertEquals(world.collision.findWalkingLift(255, 256, 0, 4), -1);
        world.chunk(254, 255);
        assertEquals(world.collision.findWalkingLift(254, 255, 0, 4), 0);
    }

    @Test
    public void reflectionAndObjectChangesAreObservedWithoutAStaleCache() {
        world.shape(1, true, false, 1, 4, 5);
        ObjectEntry object = world.object(1, 20, 20, 0);
        assertEquals(world.collision.findWalkingLift(20, 18, 0, 4), -1);
        object.frameIndex = 32;
        assertEquals(world.collision.findWalkingLift(20, 18, 0, 4), 0);
        world.chunk(18, 20);
        assertEquals(world.collision.findWalkingLift(18, 20, 0, 4), -1);
        object.currentChunk.objects.remove(object);
        assertEquals(world.collision.findWalkingLift(18, 20, 0, 4), 0);
    }

    @Test
    public void worldEdgesAndUnloadedTilesAreBlocked() {
        world.chunk(0, 0);
        assertEquals(world.collision.findWalkingLift(-1, 0, 0, 4), -1);
        assertEquals(world.collision.findWalkingLift(0, -1, 0, 4), -1);
        assertEquals(world.collision.findWalkingLift(3072, 0, 0, 4), -1);
        assertEquals(world.collision.findWalkingLift(0, 3072, 0, 4), -1);
        assertEquals(world.collision.findWalkingLift(256, 256, 0, 4), -1);
    }

    @Test
    public void blockedStepsDoNotChangePositionOrLift() {
        world.shape(1, true, false, 1, 1, 7);
        world.object(1, 6, 5, 0);
        PlayerMovement walker = world.walker(5, 5, 0);
        assertFalse(walker.tryMove(Direction.EAST));
        assertEquals(walker.getX(), 5);
        assertEquals(walker.getY(), 5);
        assertEquals(walker.getLift(), 0);
        assertTrue(walker.tryMove(Direction.WEST));
        assertEquals(walker.getX(), 4);
    }

    @Test
    public void newestArrowWinsAndReleasingItResumesTheHeldArrow() {
        PlayerMovement walker = world.walker(8, 8, 0);
        walker.press(Direction.NORTH);
        walker.press(Direction.EAST);
        walker.press(Direction.NORTH); // Repeated key-down does not steal priority.
        assertTrue(walker.step());
        assertEquals(walker.getX(), 9);
        assertEquals(walker.getY(), 8);
        walker.release(Direction.SOUTH); // An unrelated release must not stop walking.
        walker.release(Direction.EAST);
        assertTrue(walker.step());
        assertEquals(walker.getY(), 7);
        walker.clearInput();
        assertFalse(walker.step());
    }

    @Test
    public void mouseHoverDoesNotMoveUntilRightButtonIsHeld() {
        PlayerMovement walker = world.walker(8, 8, 0);
        walker.aim(30, 30);
        assertEquals(walker.getPointerDirection(), Direction.NORTH_EAST);
        assertFalse(walker.step());
        walker.setMouseWalking(true);
        assertTrue(walker.step());
        assertEquals(walker.getX(), 9);
        assertEquals(walker.getY(), 7);
        walker.setMouseWalking(false);
        assertFalse(walker.step());
    }

    @Test
    public void pointerDirectionsMatchTheEightOriginalArrowFrames() {
        int[][] deltas = {{0, 30}, {30, 30}, {30, 0}, {30, -30}, {0, -30}, {-30, -30}, {-30, 0}, {-30, 30}};
        for (int i = 0; i < deltas.length; i++) {
            assertEquals(PlayerMovement.directionTo(deltas[i][0], deltas[i][1]).compassIndex, i);
        }
        assertNull(PlayerMovement.directionTo(0, 0));
        assertNull(PlayerMovement.directionTo(2, 2));
    }

    @Test
    public void diagonalWalkingCannotCutThroughWallsAtCorners() {
        world.shape(1, true, false, 1, 1, 5);
        ObjectEntry wall = world.object(1, 9, 8, 0);
        PlayerMovement walker = world.walker(8, 8, 0);
        assertFalse(walker.tryMove(Direction.NORTH_EAST));
        wall.currentChunk.objects.remove(wall);
        assertTrue(walker.tryMove(Direction.NORTH_EAST));
    }

    @Test
    public void mouseDeadZoneAndClearingInputStopMovement() {
        PlayerMovement walker = world.walker(8, 8, 0);
        walker.setMouseWalking(true);
        walker.aim(1, 1);
        assertFalse(walker.step());
        walker.aim(30, 0);
        assertTrue(walker.step());
        walker.clearInput();
        assertFalse(walker.isMouseWalking());
        assertFalse(walker.step());
    }

    @Test
    public void tileProjectionKeepsTheMarkerOnTheWalkingTileIncludingLift() {
        Vector3 pixel = new Vector3();
        GameScreen.tileToWorld(pixel, 1069, 2195, 0, 2);
        assertEquals(pixel, new Vector3(17104, 14016, 0));
        GameScreen.tileToWorld(pixel, 1069, 2195, 1, 2);
        assertEquals(pixel, new Vector3(17096, 14024, 1));
    }
}
