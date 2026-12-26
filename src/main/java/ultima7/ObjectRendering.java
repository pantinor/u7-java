package ultima7;

import com.badlogic.gdx.math.Rectangle;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import ultima7.GameData.Frame;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import static ultima7.GameData.TILE_DIM;

final class ObjectRendering {

    private static final int[] ALTERNATE_POSE = {0, 0, 0, 0, 7, 8, 9, 4, 5, 6, 0, 12, 11, 0, 9, 3};
    private final IdentityHashMap<Frame, Frame> actorSprites = new IdentityHashMap<>();
    private final List<ShapeRecord> records;
    private final boolean editor;

    ObjectRendering(List<ShapeRecord> records) {
        this(records, false);
    }

    ObjectRendering(List<ShapeRecord> records, boolean editor) {
        this.records = records;
        this.editor = editor;
    }

    List<ObjectEntry> orderObjects(List<ObjectEntry> objects, float stateTime, Rectangle view) {
        return orderObjects(objects, stateTime, view, WorldVisibility.NO_CUTOFF);
    }

    List<ObjectEntry> orderObjects(List<ObjectEntry> objects, float stateTime, Rectangle view, int cutoffLift) {
        List<OrderingInfo> infos = new ArrayList<>();
        Set<ObjectEntry> unique = Collections.newSetFromMap(new IdentityHashMap<>());
        for (ObjectEntry object : objects) {
            if (!unique.add(object) || object.hidden || (!editor && Shapes.isEditorMarker(object.shapeIndex)) || object.tz >= cutoffLift) {
                continue;
            }
            ShapeRecord record = records.get(object.shapeIndex);
            if (record.frames.length == 0) {
                continue;
            }
            OrderingInfo info = new OrderingInfo(object, stateTime);
            object.flat = object.tz == 0 && info.zsize == 0;
            object.dependents.clear();
            if (view == null || info.area.overlaps(view)) {
                infos.add(info);
            }
        }

        infos.sort(Comparator.comparingInt((OrderingInfo info) -> info.tx / 16 + info.ty / 16)
                .thenComparingInt(info -> info.tx / 16)
                .thenComparingInt(info -> info.ty).thenComparingInt(info -> info.tx)
                .thenComparingInt(info -> info.object.tz));
        List<ObjectEntry> result = new ArrayList<>(infos.size());
        List<OrderingInfo> nonflat = new ArrayList<>();
        for (OrderingInfo info : infos) {
            if (info.object.flat) {
                result.add(info.object);
            } else {
                nonflat.add(info);
            }
        }
        for (int i = 0; i < nonflat.size(); i++) {
            OrderingInfo a = nonflat.get(i);
            for (int j = i + 1; j < nonflat.size(); j++) {
                OrderingInfo b = nonflat.get(j);
                int order = compare(a, b);
                if (order < 0) {
                    b.object.dependents.add(a.object);
                } else if (order > 0) {
                    a.object.dependents.add(b.object);
                }
            }
        }
        Set<ObjectEntry> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        for (OrderingInfo info : nonflat) {
            appendDependencies(info.object, visited, result);
        }
        return result;
    }

    private static void appendDependencies(ObjectEntry object, Set<ObjectEntry> visited, List<ObjectEntry> result) {
        if (!visited.add(object)) {
            return;
        }
        for (ObjectEntry prerequisite : object.dependents) {
            appendDependencies(prerequisite, visited, result);
        }
        result.add(object);
    }

    Frame frameFor(ObjectEntry object, float stateTime) {
        ShapeRecord record = records.get(object.shapeIndex);
        if (object.npc == null) {
            return record.frame(editor || record.anim == null ? object.frameIndex : record.anim.getKeyFrameIndex(stateTime));
        }

        // Use the same sprite for bounds, drawing and picking. Keep the actual frame
        // number intact for usecode, sleeping, sitting and saved animation sequences.
        int index = object.frameIndex;
        Frame requested = record.frame(index);
        Frame sprite = actorSprites.get(requested);
        if (sprite == null) {
            sprite = requested;
            if (!sprite.hasVisiblePixels() && index < 64) {
                int facing = index & 48;
                int alternate = facing + ALTERNATE_POSE[index & 15];
                if ((alternate & 31) < record.frames.length) {
                    sprite = record.frame(alternate);
                }
                if (!sprite.hasVisiblePixels()) {
                    sprite = record.frame(facing);
                }
            }
            actorSprites.put(requested, sprite);
        }
        return sprite;
    }

    ObjectEntry pickObject(List<ObjectEntry> drawn, float worldX, float worldY, float stateTime) {
        for (int i = drawn.size() - 1; i >= 0; i--) {
            ObjectEntry object = drawn.get(i);
            ShapeRecord record = records.get(object.shapeIndex);
            if (Shapes.isEditorMarker(object.shapeIndex) || record.isNotSelectable() || record.frames.length == 0) {
                continue;
            }
            OrderingInfo info = new OrderingInfo(object, stateTime);
            Frame frame = frameFor(object, stateTime);
            int x = (int) Math.floor(worldX - info.area.x);
            int y = (int) Math.floor(worldY - info.area.y);
            if (x >= 0 && y >= 0 && x < frame.width && y < frame.height
                    && (frame.pixels.get(y * frame.width + x) & 255) != GameData.Palette.TRANSPARENT_INDEX) {
                return object;
            }
        }
        return null;
    }

