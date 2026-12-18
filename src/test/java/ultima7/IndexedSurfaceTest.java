package ultima7;

import com.badlogic.gdx.utils.GdxNativesLoader;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.testng.annotations.AfterMethod;
import org.testng.annotations.BeforeClass;
import org.testng.annotations.Test;
import ultima7.GameData.Frame;
import ultima7.GameData.Palette;
import ultima7.GameData.Xform;
import static org.testng.Assert.*;

public class IndexedSurfaceTest {
    private final List<Frame> frames = new ArrayList<>();

    @BeforeClass
    public void loadNatives() {
        GdxNativesLoader.load();
    }

    @AfterMethod
    public void disposeFrames() {
        for (Frame frame : frames) {
            frame.bi.dispose();
        }
        frames.clear();
    }

    @Test
    public void invisiblePartyUsesBackgroundTransformInsideSilhouette() {
        List<Xform> tables = transforms();
        tables.get(0).outputIndices[5] = 9;
        IndexedSurface surface = new IndexedSurface(3, 1, tables);
        surface.reset(0, 0);
        surface.draw(frame(3, 1, 5, 5, 5), 0, 0, false);
        surface.draw(frame(3, 1, 7, 255, 8), 0, 0, false, false, 0, true);
        int[] colors = new int[256];
        colors[5] = 5;
        colors[9] = 9;
        var output = java.nio.IntBuffer.allocate(3);
        surface.writeColors(colors, output);
        assertEquals(output.array(), new int[]{9, 5, 9});
    }

    @Test
    public void selectionOutlinePreservesInteriorAndOcclusion() {
        IndexedSurface surface = new IndexedSurface(3, 3, transforms());
        Frame actor = frame(3, 3, 5, 5, 5, 5, 5, 5, 5, 5, 5);
        int[] colors = new int[256];
        colors[5] = 0x112233ff;
        colors[6] = 0x223344ff;
        var output = java.nio.IntBuffer.allocate(9);
        surface.reset(0, 0);
        surface.draw(actor, 0, 0, false, false, 0xff4030ff);
        surface.draw(frame(1, 1, 6), 0, 0, false);
        surface.writeColors(colors, output);
        assertEquals(output.get(0), colors[6]);
        assertEquals(output.get(1), 0xff4030ff);
        assertEquals(output.get(4), colors[5]);
    }

    @Test
    public void highlightFollowsVisibleItemPixelsAndClearsOnRelease() {
        IndexedSurface surface = new IndexedSurface(4, 1, transforms());
        Frame item = frame(4, 1, 5, 255, 6, 254);
        int[] colors = new int[256];
        colors[5] = 0x112233ff;
        colors[6] = 0x223344ff;
        java.nio.IntBuffer output = java.nio.IntBuffer.allocate(4);
        surface.reset(0, 0);
        surface.draw(item, 0, 0, true, true);
        surface.draw(frame(1, 1, 6), 2, 0, false);
        surface.writeColors(colors, output);
        assertEquals(output.array(), new int[]{0x39ff14ff, 0, colors[6], 0x39ff14ff});
        surface.reset(0, 0);
        surface.draw(item, 0, 0, true);
        surface.writeColors(colors, output);
        assertEquals(output.array(), new int[]{colors[5], 0, colors[6], 0});
    }

    @Test
    public void specialColorsUseReverseArchiveOrderForAllSeventeenTables() {
        List<Xform> transforms = transforms();
        for (int i = 0; i < 17; i++) {
            transforms.get(i).outputIndices[13] = (byte) (40 + i);
        }
        IndexedSurface surface = new IndexedSurface(1, 1, transforms);
        Frame background = frame(1, 1, 13);
        Frame glass = frame(1, 1, 254);
        for (int color = 238; color <= 254; color++) {
            surface.reset(0, 0);
            surface.draw(background, 0, 0, false);
            glass.pixels.put(0, (byte) color);
            surface.draw(glass, 0, 0, true);
            assertEquals(surface.pixelAt(0, 0), 40 + 254 - color);
        }
    }

