package editor;

import com.badlogic.gdx.graphics.Color;
import com.badlogic.gdx.graphics.g2d.Batch;
import com.badlogic.gdx.graphics.g2d.TextureRegion;
import com.badlogic.gdx.math.Rectangle;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import ultima7.ChunkPalette;
import ultima7.ChunkPalette.Sprite;
import ultima7.GameData.ObjectEntry;
import ultima7.Shapes;
import editor.FixedLayer.Item;

final class FixedTool {

    private final FixedLayer layer;
    private final IregLayer movable;
    private final ChunkPalette art;
    private final ChunkMap map;
    int[] shapes;
    private final int[] allShapes, movableShapes;
    int index, frame, lift, ceiling = 15;
    boolean visible = true;

    enum Placement {
        AUTO, IFIX, IREG
    }
    Placement placement = Placement.AUTO;
    boolean showIreg = true;
    private List<ObjectEntry> ordered = List.of();
    private final Rectangle cached = new Rectangle();
    private int cachedCeiling = -1;
    private boolean cachedVisible, cachedScenery, cachedIreg;

    FixedTool(FixedLayer layer, IregLayer movable, ChunkPalette art, ChunkMap map) {
        this.layer = layer;
        this.movable = movable;
        this.art = art;
        this.map = map;
        allShapes = art.shapes();
        movableShapes = Arrays.stream(allShapes).filter(id -> IregLayer.placeable(art.kind(id))
                && !Shapes.isEditorMarker(id)).toArray();
        shapes = allShapes;
    }

    static Placement automatic(int shape, Shapes.ShapeClass kind) {
        if (Shapes.isEditorMarker(shape)) {
            return null;
        }
        if (IregLayer.placeable(kind)) {
            return Placement.IREG;
        }
        switch (kind) {
            case HUMAN:
            case MONSTER:
            case HATCHABLE:
            case BARGE:
            case VIRTUE_STONE:
                return null; // Requires NPC data or a specialized IREG record.
            default:
                return Placement.IFIX;
        }
    }

    Placement destination() {
        return placement == Placement.AUTO ? automatic(shapes[index], art.kind(shapes[index])) : placement;
    }

    void selectLayer(Placement mode) {
        int selected = shapes[index];
        placement = mode;
        shapes = mode == Placement.IREG ? movableShapes : allShapes;
        index = Arrays.binarySearch(shapes, selected);
        if (index < 0) {
            index = 0;
            frame = 0;
        }
    }

    Sprite sprite() {
        return art.sprite(shapes[index], frame);
    }

    String description() {
        Sprite s = sprite();
        int shape = shapes[index];
        return "#" + shape + "  " + Shapes.SHAPE_NAMES.getOrDefault(shape, "")
                + "    Footprint " + s.width + " x " + s.depth + "    Height " + s.height
                + (s.solid ? "    Solid" : "    Non-solid");
    }

    void cycle(int delta) {
        int n = art.frames(shapes[index]);
        frame = (frame & 32) | Math.floorMod((frame & 31) + delta, n);
    }

    static int tile(float pixel, int lift) {
        return (int) Math.floor((pixel + lift * 4) / 8);
    }

    private static int origin(int tile, int lift) {
        return tile * 8 + 7 - lift * 4;
    }

    void invalidate() {
        cachedCeiling = -1;
    }

    private void order(float x, float y, float w, float h, boolean scenery) {
        if (cachedVisible == visible && cachedIreg == showIreg && cachedScenery == scenery && cachedCeiling == ceiling
                && cached.contains(x, y) && cached.contains(x + w, y + h)) {
            return;
        }
        cached.set(x - 128, y - 128, w + 256, h + 256);
        List<ObjectEntry> items = new ArrayList<>();
        int x0 = Math.max(0, (int) (x / 128) - 3), y0 = Math.max(0, (int) (y / 128) - 3);
        for (int cy = y0; cy < map.height && cy <= (y + h) / 128 + 4; cy++) {
            for (int cx = x0; cx < map.width && cx <= (x + w) / 128 + 4; cx++) {
                if (scenery) {
                    art.addScenery(items, map.get(cx, cy), cx, cy);
                }
                if (showIreg) {
                    for (IregLayer.Item item : movable.at(cx, cy)) {
                        if (!item.trigger() && !Shapes.isEditorMarker(item.shapeIndex)
                                && (item.frameIndex & 31) < art.frames(item.shapeIndex)) {
                            items.add(item);
                        }
                    }
                }
                if (!visible) {
                    continue;
                }
                for (Item item : layer.at(cx, cy)) {
                    if ((item.frameIndex & 31) < art.frames(item.shapeIndex)) {
                        items.add(item);
                    }
                }
            }
        }
        ordered = art.order(items, cached, ceiling);
        cachedCeiling = ceiling;
        cachedVisible = visible;
        cachedIreg = showIreg;
        cachedScenery = scenery;
    }

    boolean active() {
        Placement target = destination();
        return lift <= ceiling && (target == Placement.IREG ? showIreg : target == Placement.IFIX && visible);
    }

    void revealDestination() {
        Placement target = destination();
        if (target == null) {
            return;
        }
        if (target == Placement.IREG) {
            showIreg = true;
        } else {
            visible = true;
        }
        ceiling = Math.max(ceiling, lift);
    }

