package ultima7;

/** Exult's Black Gate cloth-map projection, shared by markers and map selection. */
final class WorldMapProjection {
    static double mapX(int tileX) { return tileX / 16.05 + 5; }
    static double mapY(int tileY) { return tileY / 15.95 + 4; }
    static int tileX(double mapX) { return tile((mapX - 5) * 16.05, Constants.MAP_TILE_WIDTH); }
    static int tileY(double mapY) { return tile((mapY - 4) * 15.95, Constants.MAP_TILE_HEIGHT); }

    private static int tile(double value, int size) {
        if (!Double.isFinite(value)) return -1;
        long tile = Math.round(value);
        return tile >= 0 && tile < size ? (int) tile : -1;
    }
}
