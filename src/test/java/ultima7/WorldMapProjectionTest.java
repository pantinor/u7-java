package ultima7;

import org.testng.annotations.Test;
import static org.testng.Assert.*;

public class WorldMapProjectionTest {
    @Test public void selectionReversesTheOriginalMarkerProjectionIncludingWorldBounds() {
        for (int tile : new int[]{0,1,519,1079,1855,2214,2919,3071}) {
            assertEquals(WorldMapProjection.tileX(WorldMapProjection.mapX(tile)),tile);
            assertEquals(WorldMapProjection.tileY(WorldMapProjection.mapY(tile)),tile);
        }
        assertEquals(Math.round(WorldMapProjection.mapX(1079)),72L);
        assertEquals(Math.round(WorldMapProjection.mapY(2214)),143L);
    }

    @Test public void borderAndInvalidPointsAreRejectedRatherThanTeleportingToClampedCoordinates() {
        for (double point : new double[]{-1,0,3,300,Double.NaN,Double.POSITIVE_INFINITY}) {
            assertEquals(WorldMapProjection.tileX(point),-1);
            assertEquals(WorldMapProjection.tileY(point),-1);
        }
        assertEquals(WorldMapProjection.tileX(WorldMapProjection.mapX(3072)),-1);
        assertEquals(WorldMapProjection.tileY(WorldMapProjection.mapY(3072)),-1);
    }
}
