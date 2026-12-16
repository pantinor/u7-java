package ultima7;

import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Random;
import ultima7.GameData.Chunk;
import ultima7.GameData.EggData;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import static ultima7.ActorMotion.x;
import static ultima7.ActorMotion.y;

final class EggActivation {

    static final int ONCE = 0x100, HATCHED = 0x200;
    private static final int TELEPORT = 7, PATH_SHAPE = 275, PATH_FRAME = 6, LINK_RANGE = 256;
    private static final int MONSTER = 1, MUSIC = 2, USECODE = 5, WEATHER = 8, NIGHT = 0x80, RESET = 0x8000;
    private final MonsterSpawner creatures;
    private final WorldCollision map;
    private final UsecodeScheduler scripts;
    private final Map<ObjectEntry, Position> previous = new IdentityHashMap<>();
    private ObjectEntry loopingEgg;
    private final Random random;

    private static final class Position {

        int x = -100, y = -100, lift = -1;
    }

    EggActivation(WorldCollision map, UsecodeScheduler scripts, MonsterSpawner creatures) {
        this(map, scripts, creatures, new Random());
    }

    EggActivation(WorldCollision map, UsecodeScheduler scripts, MonsterSpawner creatures, Random random) {
        this.random = random;
        this.creatures = creatures;
        this.map = map;
        this.scripts = scripts;
    }

    void activate(ObjectEntry egg) {
        EggData data = egg.egg;
        if (isPathMarker(egg)) {
            return;
        }
        if (data.type() == TELEPORT) {
            if (available(data.typeWord)) {
                teleport(egg);
            }
        } else if (data.type() == MONSTER) {
            if (creatures.creature(data) && (data.typeWord & (ONCE | HATCHED)) != (ONCE | HATCHED)) {
                hatchCreature(egg, true);
            }
        } else {
            scripts.enqueue(egg, data.data2, Usecode.EGG_PROXIMITY);
        }
    }

    private static boolean available(int word) {
        return (word & HATCHED) == 0 || (word & RESET) != 0 && (word & ONCE) == 0;
    }

    private static boolean isPathMarker(ObjectEntry egg) {
        return egg.shapeIndex == PATH_SHAPE && egg.frameIndex == PATH_FRAME;
    }

    private boolean teleport(ObjectEntry source) {
        EggData data = source.egg;
        int link = data.data1 & 255;
        boolean moved;
        if (link == 255) {
            // Black Gate's 12-byte eggs store a superchunk and two local tile coordinates.
            int region = data.data1 >>> 8;
            int tx = region % 12 * 256 + (data.data2 & 255);
            int ty = region / 12 * 256 + (data.data2 >>> 8);
            moved = scripts.teleportParty(tx, ty, 0);
        } else {
            ObjectEntry marker = findMarker(source, link);
            moved = marker != null && scripts.teleportParty(x(marker), y(marker), marker.tz);
        }
        if (moved) {
            markHatched(source);
        }
        return moved;
    }

    private ObjectEntry findMarker(ObjectEntry source, int link) {
        int sx = x(source), sy = y(source);
        for (int cy = Math.max(0, sy - LINK_RANGE) / 16; cy <= (sy + LINK_RANGE) / 16; cy++) {
            for (int cx = Math.max(0, sx - LINK_RANGE) / 16; cx <= (sx + LINK_RANGE) / 16; cx++) {
                Chunk chunk = map.chunkAt(cx, cy);
                if (chunk == null) {
                    continue;
                }
                for (ObjectEntry marker : chunk.objects) {
                    if (marker.egg != null && isPathMarker(marker) && (marker.egg.data1 & 255) == link
                            && Math.abs(x(marker) - sx) <= LINK_RANGE && Math.abs(y(marker) - sy) <= LINK_RANGE) {
                        return marker;
                    }
                }
            }
        }
        return null;
    }

    private static void markHatched(ObjectEntry egg) {
        EggData data = egg.egg;
        egg.egg = new EggData(data.typeWord | HATCHED, data.probability, data.data1, data.data2);
    }

    private void hatchCreature(ObjectEntry egg, boolean success) {
        EggData data = egg.egg;
        // A one-shot encounter is only spent if a creature was actually placed.
        if (creatures.hatch(egg, success) || (data.typeWord & ONCE) == 0) {
            markHatched(egg);
        }
    }

    void forget(ObjectEntry actor) {
        previous.remove(actor);
    }

