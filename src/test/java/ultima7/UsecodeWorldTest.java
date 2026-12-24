package ultima7;

import java.util.List;
import org.testng.annotations.Test;
import ultima7.GameData.ObjectEntry;
import ultima7.Shapes.ShapeClass;
import static org.testng.Assert.*;

public class UsecodeWorldTest {
    @Test public void intrinsicIdsRoundTripAndUnknownSlotsKeepTheirBehavior() {
        for (Intrinsic intrinsic : Intrinsic.values()) {
            assertSame(Intrinsic.fromId(intrinsic.id), intrinsic);
        }
        CollisionTestWorld data = new CollisionTestWorld();
        UsecodeWorld world = new UsecodeWorld(data.regions, data.records);
        assertEquals(world.intrinsic(0x70, new Object[0], null), 0);
        assertEquals(world.intrinsic(0x83, new Object[0], null), 0);
        for (int id : new int[]{0x4e, 0x64, 0xff, 0x170, -1}) {
            try {
                world.intrinsic(id, new Object[0], null);
                fail("Unexpected handler for " + id);
            } catch (UnsupportedOperationException error) {
                assertEquals(error.getMessage(), String.format("Game action %02X is not implemented yet", id));
            }
        }
    }

    private ObjectEntry person(CollisionTestWorld world, int id, int x, int y) {
        ObjectEntry o = new ObjectEntry(); o.shapeIndex = 100; o.tx = x; o.ty = y;
        o.npc = new NpcLoader.Npc(id, id == 0 ? "Avatar" : "Test_Person", x, y, 0, 100, 0, true, false, 0, 15);
        o.npc.properties[0] = 18;
        world.chunk(0, 0).objects.add(o); return o;
    }

    @Test public void trentFindsTheCageWithinTheDefaultSearchRadius() {
        CollisionTestWorld data = new CollisionTestWorld();
        person(data, 0, 1, 1);
        ObjectEntry trent = person(data, 142, 3, 3);
        data.shape(747, false, false, 1, 1, 1);
        ObjectEntry cage = data.object(747, 3, 27, 0);
        data.object(747, 3, 28, 0);
        UsecodeWorld world = new UsecodeWorld(data.regions, data.records);
        assertSame(world.intrinsic(0x0e, new Object[]{-142, 747, -1}, trent), cage);
        assertEquals(world.intrinsic(0x35, new Object[]{trent, 747, -1, 0}, trent), List.of(cage));
        assertEquals(world.intrinsic(0x0e, new Object[]{trent, 747, 23}, trent), 0);
    }

    @Test public void hungerComplaintsFollowFoodLevelAndSkipSleepingCompanions() {
        CollisionTestWorld data = new CollisionTestWorld();
        ObjectEntry avatar = person(data, 0, 1, 1);
        ObjectEntry companion = person(data, 1, 2, 1);
        ObjectEntry stranger = person(data, 2, 3, 1);
        for (ObjectEntry actor : List.of(avatar, companion, stranger)) {
            actor.npc.properties[3] = 18;
            actor.npc.properties[9] = 12;
        }
        UsecodeWorld world = new UsecodeWorld(data.regions, data.records);
        world.setFlag(companion, 6, true);
        world.setFlag(companion, 1, true);
        List<String> lines = new java.util.ArrayList<>();
        new UsecodeScheduler(new Usecode(new byte[0]), new byte[0], world, data.collision,
                (actor, session) -> fail("Unexpected dialogue"), lines::add);
        java.util.Random high = new java.util.Random() {
            @Override public int nextInt(int bound) { return bound - 1; }
        };
        world.useFood(high);
        assertEquals(world.actorProperties(avatar)[9], 9);
        assertEquals(world.actorProperties(companion)[9], 9);
        assertEquals(world.actorProperties(stranger)[9], 12);
        assertEquals(lines, List.of("Avatar: I am hungry."));
        world.setFlag(companion, 1, false);
        for (int i = 0; i < 4; i++) world.useFood(high);
        assertTrue(lines.contains("Test Person: I must have food!"));
        assertTrue(lines.contains("Test Person: I am starving!"));
        assertEquals(world.actorProperties(companion)[9], 0);
    }

    @Test public void combineGoldIncludesJoinedMembersAndTheirBagsOnly() {
        CollisionTestWorld data = new CollisionTestWorld();
        ObjectEntry avatar = person(data, 0, 1, 1);
        ObjectEntry joined = person(data, 1, 2, 2);
        ObjectEntry other = person(data, 2, 2, 2);
        data.shape(644, false, false, 1, 1, 1).tfa[1] = ShapeClass.QUANTITY.id;
        data.records.get(644).weight = 1;
        data.shape(801, false, false, 1, 1, 1).tfa[1] = ShapeClass.CONTAINER.id;
        Inventory items = new Inventory(data.records, avatar);
        UsecodeWorld world = new UsecodeWorld(data.regions, items);
        world.intrinsic(0x1e, new Object[]{joined}, joined);
        assertEquals(world.partyMembers().size(), 2);
        assertSame(world.partyMembers().get(0), avatar);
        assertSame(world.partyMembers().get(1), joined);
        assertTrue(items.add(avatar, 126, 644, 0, 0));
        assertTrue(items.add(joined, 1, 801, 0, 0));
        ObjectEntry bag = joined.contents.get(0);
        assertTrue(items.add(bag, 130, 644, 0, 0));
        assertTrue(items.add(other, 20, 644, 0, 0));

        Inventory companionView = new Inventory(data.records, joined);
        assertEquals(companionView.poolGold(world.partyMembers()), 126);
        assertEquals(items.gold(joined), 256);
        assertEquals(items.gold(avatar), 0);
        assertEquals(items.poolGold(world.partyMembers()), 256);
        assertEquals(items.gold(avatar), 256);
        assertEquals(items.gold(joined), 0);
        assertEquals(items.gold(other), 20);
        assertSame(bag.owner, joined);
        assertTrue(bag.contents.isEmpty());
        assertEquals(avatar.contents.size(), 3);
        for (ObjectEntry stack : avatar.contents) {
            assertSame(stack.owner, avatar);
            assertTrue(items.quantity(stack) <= 127);
        }
        assertEquals(items.poolGold(world.partyMembers()), 0);
        assertEquals(world.intrinsic(0x28, new Object[]{-357, 644, -359, -359}, avatar), 256);
        world.intrinsic(0x1f, new Object[]{joined}, joined);
        assertEquals(world.partyMembers().size(), 1);
    }

