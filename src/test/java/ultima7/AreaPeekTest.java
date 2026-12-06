package ultima7;

import com.badlogic.gdx.Input.Keys;
import com.badlogic.gdx.math.Rectangle;
import org.testng.annotations.Test;
import static org.testng.Assert.*;

public class AreaPeekTest {
    private AreaPeek peek() {
        return new AreaPeek(new ultima7.Constants.Region[12][12], Ultima7.MAP_VIEWPORT_DIM, 2);
    }

    @Test
    public void holdingPShowsThePopupAndOnlyItsReleaseClosesIt() {
        AreaPeek peek = peek();
        assertFalse(peek.isVisible());
        assertFalse(peek.keyDown(Keys.E));
        assertTrue(peek.keyDown(Keys.P));
        assertTrue(peek.isVisible());
        peek.keyDown(Keys.P); // OS key repeat must not toggle it off.
        assertFalse(peek.keyUp(Keys.E));
        peek.checkHeld(true);
        assertTrue(peek.isVisible());
        assertTrue(peek.keyUp(Keys.P));
        assertFalse(peek.isVisible());
    }

    @Test
    public void focusLossAndMissedReleasesCannotLeaveThePopupStuckOpen() {
        AreaPeek peek = peek();
        peek.keyDown(Keys.P);
        peek.dismiss();
        assertFalse(peek.isVisible());
        peek.checkHeld(true);
        assertFalse(peek.isVisible(), "Returning focus with P held must not reopen a dismissed popup");
        peek.keyDown(Keys.P);
        peek.checkHeld(false);
        assertFalse(peek.isVisible());
    }

    @Test
    public void overviewShowsFourTimesTheNormalWidthAndHeightAtThePlayersLift() {
        Rectangle bounds = peek().worldBounds(1069, 2195, 3);
        assertEquals(bounds.width, 1536f);
        assertEquals(bounds.height, 1536f);
        assertEquals(bounds.x + bounds.width / 2, (1069.5f * 8) - 12);
        assertEquals(bounds.y + bounds.height / 2, (2195.5f * 8) - 12);
        assertEquals(bounds.width / 8, 192f, "The normal view is 48 tiles wide; peek is 192");
        Rectangle edge = peek().worldBounds(0, 0, 0);
        assertTrue(edge.x < 0 && edge.y < 0, "Keep the player centered at map edges; empty space renders black");
    }

    @Test
    public void popupFitsResizedWindowsWithoutChangingWorldCoverage() {
        AreaPeek peek = peek();
        for (float[] size : new float[][]{{1088, 912}, {800, 600}, {1920, 1080}}) {
            Rectangle bounds = peek.popupBounds(size[0], size[1]);
            assertEquals(bounds.width, bounds.height);
            assertEquals(bounds.x + bounds.width / 2, size[0] / 2);
            assertTrue(bounds.x >= 12 && bounds.y >= 12);
            assertTrue(bounds.x + bounds.width + 12 <= size[0]);
            assertTrue(bounds.y + bounds.height + 44 <= size[1]);
            assertEquals(peek.worldBounds(0, 0, 0).width, 1536f);
        }
        assertEquals(peek.popupBounds(1088, 912).width, 768f);
    }
}
