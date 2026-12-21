package ultima7;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import static ultima7.ActorMotion.x;
import static ultima7.ActorMotion.y;

final class BargeSystem {

    private final UsecodeWorld world;
    private final WorldCollision map;
    private final List<ObjectEntry> markers = new ArrayList<>();
    private final List<ObjectEntry> shipControls = new ArrayList<>();
    private final ObjectEntry avatar;
    private ObjectEntry active, boarding;
    ObjectEntry sailor;
    private int deadline;

    BargeSystem(UsecodeWorld world, WorldCollision map, List<ObjectEntry> objects) {
        this.world = world;
        this.map = map;
        avatar = world.actor(-356);
        for (ObjectEntry o : objects) {
            if (o.shapeIndex == 251 || o.shapeIndex == 781 || o.shapeIndex == 150) shipControls.add(o);
            if (o.shapeIndex == Shapes.BARGE && o.bargeWidth > 0 && o.bargeHeight > 0) {
                markers.add(o);
                if ((o.quality & 8) != 0) {
                    active = o;
                }
            }
        }
    }

    static boolean control(int shape) {
        switch (shape) {
            case 150:
            case 781:
            case 251:
            case 840:
            case 292:
            case 155:
            case 301:
            case 652:
            case 660:
            case 757:
            case 773:
            case 774:
            case 796:
                return true;
            default:
                return false;
        }
    }

    private boolean contains(ObjectEntry b, int tx, int ty) {
        return tx <= x(b) && tx > x(b) - b.bargeWidth && ty <= y(b) && ty > y(b) - b.bargeHeight;
    }

    ObjectEntry under(ObjectEntry item) {
        if (item == null || item.currentChunk == null) {
            return null;
        }
        for (ObjectEntry b : markers) {
            if (b.currentChunk != null && contains(b, x(item), y(item))
                    && item.tz >= b.tz && item.tz <= b.tz + 5) {
                return b;
            }
        }
        return null;
    }

    // Use the original sails and gangplank scripts, including their deed checks.
    ObjectEntry shipControl() {
        ObjectEntry b = under(avatar);
        ObjectEntry nearest = null;
        for (ObjectEntry part : shipControls) {
            if (part.currentChunk == null || part.hidden) continue;
            if (b != null) {
                if (part.shapeIndex == 251 && under(part) == b) return part;
            } else if ((part.shapeIndex == 781 || part.shapeIndex == 150)
                    && (nearest == null || CombatAI.distance(avatar, part) < CombatAI.distance(avatar, nearest))
                    && map.canReach(avatar, part)) {
                nearest = part;
            }
        }
        return nearest;
    }

    boolean boardingShip() {
        return boarding != null && boarding == under(avatar);
    }

    boolean walkAboard(ObjectEntry plank, CombatControls controls) {
        // Open planks extend outside the barge footprint. Aim just inside the rail.
        for (ObjectEntry sails : shipControls) {
            if (sails.shapeIndex != 251 || sails.quality != plank.quality) continue;
            ObjectEntry b = under(sails);
            if (b == null) continue;
            int tx = Math.max(x(b) - b.bargeWidth + 2, Math.min(x(b) - 1, x(plank)));
            int ty = Math.max(y(b) - b.bargeHeight + 2, Math.min(y(b) - 1, y(plank)));
            if (Math.max(Math.abs(tx - x(plank)), Math.abs(ty - y(plank))) > 6) continue;
            controls.move(tx, ty);
            return true;
        }
        return false;
    }

    boolean aboard() {
        ObjectEntry b = under(avatar);
        return b != null && world.partyMembers().stream().allMatch(member -> under(member) == b);
    }

    boolean driving() {
        return active != null && under(avatar) == active;
    }

    boolean sailing() {
        return driving() && onWater(active);
    }

    private boolean onWater(ObjectEntry b) {
        if (b.tz != 0) return false;
        int cx = x(b) - b.bargeWidth / 2, cy = y(b) - b.bargeHeight / 2;
        var chunk = map.chunkAt(cx / 16, cy / 16);
        if (cx < 0 || cy < 0 || chunk == null || chunk.shapes == null) return false;
        var tile = chunk.shapes[cy % 16][cx % 16];
        return tile != null && map.record(tile.shapeIndex).isWater();
    }

    ObjectEntry vehicle() {
        return active;
    }

