package ultima7;

import java.util.BitSet;
import ultima7.GameData.Chunk;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;

final class NavigationMap {

    private static final int SIDE = GameData.TILES_PER_CHUNK;
    private static final int AREA = SIDE * SIDE;
    private static final int COUNT = GameData.MAP_TILE_WIDTH / SIDE;

    private static final class ChunkData {

        final BitSet groundBlocked = new BitSet(AREA);
        final BitSet solids = new BitSet();

        boolean blocked(int tile, int z) {
            return z >= 0 && solids.get(z * AREA + tile);
        }
    }

    private final ChunkData[][] chunks = new ChunkData[COUNT][COUNT];

    NavigationMap(WorldCollision world) {
        for (int cy = 0; cy < COUNT; cy++) {
            for (int cx = 0; cx < COUNT; cx++) {
                Chunk chunk = world.chunkAt(cx, cy);
                if (chunk == null || chunk.shapes == null) {
                    continue;
                }
                ChunkData data = new ChunkData();
                chunks[cy][cx] = data;
                for (int y = 0; y < SIDE; y++) {
                    for (int x = 0; x < SIDE; x++) {
                        GameData.Shape tile = chunk.shapes[y][x];
                        ShapeRecord r = tile == null ? null : world.record(tile.shapeIndex);
                        if (r == null || r.isWater() || r.isSolid()) {
                            data.groundBlocked.set(y * SIDE + x);
                        }
                    }
                }
                for (ObjectEntry o : chunk.objects) {
                    if (!o.fixed || o.npc != null || o.corpse || o.defeated) {
                        continue;
                    }
                    ShapeRecord r = world.record(o.shapeIndex);
                    if (r == null || !r.isSolid() || r.isDoor()) {
                        continue;
                    }
                    int ax = cx * SIDE + o.tx, ay = cy * SIDE + o.ty;
                    for (int y = ay; y > ay - r.get3dYtiles(o.frameIndex); y--) {
                        for (int x = ax; x > ax - r.get3dXtiles(o.frameIndex); x--) {
                            if (x < 0 || y < 0) {
                                continue;
                            }
                            ChunkData owner = chunks[y / SIDE][x / SIDE];
                            if (owner == null) {
                                continue;
                            }
                            for (int z = o.tz; z < o.tz + r.get3dHeight(); z++) {
                                owner.solids.set(z * AREA + (y % SIDE) * SIDE + x % SIDE);
                            }
                        }
                    }
                }
            }
        }
    }

    private int lift(int x, int y, int z, int height) {
        if (x < 0 || y < 0 || x >= GameData.MAP_TILE_WIDTH || y >= GameData.MAP_TILE_HEIGHT) {
            return -1;
        }
        ChunkData data = chunks[y / SIDE][x / SIDE];
        if (data == null) {
            return -1;
        }
        int tile = (y % SIDE) * SIDE + x % SIDE;
        if (data.blocked(tile, z)) {
            z++;
        } else if (z > 0 && !data.blocked(tile, z - 1)) {
            z--;
        }
        if (z == 0 ? data.groundBlocked.get(tile) : !data.blocked(tile, z - 1)) {
            return -1;
        }
        for (int i = 0; i < height; i++) {
            if (data.blocked(tile, z + i)) {
                return -1;
            }
        }
        return z;
    }

    int walkingLift(NpcTaskExecutor.Request actor, int fromX, int fromY, int z, int x, int y) {
        boolean rotated = (PlayerMovement.standingFrame(ActorMotion.direction(x - fromX, y - fromY)) & 32) != 0;
        int width = rotated ? actor.depth : actor.width, depth = rotated ? actor.width : actor.depth;
        if (x != fromX && y != fromY && (footprint(x, fromY, z, width, depth, actor.height) < 0
                || footprint(fromX, y, z, width, depth, actor.height) < 0)) {
            return -1;
        }
        return footprint(x, y, z, width, depth, actor.height);
    }

    private int footprint(int x, int y, int z, int width, int depth, int height) {
        int dest = lift(x, y, z, height);
        if (dest < 0) {
            return -1;
        }
        for (int dy = 0; dy < depth; dy++) {
            for (int dx = 0; dx < width; dx++) {
                if ((dx != 0 || dy != 0) && lift(x - dx, y - dy, z, height) != dest) {
                    return -1;
                }
            }
        }
        return dest;
    }
}
