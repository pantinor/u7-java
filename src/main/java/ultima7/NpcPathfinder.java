package ultima7;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import ultima7.GameData.Chunk;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;

final class NpcPathfinder {

    static final int MAX_NODES = 2048;
    private static final Direction[] DIRECTIONS = Direction.values();

    static final class PathStep {

        final int x, y, z;

        PathStep(Node node) {
            x = node.x;
            y = node.y;
            z = node.z;
        }
    }

    static final class Node {

        final int x, y, z, cost, estimate;
        final Node previous;

        Node(int x, int y, int z, int cost, int estimate, Node previous) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.cost = cost;
            this.estimate = estimate;
            this.previous = previous;
        }
    }
    private ObjectEntry bed;
    private final WorldCollision world;
    private final ActorMotion motion;
    private final NavigationMap navigation;
    private final NpcTaskExecutor.Request request;
    private final int gx, gy, gz, tolerance, sx, sy;
    final boolean fromOffscreen;
    private final int radius;
    private int edgeIndex;
    private final PriorityQueue<Node> open = new PriorityQueue<>(Comparator.comparingInt((Node n) -> n.cost + n.estimate)
            .thenComparingInt(n -> n.estimate).thenComparingInt(n -> n.y).thenComparingInt(n -> n.x).thenComparingInt(n -> n.z));
    private final Map<Long, Integer> costs = new HashMap<>();
    boolean done;
    List<PathStep> path;
    int expanded;
    ObjectEntry opponent, flankPartner;

    static boolean adjacent(WorldCollision world, ObjectEntry actor, ObjectEntry other, int x, int y, int z) {
        if (Math.abs(z - other.tz) > 1) {
            return false;
        }
        int dx = ActorMotion.x(other) - x, dy = ActorMotion.y(other) - y;
        ShapeRecord a = world.record(actor.shapeIndex), b = world.record(other.shapeIndex);
        return dx >= -a.get3dXtiles(actor.frameIndex) && dx <= b.get3dXtiles(other.frameIndex)
                && dy >= -a.get3dYtiles(actor.frameIndex) && dy <= b.get3dYtiles(other.frameIndex);
    }

    NpcPathfinder(WorldCollision world, ActorMotion motion, int x, int y, int z, int tolerance) {
        this(world, motion, x, y, z, tolerance, 0);
    }

    NpcPathfinder(WorldCollision world, ActorMotion motion, int x, int y, int z, int tolerance, int entryRadius) {
        this(world, motion, x, y, z, tolerance, entryRadius, x, y);
    }

    NpcPathfinder(WorldCollision world, ActorMotion motion, int x, int y, int z, int tolerance,
            int entryRadius, int centerX, int centerY) {
        this.world = world;
        this.motion = motion;
        navigation = null;
        request = null;
        gx = x;
        gy = y;
        gz = z;
        this.tolerance = tolerance;
        radius = entryRadius;
        fromOffscreen = radius > 0;
        sx = fromOffscreen ? centerX : ActorMotion.x(motion.actor);
        sy = fromOffscreen ? centerY : ActorMotion.y(motion.actor);
        if (!fromOffscreen) {
            addStart(sx, sy, motion.actor.tz);
        }
    }

    private NpcPathfinder(NavigationMap navigation, NpcTaskExecutor.Request request) {
        this.navigation = navigation;
        this.request = request;
        world = null;
        motion = null;
        gx = request.goalX;
        gy = request.goalY;
        gz = request.goalZ;
        tolerance = request.tolerance;
        radius = request.radius;
        fromOffscreen = radius > 0;
        sx = fromOffscreen ? request.centerX : request.startX;
        sy = fromOffscreen ? request.centerY : request.startY;
        if (!fromOffscreen) {
            addStart(sx, sy, request.startZ);
        }
    }

    static List<PathStep> calculate(NavigationMap map, NpcTaskExecutor.Request request) {
        NpcPathfinder search = new NpcPathfinder(map, request);
        while (!search.done && !Thread.currentThread().isInterrupted()) {
            search.advance(64);
        }
        return search.path;
    }

    private int walkingLift(int fromX, int fromY, int z, int x, int y) {
        return navigation == null ? motion.walkingLift(fromX, fromY, z, x, y, null)
                : navigation.walkingLift(request, fromX, fromY, z, x, y);
    }

    private void addStart(int x, int y, int z) {
        open.add(new Node(x, y, z, 0, estimate(x, y, z), null));
        costs.put(key(x, y, z), 0);
    }

    private void addEdgeStart() {
        int side = edgeIndex / (2 * radius);
        int offset = edgeIndex++ % (2 * radius) - radius;
        int x = sx + (side == 0 ? offset : side == 1 ? radius : side == 2 ? -offset : -radius);
        int y = sy + (side == 0 ? -radius : side == 1 ? offset : side == 2 ? radius : -offset);
        int z = walkingLift(x, y, gz, x, y);
        if (z >= 0) {
            addStart(x, y, z);
        }
    }

    NpcPathfinder(WorldCollision world, ActorMotion motion, ObjectEntry bed) {
        this(world, motion, ActorMotion.x(bed) - world.record(bed.shapeIndex).get3dXtiles(bed.frameIndex) / 2,
                ActorMotion.y(bed) - world.record(bed.shapeIndex).get3dYtiles(bed.frameIndex) / 2, bed.tz, 3);
        this.bed = bed;
    }

    static boolean besideBed(WorldCollision world, ObjectEntry bed, int x, int y, int z) {
        ShapeRecord shape = world.record(bed.shapeIndex);
        int dx = ActorMotion.x(bed) - x, dy = ActorMotion.y(bed) - y;
        int width = shape.get3dXtiles(bed.frameIndex), depth = shape.get3dYtiles(bed.frameIndex);
        return bed.tz / 5 == z / 5 && dx >= -1 && dx <= width && dy >= -1 && dy <= depth
                && (dx == -1 || dx == width || dy == -1 || dy == depth);
    }

    private boolean canAttack(Node n) {
        if (tolerance <= 1) {
            return adjacent(world, motion.actor, opponent, n.x, n.y, n.z);
        }
        return Math.abs(n.z - opponent.tz) <= 1
                && world.canSeeActorFrom(motion.actor, opponent, tolerance, n.x, n.y, n.z);
    }

    int advance(int budget) {
        int used = 0;
        while (!done && used < budget) {
            if (edgeIndex < 8 * radius) {
                addEdgeStart();
                used++;
                continue;
            }
            Node n = open.poll();
            if (n == null || expanded >= MAX_NODES || costs.size() > MAX_NODES * 2) {
                done = true;
                break;
            }
            used++;
            if (costs.get(key(n.x, n.y, n.z)) != n.cost) {
                continue;
            }
            expanded++;
            if (bed != null ? besideBed(world, bed, n.x, n.y, n.z)
                    : opponent != null ? canAttack(n)
                            : Math.max(Math.abs(n.x - gx), Math.abs(n.y - gy)) <= tolerance && Math.abs(n.z - gz) <= 1) {
                path = new ArrayList<>();
                for (Node step = n; step != null && (fromOffscreen || step.previous != null); step = step.previous) {
                    path.add(new PathStep(step));
                }
                Collections.reverse(path);
                done = true;
                break;
            }
            for (Direction d : DIRECTIONS) {
                int x = n.x + d.dx, y = n.y + d.dy;
                if (Math.abs(x - sx) > 64 || Math.abs(y - sy) > 64) {
                    continue;
                }
                int z = walkingLift(n.x, n.y, n.z, x, y);
                if (z < 0 && navigation != null) {
                    continue;
                }
                boolean yielding = z < 0 && world.passActor(motion.actor, n.x, n.y, n.z, x, y, false);
                if (yielding) {
                    z = n.z;
                }
                ObjectEntry door = null;
                if (z < 0) {
                    door = doorAt(world, x, y, n.z);
                    if (door != null) {
                        z = motion.walkingLift(n.x, n.y, n.z, x, y, door);
                    }
                }
                if (z < 0) {
                    continue;
                }
                int cost = n.cost + (d.dx != 0 && d.dy != 0 ? 14 : 10) + Math.abs(z - n.z) * 4
                        + (door == null ? 0 : 30) + (yielding ? 3 : 0);
                long key = key(x, y, z);
                if (cost < costs.getOrDefault(key, Integer.MAX_VALUE)) {
                    costs.put(key, cost);
                    open.add(new Node(x, y, z, cost, estimate(x, y, z), n));
                }
            }
        }
        return used;
    }

    private int estimate(int x, int y, int z) {
        if (flankPartner != null && opponent != null && tolerance == 1 && adjacent(world, motion.actor, opponent, x, y, z)) {
            int dot = (x - gx) * (ActorMotion.x(flankPartner) - gx) + (y - gy) * (ActorMotion.y(flankPartner) - gy);
            return dot > 0 ? 32 : dot == 0 ? 8 : 0;
        }
        int dx = Math.max(0, Math.abs(x - gx) - tolerance), dy = Math.max(0, Math.abs(y - gy) - tolerance);
        return 10 * Math.max(dx, dy) + 4 * Math.min(dx, dy);
    }

    private static long key(int x, int y, int z) {
        return ((long) z << 24) | ((long) y << 12) | x;
    }

    static ObjectEntry doorAt(WorldCollision world, int x, int y, int lift) {
        for (int cy = y / 16; cy <= y / 16 + 1; cy++) {
            for (int cx = x / 16; cx <= x / 16 + 1; cx++) {
                Chunk chunk = world.chunkAt(cx, cy);
                if (chunk == null) {
                    continue;
                }
                for (ObjectEntry o : chunk.objects) {
                    ShapeRecord r = world.record(o.shapeIndex);
                    if (r == null || !r.isDoor() || DoorInteraction.pairedShape(o.shapeIndex) < 0 || o.frameIndex % 4 != 0
                            || Math.abs(lift - o.tz) > 1) {
                        continue;
                    }
                    int ax = cx * 16 + o.tx, ay = cy * 16 + o.ty;
                    if (x <= ax && x > ax - r.get3dXtiles(o.frameIndex) && y <= ay && y > ay - r.get3dYtiles(o.frameIndex)) {
                        return o;
                    }
                }
            }
        }
        return null;
    }
}
