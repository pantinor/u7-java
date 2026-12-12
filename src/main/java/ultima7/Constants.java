package ultima7;

public final class Constants {

    private Constants() {
    }

    public static final String STATICDIR = System.getProperty("ultima7.staticDir", "D:/ultima/ULTIMA7/STATIC");
    public static final String GAMEDATDIR = System.getProperty("ultima7.gameDatDir", "D:/ultima/ULTIMA7/GAMEDAT");

    public static final int TILE_DIM = 8;
    public static final int TRANSPARENT_INDEX = 255;
    public static final int REGIONS_PER_AXIS = 12;
    public static final int CHUNKS_PER_REGION = 16;
    public static final int TILES_PER_CHUNK = 16;
    public static final int MAP_TILE_WIDTH = REGIONS_PER_AXIS * CHUNKS_PER_REGION * TILES_PER_CHUNK;
    public static final int MAP_TILE_HEIGHT = MAP_TILE_WIDTH;

    public static final int PALETTE_DAY = 0;
    public static final int PALETTE_DAWN = 1;
    public static final int PALETTE_NIGHT = 2;
    public static final int PALETTE_INVISIBLE = 3;
    public static final int PALETTE_OVERCAST = 4;
    public static final int PALETTE_FOG = 5;
    public static final int PALETTE_SPELL = 6;
    public static final int PALETTE_CANDLE = 7;
    public static final int PALETTE_RED = 8;
    public static final int PALETTE_LIGHTNING = 10;
    public static final int PALETTE_SINGLE_LIGHT = 11;
    public static final int PALETTE_MANY_LIGHTS = 12;

    public static enum Direction {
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
}
