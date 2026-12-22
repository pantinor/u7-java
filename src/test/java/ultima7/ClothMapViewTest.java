package ultima7;

import org.testng.annotations.Test;
import static org.testng.Assert.assertEquals;

public class ClothMapViewTest {
    @Test
    public void projectsWorldTilesToClothMapMarkerPixels() {
        assertEquals(ClothMapView.mapX(0), 5);
        assertEquals(ClothMapView.mapY(0), 4);
        assertEquals(ClothMapView.mapX(1079), 72);
        assertEquals(ClothMapView.mapY(2214), 143);
    }
}
