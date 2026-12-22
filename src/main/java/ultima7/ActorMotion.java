package ultima7;

import ultima7.GameData.Chunk;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;

final class ActorMotion {

    private static final int[] WALK = {1, 0, 2, 0};
    final ObjectEntry actor;
    private final WorldCollision world;
    private int phase;

    ActorMotion(WorldCollision world, ObjectEntry actor) {
        this.world = world;
        this.actor = actor;
    }

    static int x(ObjectEntry a) {
        return a.currentChunk == null ? a.tx : (a.currentChunk.sx * GameData.CHUNKS_PER_REGION
                + a.currentChunk.cx) * GameData.TILES_PER_CHUNK + a.tx;
    }

    static int y(ObjectEntry a) {
        return a.currentChunk == null ? a.ty : (a.currentChunk.sy * GameData.CHUNKS_PER_REGION
                + a.currentChunk.cy) * GameData.TILES_PER_CHUNK + a.ty;
    }

    static Direction direction(int dx, int dy) {
        for (Direction d : Direction.values()) {
            if (d.dx == Integer.signum(dx) && d.dy == Integer.signum(dy)) {
                return d;
            }
        }
        return Direction.SOUTH;
    }

    boolean frame(int index) {
        ShapeRecord r = world.record(actor.shapeIndex);
        if (r == null || r.frames == null || r.frames.length == 0) {
            return false;
        }
        int base = index >= 0 && index < r.frames.length ? index : index >= 0 && index < 64 && (index & 32) != 0 ? index & 31 : -1;
        if (base < 0 || base >= r.frames.length || r.frames[base] == null) {
            return false;
        }
        actor.frameIndex = index;
        actor.frame = r.frame(index);
        return true;
    }

    void schedulePose(int facing, int pose) {
        // Original shapes can have transparent placeholders, e.g. Rudyom at his cauldron.
        if (!frame(facing + pose) || !actor.frame.hasVisiblePixels()) {
            frame(facing);
        }
    }

    void combatPose(int facing, int pose) {
        if (frame(facing + pose) && actor.frame.hasVisiblePixels()) {
            return;
        }
        if (pose >= 4 && pose <= 9 && frame(facing + (pose < 7 ? pose + 3 : pose - 3))
                && actor.frame.hasVisiblePixels()) {
            return;
        }
        frame(facing);
    }

    void face(int x, int y) {
        if (x != x(actor) || y != y(actor)) {
            frame(PlayerMovement.standingFrame(direction(x - x(actor), y - y(actor))));
        }
        phase = 0;
    }

    void stand() {
        frame(actor.frameIndex & 48);
        phase = 0;
    }

    boolean move(int x, int y, int lift) {
        Chunk next = world.chunkAt(x / 16, y / 16);
        if (x < 0 || y < 0 || x >= GameData.MAP_TILE_WIDTH || y >= GameData.MAP_TILE_HEIGHT || next == null) {
            return false;
        }
        if (actor.currentChunk != next) {
            if (actor.currentChunk != null) {
                actor.currentChunk.objects.removeIf(o -> o == actor);
            }
            next.objects.add(actor);
            actor.currentChunk = next;
        }
        actor.tx = x % 16;
        actor.ty = y % 16;
        actor.tz = lift;
        return true;
    }

    int walkingLift(int fromX, int fromY, int lift, int x, int y, ObjectEntry door) {
        int frame = PlayerMovement.standingFrame(direction(x - fromX, y - fromY));
        if (x != fromX && y != fromY && (footprintLift(x, fromY, lift, frame, door) < 0 || footprintLift(fromX, y, lift, frame, door) < 0)) {
            return -1;
        }
        return footprintLift(x, y, lift, frame, door);
    }

    int footprintLift(int x, int y, int lift, int frame, ObjectEntry door) {
        ShapeRecord r = world.record(actor.shapeIndex);
        if (r == null) {
            return -1;
        }
        int height = Math.max(1, r.get3dHeight());
        int dest = world.findWalkingLift(x, y, lift, height, actor, door);
        if (dest < 0) {
            return -1;
        }
        for (int yy = y - r.get3dYtiles(frame) + 1; yy <= y; yy++) {
            for (int xx = x - r.get3dXtiles(frame) + 1; xx <= x; xx++) {
                if (world.findWalkingLift(xx, yy, lift, height, actor, door) != dest) {
                    return -1;
                }
            }
        }
        return dest;
    }

    boolean step(int x, int y, int lift) {
        int dx = x - x(actor), dy = y - y(actor);
        if (Math.abs(dx) > 1 || Math.abs(dy) > 1 || dx == 0 && dy == 0) {
            return false;
        }
        int actual = walkingLift(x(actor), y(actor), actor.tz, x, y, null);
        if (actual < 0 && lift == actor.tz && world.passActor(actor, x(actor), y(actor), lift, x, y, true)) {
            actual = lift;
        }
        if (actual != lift || !move(x, y, lift)) {
            stand();
            return false;
        }
        int facing = PlayerMovement.standingFrame(direction(dx, dy));
        if (!frame(facing + WALK[phase])) {
            frame(facing);
        }
        phase = (phase + 1) % WALK.length;
        return true;
    }
}
