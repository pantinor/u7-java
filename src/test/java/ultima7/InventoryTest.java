package ultima7;

import java.util.Arrays;
import java.util.Collections;
import org.testng.annotations.Test;
import ultima7.Constants.ObjectEntry;
import ultima7.Constants.Record;
import static org.testng.Assert.*;

public class InventoryTest {
    private static final class Fixture {
        final CollisionTestWorld world = new CollisionTestWorld();
        final ObjectEntry avatar;
        final Inventory inventory;
        Fixture() {
            world.shape(1, true, false, 1, 1, 4);
            world.shape(2, false, false, 1, 1, 1).weight = 10;
            Record coins = world.shape(3, false, false, 1, 1, 1); coins.tfa[1] = Shapes.quantity; coins.weight = 1;
            avatar = world.object(1, 10, 10, 0);
            avatar.npc = new NpcLoader.Npc(0,"Avatar",10,10,0,1,0,true,false,0,0);
            avatar.npc.properties[0] = 18;
            inventory = new Inventory(world.records, avatar);
        }
    }

    @Test public void pickupMovesTheSameObjectAndItsContentsExactlyOnce() {
        Fixture f = new Fixture(); ObjectEntry bag = f.world.object(2,11,10,0);
        ObjectEntry coins = f.inventory.create(3,17,0); coins.owner = bag; bag.contents.add(coins);
        assertNull(f.inventory.pickup(bag));
        assertSame(bag.owner, f.avatar); assertNull(bag.currentChunk);
        assertFalse(f.world.chunk(11,10).objects.stream().anyMatch(o -> o == bag));
        assertSame(bag.contents.get(0),coins); assertSame(coins.owner,bag);
        assertEquals(f.inventory.count(Collections.singletonList(f.avatar),3,-359,-359),17);
        assertNotNull(f.inventory.pickup(bag)); assertEquals(f.avatar.contents.size(),1);
    }

    @Test public void fixedWeightlessAndNpcObjectsCannotBePickedUp() {
        Fixture f = new Fixture(); ObjectEntry item = f.world.object(2,11,10,0);
        item.fixed = true; assertNotNull(f.inventory.pickup(item));
        item.fixed = false; f.world.records.get(2).weight = 0; assertNotNull(f.inventory.pickup(item));
        f.world.records.get(2).weight = 10;
        assertFalse(f.inventory.movable(f.avatar));
        assertSame(item.currentChunk,f.world.chunk(11,10)); assertTrue(f.avatar.contents.isEmpty());
    }

    @Test public void failedPickupAndFailedPurchaseLeaveBothSidesUnchanged() {
        Fixture f = new Fixture(); ObjectEntry item = f.world.object(2,11,10,0);
        f.world.records.get(2).weight = 361;
        assertEquals(f.inventory.pickup(item),"Too heavy to carry.");
        assertSame(item.currentChunk,f.world.chunk(11,10)); assertNull(item.owner);
        assertFalse(f.inventory.add(f.avatar,1,2,0,0)); assertTrue(f.avatar.contents.isEmpty());
    }

    @Test public void coincidentObjectsAreRemovedByIdentity() {
        Fixture f = new Fixture(); ObjectEntry first = f.world.object(2,11,10,0), second = f.world.object(2,11,10,0);
        assertEquals(first,second); assertNull(f.inventory.pickup(first));
        assertTrue(f.world.chunk(11,10).objects.stream().anyMatch(o -> o == second));
        assertNull(second.owner); assertEquals(f.avatar.contents.size(),1);
    }

    @Test public void quantitiesCanSpanStacksAndInsufficientRemovalIsAtomic() {
        Fixture f = new Fixture(); assertTrue(f.inventory.add(f.avatar,200,3,-359,0));
        assertEquals(f.avatar.contents.size(),2);
        assertFalse(f.inventory.remove(Collections.singletonList(f.avatar),201,3,-359,-359));
        assertEquals(f.inventory.count(Collections.singletonList(f.avatar),3,-359,-359),200);
        assertTrue(f.inventory.remove(Collections.singletonList(f.avatar),130,3,-359,-359));
        assertEquals(f.inventory.count(Collections.singletonList(f.avatar),3,-359,-359),70);
        assertEquals(f.avatar.contents.size(),1);
    }

    @Test public void containersCannotBecomeTheirOwnDescendantsAndMovesDoNotDoubleCountWeight() {
        Fixture f = new Fixture(); ObjectEntry outer = f.inventory.create(2,0,0), inner = f.inventory.create(2,0,0);
        assertTrue(f.inventory.transfer(outer,f.avatar)); assertTrue(f.inventory.transfer(inner,outer));
        assertFalse(f.inventory.transfer(outer,inner));
        f.avatar.npc.properties[0] = 1; // Exactly 2 stones / 20 weight units.
        assertTrue(f.inventory.transfer(inner,f.avatar)); assertEquals(f.inventory.weight(f.avatar),20);
    }

    @Test public void overlappingQueryRootsAreNotCountedTwice() {
        Fixture f = new Fixture(); ObjectEntry bag = f.inventory.create(2,0,0);
        assertTrue(f.inventory.transfer(bag,f.avatar)); assertTrue(f.inventory.add(bag,9,3,0,0));
        assertEquals(f.inventory.count(Arrays.asList(f.avatar,bag),3,-359,-359),9);
    }
}
