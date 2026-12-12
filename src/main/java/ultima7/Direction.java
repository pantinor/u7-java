package ultima7;

public enum Direction {
    NORTH(0, -1, 0), EAST(1, 0, 2), SOUTH(0, 1, 4), WEST(-1, 0, 6),
    NORTH_EAST(1, -1, 1), SOUTH_EAST(1, 1, 3), SOUTH_WEST(-1, 1, 5), NORTH_WEST(-1, -1, 7);

    public final int dx;
    public final int dy;
    public final int compassIndex;

    Direction(int dx, int dy, int compassIndex) {
        this.dx = dx;
        this.dy = dy;
        this.compassIndex = compassIndex;
    }
}
