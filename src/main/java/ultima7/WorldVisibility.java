package ultima7;

import com.badlogic.gdx.math.Rectangle;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import ultima7.GameData.Chunk;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;

/**
 * Player-relative cutaways and Black Gate dungeon blackness. Never changes
 * world objects.
 */
public final class WorldVisibility {

    public static final int NO_CUTOFF = Integer.MAX_VALUE;
    private final WorldCollision world;
    private final Map<Integer, int[]> dungeonChunks = new HashMap<>();
    private int cutoffLift = NO_CUTOFF;
    private int dungeonLift;

    public WorldVisibility(WorldCollision world) {
        this.world = world;
    }

    /**
     * Call before each rendered frame so object edits, moving geometry and
     * teleports are observed.
     */
    public void update(int x, int y, int lift) {
        dungeonChunks.clear();
        // Exult's Map_chunk::is_roof probes four lifts above the actor's feet.
        int blocked = world.lowestBlockedLift(x, y, lift + 4);
        cutoffLift = blocked < 0 ? NO_CUTOFF : blocked;
        int ceiling = dungeonLiftAt(x, y);
        dungeonLift = ceiling > lift && ceiling >= cutoffLift ? ceiling : 0;
    }

    public int getCutoffLift() {
        return cutoffLift;
    }

    public int getDungeonLift() {
        return dungeonLift;
    }

    /**
     * A screen point in original, Y-down world pixels, projected at the dungeon
     * ceiling.
     */
    public boolean isMasked(float worldX, float worldY) {
        if (dungeonLift == 0) {
            return false;
        }
        int offset = dungeonLift * Constants.TILE_DIM / 2;
        return dungeonLiftAt((int) Math.floor((worldX + offset) / Constants.TILE_DIM),
                (int) Math.floor((worldY + offset) / Constants.TILE_DIM)) == 0;
    }

    /**
     * Horizontal black spans in original, Y-down world pixels; shared by
     * drawing and tests.
     */
    List<Rectangle> maskedSpans(Rectangle view) {
        List<Rectangle> spans = new ArrayList<>();
        if (dungeonLift == 0) {
            return spans;
        }
        int tile = Constants.TILE_DIM;
        int offset = dungeonLift * tile / 2;
        int x0 = (int) Math.floor((view.x + offset) / tile);
        int x1 = (int) Math.ceil((view.x + view.width + offset) / tile);
        int y0 = (int) Math.floor((view.y + offset) / tile);
        int y1 = (int) Math.ceil((view.y + view.height + offset) / tile);
        for (int y = y0; y < y1; y++) {
            int start = x0;
            for (int x = x0; x <= x1; x++) {
                if (x < x1 && dungeonLiftAt(x, y) == 0) {
                    continue;
                }
                if (x > start) {
                    spans.add(new Rectangle(start * tile - offset, y * tile - offset, (x - start) * tile, tile));
                }
                start = x + 1;
            }
        }
        return spans;
    }

    int dungeonLiftAt(int x, int y) {
        if (x < 0 || y < 0 || x >= Constants.MAP_TILE_WIDTH || y >= Constants.MAP_TILE_HEIGHT) {
            return 0;
        }
        int cx = x / 16;
        int cy = y / 16;
        int[] levels = dungeonChunks.computeIfAbsent(cy * 192 + cx, ignored -> dungeonLevels(cx, cy));
        return levels[(y % 16) * 16 + x % 16];
    }

    private int[] dungeonLevels(int cx, int cy) {
        int[] levels = new int[256];
        // A cap's southeast anchor can belong to an adjacent chunk.
        for (int ownerY = cy; ownerY <= cy + 1; ownerY++) {
            for (int ownerX = cx; ownerX <= cx + 1; ownerX++) {
                Chunk owner = world.chunkAt(ownerX, ownerY);
                if (owner == null) {
                    continue;
                }
                for (ObjectEntry object : owner.objects) {
                    ShapeRecord shape = world.record(object.shapeIndex);
                    if (!Shapes.isDungeonCeiling(object.shapeIndex) || shape == null || !shape.isBuilding()
                            || object.tz <= 0) {
                        continue;
                    }
                    int anchorX = ownerX * 16 + object.tx;
                    int anchorY = ownerY * 16 + object.ty;
                    int x0 = Math.max(cx * 16, anchorX - shape.get3dXtiles(object.frameIndex) + 1);
                    int y0 = Math.max(cy * 16, anchorY - shape.get3dYtiles(object.frameIndex) + 1);
                    int x1 = Math.min(cx * 16 + 15, anchorX);
                    int y1 = Math.min(cy * 16 + 15, anchorY);
                    for (int y = y0; y <= y1; y++) {
                        for (int x = x0; x <= x1; x++) {
                            int index = (y % 16) * 16 + x % 16;
                            levels[index] = Math.max(levels[index], object.tz);
                        }
                    }
                }
            }
        }
        return levels;
    }
}
