package ultima7;

import org.testng.annotations.DataProvider;
import org.testng.annotations.Test;
import static org.testng.Assert.*;

public class GoToDialogTest {
    @DataProvider
    public Object[][] validCoordinates() {
        return new Object[][]{{"0", 0}, {"3071", 3071}, {"1069", 1069}, {" 2195 ", 2195}, {"0007", 7}};
    }

    @Test(dataProvider = "validCoordinates")
    public void acceptsInclusiveWorldBoundsAndCurrentCoordinates(String text, int expected) {
        assertEquals(GoToDialog.parseCoordinate(text, "X", Constants.MAP_TILE_WIDTH), expected);
        assertEquals(GoToDialog.parseCoordinate(text, "Y", Constants.MAP_TILE_HEIGHT), expected);
    }

    @DataProvider
    public Object[][] invalidCoordinates() {
        return new Object[][]{{"-1"}, {"3072"}, {"2147483648"}, {"99999999999999999999999999"},
            {""}, {" "}, {null}, {"1.5"}, {"12a"}, {"1e3"}, {"--2"}, {"1 2"}};
    }

    @Test(dataProvider = "invalidCoordinates")
    public void rejectsOutOfRangeAndMalformedValuesWithoutClamping(String text) {
        for (String axis : new String[]{"X", "Y"}) {
            try {
                GoToDialog.parseCoordinate(text, axis, 3072);
                fail("Should reject: " + text);
            } catch (IllegalArgumentException expected) {
                assertEquals(expected.getMessage(), axis + " must be a whole number from 0 to 3071.");
            }
        }
    }

    @Test
    public void validationUsesTheSpecifiedAxisSize() {
        assertEquals(GoToDialog.parseCoordinate("99", "Y", 100), 99);
        try {
            GoToDialog.parseCoordinate("100", "Y", 100);
            fail("Maximum coordinate is size minus one");
        } catch (IllegalArgumentException expected) {
            assertTrue(expected.getMessage().contains("0 to 99"));
        }
    }
}