    List<ObjectEntry> carpetChairs() {
        // Shape 840 also occurs as decoration. Only use the tiles on a vehicle.
        for (ObjectEntry marker : markers) {
            if (marker.currentChunk == null) continue;
            Set<ObjectEntry> parts = gather(marker);
            if (parts.stream().noneMatch(o -> o.shapeIndex == 840)) continue;
            List<ObjectEntry> chairs = new ArrayList<>();
            for (ObjectEntry part : parts) {
                if (part.shapeIndex == 292 && under(part) == marker) chairs.add(part);
            }
            if (!chairs.isEmpty()) return chairs;
        }
        return Collections.emptyList();
    }

    void arriveAtCarpet(ObjectEntry chair) {
        ObjectEntry carpet = under(chair);
        if (active != null && active != carpet) activate(active, false);
        boarding = sailor = null;
        if (carpet.tz > 0) activate(carpet, true);
    }

    boolean moving(ObjectEntry o) {
        return active != null && under(o) == active;
    }

    void activate(ObjectEntry item, boolean on) {
        ObjectEntry b = under(item);
        if (b == null || !on && b != active) {
            return;
        }
        if (on && (under(avatar) != b || !aboard())) {
            return;
        }
        if (on && active == b) {
            return;
        }
        world.cancelSteering();
        if (active != null) {
            active.quality &= ~8;
        }
        active = on ? b : null;
        if (active != null) {
            active.quality |= 8;
        }
        boarding = null;
    }

    void board(ObjectEntry seat) {
        ObjectEntry b = under(seat);
        if (b != null && b != active) {
            boarding = b;
            deadline = world.gameMinutes() + 5;
        }
    }

    void update() {
        if (active != null && !driving()) {
            activate(active, false);
        }
        if (boarding == null) {
            return;
        }
        if (world.avatarLeftSeat()) {
            boarding = sailor = null;
            return;
        }
        if (world.gameMinutes() > deadline) {
            boarding = sailor = null;
            world.message("The party could not reach the seats.");
            return;
        }
        for (ObjectEntry member : world.partyMembers()) {
            if (under(member) != boarding || (member.frameIndex & 15) != 10) {
                return;
            }
        }
        boarding = null;
        world.queue(avatar, 0x634, Usecode.DOUBLE_CLICK);
    }

