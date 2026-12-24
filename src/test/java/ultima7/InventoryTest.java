package ultima7;

import java.util.Arrays;
import java.util.Collections;
import org.testng.annotations.Test;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import ultima7.Shapes.ShapeClass;
import static org.testng.Assert.*;

public class InventoryTest {
    private static final class Fixture {
        final CollisionTestWorld world = new CollisionTestWorld();
        final ObjectEntry avatar;
        final Inventory inventory;
        Fixture() {
            world.shape(1, true, false, 1, 1, 4);
            world.shape(2, false, false, 1, 1, 1).weight = 10;
            ShapeRecord coins = world.shape(3, false, false, 1, 1, 1); coins.tfa[1] = ShapeClass.QUANTITY.id; coins.weight = 1;
            avatar = world.object(1, 10, 10, 0);
            avatar.npc = new NpcLoader.Npc(0,"Avatar",10,10,0,1,0,true,false,0,0);
            avatar.npc.properties[0] = 18;
            inventory = new Inventory(world.records, avatar);
        }
    }

    @Test public void browsingDoesNotUnpackBagsOrRevealLockedItems() {
        Fixture f = new Fixture();
        f.world.shape(522, false, false, 1, 1, 1).weight = 1;
        Inventory inv = f.inventory;
        ObjectEntry bag = inv.create(2, 0, 0), chest = inv.create(522, 0, 0);
        ObjectEntry visible = inv.create(3, 20, 0), hidden = inv.create(3, 30, 0);
        assertTrue(inv.transfer(bag, f.avatar));
        assertTrue(inv.transfer(chest, bag));
        assertTrue(inv.transfer(visible, bag));
        assertTrue(inv.transfer(hidden, chest));
        assertEquals(inv.visible(f.avatar).size(), 3);
        assertTrue(inv.visible(f.avatar).stream().noneMatch(o -> o == hidden));
        assertSame(visible.owner, bag);
        assertSame(hidden.owner, chest);
        assertTrue(inv.visible(chest).isEmpty());
    }

    @Test public void distributeRespectsCapacityAndLeavesImmovableLoot() {
        Fixture f = new Fixture();
        Inventory inv = f.inventory;
        ObjectEntry other = f.world.object(1, 11, 10, 0);
        other.npc = new NpcLoader.Npc(1,"Iolo",11,10,0,1,0,true,false,0,0);
        f.avatar.npc.properties[0] = other.npc.properties[0] = 1;
        var party = Arrays.asList(f.avatar, other);
        assertTrue(inv.addParty(party, 5, 2, 0, 0).isEmpty());
        assertEquals(inv.count(party, 2, -1, -1), 0, "An incomplete order leaves no items behind");
        assertEquals(inv.addParty(party, 3, 2, 0, 0), party);
        assertEquals(inv.weight(f.avatar), 20);
        assertEquals(inv.weight(other), 10);
        assertTrue(inv.remove(party, 3, 2, -1, -1));
        ObjectEntry chest = f.world.object(2, 11, 11, 0);
        for (int i = 0; i < 6; i++) assertTrue(inv.transfer(inv.create(2, 0, 0), chest));
        ObjectEntry fixed = chest.contents.get(0);
        fixed.fixed = true;
        assertEquals(inv.takeAll(chest, Arrays.asList(f.avatar, other)), 4);
        assertEquals(inv.weight(f.avatar), 20);
        assertEquals(inv.weight(other), 20);
        assertEquals(chest.contents.size(), 2);
        assertSame(fixed.owner, chest);
    }

    @Test public void takeMergesOnlyCompatibleStacksAndKeepsOverflow() {
        Fixture f = new Fixture();
        Inventory inv = f.inventory;
        ShapeRecord info = f.world.shape(842, false, false, 1, 1, 1);
        info.tfa[1] = ShapeClass.QUANTITY.id;
        info.weight = 1;
        ObjectEntry chest = f.world.object(2, 11, 11, 0);
        ObjectEntry existing = inv.create(842, 125, 0), other = inv.create(842, 2, 1);
        ObjectEntry incoming = inv.create(842, 10, 0);
        assertTrue(inv.transfer(existing, f.avatar));
        assertTrue(inv.transfer(other, f.avatar));
        assertTrue(inv.transfer(incoming, chest));
        assertEquals(inv.takeAll(chest, Collections.singletonList(f.avatar)), 1);
        assertEquals(inv.quantity(existing), 127);
        assertEquals(inv.quantity(other), 2);
        assertEquals(inv.quantity(incoming), 8);
        assertSame(incoming.owner, f.avatar);
        assertTrue(chest.contents.isEmpty());
    }