    private final class OrderingInfo {

        final ObjectEntry object;
        final ShapeRecord record;
        final Rectangle area;
        final int tx, ty, xmin, ymin, zmin, zmax, zsize;

        OrderingInfo(ObjectEntry object, float stateTime) {
            this.object = object;
            record = records.get(object.shapeIndex);
            tx = object.currentChunk.sx * 256 + object.currentChunk.cx * 16 + object.tx;
            ty = object.currentChunk.sy * 256 + object.currentChunk.cy * 16 + object.ty;
            xmin = tx - record.get3dXtiles(object.frameIndex) + 1;
            ymin = ty - record.get3dYtiles(object.frameIndex) + 1;
            zsize = record.get3dHeight();
            zmin = object.tz - (zsize == 0 ? 1 : 0);
            zmax = object.tz + zsize - 1;
            Frame frame = frameFor(object, stateTime);
            int lift = object.tz * TILE_DIM / 2;
            area = new Rectangle((tx + 1) * TILE_DIM - 1 - lift - frame.xleft,
                    (ty + 1) * TILE_DIM - 1 - lift - frame.yabove, frame.width, frame.height);
        }
    }

    // Inclusive interval ordering also handles containment: the larger footprint
    // starts farther northwest and ends farther southeast.
    private static int compareRange(int minA, int maxA, int minB, int maxB) {
        if (maxA < minB) {
            return -1;
        }
        if (maxB < minA) {
            return 1;
        }
        int startOrder = Integer.compare(minA, minB);
        return startOrder != 0 ? startOrder : Integer.compare(maxB, maxA);
    }

    private static boolean overlaps(int minA, int maxA, int minB, int maxB) {
        return minA <= maxB && minB <= maxA;
    }

    private static boolean coversSleeper(ObjectEntry bed, ObjectEntry actor) {
        return (bed.shapeIndex == 696 || bed.shapeIndex == 1011)
                && bed.frameIndex >= 4 && bed.frameIndex <= 16 && bed.frameIndex % 2 == 0
                && actor.npc != null && (actor.frameIndex & 15) == 13;
    }

    private static int compare(OrderingInfo a, OrderingInfo b) {
        if (!a.area.overlaps(b.area)) {
            return 0;
        }
        if (a.tx == b.tx && a.ty == b.ty && a.zmin == b.zmin) {
            if (coversSleeper(a.object, b.object)) {
                return 1;
            }
            if (coversSleeper(b.object, a.object)) {
                return -1;
            }
        }
        int x = compareRange(a.xmin, a.tx, b.xmin, b.tx);
        int y = compareRange(a.ymin, a.ty, b.ymin, b.ty);
        int z = compareRange(a.zmin, a.zmax, b.zmin, b.zmax);
        boolean xover = overlaps(a.xmin, a.tx, b.xmin, b.tx);
        boolean yover = overlaps(a.ymin, a.ty, b.ymin, b.ty);
        boolean zover = overlaps(a.zmin, a.zmax, b.zmin, b.zmax);
        if (x == 0 && y == 0 && z == 0) {
            if (a.area.width < b.area.width && a.area.height < b.area.height) {
                return -1;
            }
            return a.area.width > b.area.width && a.area.height > b.area.height ? 1 : 0;
        }
        if (xover && yover && zover) {
            if (a.zsize == 0 || b.zsize == 0) {
                return Integer.compare(a.zsize, b.zsize);
            }
            if (a.object.tz == b.object.tz) {
                // A taller sprite wins this tie only when its anchor is also
                // southeast. Height alone must not pull
                // a north wall over a foreground body whose footprint overlaps it.
                if (a.zsize - b.zsize > 1 && a.tx >= b.tx && a.ty >= b.ty) {
                    return 1;
                }
                if (b.zsize - a.zsize > 1 && b.tx >= a.tx && b.ty >= a.ty) {
                    return -1;
                }
            }
        }
        if (x >= 0 && y >= 0 && z >= 0) {
            return 1;
        }
        if (x <= 0 && y <= 0 && z <= 0) {
            return -1;
        }
        if (yover) {
            if (xover) {
                return z;
            }
            if (zover || z == 0 || x == z) {
                return x;
            }
            if (a.zmax / 5 < b.zmin / 5 && b.record.occludes()) {
                return -1;
            }
            return b.zmax / 5 < a.zmin / 5 && a.record.occludes() ? 1 : 0;
        }
        if (xover) {
            return zover || z == 0 || y == z ? y : 0;
        }
        if (x == -1 && y == -1) {
            return zover || z <= 0 ? -1 : 0;
        }
        if (x == 1 && y == 1) {
            if (zover || z >= 0) {
                return 1;
            }
            return a.zmax / 5 < b.zmin / 5 ? -1 : 0;
        }
        return 0;
    }
}
