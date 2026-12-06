package ultima7;

import java.util.ArrayList;
import java.util.List;
import ultima7.Constants.Direction;

/**
 * Tile position and held-arrow handling, independent of rendering and camera
 * coordinates.
 */
public final class PlayerMovement {

    private final WorldCollision collision;
    private final int height;
    private final List<Direction> held = new ArrayList<>();
    private int x;
    private int y;
    private int lift;
    private Direction pointerDirection;
    private boolean mouseWalking;

    public PlayerMovement(WorldCollision collision, int height) {
        if (height <= 0) {
            throw new IllegalArgumentException("Actor height must be positive");
        }
        this.collision = collision;
        this.height = height;
    }

    public void setPosition(int x, int y, int lift) {
        if (x < 0 || y < 0 || x >= Constants.MAP_TILE_WIDTH || y >= Constants.MAP_TILE_HEIGHT
                || lift < 0 || lift > WorldCollision.MAX_LIFT) {
            throw new IllegalArgumentException("Position outside the world");
        }
        this.x = x;
        this.y = y;
        this.lift = lift;
    }

    public void press(Direction direction) {
        // OS key-repeat must not move an older held arrow ahead of a newer one.
        if (!held.contains(direction)) {
            held.add(direction);
        }
    }

    public void release(Direction direction) {
        held.remove(direction);
    }

    public void clearInput() {
        held.clear();
        mouseWalking = false;
        pointerDirection = null;
    }

    /**
     * Aim relative to the marker, in original pixels, with screen Y increasing
     * upward.
     */
    public void aim(float dx, float dy) {
        pointerDirection = directionTo(dx, dy);
    }

    public static Direction directionTo(float dx, float dy) {
        if (dx * dx + dy * dy <= 16) {
            return null; // Stop over the marker instead of oscillating around it.
        }
        int octant = (int) Math.floor(Math.atan2(dy, dx) / (Math.PI / 4) + 0.5);
        Direction[] directions = {Direction.EAST, Direction.NORTH_EAST, Direction.NORTH, Direction.NORTH_WEST,
            Direction.WEST, Direction.SOUTH_WEST, Direction.SOUTH, Direction.SOUTH_EAST};
        return directions[(octant + 8) % 8];
    }

    public void setMouseWalking(boolean walking) {
        mouseWalking = walking;
    }

    public boolean isMouseWalking() {
        return mouseWalking;
    }

    public Direction getPointerDirection() {
        return pointerDirection;
    }

    public boolean step() {
        if (mouseWalking) {
            return pointerDirection != null && tryMove(pointerDirection);
        }
        return !held.isEmpty() && tryMove(held.get(held.size() - 1));
    }

    public boolean tryMove(Direction direction) {
        int nextX = x + direction.dx;
        int nextY = y + direction.dy;
        if (direction.dx != 0 && direction.dy != 0
                && (collision.findWalkingLift(nextX, y, lift, height) < 0
                || collision.findWalkingLift(x, nextY, lift, height) < 0)) {
            return false; // Do not squeeze diagonally between blocked cardinal tiles.
        }
        int nextLift = collision.findWalkingLift(nextX, nextY, lift, height);
        if (nextLift < 0) {
            return false;
        }
        x = nextX;
        y = nextY;
        lift = nextLift;
        return true;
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