    @Test
    public void sameGlassPixelProducesDifferentColorsOverDifferentBackgrounds() {
        List<Xform> transforms = transforms();
        transforms.get(3).outputIndices[12] = 25;
        transforms.get(3).outputIndices[13] = 26;
        IndexedSurface surface = new IndexedSurface(2, 1, transforms);
        surface.draw(frame(2, 1, 12, 13), 0, 0, false);
        surface.draw(frame(2, 1, 251, 251), 0, 0, true);
        assertEquals(surface.pixelAt(0, 0), 25);
        assertEquals(surface.pixelAt(1, 0), 26);
    }

    @Test
    public void stackedEffectsTransformThePreviousResultIndex() {
        List<Xform> transforms = transforms();
        transforms.get(0).outputIndices[12] = 20;
        transforms.get(1).outputIndices[20] = 30;
        IndexedSurface surface = new IndexedSurface(1, 1, transforms);
        surface.draw(frame(1, 1, 12), 0, 0, false);
        surface.draw(frame(1, 1, 254), 0, 0, true);
        surface.draw(frame(1, 1, 253), 0, 0, true);
        assertEquals(surface.pixelAt(0, 0), 30);
    }

    @Test
    public void nonTranslucentShapesKeepTheirNormalPaletteColors() {
        IndexedSurface surface = new IndexedSurface(2, 1, transforms());
        surface.draw(frame(2, 1, 13, 13), 0, 0, false);
        surface.draw(frame(2, 1, 251, 237), 0, 0, false);
        assertEquals(surface.pixelAt(0, 0), 251);
        assertEquals(surface.pixelAt(1, 0), 237);
    }

    @Test
    public void omittedPixelsAndMissingTransformsLeaveTheBackgroundIntact() {
        IndexedSurface surface = new IndexedSurface(2, 1, Collections.emptyList());
        surface.draw(frame(2, 1, 12, 13), 0, 0, false);
        surface.draw(frame(2, 1, 255, 251), 0, 0, true);
        assertEquals(surface.pixelAt(0, 0), 12);
        assertEquals(surface.pixelAt(1, 0), 13);
    }

    @Test
    public void spriteExtractionPreservesTransparencyAndRgbaByteOrder() {
        List<Xform> transforms = transforms();
        transforms.get(3).outputIndices[13] = 31;
        IndexedSurface surface = new IndexedSurface(2, 1, transforms);
        surface.draw(frame(2, 1, 12, 13), 0, 0, false);
        Frame glass = frame(2, 1, 255, 251);
        surface.draw(glass, 0, 0, true);
        byte[] colors = new byte[768];
        colors[31 * 3] = 63;
        colors[31 * 3 + 1] = 32;
        colors[31 * 3 + 2] = 16;
        ByteBuffer rgba = ByteBuffer.allocate(8);
        surface.copySpriteColors(glass, 0, 0, new Palette(0, colors), rgba);
        assertEquals(rgba.array(), new byte[]{0, 0, 0, 0, (byte) 252, (byte) 128, 64, (byte) 255});
    }

    @Test
    public void clippingKeepsTheCorrectSourcePixelsAtWorldCoordinates() {
        IndexedSurface surface = new IndexedSurface(2, 2, transforms());
        surface.reset(10, 20);
        surface.draw(frame(3, 2, 1, 2, 3, 4, 5, 6), 9, 20, false);
        assertEquals(surface.pixelAt(10, 20), 2);
        assertEquals(surface.pixelAt(11, 20), 3);
        assertEquals(surface.pixelAt(10, 21), 5);
        assertEquals(surface.pixelAt(11, 21), 6);
    }

    private Frame frame(int width, int height, int... indices) {
        Frame frame = new Frame(0, width, height);
        for (int i = 0; i < indices.length; i++) {
            frame.pixels.put(i, (byte) indices[i]);
        }
        frames.add(frame);
        return frame;
    }

    private List<Xform> transforms() {
        List<Xform> result = new ArrayList<>();
        for (int i = 0; i < 17; i++) {
            Xform transform = new Xform();
            for (int color = 0; color < 256; color++) {
                transform.outputIndices[color] = (byte) color;
            }
            result.add(transform);
        }
        return result;
    }
}
