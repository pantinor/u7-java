package ultima7;

import java.util.BitSet;
import java.util.List;
import ultima7.Constants.Chunk;
import ultima7.Constants.ObjectEntry;
import ultima7.Constants.Record;
import ultima7.Constants.Region;
import ultima7.Constants.Shape;

/**
 * Walking collision rules based on Exult's Chunk_cache::is_blocked.
 */
public final class WorldCollision {

    public static final int MAX_LIFT = 255;
    private final Region[][] regions;
    private final List<Record> records;

    public WorldCollision(Region[][] regions, List<Record> records) {
        this.regions = regions;
        this.records = records;
    }

    /**
     * Return the destination lift for a one-tile walker, or -1 when blocked.
     */
    public int findWalkingLift(int x, int y, int currentLift, int actorHeight) {
        return findWalkingLift(x, y, currentLift, actorHeight, null);
    }

    int findWalkingLift(int x, int y, int currentLift, int actorHeight, ObjectEntry actor) {
        if (actorHeight <= 0) {
            throw new IllegalArgumentException("Actor height must be positive");
        }
        Chunk chunk = chunkAt(x / 16, y / 16);
        if (x < 0 || y < 0 || x >= Constants.MAP_TILE_WIDTH || y >= Constants.MAP_TILE_HEIGHT
                || currentLift < 0 || currentLift > MAX_LIFT || chunk == null || chunk.shapes == null) {
            return -1;
        }
        Shape tile = chunk.shapes[y % 16][x % 16];
        Record terrain = tile == null ? null : record(tile.shapeIndex);
        if (terrain == null) {
            return -1;
        }

        BitSet blocked = blockedAt(x, y, actor);

        int lift = currentLift;
        int maxLift = Math.min(MAX_LIFT, currentLift + 1);
        while (lift <= maxLift && !hasHeadroom(blocked, lift, actorHeight)) {
            lift++;
        }
        if (lift > maxLift) {
            lift = blocked.previousSetBit(currentLift - 1) + 1;
            if (lift >= currentLift || !hasHeadroom(blocked, lift, actorHeight)) {
                return -1;
            }
        }
        if (lift <= currentLift) {
            // Walking needs support: settle onto the highest solid level below us.
            lift = blocked.previousSetBit(currentLift - 1) + 1;
            if (currentLift - lift > 1 || !hasHeadroom(blocked, lift, actorHeight)) {
                return -1;
            }
        }
        if (lift == 0 && (terrain.isWater() || terrain.isSolid())) {
            return -1;
        }
        return lift;
    }

    /**
     * Lowest occupied lift at or above minLift, or -1. Uses the same volumes as
     * walking.
     */
    public int lowestBlockedLift(int x, int y, int minLift) {
        if (x < 0 || y < 0 || x >= Constants.MAP_TILE_WIDTH || y >= Constants.MAP_TILE_HEIGHT
                || minLift < 0 || minLift > MAX_LIFT || chunkAt(x / 16, y / 16) == null) {
            return -1;
        }
        int blocked = blockedAt(x, y, null).nextSetBit(minLift);
        return blocked <= MAX_LIFT ? blocked : -1;
    }

    private BitSet blockedAt(int x, int y, ObjectEntry ignore) {
        BitSet blocked = new BitSet();
        // TFA footprints extend northwest from their anchor, at most eight tiles.
        // Objects in the east/south adjacent chunks can therefore cover this tile.
        for (int cy = y / 16; cy <= y / 16 + 1; cy++) {
            for (int cx = x / 16; cx <= x / 16 + 1; cx++) {
                Chunk owner = chunkAt(cx, cy);
                if (owner == null) {
                    continue;
                }
                for (ObjectEntry object : owner.objects) {
                    if (object == ignore) {
                        continue;
                    }
                    Record shape = record(object.shapeIndex);
                    if (shape == null || !shape.isSolid() || shape.get3dHeight() == 0) {
                        continue;
                    }
                    int anchorX = cx * 16 + object.tx;
                    int anchorY = cy * 16 + object.ty;
                    if (x <= anchorX && x > anchorX - shape.get3dXtiles(object.frameIndex)
                            && y <= anchorY && y > anchorY - shape.get3dYtiles(object.frameIndex)) {
                        blocked.set(object.tz, object.tz + shape.get3dHeight());
                    }
                }
            }
        }

        return blocked;
    }

    boolean clearOfObjects(int x, int y, int lift, int height, ObjectEntry ignore) {
        return chunkAt(x / 16, y / 16) != null && hasHeadroom(blockedAt(x, y, ignore), lift, height);
    }

    private static boolean hasHeadroom(BitSet blocked, int lift, int height) {
        int obstacle = blocked.nextSetBit(lift);
        return obstacle < 0 || obstacle >= lift + height;
    }

    Record record(int shape) {
        return shape >= 0 && shape < records.size() ? records.get(shape) : null;
    }

    Chunk chunkAt(int cx, int cy) {
        if (cx < 0 || cy < 0 || cy / 16 >= regions.length || regions[cy / 16] == null
                || cx / 16 >= regions[cy / 16].length) {
            return null;
        }
        Region region = regions[cy / 16][cx / 16];
        return region == null ? null : region.chunks[cy % 16][cx % 16];
    }
}