    @Test public void dialogueQueriesAndTransfersUseTheActualInventory() {
        CollisionTestWorld data = new CollisionTestWorld(); ObjectEntry avatar = person(data,0,1,1);
        data.shape(644,false,false,1,1,1).tfa[1] = ShapeClass.QUANTITY.id;
        data.records.get(644).weight = 1;
        data.shape(377,false,false,1,1,1).weight = 1;
        UsecodeWorld w = new UsecodeWorld(data.regions, new Inventory(data.records,avatar));
        assertEquals(w.intrinsic(0x28, new Object[]{-357,644,-359,-359},avatar),0);
        assertEquals(w.intrinsic(0x2b,new Object[]{500,644,-359,-359,1},avatar),0,"Missing gold cannot be spent");
        assertTrue(Usecode.truth(w.intrinsic(0x2c,new Object[]{500,644,-359,-359,1},avatar)));
        assertEquals(w.intrinsic(0x28, new Object[]{-357,644,-359,-359},avatar),500);
        assertEquals(w.intrinsic(0x2b,new Object[]{500,644,-359,-359,1},avatar),1);
        assertTrue(Usecode.truth(w.intrinsic(0x2c,new Object[]{3,377,-359,-359,1},avatar)));
        Object item = w.intrinsic(0x29,new Object[]{-357,377,-359,-359},avatar);
        assertNotNull(item); assertEquals(w.intrinsic(0x11,new Object[]{item},avatar),377);
        assertEquals(w.intrinsic(0x28, new Object[]{-357,644,-359,-359},avatar),0);
        assertEquals(w.intrinsic(0x72,new Object[]{avatar,0,377,0},avatar),0,"Carried items are not automatically readied");
        assertSame(w.intrinsic(0x6e,new Object[]{item},avatar),avatar);
        assertEquals(data.chunk(0,0).objects.size(),1,"Carried items never become map objects");
    }

    @Test public void npcFlagsUseIdentityAndPartyMembershipChangesPersist() {
        CollisionTestWorld data = new CollisionTestWorld(); ObjectEntry avatar = person(data,0,1,1);
        ObjectEntry first = person(data,1,2,2), second = person(data,2,2,2);
        UsecodeWorld w = new UsecodeWorld(data.regions, data.records);
        w.intrinsic(0x89,new Object[]{-1,28},first);
        assertEquals(w.intrinsic(0x88,new Object[]{-1,28},first),1);
        assertEquals(w.intrinsic(0x88,new Object[]{-2,28},second),0,"Coincident NPCs are distinct actors");
        w.intrinsic(0x1e,new Object[]{first},first);
        assertEquals(((List<?>)w.intrinsic(0x23,new Object[0],first)).size(),2);
        w.intrinsic(0x1f,new Object[]{first},first);
        assertEquals(((List<?>)w.intrinsic(0x23,new Object[0],first)).size(),1);
        assertSame(w.intrinsic(0x1b,new Object[]{-356},first),avatar);
        assertEquals(w.intrinsic(0x3a,new Object[]{avatar},first),-356);
        assertSame(w.intrinsic(0x1b,new Object[]{100},first),first,"Original shape-number caller references resolve");
        assertEquals(UsecodeWorld.name(first),"Test Person");
    }

    @Test public void dialogueRecognizesReadiedItemsUsingBlackGateSlotNumbers() {
        CollisionTestWorld data=new CollisionTestWorld();ObjectEntry avatar=person(data,0,1,1);
        data.shape(955,false,false,1,1,1).readyType=20;data.records.get(955).weight=1;
        Inventory inventory=new Inventory(data.records,avatar);
        UsecodeWorld world=new UsecodeWorld(data.regions, inventory);
        ObjectEntry amulet=inventory.create(955,0,1);assertTrue(inventory.transfer(amulet,avatar));
        assertEquals(world.intrinsic(0x67,new Object[0],avatar),0);
        assertNull(inventory.ready(amulet,Equipment.Slot.NECK));
        assertEquals(world.intrinsic(0x67,new Object[0],avatar),1);
        assertEquals(world.intrinsic(0x72,new Object[]{avatar,4,955,1},avatar),1);
        inventory.unready(amulet);
        assertEquals(world.intrinsic(0x67,new Object[0],avatar),0);
    }
}