    @Test public void nestedStacksCombineByShapeAndFlattenWithoutLosingBags() {
        Fixture f = new Fixture();
        Inventory items = f.inventory;
        ObjectEntry bag = items.create(2, 0, 0);
        ObjectEntry pouch = items.create(2, 0, 0);
        assertTrue(items.transfer(bag, f.avatar));
        assertTrue(items.transfer(pouch, bag));
        assertTrue(items.add(pouch, 5, 3, 0, 1));
        f.world.shape(4, false, false, 1, 1, 1).tfa[1] = ShapeClass.QUANTITY.id;
        assertTrue(items.add(pouch, 7, 4, 0, 2));
        assertTrue(items.add(f.avatar, 9, 3, 0, 1));
        f.world.shape(644, false, false, 1, 1, 1).tfa[1] = ShapeClass.QUANTITY.id;
        ObjectEntry otherMember = items.create(2, 0, 0);
        assertTrue(items.add(otherMember, 6, 3, 0, 1));
        assertTrue(items.add(f.avatar, 2, 644, 0, 0));
        assertTrue(items.add(f.avatar, 3, 644, 0, 0));
        ObjectEntry firstGold = f.avatar.contents.get(2);
        ObjectEntry secondGold = f.avatar.contents.get(3);
        assertNull(items.combineItems());
        assertEquals(items.quantity(firstGold), 2);
        assertEquals(items.quantity(secondGold), 3);
        assertSame(firstGold.owner, f.avatar);
        assertSame(secondGold.owner, f.avatar);
        assertEquals(items.quantity(otherMember.contents.get(0)), 6);
        assertEquals(items.quantity(f.avatar.contents.get(3)), 14);
        assertEquals(pouch.contents.size(), 1);
        ObjectEntry other = pouch.contents.get(0);
        assertEquals(other.frameIndex, 2);
        items.emptyContainers();
        assertSame(other.owner, f.avatar);
        assertSame(pouch.owner, f.avatar);
        assertTrue(bag.contents.isEmpty());
        assertTrue(pouch.contents.isEmpty());
        assertEquals(f.avatar.contents.size(), 6);
    }

    @Test public void lockpicksCombineAcrossFramesAndRespectStackLimit() {
        Fixture f = new Fixture();
        ShapeRecord picks = f.world.shape(627, false, false, 1, 1, 1);
        picks.tfa[1] = ShapeClass.QUANTITY.id;
        picks.weight = 1;
        picks.frames = new GameData.Frame[8];
        Inventory items = f.inventory;
        assertTrue(items.add(f.avatar, 1, 627, 0, 0));
        assertTrue(items.add(f.avatar, 3, 627, 0, 2));
        assertNull(items.combineItems());
        assertEquals(f.avatar.contents.size(), 1);
        assertEquals(items.quantity(f.avatar.contents.get(0)), 4);
        assertEquals(f.avatar.contents.get(0).frameIndex, 3);
        assertTrue(items.add(f.avatar, 126, 627, 0, 7));
        assertNull(items.combineItems());
        assertEquals(f.avatar.contents.size(), 2);
        assertEquals(items.quantity(f.avatar.contents.get(0)), 127);
        assertEquals(items.quantity(f.avatar.contents.get(1)), 3);
    }

    @Test public void coinArtworkTracksQuantityEvenWithAStaleFrame() {
        Fixture f = new Fixture();
        ShapeRecord gold = f.world.shape(644, false, false, 1, 1, 1);
        gold.tfa[1] = ShapeClass.QUANTITY.id;
        gold.frames = new GameData.Frame[8];
        ObjectEntry coins = f.inventory.create(644, 21, 0);
        assertEquals(f.inventory.iconFrame(coins), 7);
        assertTrue(f.inventory.setQuantity(coins, 2));
        assertEquals(coins.frameIndex, 1);
        assertTrue(f.inventory.setQuantity(coins, 1));
        assertEquals(coins.frameIndex, 0);
    }

    @Test public void matchingKeySkipsInaccessibleAndWrongKeys() {
        Fixture f = new Fixture();
        f.world.shape(641, false, false, 1, 1, 1);
        f.world.shape(522, false, false, 1, 1, 1);
        ObjectEntry locked = f.inventory.create(522, 17, 0);
        ObjectEntry key = f.inventory.create(641, 17, 3);
        assertTrue(f.inventory.transfer(locked, f.avatar));
        assertTrue(f.inventory.transfer(key, locked));
        assertNull(f.inventory.matchingKey(Collections.singletonList(f.avatar), 17));
        ObjectEntry other = f.inventory.create(641, 18, 0);
        assertTrue(f.inventory.transfer(other, f.avatar));
        assertNull(f.inventory.matchingKey(Collections.singletonList(f.avatar), 17));
        assertSame(f.inventory.matchingKey(Collections.singletonList(f.avatar), 18), other);
        assertTrue(f.inventory.transfer(key, f.avatar));
        assertSame(f.inventory.matchingKey(Collections.singletonList(f.avatar), 17), key);
    }