    private Set<ObjectEntry> gather(ObjectEntry b) {
        Set<ObjectEntry> load = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int cy = (y(b) - b.bargeHeight + 1) / 16; cy <= y(b) / 16; cy++) {
            for (int cx = (x(b) - b.bargeWidth + 1) / 16; cx <= x(b) / 16; cx++) {
                var chunk = map.chunkAt(cx, cy);
                if (chunk == null) {
                    continue;
                }
                for (ObjectEntry o : chunk.objects) {
                    if (o == b || o.fixed || o.egg != null || Shapes.isEditorMarker(o.shapeIndex)
                            || o.hidden || !contains(b, x(o), y(o))) {
                        continue;
                    }
                    ShapeRecord shape = map.record(o.shapeIndex);
                    if (shape == null || o.tz < b.tz || o.npc != null && o.npc.generated()
                            && shape.monster != null && shape.monster.swimOnly()) {
                        continue;
                    }
                    if ((shape.tfa[1] & 64) != 0 || o.shapeIndex == 251 || o.tz < b.tz + 5) {
                        load.add(o);
                    }
                }
            }
        }
        return load;
    }

    private boolean clear(ObjectEntry b, Set<ObjectEntry> load, int right, int bottom, int w, int h,
            int z, boolean landing, boolean forced) {
        int left = right - w + 1, top = bottom - h + 1;
        if (left < 0 || top < 0 || right >= GameData.MAP_TILE_WIDTH || bottom >= GameData.MAP_TILE_HEIGHT) {
            return false;
        }
        boolean boat = onWater(b);
        for (ObjectEntry other : markers) {
            if (other != b && other.currentChunk != null && other.tz < z + 4 && other.tz + 4 > z
                    && x(other) >= left && y(other) >= top && x(other) - other.bargeWidth < right
                    && y(other) - other.bargeHeight < bottom) {
                return false;
            }
        }
        for (int ty = top; ty <= bottom; ty++) {
            for (int tx = left; tx <= right; tx++) {
                var chunk = map.chunkAt(tx / 16, ty / 16);
                if (chunk == null || chunk.shapes == null) {
                    return false;
                }
                if (forced || z > 0 || !landing && contains(b, tx, ty)) {
                    continue;
                }
                var tile = chunk.shapes[ty % 16][tx % 16];
                ShapeRecord terrain = tile == null ? null : map.record(tile.shapeIndex);
                if (terrain == null || terrain.isWater() != boat || !boat && terrain.isSolid()) {
                    return false;
                }
            }
        }
        for (int cy = top / 16; cy <= (bottom + 7) / 16; cy++) {
            for (int cx = left / 16; cx <= (right + 7) / 16; cx++) {
                var chunk = map.chunkAt(cx, cy);
                if (chunk == null) {
                    continue;
                }
                for (ObjectEntry o : chunk.objects) {
                    if (o == b || load.contains(o) || o.hidden || o.egg != null || o.tz >= (landing ? b.tz : z + 4)
                            || x(o) < left || y(o) < top) {
                        continue;
                    }
                    ShapeRecord shape = map.record(o.shapeIndex);
                    if (shape != null && shape.isSolid() && shape.get3dHeight() > 0 && o.tz + shape.get3dHeight() > z
                            && x(o) - shape.get3dXtiles(o.frameIndex) < right
                            && y(o) - shape.get3dYtiles(o.frameIndex) < bottom) {
                        return false;
                    }
                }
            }
        }
        return true;
    }

    boolean canLand(ObjectEntry item) {
        ObjectEntry b = under(item);
        return b != null && clear(b, gather(b), x(b), y(b), b.bargeWidth, b.bargeHeight, 0, true, false);
    }

    boolean steer(Direction direction) {
        if (!driving()) {
            return false;
        }
        int facing = active.quality >> 1 & 3;
        if (direction.dx == 0 || direction.dy == 0) {
            facing = direction.compassIndex / 2;
        }
        return transform(active, direction.dx, direction.dy, active.tz, facing, false);
    }

    boolean move(ObjectEntry b, int dx, int dy, int lift, boolean forced) {
        return transform(b, dx, dy, lift, b.quality >> 1 & 3, forced);
    }

    boolean face(ObjectEntry b, int direction) {
        return transform(b, 0, 0, b.tz, (direction & 7) / 2, false);
    }

    private boolean transform(ObjectEntry b, int dx, int dy, int z, int facing, boolean forced) {
        if (b == null || b.currentChunk == null || b.bargeWidth == 0 || z < 0 || z > 10) {
            return false;
        }
        int turns = (facing - (b.quality >> 1)) & 3;
        int w = b.bargeWidth, h = b.bargeHeight;
        int left = x(b) - w + 1, top = y(b) - h + 1;
        int nw = turns % 2 == 0 ? w : h, nh = turns % 2 == 0 ? h : w;
        int right = x(b) + dx + (nw - w) / 2, bottom = y(b) + dy + (nh - h) / 2;
        Set<ObjectEntry> load = gather(b);
        if (!clear(b, load, right, bottom, nw, nh, z, false, forced)) {
            return false;
        }
        if (dx != 0 && dy != 0 && !forced
                && (!clear(b, load, right, bottom - dy, nw, nh, z, false, false)
                || !clear(b, load, right - dx, bottom, nw, nh, z, false, false))) {
            return false;
        }
        for (ObjectEntry o : load) {
            int u = x(o) - left, v = y(o) - top, frame = o.frameIndex;
            ShapeRecord shape = map.record(o.shapeIndex);
            for (int i = 0; i < turns; i++) {
                int next = (i % 2 == 0 ? h : w) - 1 - v + shape.get3dYtiles(frame) - 1;
                v = u;
                u = next;
                if (o.npc != null) {
                    frame = switchFacing(frame);
                } else if (o.shapeIndex == 292) {
                    frame = (frame & ~3) | ((frame + 1) & 3);
                } else if ((shape.tfa[1] & 64) != 0) {
                    frame ^= 32 | ((frame & 32) == 0 ? 1 : 3);
                } else {
                    frame ^= 32;
                }
            }
            if (dx != 0 || dy != 0) {
                if (o.shapeIndex == 774) {
                    frame = (frame & 32) | ((frame + 1) & 3);
                }
                if (o.shapeIndex == 796) {
                    frame = (frame & 32) | ((frame + 4) & 15);
                }
            }
            ActorMotion motion = new ActorMotion(map, o);
            if (frame != o.frameIndex) {
                motion.frame(frame);
            }
            motion.move(right - nw + 1 + u, bottom - nh + 1 + v, o.tz + z - b.tz);
        }
        b.bargeWidth = nw;
        b.bargeHeight = nh;
        b.quality = (b.quality & ~6) | facing << 1;
        return new ActorMotion(map, b).move(right, bottom, z);
    }

    private static int switchFacing(int frame) {
        int face = frame & 48;
        return (frame & 15) | (face == 0 ? 48 : face == 48 ? 16 : face == 16 ? 32 : 0);
    }
}
