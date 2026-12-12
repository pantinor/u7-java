package ultima7;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import ultima7.GameData.Chunk;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.Region;

/**
 * Black Gate travel rules. Gate identity comes from its IREG usecode egg, not
 * its picture.
 */
public final class Moongates {

    public static final int SPIRITUALITY_ACTIVE = 0x134;
    private static final int MOONGATE_USECODE = 0x6db;
    private static final int FIRE_USECODE = 0x6f9;

    // Original BG USECODE function 0x823, indexed by egg quality (zero based).
    // These are arrival tiles, deliberately offset from the gate's trigger footprint.
    private static final Destination[] DESTINATIONS = {
        new Destination("Britain", 0x4cf, 0x522, 0),
        new Destination("Jhelom", 0x105, 0xb0a, 0),
        new Destination("Yew", 0x207, 0x1eb, 0),
        new Destination("Minoc", 0x73f, 0x192, 0),
        new Destination("Trinsic", 0x3ff, 0x983, 1),
        new Destination("New Magincia", 0x87f, 0x922, 0),
        new Destination("Skara Brae", 0x237, 0x649, 0),
        new Destination("Spirituality", 0xb67, 0x962, 2),
        new Destination("Moonglow", 0xb3f, 0x712, 0)
    };
    // The Isle of Fire exit is a special branch in original function 0x6f9, quality 20.
    private static final Destination FIRE_EXIT = new Destination("Moonglow", 0xab4, 0x618, 0);

    private final WorldCollision collision;
    private final byte[] flags;
    private final List<ObjectEntry> gates = new ArrayList<>();
    private boolean arrivalGuard;

    public Moongates(Region[][] world, WorldCollision collision, byte[] flags) {
        this.collision = collision;
        this.flags = flags.clone();
        for (Region[] row : world) {
            if (row == null) {
                continue;
            }
            for (Region region : row) {
                if (region == null) {
                    continue;
                }
                for (Chunk[] chunks : region.chunks) {
                    for (Chunk chunk : chunks) {
                        if (chunk == null) {
                            continue;
                        }
                        for (ObjectEntry object : chunk.objects) {
                            if (isTravelGate(object)) {
                                gates.add(object);
                            }
                        }
                    }
                }
            }
        }
    }

    private static boolean isTravelGate(ObjectEntry object) {
        if ((object.shapeIndex != 776 && object.shapeIndex != 777) || object.egg == null
                || object.egg.type() != 5 || object.egg.criteria() != 4) {
            return false;
        }
        int quality = object.egg.data1 & 255;
        return (object.egg.data2 == MOONGATE_USECODE && quality < DESTINATIONS.length)
                || (object.egg.data2 == FIRE_USECODE && quality == 20);
    }

    public List<ObjectEntry> getGates() {
        return Collections.unmodifiableList(gates);
    }

    Destination destinationFor(ObjectEntry gate) {
        if (!isTravelGate(gate)) {
            return null;
        }
        if (gate.egg.data2 == FIRE_USECODE) {
            return FIRE_EXIT;
        }
        int index = gate.egg.data1 & 255;
        if (index == 7 && !flag(SPIRITUALITY_ACTIVE)) {
            index = 8;
        }
        return DESTINATIONS[index];
    }

    private boolean flag(int index) {
        return index < flags.length && flags[index] != 0;
    }

    boolean contains(ObjectEntry gate, int x, int y, int lift) {
        GameData.ShapeRecord shape = collision.record(gate.shapeIndex);
        int gx = gate.currentChunk.sx * 256 + gate.currentChunk.cx * 16 + gate.tx;
        int gy = gate.currentChunk.sy * 256 + gate.currentChunk.cy * 16 + gate.ty;
        return lift == gate.tz && x <= gx && x > gx - shape.get3dXtiles(gate.frameIndex)
                && y <= gy && y > gy - shape.get3dYtiles(gate.frameIndex);
    }

    /**
     * Suppress activation only when a teleport places the walker inside a
     * trigger.
     */
    public void arrived(int x, int y, int lift) {
        arrivalGuard = false;
        for (ObjectEntry gate : gates) {
            if (contains(gate, x, y, lift)) {
                arrivalGuard = true;
                break;
            }
        }
    }

    /**
     * Called only after a successful walking step; never chains teleports on
     * arrival.
     */
    public Destination step(PlayerMovement walker) {
        ObjectEntry entered = null;
        for (ObjectEntry gate : gates) {
            if (gate.egg.probability > 0 && contains(gate, walker.getX(), walker.getY(), walker.getLift())) {
                entered = gate;
                break;
            }
        }
        if (arrivalGuard) {
            if (entered == null) {
                arrivalGuard = false;
            }
            return null;
        }
        if (entered == null) {
            return null;
        }
        Destination destination = destinationFor(entered);
        Destination landing = findLanding(destination, walker.getHeight());
        if (landing == null) {
            return null;
        }
        walker.clearInput();
        walker.setPosition(landing.x, landing.y, landing.lift);
        arrived(landing.x, landing.y, landing.lift);
        return landing;
    }

    private Destination findLanding(Destination destination, int height) {
        // Like Exult's party teleport, accommodate an occupied arrival tile locally.
        for (int radius = 0; radius <= 3; radius++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != radius) {
                        continue;
                    }
                    int x = destination.x + dx, y = destination.y + dy;
                    int lift = collision.findWalkingLift(x, y, destination.lift, height);
                    if (lift >= 0) {
                        return new Destination(destination.name, x, y, lift);
                    }
                }
            }
        }
        return null;
    }

    public static final class Destination {

        public final String name;
        public final int x, y, lift;

        Destination(String name, int x, int y, int lift) {
            this.name = name;
            this.x = x;
            this.y = y;
            this.lift = lift;
        }
    }
}