    @Test public void poolingSkipsLockedGold() {
        Fixture f = new Fixture();
        f.world.shape(644, false, false, 1, 1, 1).tfa[1] = ShapeClass.QUANTITY.id;
        f.world.records.get(644).weight = 1;
        f.world.shape(522, false, false, 1, 1, 1).tfa[1] = ShapeClass.CONTAINER.id;
        ObjectEntry companion = f.world.object(1, 11, 10, 0);
        assertTrue(f.inventory.add(companion, 1, 522, 0, 0));
        ObjectEntry chest = companion.contents.get(0);
        assertTrue(f.inventory.add(companion, 8, 644, 0, 0));
        assertTrue(f.inventory.add(chest, 9, 644, 0, 0));
        assertEquals(f.inventory.poolGold(Arrays.asList(f.avatar, companion)), 8);
        assertEquals(f.inventory.gold(f.avatar), 8);
        assertEquals(f.inventory.gold(companion), 9);
        assertEquals(f.inventory.gold(chest), 9);
    }

    @Test public void poolingGoldSplitsDonorStackAtCapacity() {
        Fixture f = new Fixture();
        f.world.shape(644, false, false, 1, 1, 1).tfa[1] = ShapeClass.QUANTITY.id;
        f.world.records.get(644).weight = 1;
        ObjectEntry companion = f.world.object(1, 11, 10, 0);
        f.avatar.npc.properties[0] = 1;
        assertTrue(f.inventory.add(f.avatar, 100, 644, 0, 0));
        assertTrue(f.inventory.add(companion, 127, 644, 0, 0));
        ObjectEntry original = companion.contents.get(0);
        assertEquals(f.inventory.poolGold(Arrays.asList(f.avatar, companion)), 116);
        assertEquals(f.inventory.gold(f.avatar), 216);
        assertSame(original.owner, companion);
        assertEquals(f.inventory.gold(companion), 11);
        f.avatar.npc.properties[0] = 2;
        assertEquals(f.inventory.poolGold(Arrays.asList(f.avatar, companion)), 11);
        assertEquals(f.inventory.gold(f.avatar), 227);
        assertEquals(f.inventory.gold(companion), 0);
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

    @Test public void containerTransfersAreAtomicAndPreserveIdentityQuantitiesAndWeight() {
        Fixture f = new Fixture(); f.world.records.get(2).tfa[1] = ShapeClass.CONTAINER.id; f.world.records.get(2).volume = 10;
        ObjectEntry bag = f.world.object(2,11,10,0), chest = f.world.object(2,12,10,0);
        assertNull(f.inventory.pickup(bag));
        ObjectEntry coins = f.inventory.create(3,17,0); assertTrue(f.inventory.transfer(coins,bag));
        int weight = f.inventory.weight(f.avatar);
        assertNull(f.inventory.store(coins,f.avatar)); assertSame(coins.owner,f.avatar); assertTrue(bag.contents.isEmpty());
        assertEquals(f.inventory.weight(f.avatar),weight); assertEquals(coins.quality,17);
        assertNull(f.inventory.store(coins,chest)); assertSame(coins.owner,chest); assertNull(coins.currentChunk);
        assertNull(f.inventory.store(coins,bag)); assertSame(coins.owner,bag); assertTrue(chest.contents.isEmpty());
        assertEquals(f.inventory.weight(f.avatar),weight);
        assertNotNull(f.inventory.store(bag,bag)); assertSame(bag.owner,f.avatar);
        assertNotNull(f.inventory.store(bag,coins)); assertSame(bag.owner,f.avatar);
    }

    @Test public void fullLockedAndOverweightTransfersKeepOriginalOwnersAndReadySlots() {
        Fixture f = new Fixture(); f.world.records.get(2).tfa[1] = ShapeClass.CONTAINER.id; f.world.records.get(2).volume = 1;
        f.world.records.get(3).volume = 2;
        ObjectEntry bag = f.world.object(2,11,10,0), coins = f.inventory.create(3,17,0);
        assertTrue(f.inventory.transfer(coins,f.avatar)); coins.inventorySlot = 11;
        assertNotNull(f.inventory.store(coins,bag)); assertSame(coins.owner,f.avatar); assertEquals(coins.inventorySlot,11);
        f.world.shape(522,false,false,1,1,1).tfa[1] = ShapeClass.CONTAINER.id;
        ObjectEntry locked = f.world.object(522,12,10,0);
        assertNotNull(f.inventory.store(coins,locked)); assertSame(coins.owner,f.avatar);
        assertTrue(f.inventory.transfer(coins,locked));
        assertNotNull(f.inventory.store(coins,f.avatar)); assertSame(coins.owner,locked);
        locked.shapeIndex = 2; f.avatar.npc.properties[0] = 0;
        assertNotNull(f.inventory.store(coins,f.avatar)); assertSame(coins.owner,locked);
    }
}