    ObjectEntry hit(float x, float y) {
        if (cachedCeiling < 0) {
            return null;
        }
        for (int i = ordered.size() - 1; i >= 0; i--) {
            ObjectEntry item = ordered.get(i);
            if (!(visible && item instanceof Item) && !(showIreg && item instanceof IregLayer.Item)) {
                continue;
            }
            Sprite s = art.sprite(item.shapeIndex, item.frameIndex);
            if (item.tz <= ceiling && s.contains((int) Math.floor(x) - origin(ChunkPalette.tileX(item), item.tz) + s.left,
                    (int) Math.floor(y) - origin(ChunkPalette.tileY(item), item.tz) + s.above)) {
                return item;
            }
        }
        return null;
    }

    boolean pick(float x, float y) {
        ObjectEntry item = hit(x, y);
        if (item == null) {
            return false;
        }
        Placement source = item.fixed ? Placement.IFIX : Placement.IREG;
        Placement mode = placement == Placement.AUTO && automatic(item.shapeIndex, art.kind(item.shapeIndex)) == source
                ? Placement.AUTO : source;
        int found = Arrays.binarySearch(mode == Placement.IREG ? movableShapes : allShapes, item.shapeIndex);
        if (found < 0) {
            return false;
        }
        selectLayer(mode);
        index = found;
        frame = item.frameIndex;
        lift = item.tz;
        return true;
    }

    boolean fits(int x, int y) {
        Sprite s = sprite();
        return x >= s.width - 1 && y >= s.depth - 1 && x < map.width * 16 && y < map.height * 16;
    }

    boolean edit(float px, float py, boolean erase, EditHistory history) {
        if (erase) {
            ObjectEntry target = hit(px, py);
            if (target == null) {
                return false;
            }
            if (target instanceof IregLayer.Item) {
                if (!movable.change((IregLayer.Item) target, null, history)) {
                    return false;
                }
            } else {
                Item item = (Item) target;
                int position = layer.remove(item);
                history.record(() -> layer.restore(item, position), () -> layer.remove(item));
            }
        } else {
            int x = tile(px, lift), y = tile(py, lift);
            if (!active() || !fits(x, y)) {
                return false;
            }
            if (destination() == Placement.IREG) {
                IregLayer.Item item = movable.create(null, shapes[index], frame, x, y, lift);
                if (!movable.change(null, item, history)) {
                    return false;
                }
            } else {
                Item item = new Item(x, y, lift, shapes[index], frame);
                if (!layer.add(item)) {
                    return false;
                }
                history.record(() -> layer.remove(item), () -> layer.add(item));
            }
        }
        cachedCeiling = -1;
        return true;
    }

    private static void draw(Batch batch, Sprite s, int x, int y, int z, float left, float top, float zoom) {
        float w = s.image.getRegionWidth() * zoom, h = s.image.getRegionHeight() * zoom;
        batch.draw(s.image, left + (origin(x, z) - s.left) * zoom,
                top - (origin(y, z) - s.above) * zoom - h, w, h);
    }

    void render(Batch batch, float left, float top, float panX, float panY, float w, float h, float zoom, boolean scenery) {
        if (!visible && !showIreg && !scenery) {
            return;
        }
        order(panX / zoom, panY / zoom, w / zoom, h / zoom, scenery);
        for (ObjectEntry item : ordered) {
            draw(batch, art.sprite(item.shapeIndex, item.frameIndex), ChunkPalette.tileX(item), ChunkPalette.tileY(item), item.tz,
                    left - panX, top + panY, zoom);
        }
    }

    void preview(Batch batch, TextureRegion white, float px, float py, float left, float top, float zoom) {
        int x = tile(px, lift), y = tile(py, lift);
        Sprite s = sprite();
        boolean valid = fits(x, y);
        float right = left + ((x + 1) * 8 - lift * 4) * zoom;
        float bottom = top - ((y + 1) * 8 - lift * 4) * zoom;
        float w = s.width * 8 * zoom, h = s.depth * 8 * zoom;
        batch.setColor(1, 1, 1, .65f);
        draw(batch, s, x, y, lift, left, top, zoom);
        batch.setColor(valid ? (destination() == Placement.IFIX ? Color.CYAN : Color.YELLOW) : Color.SCARLET);
        batch.draw(white, right - w, bottom, w, 1);
        batch.draw(white, right - w, bottom + h - 1, w, 1);
        batch.draw(white, right - w, bottom, 1, h);
        batch.draw(white, right - 1, bottom, 1, h);
        batch.setColor(Color.WHITE);
    }

    void highlight(Batch batch, ObjectEntry item, float left, float top, float zoom) {
        Sprite s = art.sprite(item.shapeIndex, item.frameIndex);
        int radius = Math.max(1, Math.round(1.5f / zoom));
        TextureRegion outline = art.outline(s, radius);
        float x = left + (origin(ChunkPalette.tileX(item), item.tz) - s.left - radius) * zoom;
        float y = top - (origin(ChunkPalette.tileY(item), item.tz) - s.above - radius) * zoom;
        batch.setColor(item.fixed ? Color.CYAN : Color.YELLOW);
        batch.draw(outline, x, y - outline.getRegionHeight() * zoom,
                outline.getRegionWidth() * zoom, outline.getRegionHeight() * zoom);
        batch.setColor(Color.WHITE);
    }
}