    void update(ObjectEntry actor, boolean avatar, int hour, boolean arriving) {
        Position old = previous.computeIfAbsent(actor, ignored -> new Position());
        int tx = x(actor), ty = y(actor);
        if (old.x == tx && old.y == ty && old.lift == actor.tz) {
            return;
        }
        if (avatar) {
            creatures.unloadDistant(actor);
        }
        if (avatar && loopingEgg != null && Math.max(Math.abs(tx - x(loopingEgg)), Math.abs(ty - y(loopingEgg)))
                > ((loopingEgg.egg.typeWord >>> 10) & 31) + 1) {
            scripts.endLoop(loopingEgg.egg.data1 & 255);
            loopingEgg = null;
        }
        // Cached eggs span 64 tiles. The largest ordinary radius is 31 plus an exit ring.
        for (int cy = Math.max(0, ty - 32) / 16; cy <= (ty + 32) / 16; cy++) {
            for (int cx = Math.max(0, tx - 32) / 16; cx <= (tx + 32) / 16; cx++) {
                Chunk chunk = map.chunkAt(cx, cy);
                if (chunk == null) {
                    continue;
                }
                // A hatch can append actors to this chunk. Only visit the original entries.
                for (int i = 0, size = chunk.objects.size(); i < size; i++) {
                    ObjectEntry egg = chunk.objects.get(i);
                    EggData data = egg.egg;
                    if (data == null || data.probability <= 0
                            || egg.shapeIndex == 776 || egg.shapeIndex == 777) {
                        continue; // Moongates owns these.
                    }
                    boolean creature = data.type() == MONSTER && creatures.creature(data);
                    boolean portal = data.type() == TELEPORT && !isPathMarker(egg);
                    if (!creature && !portal && data.type() != USECODE && data.type() != MUSIC && data.type() != WEATHER) {
                        continue;
                    }
                    if (arriving && (portal || data.type() == MUSIC)) {
                        continue;
                    }
                    int word = data.typeWord;
                    if (!available(word)) {
                        continue;
                    }
                    if ((word & NIGHT) != 0 && hour >= 5 && hour < 21) {
                        continue;
                    }
                    if (crossed(egg, actor, avatar, old)) {
                        boolean success = random.nextInt(100) < data.probability;
                        if (portal) {
                            if (success && teleport(egg)) {
                                return;
                            }
                            if (!success) {
                                markHatched(egg);
                            }
                            continue;
                        }
                        if (creature) {
                            hatchCreature(egg, success);
                            continue;
                        }
                        markHatched(egg);
                        if (success) {
                            if (data.type() == WEATHER) {
                                scripts.weatherEgg(egg);
                            } else if (data.type() == MUSIC) {
                                scripts.playMusic(data.data1);
                                loopingEgg = (data.data1 & 256) != 0 ? egg : null;
                            } else {
                                scripts.enqueue(egg, data.data2, Usecode.EGG_PROXIMITY);
                            }
                        }
                    }
                }
            }
        }
        old.x = tx;
        old.y = ty;
        old.lift = actor.tz;
    }

    private boolean crossed(ObjectEntry egg, ObjectEntry actor, boolean avatar, Position old) {
        int dx = x(actor) - x(egg), dy = y(actor) - y(egg);
        int ox = old.x - x(egg), oy = old.y - y(egg);
        int now = Math.max(Math.abs(dx), Math.abs(dy));
        int before = Math.max(Math.abs(ox), Math.abs(oy));
        int radius = (egg.egg.typeWord >>> 10) & 31;
        int criteria = egg.egg.criteria();
        switch (criteria) {
            case 0:
                // A cached monster egg can first become eligible inside the area (e.g. at dusk).
                if (egg.egg.type() == MONSTER && (egg.egg.typeWord & HATCHED) == 0) {
                    return avatar && cached(dx, dy) && !creatures.attempted(egg);
                }
                return avatar && cached(dx, dy) && !cached(ox, oy);
            case 1:
            case 2:
                if (egg.egg.type() == TELEPORT) {
                    return (avatar || criteria == 1 && (egg.egg.typeWord & RESET) == 0)
                            && actor.tz == egg.tz && now <= radius;
                }
                return (avatar || criteria == 1) && Math.abs(actor.tz - egg.tz) < 2 && now <= radius
                        && (before > radius || Math.abs(old.lift - egg.tz) >= 2);
            case 3:
                return avatar && before <= radius && now == radius + 1;
            case 4:
            case 5:
                if ((!avatar && criteria == 4) || actor.tz != egg.tz) {
                    return false;
                }
                ShapeRecord shape = map.record(egg.shapeIndex);
                int w = shape.get3dXtiles(egg.frameIndex),
                 h = shape.get3dYtiles(egg.frameIndex);
                return onPad(dx, dy, w, h) && (old.lift != egg.tz || !onPad(ox, oy, w, h));
            default:
                return false; // Object placement and explicit activation are not walking triggers.
        }
    }

    private static boolean cached(int dx, int dy) {
        return dx >= -32 && dx < 32 && dy >= -32 && dy < 32;
    }

    private static boolean onPad(int dx, int dy, int w, int h) {
        return dx <= 0 && dx > -w && dy <= 0 && dy > -h;
    }

    void capture(SaveGame.Scripts scripts, java.util.BitSet visited) {
        scripts.loopingEgg = SaveGame.id(loopingEgg, visited);
        previous.forEach((actor, pos) -> scripts.positions.add(new int[]{SaveGame.id(actor, visited), pos.x, pos.y, pos.lift}));
    }

    void restore(SaveGame save) {
        loopingEgg = save.object(save.scripts.loopingEgg);
        SaveGame.require(loopingEgg == null || loopingEgg.egg != null, "Invalid music egg");
        for (int[] row : save.scripts.positions) {
            Position pos = new Position();
            pos.x = row[1];
            pos.y = row[2];
            pos.lift = row[3];
            previous.put(save.object(row[0]), pos);
        }
    }

}
