package ultima7;

import java.util.ArrayList;
import java.util.List;
import org.testng.annotations.Test;
import static org.testng.Assert.*;
import ultima7.GameData.ObjectEntry;

public class ItemInteractionTest {
    @Test
    public void clickPairsRequireSameSurfaceItemAndLocation() {
        ItemInteraction clicks = new ItemInteraction();
        ObjectEntry item = new ObjectEntry();
        assertFalse(clicks.twice(item, this, 20, 20));
        assertFalse(clicks.twice(item, clicks, 20, 20));
        assertFalse(clicks.twice(item, clicks, 40, 20));
        assertTrue(clicks.twice(item, clicks, 41, 21));
        assertFalse(clicks.twice(item, clicks, 41, 21));
        clicks.reset();
        assertFalse(clicks.twice(item, clicks, 41, 21));
        assertFalse(clicks.twice(new ObjectEntry(), clicks, 41, 21));
    }

    @Test
    public void carriedTargetsKeepIdentityAndUseHolderCoordinates() {
        ObjectEntry holder = new ObjectEntry(), bag = new ObjectEntry(), item = new ObjectEntry();
        holder.tx = 35;
        holder.ty = 60;
        holder.tz = 3;
        bag.owner = holder;
        item.owner = bag;
        assertEquals(ItemInteraction.target(item), List.of(item, 35, 60, 3));
        assertEquals(ItemInteraction.tile(35, 60, 3), List.of(0, 35, 60, 3));
    }

    @Test
    public void repeatedClicksSuspendOnceEachAndPreserveStack() {
        byte[] bytes = UsecodeTest.function(123, 0, 0, "", new int[0],
                0x38, 0x33, 0, 0,  // keep first target on the stack
                0x39, 0x33, 0, 0,  // discard second target
                0x39, 0x7f, 0, 1, 0x25);
        List<Object> results = new ArrayList<>();
        Usecode.Session session = new Usecode(bytes).start(123, new ObjectEntry(), new byte[4], (id, args, caller) -> {
            if (id == 0x33) return Usecode.Wait.TARGET;
            results.add(args[0]);
            return 0;
        });
        List<Object> tile = ItemInteraction.tile(1, 2, 3);
        assertEquals(session.waiting(), Usecode.Wait.TARGET);
        assertTrue(session.selectTarget(tile));
        assertEquals(session.waiting(), Usecode.Wait.TARGET);
        assertTrue(results.isEmpty());
        assertTrue(session.selectTarget(0));
        assertEquals(session.waiting(), Usecode.Wait.DONE, session.error());
        assertEquals(results, List.of(tile));
        assertFalse(session.selectTarget(0));
    }
}
