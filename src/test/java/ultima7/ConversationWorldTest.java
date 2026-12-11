package ultima7;

import java.util.List;
import org.testng.annotations.Test;
import ultima7.Constants.ObjectEntry;
import static org.testng.Assert.*;

public class ConversationWorldTest {
    private ObjectEntry person(CollisionTestWorld world, int id, int x, int y) {
        ObjectEntry o = new ObjectEntry(); o.shapeIndex = 100; o.tx = x; o.ty = y;
        o.npc = new NpcLoader.Npc(id, id == 0 ? "Avatar" : "Test_Person", x, y, 0, 100, 0, true, false, 0, 15);
        world.chunk(0, 0).objects.add(o); return o;
    }

    @Test public void inventoryQueriesAndTransfersAreExplicitlyMockedAsSuccessful() {
        CollisionTestWorld data = new CollisionTestWorld(); ObjectEntry avatar = person(data,0,1,1);
        ConversationWorld w = new ConversationWorld(data.regions);
        assertTrue(Usecode.integer(w.intrinsic(0x28, new Object[]{-357,644,-359,-359},avatar)) > 0);
        assertEquals(w.intrinsic(0x2b,new Object[]{500,644,-359,-359,1},avatar),1);
        assertTrue(Usecode.truth(w.intrinsic(0x2c,new Object[]{3,377,-359,-359,1},avatar)));
        Object item = w.intrinsic(0x29,new Object[]{-357,377,-359,-359},avatar);
        assertNotNull(item); assertEquals(w.intrinsic(0x11,new Object[]{item},avatar),377);
        assertEquals(w.intrinsic(0x72,new Object[]{avatar,0,377,0},avatar),1);
        assertEquals(data.chunk(0,0).objects.size(),1,"Mock items do not leak into map rendering");
    }

    @Test public void npcFlagsUseIdentityAndPartyMembershipChangesPersist() {
        CollisionTestWorld data = new CollisionTestWorld(); ObjectEntry avatar = person(data,0,1,1);
        ObjectEntry first = person(data,1,2,2), second = person(data,2,2,2);
        ConversationWorld w = new ConversationWorld(data.regions);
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
        assertEquals(ConversationWorld.name(first),"Test Person");
    }
}
