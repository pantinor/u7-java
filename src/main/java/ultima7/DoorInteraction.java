package ultima7;

import ultima7.GameData.Chunk;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;

public final class DoorInteraction {

    public enum Result {
        OPENED("Door opened"), CLOSED("Door closed"), LOCKED("Door is locked"),
        MAGIC_LOCKED("Door is magically locked"), BLOCKED("Doorway is blocked"),
        NO_DOOR("No door nearby"), UNSUPPORTED("This door needs a special mechanism");

        public final String message;

        Result(String message) {
            this.message = message;
        }
    }

    private final WorldCollision world;
    private final UsecodeWorld party;

    DoorInteraction(WorldCollision world, UsecodeWorld party) {
        this.world = world;
        this.party = party;
    }

    static int pairedShape(int shape) {
        switch (shape) {
            case 270:
                return 376;
            case 376:
                return 270;
            case 432:
                return 433;
            case 433:
                return 432;
            default:
                return -1;
        }
    }

    public Result toggleNearest(int x, int y, int lift, int actorHeight) {
        ObjectEntry door = null;
        int bestScore = Integer.MAX_VALUE;
        for (int cy = y / 16 - 1; cy <= y / 16 + 1; cy++) {
            for (int cx = x / 16 - 1; cx <= x / 16 + 1; cx++) {
                Chunk chunk = world.chunkAt(cx, cy);
                if (chunk == null) {
                    continue;
                }
                for (ObjectEntry object : chunk.objects) {
                    ShapeRecord info = world.record(object.shapeIndex);
                    if (info == null || !info.isDoor() || Math.abs(object.tz - lift) > 1) {
                        continue;
                    }
                    int anchorX = cx * 16 + object.tx;
                    int anchorY = cy * 16 + object.ty;
                    int distance = distanceToFootprint(x, y, anchorX, anchorY, info, object.frameIndex);
                    ShapeRecord paired = world.record(pairedShape(object.shapeIndex));
                    if (paired != null) {
                        // Keep the same doorway reachable after its panel swings away.
                        distance = Math.min(distance, distanceToFootprint(x, y, anchorX, anchorY, paired, object.frameIndex));
                    }
                    int score = distance * 100 + Math.abs(anchorX - x) + Math.abs(anchorY - y);
                    if (distance <= 1 && score < bestScore) {
                        bestScore = score;
                        door = object;
                    }
                }
            }
        }
        if (door == null) {
            return Result.NO_DOOR;
        }
        return toggle(door, x, y, lift, actorHeight);
    }

    Result toggle(ObjectEntry door, int x, int y, int lift, int actorHeight) {
        int state = door.frameIndex % 4;
        if (state == 2) {
            if (party == null || !party.unlock(door)) return Result.LOCKED;
            state = door.frameIndex % 4;
        }
        if (state == 3) {
            return Result.MAGIC_LOCKED;
        }
        int targetShape = pairedShape(door.shapeIndex);
        ShapeRecord target = world.record(targetShape);
        int targetFrame = door.frameIndex ^ 1;
        if (target == null || target.frames == null || targetFrame >= target.frames.length) {
            return Result.UNSUPPORTED;
        }
        int anchorX = door.currentChunk.sx * 256 + door.currentChunk.cx * 16 + door.tx;
        int anchorY = door.currentChunk.sy * 256 + door.currentChunk.cy * 16 + door.ty;
        int xmin = anchorX - target.get3dXtiles(targetFrame) + 1;
        int ymin = anchorY - target.get3dYtiles(targetFrame) + 1;
        for (int ty = ymin; ty <= anchorY; ty++) {
            for (int tx = xmin; tx <= anchorX; tx++) {
                if (tx == x && ty == y && lift < door.tz + target.get3dHeight() && door.tz < lift + actorHeight) {
                    return Result.BLOCKED;
                }
                if (state == 1 && !world.clearOfObjects(tx, ty, door.tz, target.get3dHeight(), door)) {
                    return Result.BLOCKED;
                }
            }
        }
        door.shapeIndex = targetShape;
        door.frameIndex = targetFrame;
        door.frame = target.frames[targetFrame];
        return state == 0 ? Result.OPENED : Result.CLOSED;
    }

    private static int distanceToFootprint(int x, int y, int anchorX, int anchorY, ShapeRecord shape, int frame) {
        int dx = Math.max(Math.max(anchorX - shape.get3dXtiles(frame) + 1 - x, x - anchorX), 0);
        int dy = Math.max(Math.max(anchorY - shape.get3dYtiles(frame) + 1 - y, y - anchorY), 0);
        return Math.max(dx, dy);
    }
}
