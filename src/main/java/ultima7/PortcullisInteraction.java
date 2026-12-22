package ultima7;

import java.util.IdentityHashMap;
import java.util.Map;
import ultima7.GameData.Chunk;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;

/**
 * Direct winch activation for the original city gates, without guard/password
 * usecode.
 */
public final class PortcullisInteraction {

    static final int RAISED_LIFT = 4;
    private static final float LIFT_INTERVAL = 0.1f;
    private final WorldCollision world;
    private final byte[] flags;
    private final Map<ObjectEntry, Motion> motions = new IdentityHashMap<>();

    public enum Result {
        RAISING("Portcullis raising"), LOWERING("Portcullis lowering"),
        LOCKED("Speak with Finnigan about the password."),
        TOO_FAR("Move closer to the winch"), NO_GATE("No linked portcullis nearby"),
        BLOCKED("Portcullis doorway is blocked"), NOT_A_WINCH("That is not a gate winch");

        public final String message;

        Result(String message) {
            this.message = message;
        }
    }

    private static final class Motion {

        final ObjectEntry gate;
        ObjectEntry winch;
        int restFrame;
        int targetLift;
        int phase;
        float elapsed;

        Motion(ObjectEntry gate) {
            this.gate = gate;
            targetLift = gate.tz >= RAISED_LIFT ? RAISED_LIFT : 0;
        }
    }

    public PortcullisInteraction(WorldCollision world) {
        this(world, null);
    }

    PortcullisInteraction(WorldCollision world, byte[] flags) {
        this.world = world;
        this.flags = flags;
    }

    public static boolean isWinch(int shape) {
        return shape == 949 || shape == 950;
    }

    public Result activate(ObjectEntry winch, int x, int y, int lift, int height) {
        if (winch == null || !isWinch(winch.shapeIndex)) {
            return Result.NOT_A_WINCH;
        }
        ShapeRecord winchInfo = world.record(winch.shapeIndex);
        int wx = tileX(winch);
        int wy = tileY(winch);
        if (Math.abs(winch.tz - lift) > 1 || distance(x, y, wx, wy, winchInfo, winch.frameIndex) > 2) {
            return Result.TOO_FAR;
        }
        ObjectEntry gate = linkedGate(winch);
        if (gate == null) {
            return Result.NO_GATE;
        }
        // BG 083E checks the password at Trinsic's three gate controls.
        if (flags != null && flags[0x3d] == 0 && (wx == 1096 && wy == 2213
                || wx == 1013 && (wy == 2104 || wy == 2328))) {
            return Result.LOCKED;
        }
        Motion motion = motions.get(gate);
        if (motion == null) motion = new Motion(gate);
        int target = motion.targetLift == 0 ? RAISED_LIFT : 0;
        if (target == 0 && !canLower(gate, x, y, lift, height)) {
            return Result.BLOCKED;
        }
        motions.put(gate, motion);
        restoreWinch(motion);
        motion.winch = winch;
        motion.restFrame = winch.frameIndex;
        motion.targetLift = target;
        motion.elapsed = 0;
        motion.phase = 0;
        return target == 0 ? Result.LOWERING : Result.RAISING;
    }

    private ObjectEntry linkedGate(ObjectEntry winch) {
        ObjectEntry nearest = null;
        int bestDistance = Integer.MAX_VALUE;
        int wx = tileX(winch);
        int wy = tileY(winch);
        for (int cy = Math.floorDiv(wy - 12, 16); cy <= (wy + 12) / 16; cy++) {
            for (int cx = Math.floorDiv(wx - 12, 16); cx <= (wx + 12) / 16; cx++) {
                Chunk chunk = world.chunkAt(cx, cy);
                if (chunk == null) {
                    continue;
                }
                for (ObjectEntry object : chunk.objects) {
                    if ((object.shapeIndex != 271 && object.shapeIndex != 272) || object.quality != winch.quality) {
                        continue;
                    }
                    int dx = tileX(object) - wx;
                    int dy = tileY(object) - wy;
                    int squared = dx * dx + dy * dy;
                    if (Math.abs(dx) <= 12 && Math.abs(dy) <= 12 && squared < bestDistance) {
                        nearest = object;
                        bestDistance = squared;
                    }
                }
            }
        }
        return nearest;
    }

    /**
     * Advance the lift animation; true means a descending gate was stopped for
     * an obstruction.
     */
    public boolean update(float delta, int x, int y, int lift, int height) {
        boolean blocked = false;
        var active = motions.values().iterator();
        while (active.hasNext()) {
            Motion motion = active.next();
            motion.elapsed += Math.min(delta, 0.25f);
            while (motion.elapsed >= LIFT_INTERVAL && motion.gate.tz != motion.targetLift) {
                motion.elapsed -= LIFT_INTERVAL;
                if (motion.targetLift == 0 && !canLower(motion.gate, x, y, lift, height)) {
                    motion.targetLift = RAISED_LIFT;
                    blocked = true;
                    break;
                }
                motion.gate.tz += Integer.signum(motion.targetLift - motion.gate.tz);
                ShapeRecord winchInfo = world.record(motion.winch.shapeIndex);
                setFrame(motion.winch, (++motion.phase) % winchInfo.frames.length);
            }
            if (motion.gate.tz == motion.targetLift) {
                restoreWinch(motion);
                active.remove();
            }
        }
        return blocked;
    }

    private boolean canLower(ObjectEntry gate, int x, int y, int lift, int height) {
        ShapeRecord info = world.record(gate.shapeIndex);
        int gx = tileX(gate);
        int gy = tileY(gate);
        for (int ty = gy - info.get3dYtiles(gate.frameIndex) + 1; ty <= gy; ty++) {
            for (int tx = gx - info.get3dXtiles(gate.frameIndex) + 1; tx <= gx; tx++) {
                if (tx == x && ty == y && lift < info.get3dHeight() && lift + height > 0) {
                    return false;
                }
                if (!world.clearOfObjects(tx, ty, 0, info.get3dHeight(), gate)) {
                    return false;
                }
            }
        }
        return true;
    }

    private void restoreWinch(Motion motion) {
        if (motion.winch != null) {
            setFrame(motion.winch, motion.restFrame);
        }
    }

    private void setFrame(ObjectEntry object, int index) {
        ShapeRecord info = world.record(object.shapeIndex);
        object.frameIndex = index;
        object.frame = info.frames[index];
    }

    private static int distance(int x, int y, int anchorX, int anchorY, ShapeRecord info, int frame) {
        int dx = Math.max(0, Math.max(anchorX - info.get3dXtiles(frame) + 1 - x, x - anchorX));
        int dy = Math.max(0, Math.max(anchorY - info.get3dYtiles(frame) + 1 - y, y - anchorY));
        return Math.max(dx, dy);
    }

    private static int tileX(ObjectEntry object) {
        return object.currentChunk.sx * 256 + object.currentChunk.cx * 16 + object.tx;
    }

    private static int tileY(ObjectEntry object) {
        return object.currentChunk.sy * 256 + object.currentChunk.cy * 16 + object.ty;
    }

    boolean moving() {
        return motions.values().stream().anyMatch(motion -> motion.gate.tz != motion.targetLift);
    }

}
