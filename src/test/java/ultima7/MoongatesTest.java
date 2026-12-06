package ultima7;

import org.testng.annotations.Test;
import ultima7.Constants.EggData;
import ultima7.Constants.ObjectEntry;
import static org.testng.Assert.*;

public class MoongatesTest {
    private CollisionTestWorld world() {
        CollisionTestWorld world = new CollisionTestWorld();
        world.shape(777, false, false, 4, 1, 5);
        world.shape(776, false, false, 1, 4, 5);
        return world;
    }

    private ObjectEntry gate(CollisionTestWorld world, int shape, int x, int y, int lift, int quality, int function) {
        ObjectEntry gate = world.object(shape, x, y, lift);
        gate.egg = new EggData(0x8045, 100, quality, function);
        return gate;
    }

    @Test public void onlyTravelEggsAreGates() {
        CollisionTestWorld world = world();
        ObjectEntry blue = gate(world, 777, 12, 12, 0, 1, 0x6db);
        ObjectEntry fire = gate(world, 777, 20, 12, 0, 20, 0x6f9);
        gate(world, 777, 30, 12, 0, 3, 0x6f9); // Puzzle gate: different usecode branch.
        gate(world, 776, 30, 30, 0, 21, 0x6cf);
        ObjectEntry teleport = gate(world, 776, 40, 40, 0, 13, 0);
        teleport.egg = new EggData(0x8047, 100, 13, 0);
        world.object(777, 50, 50, 0); // Same picture without a trigger is not a gate.
        gate(world, 777, 60, 60, 0, 9, 0x6db); // Unsupported destination.
        Moongates gates = new Moongates(world.regions, world.collision, new byte[0]);
        assertEquals(gates.getGates().size(), 2);
        assertSame(gates.getGates().get(0), blue);
        assertTrue(gates.getGates().contains(fire));
    }

    @Test public void destinationsUseOriginalQualityAndSpiritualityFlag() {
        CollisionTestWorld world = world();
        ObjectEntry blue = gate(world, 777, 12, 12, 0, 7, 0x6db);
        Moongates gates = new Moongates(world.regions, world.collision, new byte[0]);
        assertEquals(gates.destinationFor(blue).name, "Moonglow");
        byte[] flags = new byte[1024];
        flags[Moongates.SPIRITUALITY_ACTIVE] = 1;
        gates = new Moongates(world.regions, world.collision, flags);
        Moongates.Destination destination = gates.destinationFor(blue);
        assertEquals(destination.name, "Spirituality");
        assertEquals(destination.x, 2919);
        assertEquals(destination.y, 2402);
        assertEquals(destination.lift, 2);
        blue.egg = new EggData(0x8045, 100, 8, 0x6db);
        assertEquals(gates.destinationFor(blue).name, "Moonglow");
    }

    @Test public void onlyEnteringThePhysicalFootprintAtTheRightLiftTeleports() {
        CollisionTestWorld world = world();
        ObjectEntry gate = gate(world, 777, 16, 16, 1, 1, 0x6db);
        Moongates gates = new Moongates(world.regions, world.collision, new byte[0]);
        assertTrue(gates.contains(gate, 13, 16, 1)); // Footprint crosses a chunk boundary.
        assertTrue(gates.contains(gate, 16, 16, 1));
        assertFalse(gates.contains(gate, 12, 16, 1));
        assertFalse(gates.contains(gate, 17, 16, 1));
        assertFalse(gates.contains(gate, 14, 15, 1));
        assertFalse(gates.contains(gate, 14, 16, 0));
        assertFalse(gates.contains(gate, 14, 16, 6));
        ObjectEntry sideways = gate(world, 776, 32, 32, 0, 1, 0x6db);
        assertTrue(gates.contains(sideways, 32, 29, 0));
        assertFalse(gates.contains(sideways, 31, 29, 0));
    }

    @Test public void travelStopsWalkingAndDoesNotChainOnArrival() {
        CollisionTestWorld world = world();
        gate(world, 777, 12, 12, 0, 1, 0x6db);
        gate(world, 777, 261, 2826, 0, 2, 0x6db); // Put a trigger over the arrival tile.
        world.chunk(519, 491);
        Moongates gates = new Moongates(world.regions, world.collision, new byte[0]);
        PlayerMovement walker = world.walker(10, 11, 0);
        walker.press(Constants.Direction.SOUTH);
        assertTrue(walker.step());
        assertEquals(gates.step(walker).name, "Jhelom");
        assertEquals(walker.getX(), 261);
        assertEquals(walker.getY(), 2826);
        assertFalse(walker.step(), "Travel must clear held input");
        assertNull(gates.step(walker), "Landing inside another gate must not chain travel");
        walker.setPosition(261, 2827, 0);
        assertNull(gates.step(walker));
        walker.setPosition(261, 2826, 0);
        assertEquals(gates.step(walker).name, "Yew");
    }

    @Test public void blockedArrivalsUseANearbyWalkableTileAndNeverTeleportIntoSolidObjects() {
        CollisionTestWorld world = world();
        gate(world, 777, 12, 12, 0, 1, 0x6db);
        world.shape(1, true, false, 1, 1, 7);
        world.object(1, 261, 2826, 0);
        Moongates gates = new Moongates(world.regions, world.collision, new byte[0]);
        PlayerMovement walker = world.walker(10, 12, 0);
        assertNotNull(gates.step(walker));
        assertTrue(walker.getX() != 261 || walker.getY() != 2826);
        assertEquals(world.collision.findWalkingLift(walker.getX(), walker.getY(), walker.getLift(), 4), walker.getLift());
    }

    @Test public void unavailableArrivalKeepsTheWalkerAtTheSource() {
        CollisionTestWorld world = world();
        ObjectEntry gate = gate(world, 777, 12, 12, 0, 1, 0x6db);
        Moongates gates = new Moongates(world.regions, world.collision, new byte[0]);
        PlayerMovement walker = world.walker(10, 12, 0);
        assertNull(gates.step(walker)); // No loaded destination terrain.
        assertEquals(walker.getX(), 10);
        gate.egg = new EggData(0x8045, 0, 1, 0x6db);
        world.chunk(261, 2826);
        assertNull(gates.step(walker), "Disabled eggs must remain inactive");
    }

    @Test public void goToBesideAGateAllowsTheNextWalkingStepToEnterIt() {
        CollisionTestWorld world = world();
        gate(world, 777, 12, 12, 0, 1, 0x6db);
        world.chunk(261, 2826);
        Moongates gates = new Moongates(world.regions, world.collision, new byte[0]);
        PlayerMovement walker = world.walker(10, 11, 0);
        gates.arrived(10, 11, 0);
        assertTrue(walker.tryMove(Constants.Direction.SOUTH));
        assertNotNull(gates.step(walker));
        walker.setPosition(10, 12, 0);
        gates.arrived(10, 12, 0);
        assertNull(gates.step(walker), "Go to directly onto a gate must wait until the walker leaves");
    }
}
