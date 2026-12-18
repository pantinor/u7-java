package ultima7;

import java.util.ArrayList;
import java.util.List;
import ultima7.GameData.Chunk;
import ultima7.GameData.ObjectEntry;

public final class PlayerMovement {

    static final float STEP_SECONDS = .1f;

    private static final int[] DIRECTION_FRAMES = {0, 0, 48, 48, 16, 16, 32, 32};
    private final WorldCollision collision;
    private final int height;
    private final ObjectEntry actor;
    private final List<Direction> held = new ArrayList<>();
    private int x;
    private int y;
    private int lift;
    private Direction pointerDirection;
    private boolean mouseWalking;
    private int facingFrame;
    private int walkPose;

    public PlayerMovement(WorldCollision collision, int height) {
        this(collision, height, null);
    }

    public PlayerMovement(WorldCollision collision, int height, ObjectEntry actor) {
        if (height <= 0) {
            throw new IllegalArgumentException("Actor height must be positive");
        }
        this.collision = collision;
        this.height = height;
        this.actor = actor;
        if (actor != null) {
            x = actor.currentChunk.sx * 256 + actor.currentChunk.cx * 16 + actor.tx;
            y = actor.currentChunk.sy * 256 + actor.currentChunk.cy * 16 + actor.ty;
            lift = actor.tz;
            facingFrame = actor.frameIndex & 48;
        }
    }

    public void setPosition(int x, int y, int lift) {
        if (x < 0 || y < 0 || x >= GameData.MAP_TILE_WIDTH || y >= GameData.MAP_TILE_HEIGHT
                || lift < 0 || lift > WorldCollision.MAX_LIFT) {
            throw new IllegalArgumentException("Position outside the world");
        }
        if (actor != null && collision.chunkAt(x / 16, y / 16) == null) {
            throw new IllegalArgumentException("Avatar destination chunk is not loaded");
        }
        this.x = x;
        this.y = y;
        this.lift = lift;
        walkPose = 0;
        syncActor();
    }

    public void press(Direction direction) {
        if (!held.contains(direction)) {
            held.add(direction);
        }
    }

    public void release(Direction direction) {
        held.remove(direction);
        if (held.isEmpty() && !mouseWalking) {
            stand();
        }
    }

    public void clearInput() {
        held.clear();
        mouseWalking = false;
        pointerDirection = null;
        stand();
    }

    public void aim(float dx, float dy) {
        pointerDirection = directionTo(dx, dy);
        if (pointerDirection == null && mouseWalking && held.isEmpty()) {
            stand();
        }
    }

    public static Direction directionTo(float dx, float dy) {
        if (dx * dx + dy * dy <= 16) {
            return null;
        }
        int octant = (int) Math.floor(Math.atan2(dy, dx) / (Math.PI / 4) + 0.5);
        Direction[] directions = {Direction.EAST, Direction.NORTH_EAST, Direction.NORTH, Direction.NORTH_WEST,
            Direction.WEST, Direction.SOUTH_WEST, Direction.SOUTH, Direction.SOUTH_EAST};
        return directions[(octant + 8) % 8];
    }

    public void setMouseWalking(boolean walking) {
        mouseWalking = walking;
        if (!walking && held.isEmpty()) {
            stand();
        }
    }

    public boolean isMouseWalking() {
        return mouseWalking;
    }

    public Direction getPointerDirection() {
        return pointerDirection;
    }

    boolean hasInput() {
        return mouseWalking || !held.isEmpty();
    }

    Direction inputDirection() {
        return mouseWalking ? pointerDirection : held.isEmpty() ? null : held.get(held.size() - 1);
    }

    public boolean step() {
        Direction direction = inputDirection();
        if (direction != null) {
            return tryMove(direction);
        }
        stand();
        return false;
    }

    public boolean tryMove(Direction direction) {
        int nextX = x + direction.dx;
        int nextY = y + direction.dy;
        if (direction.dx != 0 && direction.dy != 0
                && (collision.findWalkingLift(nextX, y, lift, height, actor) < 0
                || collision.findWalkingLift(x, nextY, lift, height, actor) < 0)) {
            stand();
            return false;
        }
        int nextLift = collision.findWalkingLift(nextX, nextY, lift, height, actor);
        if (nextLift < 0 && collision.passActor(actor, x, y, lift, nextX, nextY, true)) {
            nextLift = lift;
        }
        if (nextLift < 0) {
            stand();
            return false;
        }
        x = nextX;
        y = nextY;
        lift = nextLift;
        facingFrame = standingFrame(direction);
        walkPose = walkPose == 1 ? 2 : 1;
        syncActor();
        return true;
    }

    static int standingFrame(Direction direction) {
        return DIRECTION_FRAMES[direction.compassIndex];
    }

    public int getFrame() {
        return facingFrame + walkPose;
    }

    void face(int tx, int ty) {
        int facing = standingFrame(ActorMotion.direction(tx - x, ty - y));
        if (facing != facingFrame || walkPose != 0) {
            facingFrame = facing;
            walkPose = 0;
            syncActor();
        }
    }

    private void stand() {
        if (walkPose != 0) {
            walkPose = 0;
            syncActor();
        }
    }

    private void syncActor() {
        if (actor == null) {
            return;
        }
        Chunk next = collision.chunkAt(x / 16, y / 16);
        if (next == null) {
            throw new IllegalArgumentException("Avatar destination chunk is not loaded");
        }
        if (next != actor.currentChunk) {
            actor.currentChunk.objects.removeIf(object -> object == actor);
            next.objects.add(actor);
            actor.currentChunk = next;
        }
        actor.tx = x % 16;
        actor.ty = y % 16;
        actor.tz = lift;
        actor.frameIndex = getFrame();
        actor.frame = collision.record(actor.shapeIndex).frame(actor.frameIndex);
    }

    void syncFromScript() {
        x = ActorMotion.x(actor);
        y = ActorMotion.y(actor);
        lift = actor.tz;
        facingFrame = actor.frameIndex & 48;
        walkPose = 0;
    }

    public int getX() {
        return x;
    }

    public int getY() {
        return y;
    }

    public int getLift() {
        return lift;
    }

    public int getHeight() {
        return height;
    }
}
