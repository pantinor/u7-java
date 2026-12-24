package ultima7;

import java.util.BitSet;
import java.util.List;
import java.util.function.Consumer;
import ultima7.GameData.Chunk;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import ultima7.GameData.Region;
import ultima7.GameData.Shape;

public final class WorldCollision {

    public static final int MAX_LIFT = 255;
    private static final int GRAB_RANGE = 5;
    private final Region[][] regions;
    private final List<ShapeRecord> records;
    private NpcSimulation simulation;
    private Consumer<ObjectEntry> onPlacement;
    interface Departure {
        void leaving(ObjectEntry item, int toX, int toY, int toLift);
    }
    private Departure onDeparture;

    void onDeparture(Departure listener) {
        onDeparture = listener;
    }

    void itemLeaving(ObjectEntry item, int x, int y, int lift) {
        if (onDeparture != null && item.currentChunk != null) {
            onDeparture.leaving(item, x, y, lift);
        }
    }

    void onPlacement(Consumer<ObjectEntry> listener) {
        onPlacement = listener;
    }

    void itemPlaced(ObjectEntry item) {
        if (onPlacement != null) {
            onPlacement.accept(item);
        }
    }

    void bindSimulation(NpcSimulation simulation) {
        this.simulation = simulation;
    }

    // Path searches only probe. Actual steps repeat the checks against current positions.
    boolean passActor(ObjectEntry mover, int fromX, int fromY, int lift, int x, int y, boolean commit) {
        if (simulation == null || mover == null || mover.npc == null || x < 0 || y < 0
                || Math.max(Math.abs(fromX - x), Math.abs(fromY - y)) != 1) {
            return false;
        }
        Chunk chunk = chunkAt(x / 16, y / 16);
        if (chunk == null) {
            return false;
        }
        for (ObjectEntry other : chunk.objects) {
            if (other == mover || other.npc == null || other.tz != lift || other.tx != x % 16 || other.ty != y % 16
                    || other.hidden || other.defeated || !record(other.shapeIndex).isSolid()) {
                continue;
            }
            return simulation.makeRoom(mover, other, fromX, fromY, lift, commit);
        }
        return false;
    }

    public WorldCollision(Region[][] regions, List<ShapeRecord> records) {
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
        if (x < 0 || y < 0 || x >= GameData.MAP_TILE_WIDTH || y >= GameData.MAP_TILE_HEIGHT
                || currentLift < 0 || currentLift > MAX_LIFT || chunk == null || chunk.shapes == null) {
            return -1;
        }
        Shape tile = chunk.shapes[y % 16][x % 16];
        ShapeRecord terrain = tile == null ? null : record(tile.shapeIndex);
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
        MonsterData monster = actor != null && actor.npc != null && actor.npc.generated()
                ? record(actor.shapeIndex).monster : null;
        // A deck or a low quay is solid support for walkers, not water for swimmers.
        if (lift > 0 && monster != null && monster.swimOnly()) {
            return -1;
        }
        if (lift == 0) {
            int modes = monster == null || monster.stationary() ? MonsterData.WALK : monster.movement;
            int required = terrain.isWater() ? MonsterData.SWIM : MonsterData.WALK;
            // BG ocean tiles carry both SOLID and WATER. SOLID blocks walkers, not swimmers.
            if ((modes & (required | MonsterData.FLY | MonsterData.ETHEREAL)) == 0
                    || terrain.isSolid() && (modes & (MonsterData.SWIM | MonsterData.FLY | MonsterData.ETHEREAL)) == 0) {
                return -1;
            }
        }
        return lift;
    }

