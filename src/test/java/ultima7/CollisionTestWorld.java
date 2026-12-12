package ultima7;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import ultima7.GameData.Chunk;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import ultima7.GameData.Region;
import ultima7.GameData.Shape;

final class CollisionTestWorld {
    final Region[][] regions = new Region[12][12];
    final List<ShapeRecord> records = new ArrayList<>();
    final WorldCollision collision = new WorldCollision(regions, records);

    CollisionTestWorld() {
        shape(0, false, false, 1, 1, 0);
    }

    ShapeRecord shape(int id, boolean solid, boolean water, int xs, int ys, int zs) {
        ShapeRecord record = new ShapeRecord(id, 0, 0, new byte[0]);
        record.tfa[0] = (solid ? 8 : 0) | (water ? 16 : 0) | (zs << 5);
        record.dims = new int[]{xs, ys, zs};
        while (records.size() <= id) {
            records.add(null);
        }
        records.set(id, record);
        return record;
    }

    Chunk chunk(int x, int y) {
        int sx = x / 256;
        int sy = y / 256;
        if (regions[sy][sx] == null) {
            regions[sy][sx] = new Region(sy * 12 + sx);
        }
        int cx = x / 16 % 16;
        int cy = y / 16 % 16;
        Chunk chunk = regions[sy][sx].chunks[cy][cx];
        if (chunk == null) {
            Shape[][] tiles = new Shape[16][16];
            for (Shape[] row : tiles) {
                Arrays.fill(row, new Shape(0, 0));
            }
            chunk = new Chunk(sx, sy, cx, cy, 0, tiles);
            regions[sy][sx].chunks[cy][cx] = chunk;
        }
        return chunk;
    }

    void terrain(int x, int y, int shape) {
        chunk(x, y).shapes[y % 16][x % 16] = new Shape(shape, 0);
    }

    ObjectEntry object(int shape, int x, int y, int lift) {
        ObjectEntry object = new ObjectEntry();
        object.shapeIndex = shape;
        object.tx = x % 16;
        object.ty = y % 16;
        object.tz = lift;
        object.currentChunk = chunk(x, y);
        object.currentChunk.objects.add(object);
        ShapeRecord info = records.get(shape);
        for (int ty = Math.max(0, y - info.dims[1] + 1); ty <= y; ty++) {
            for (int tx = Math.max(0, x - info.dims[0] + 1); tx <= x; tx++) {
                chunk(tx, ty);
            }
        }
        return object;
    }

    PlayerMovement walker(int x, int y, int lift) {
        chunk(x, y);
        PlayerMovement walker = new PlayerMovement(collision, 4);
        walker.setPosition(x, y, lift);
        return walker;
    }
}
