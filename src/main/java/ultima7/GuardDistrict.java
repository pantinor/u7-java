package ultima7;

enum GuardDistrict {
    TRINSIC(912, 2064, 1104, 2352),
    CASTLE_BRITISH(864, 1088, 991, 1247),
    BRITAIN(704, 1216, 1119, 1567),
    EAST_BRITAIN(992, 1072, 1087, 1215),
    PAWS(784, 1568, 1007, 1839),
    YEW_COURT(304, 240, 463, 415),
    MOONGLOW(2624, 1360, 2815, 1663),
    SERPENTS_HOLD(1392, 2704, 1535, 2879);

    private final int west, north, east, south;

    GuardDistrict(int west, int north, int east, int south) {
        this.west = west;
        this.north = north;
        this.east = east;
        this.south = south;
    }

    static boolean guarded(int x, int y) {
        for (GuardDistrict district : values()) {
            if (x >= district.west && x <= district.east && y >= district.north && y <= district.south) {
                return true;
            }
        }
        return false;
    }
}