    public int lowestBlockedLift(int x, int y, int minLift) {
        if (x < 0 || y < 0 || x >= GameData.MAP_TILE_WIDTH || y >= GameData.MAP_TILE_HEIGHT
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
        return blockedAt(x, y, ignore, secondIgnore, false);
    }

    private BitSet blockedAt(int x, int y, ObjectEntry ignore, ObjectEntry secondIgnore, boolean reaching) {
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
                    if (object == ignore || object == secondIgnore || object.defeated || object.corpse
                            || object.hidden && object.npc != null) {
                        continue;
                    }
                    ShapeRecord shape = record(object.shapeIndex);
                    if (shape == null || !shape.isSolid() || shape.get3dHeight() == 0) {
                        continue;
                    }

                    if (reaching && (object.npc != null || Inventory.movable(object, shape))) {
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

    boolean canReach(ObjectEntry actor, ObjectEntry target) {
        return canReach(actor, target, false);
    }

    boolean canReachControl(ObjectEntry actor, ObjectEntry target) {
        return canReach(actor, target, true);
    }

    private boolean canReach(ObjectEntry actor, ObjectEntry target, boolean wallMounted) {
        if (actor == null || actor.currentChunk == null || target == null || target.currentChunk == null
                || target.owner != null || Math.abs(actor.tz - target.tz) > 5) {
            return false;
        }
        return canReachAt(actor, target, ActorMotion.x(target), ActorMotion.y(target), target.tz, wallMounted, GRAB_RANGE);
    }

    boolean canSeeActor(ObjectEntry actor, ObjectEntry target, int range) {
        return canSeeActorFrom(actor, target, range, ActorMotion.x(actor), ActorMotion.y(actor), actor.tz);
    }

    boolean canSeeActorFrom(ObjectEntry actor, ObjectEntry target, int range, int x, int y, int z) {
        int height = record(target.shapeIndex).get3dHeight();
        return canReachFrom(actor, x, y, z, target, ActorMotion.x(target), ActorMotion.y(target),
                target.tz + Math.max(0, height - 1), false, range);
    }

    boolean canPlace(ObjectEntry actor, ObjectEntry item, int x, int y, int lift) {
        return Math.abs(actor.tz - lift) <= 5 && canReachAt(actor, item, x, y, lift, false, GRAB_RANGE);
    }

    private boolean canReachAt(ObjectEntry actor, ObjectEntry target, int tx, int ty, int targetLift, boolean wallMounted, int range) {
        return canReachFrom(actor, ActorMotion.x(actor), ActorMotion.y(actor), actor.tz, target, tx, ty, targetLift, wallMounted, range);
    }

    private boolean canReachFrom(ObjectEntry actor, int ax, int ay, int az, ObjectEntry target,
            int tx, int ty, int targetLift, boolean wallMounted, int range) {
        ShapeRecord body = record(actor.shapeIndex), item = record(target.shapeIndex);
        if (body == null || item == null) {
            return false;
        }

        // Tile anchors are the southeast corners. Measure from the closest edges.
        int x = Math.min(ax, Math.max(tx, ax - body.get3dXtiles(actor.frameIndex) + 1));
        int y = Math.min(ay, Math.max(ty, ay - body.get3dYtiles(actor.frameIndex) + 1));
        int endX = Math.min(tx, Math.max(x, tx - item.get3dXtiles(target.frameIndex) + 1));
        int endY = Math.min(ty, Math.max(y, ty - item.get3dYtiles(target.frameIndex) + 1));
        int dx = endX - x, dy = endY - y;
        if (Math.max(Math.abs(dx), Math.abs(dy)) > range) {
            return false;
        }

        // Trace from shoulder height to the item, including vertical obstructions.
        int z = az + Math.max(0, body.get3dHeight() - 1);
        return clearFlight(actor, target, x, y, z, endX, endY, targetLift, wallMounted);
    }

    // Untargeted script missiles can strike the first solid footprint along the ray.
    ObjectEntry missileContact(ObjectEntry source, int x, int y, int lift) {
        if (x < 0 || y < 0) {
            return null;
        }
        for (int cy = y / 16; cy <= y / 16 + 1; cy++) {
            for (int cx = x / 16; cx <= x / 16 + 1; cx++) {
                Chunk chunk = chunkAt(cx, cy);
                if (chunk == null) {
                    continue;
                }
                for (ObjectEntry o : chunk.objects) {
                    if (o == source || o.hidden || o.defeated || o.corpse || o.egg != null) {
                        continue;
                    }
                    ShapeRecord shape = record(o.shapeIndex);
                    if (shape == null || !shape.isSolid() && o.npc == null && o.shapeIndex != 704) {
                        continue;
                    }
                    int dx = ActorMotion.x(o) - x, dy = ActorMotion.y(o) - y;
                    if (dx >= 0 && dx < shape.get3dXtiles(o.frameIndex)
                            && dy >= 0 && dy < shape.get3dYtiles(o.frameIndex)
                            && lift >= o.tz && lift < o.tz + shape.get3dHeight()) {
                        return o;
                    }
                }
            }
        }
        return null;
    }

    boolean clearFlight(ObjectEntry actor, ObjectEntry target, int x, int y, int z,
            int endX, int endY, int targetLift, boolean wallMounted) {
        int dx = endX - x, dy = endY - y;
        int dz = targetLift - z;
        int steps = Math.max(Math.max(Math.abs(dx), Math.abs(dy)), Math.abs(dz));
        int previousX = x, previousY = y;
        for (int i = 1; i <= steps; i++) {
            float fraction = (float) i / steps;
            int px = Math.round(x + dx * fraction), py = Math.round(y + dy * fraction);
            int lift = Math.round(z + dz * fraction);
            // A mounted control can occupy the solid tile of its supporting wall.
            if ((!wallMounted || px != endX || py != endY)
                    && blockedAt(px, py, actor, target, true).get(lift)) {
                return false;
            }
            if (px != previousX && py != previousY
                    && blockedAt(px, previousY, actor, target, true).get(lift)
                    && blockedAt(previousX, py, actor, target, true).get(lift)) {
                return false;
            }
            previousX = px;
            previousY = py;
        }
        return true;
    }

    boolean clearOfObjects(int x, int y, int lift, int height, ObjectEntry ignore) {
        return chunkAt(x / 16, y / 16) != null && hasHeadroom(blockedAt(x, y, ignore), lift, height);
    }

    // A nearby character or movable item cannot support an automatically placed drop.
    boolean stableSurface(int x, int y, int lift) {
        return lift == 0 || lift > 0 && blockedAt(x, y, null, null, true).get(lift - 1);
    }

    int findItemDropLift(ObjectEntry item, int x, int y, int preferredLift) {
        if (preferredLift < 0 || preferredLift > MAX_LIFT) return -1;
        return findItemDropLift(item, x, y, preferredLift - 4, preferredLift + 4);
    }

    int findItemDropLift(ObjectEntry item, int x, int y, int minLift, int maxLift) {
        ShapeRecord info = item == null ? null : record(item.shapeIndex);
        if (info == null) {
            return -1;
        }
        int xs = info.get3dXtiles(item.frameIndex), ys = info.get3dYtiles(item.frameIndex);
        int height = Math.max(1, info.get3dHeight());
        for (int lift = Math.min(MAX_LIFT - height, maxLift); lift >= Math.max(0, minLift); lift--) {
            boolean valid = true;
            for (int ty = y - ys + 1; ty <= y && valid; ty++) {
                for (int tx = x - xs + 1; tx <= x; tx++) {
                    Chunk chunk = chunkAt(tx / 16, ty / 16);
                    if (tx < 0 || ty < 0 || tx >= GameData.MAP_TILE_WIDTH || ty >= GameData.MAP_TILE_HEIGHT
                            || chunk == null || chunk.shapes == null) {
                        valid = false;
                        break;
                    }
                    Shape ground = chunk.shapes[ty % 16][tx % 16];
                    ShapeRecord terrain = ground == null ? null : record(ground.shapeIndex);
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

    ShapeRecord record(int shape) {
        return shape >= 0 && shape < records.size() ? records.get(shape) : null;
    }

    Chunk chunkAt(int cx, int cy) {
        return GameData.chunkAt(regions, cx, cy);
    }
}
