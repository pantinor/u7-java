package ultima7;

import java.util.BitSet;
import java.util.List;
import ultima7.Constants.Chunk;
import ultima7.Constants.ObjectEntry;
import ultima7.Constants.Record;
import ultima7.Constants.Region;
import ultima7.Constants.Shape;

public final class WorldCollision {

    public static final int MAX_LIFT = 255;
    private final Region[][] regions;
    private final List<Record> records;

    public WorldCollision(Region[][] regions, List<Record> records) {
        this.regions = regions;
        this.records = records;
    }

    public int findWalkingLift(int x, int y, int currentLift, int actorHeight) {
        return findWalkingLift(x, y, currentLift, actorHeight, null);
    }

    int findWalkingLift(int x, int y, int currentLift, int actorHeight, ObjectEntry actor) {
        return findWalkingLift(x, y, currentLift, actorHeight, actor, null);
    }

    int findWalkingLift(int x, int y, int currentLift, int actorHeight, ObjectEntry actor, ObjectEntry ignoredDoor) {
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

        BitSet blocked = blockedAt(x, y, actor, ignoredDoor);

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

    public int lowestBlockedLift(int x, int y, int minLift) {
        if (x < 0 || y < 0 || x >= Constants.MAP_TILE_WIDTH || y >= Constants.MAP_TILE_HEIGHT
                || minLift < 0 || minLift > MAX_LIFT || chunkAt(x / 16, y / 16) == null) {
            return -1;
        }
        int blocked = blockedAt(x, y, null).nextSetBit(minLift);
        return blocked <= MAX_LIFT ? blocked : -1;
    }

    private BitSet blockedAt(int x, int y, ObjectEntry ignore) {
        return blockedAt(x, y, ignore, null);
    }

    private BitSet blockedAt(int x, int y, ObjectEntry ignore, ObjectEntry secondIgnore) {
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
                    if (object == ignore || object == secondIgnore) {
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

    int findItemDropLift(ObjectEntry item, int x, int y, int preferredLift) {
        Record info = item == null ? null : record(item.shapeIndex);
        if (info == null || preferredLift < 0 || preferredLift > MAX_LIFT) {
            return -1;
        }
        int xs = info.get3dXtiles(item.frameIndex), ys = info.get3dYtiles(item.frameIndex);
        int height = Math.max(1, info.get3dHeight());
        for (int lift = Math.min(MAX_LIFT - height, preferredLift + 4); lift >= Math.max(0, preferredLift - 4); lift--) {
            boolean valid = true;
            for (int ty = y - ys + 1; ty <= y && valid; ty++) {
                for (int tx = x - xs + 1; tx <= x; tx++) {
                    Chunk chunk = chunkAt(tx / 16, ty / 16);
                    if (tx < 0 || ty < 0 || tx >= Constants.MAP_TILE_WIDTH || ty >= Constants.MAP_TILE_HEIGHT
                            || chunk == null || chunk.shapes == null) {
                        valid = false;
                        break;
                    }
                    Shape ground = chunk.shapes[ty % 16][tx % 16];
                    Record terrain = ground == null ? null : record(ground.shapeIndex);
                    if (terrain == null || lift == 0 && (terrain.isWater() || terrain.isSolid())) {
                        valid = false;
                        break;
                    }
                    BitSet blocked = blockedAt(tx, ty, item);
                    if (!hasHeadroom(blocked, lift, height) || lift > 0 && !blocked.get(lift - 1)) {
                        valid = false;
                        break;
                    }
                }
            }
            if (valid) {
                return lift;
            }
        }
        return -1;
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
