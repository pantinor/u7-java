package ultima7;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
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
    private static final int MONSTER = 1, MUSIC = 2, VOICE = 4, USECODE = 5, WEATHER = 8, NIGHT = 0x80, RESET = 0x8000;
    private static final int MISSILE = 6, BUTTON = 10, PLACED = 6, EXTERNAL = 7;
    private static final int MOONGATE_CLEANUP = 0x6e0, ORRERY = 0x6e1, ALAGNER_SCENE = 0x6c1, ALAGNER_GUARDIAN = 0x6d8;
    private boolean firstAvatarUpdate = true;
    private final MonsterSpawner creatures;
    private final Map<ObjectEntry, Encounter> active = new IdentityHashMap<>();
    private double now;
    private int hour;

    private static final class Encounter {

        final List<ObjectEntry> items = new ArrayList<>();
        double nextShot;
    }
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
        trigger(egg, true);
    }

    private boolean trigger(ObjectEntry egg, boolean forced) {
        EggData data = egg.egg;
        int word = data.typeWord;
        if (isPathMarker(egg) || !available(word) || (word & NIGHT) != 0 && hour >= 5 && hour < 21) {
            return false;
        }
        boolean success = forced || random.nextInt(100) < data.probability;
        if (data.type() == MONSTER && creatures.creature(data)) {
            hatchCreature(egg, success);
            return false;
        }
        if (data.type() == TELEPORT && success) {
            return teleport(egg);
        }

        boolean local = data.type() == MONSTER || data.type() == BUTTON || data.type() == MISSILE || data.type() == WEATHER
                || data.criteria() == EXTERNAL || data.criteria() == PLACED;
        if (local) {
            active.computeIfAbsent(egg, ignored -> new Encounter());
        }
        if (!success) {
            if (!local || (word & ONCE) == 0) {
                markHatched(egg);
            }
            return false;
        }
        switch (data.type()) {
            case MONSTER:
                if (!spawn(egg, active.get(egg))) {
                    return false;
                }
                break;
            case BUTTON:
                // Mark first to break cycles of linked buttons.
                markHatched(egg);
                int radius = data.data1 & 255;
                nearby(egg, radius == 0 ? 10 : radius, EXTERNAL);
                return false;
            case MISSILE:
                launch(egg, active.get(egg));
                break;
            case WEATHER:
                scripts.weatherEgg(egg);
                break;
            case MUSIC:
                scripts.playMusic(data.data1);
                loopingEgg = (data.data1 & 256) != 0 ? egg : null;
                break;
            case VOICE:
                scripts.speech(data.data1 & 255);
                break;
            case USECODE:
                if (!scripts.enqueue(egg, data.data2, Usecode.EGG_PROXIMITY)) return false;
                // Inventory pauses the script queue. Resume it after an item-drop trigger.
                if (data.criteria() == PLACED && scripts.world.gumps != null) {
                    scripts.world.gumps.close(null);
                }
                break;
            default:
                return false;
        }
        markHatched(egg);
        return false;
    }

    void checkItemTriggers(ObjectEntry item, int toX, int toY, int toLift) {
        if (item.egg == null && item.npc == null) {
            nearby(item, 16, PLACED, toX, toY, toLift);
        }
    }

    private static boolean covers(ObjectEntry egg, int tx, int ty, int lift) {
        int radius = (egg.egg.typeWord >>> 10) & 31;
        return Math.abs(x(egg) - tx) <= radius && Math.abs(y(egg) - ty) <= radius
                && Math.abs(egg.tz - lift) < 4;
    }

    private void nearby(ObjectEntry source, int radius, int criterion) {
        nearby(source, radius, criterion, -1, -1, -1);
    }

    private void nearby(ObjectEntry source, int radius, int criterion, int toX, int toY, int toLift) {
        int sx = x(source), sy = y(source);
        List<ObjectEntry> targets = new ArrayList<>();
        for (int cy = Math.max(0, sy - radius) / 16; cy <= (sy + radius) / 16; cy++) {
            for (int cx = Math.max(0, sx - radius) / 16; cx <= (sx + radius) / 16; cx++) {
                Chunk chunk = map.chunkAt(cx, cy);
                if (chunk == null) {
                    continue;
                }
                for (ObjectEntry target : chunk.objects) {
                    EggData data = target.egg;
                    if (target == source || data == null || data.criteria() != criterion
                            || Moongates.isTravelGate(target) || data.probability == 0) {
                        continue;
                    }
                    int distance = Math.max(Math.abs(x(target) - sx), Math.abs(y(target) - sy));
                    if (distance > radius || criterion == PLACED && !covers(target, sx, sy, source.tz)) {
                        continue;
                    }
                    // A move within the same trigger area will already fire on placement.
                    if (toX >= 0 && covers(target, toX, toY, toLift)) {
                        continue;
                    }
                    if (criterion == EXTERNAL && (data.typeWord & HATCHED) != 0) {
                        continue;
                    }
                    targets.add(target);
                }
            }
        }
        for (ObjectEntry target : targets) {
            if (target.currentChunk != null && trigger(target, false)) {
                break;
            }
        }
    }

    private boolean spawn(ObjectEntry egg, Encounter group) {
        group.items.removeIf(item -> !item.temporary);
        if (!group.items.isEmpty()) {
            return true;
        }
        EggData data = egg.egg;
        int id = data.data2 & 1023;
        ShapeRecord shape = map.record(id);
        if (shape == null || shape.isNpc() || shape.frames == null || shape.frames.length == 0) {
            return false;
        }
        int count = (data.data1 & 255) >>> 2;
        count = count > 1 ? 1 + random.nextInt(count) : 1;
        int tx = x(egg), ty = y(egg);
        for (int attempts = 0; attempts < 100 && group.items.size() < count; attempts++) {
            if (count > 1) {
                tx += random.nextInt(8) + random.nextInt(8) - 7;
                ty += random.nextInt(8) + random.nextInt(8) - 7;
                if (shape.isSolid() && (!scripts.hasRoom(null, id, data.data2 >>> 10, tx, ty, egg.tz)
                        || !map.clearFlight(egg, null, x(egg), y(egg), egg.tz, tx, ty, egg.tz + shape.get3dHeight(), false))) {
                    continue;
                }
            }
            ObjectEntry item = scripts.world.spawnObject(egg, tx, ty);
            if (item != null) {
                group.items.add(item);
            }
            if (count == 1) {
                break;
            }
        }
        if (!group.items.isEmpty() && (id == 895 || id == 900 || id == 768)) {
            scripts.world.playSound(7);
        }
        return !group.items.isEmpty();
    }

    private void launch(ObjectEntry egg, Encounter group) {
        ScriptedCombat combat = scripts.world.scriptedCombat();
        if (combat == null || now < group.nextShot) {
            return;
        }
        if (combat.fireTrap(egg, scripts.world.actor(-356))) {
            scripts.world.playSound(7);
        }
        int delay = egg.egg.data2 >>> 8;
        group.nextShot = delay > 0 && (egg.egg.typeWord & ONCE) == 0 ? now + delay * NpcSimulation.STEP_SECONDS : 0;
    }

    void tick(double seconds, int hour, ObjectEntry avatar) {
        now = seconds;
        this.hour = hour;
        for (var entry : active.entrySet()) {
            ObjectEntry egg = entry.getKey();
            Encounter group = entry.getValue();
            if (group.nextShot == 0 || group.nextShot > now || egg.currentChunk == null) {
                continue;
            }
            int criterion = egg.egg.criteria();
            if (criterion == 1 || criterion == 2) {
                ShapeRecord weapon = map.record(egg.egg.data1 & 1023);
                if (weapon != null && CombatAI.distance(egg, avatar) <= weapon.weaponRange) {
                    launch(egg, group);
                    continue;
                }
            }
            group.nextShot = 0;
            clearHatched(egg);
        }
    }

    static void retry(ObjectEntry egg) {
        EggData d = egg.egg;
        if (d != null && (d.typeWord & HATCHED) != 0) {
            egg.egg = new EggData(d.typeWord & ~HATCHED, d.probability, d.data1, d.data2);
        }
    }

    private static void clearHatched(ObjectEntry egg) {
        EggData d = egg.egg;
        if ((d.typeWord & ONCE) == 0) {
            egg.egg = new EggData(d.typeWord & ~HATCHED, d.probability, d.data1, d.data2);
        }
    }

    // Exult's Game_window::emulate_cache keeps a five-by-five square of chunks.
    private static boolean inCache(ObjectEntry egg, ObjectEntry avatar) {
        return egg.currentChunk != null && Math.abs(x(egg) / 16 - x(avatar) / 16) <= 2
                && Math.abs(y(egg) / 16 - y(avatar) / 16) <= 2;
    }

    private void unload(ObjectEntry avatar) {
        var entries = active.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            ObjectEntry egg = entry.getKey();
            if (inCache(egg, avatar)) {
                continue;
            }
            for (ObjectEntry item : entry.getValue().items) {
                if (item.temporary && item.currentChunk != null) {
                    scripts.world.remove(item);
                }
            }
            clearHatched(egg);
            entries.remove();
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

    static void markHatched(ObjectEntry egg) {
        EggData data = egg.egg;
        egg.egg = new EggData(data.typeWord | HATCHED, data.probability, data.data1, data.data2);
    }

    private void hatchCreature(ObjectEntry egg, boolean success) {
        EggData data = egg.egg;
        if (creatures.hatch(egg, success) || (data.typeWord & ONCE) == 0) {
            markHatched(egg);
        }
    }

    void forget(ObjectEntry actor) {
        previous.remove(actor);
    }

    void update(ObjectEntry actor, boolean avatar, int hour, boolean arriving) {
        this.hour = hour;
        Position old = previous.computeIfAbsent(actor, ignored -> new Position());
        int tx = x(actor), ty = y(actor);
        boolean initial = avatar && firstAvatarUpdate;
        Position entryFrom = initial ? new Position() : old;
        boolean moved = old.x != tx || old.y != ty || old.lift != actor.tz;
        if (!initial && !moved) {
            return;
        }
        if (avatar) {
            firstAvatarUpdate = false;
        }
        if (avatar && moved) {
            creatures.unloadDistant(actor);
            unload(actor);
        }
        if (avatar && moved && loopingEgg != null && Math.max(Math.abs(tx - x(loopingEgg)), Math.abs(ty - y(loopingEgg)))
                > ((loopingEgg.egg.typeWord >>> 10) & 31) + 1) {
            scripts.endLoop(loopingEgg.egg.data1 & 255);
            loopingEgg = null;
        }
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
                            || Moongates.isTravelGate(egg)) {
                        continue; // Moongates owns these.
                    }
                    int type = data.type();
                    if (type != MONSTER && type != BUTTON && type != MISSILE && type != TELEPORT
                            && type != USECODE && type != MUSIC && type != VOICE && type != WEATHER) {
                        continue;
                    }
                    if (arriving && (type == TELEPORT || type == MUSIC)) {
                        continue;
                    }
                    if (avatar && type == USECODE && (data.data2 == MOONGATE_CLEANUP || data.data2 == ORRERY
                            || data.data2 == ALAGNER_SCENE || data.data2 == ALAGNER_GUARDIAN)) {
                        if (crossed(egg, actor, true, entryFrom) && !scripts.eggPending(egg)) {
                            clearHatched(egg);
                            trigger(egg, false);
                        }
                    } else if (moved && crossed(egg, actor, avatar, old) && trigger(egg, false)) {
                        return;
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
                if (egg.egg.type() == MONSTER && (egg.egg.typeWord & HATCHED) == 0) {
                    return avatar && cached(dx, dy) && !creatures.attempted(egg) && !active.containsKey(egg);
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
                return false;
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
        for (var entry : active.entrySet()) {
            if (entry.getKey().currentChunk == null) {
                continue;
            }
            Encounter group = entry.getValue();
            group.items.removeIf(item -> !item.temporary || item.currentChunk == null);
            int[] row = new int[2 + group.items.size()];
            row[0] = SaveGame.id(entry.getKey(), visited);
            row[1] = group.nextShot == 0 ? 0 : Math.max(1, (int) Math.round((group.nextShot - now) * 1000));
            for (int i = 0; i < group.items.size(); i++) {
                row[i + 2] = SaveGame.id(group.items.get(i), visited);
            }
            scripts.encounters.add(row);
        }
        previous.forEach((actor, pos) -> scripts.positions.add(new int[]{SaveGame.id(actor, visited), pos.x, pos.y, pos.lift}));
    }

    void restore(SaveGame save, ObjectEntry[] objects, ObjectEntry avatar) {
        now = save.world.seconds;
        for (int[] row : save.scripts.encounters) {
            SaveGame.require(row.length >= 2 && row[1] >= 0, "Invalid egg state");
            ObjectEntry egg = save.object(row[0]);
            SaveGame.require(egg != null && egg.egg != null && !active.containsKey(egg)
                    && (row[1] == 0 || egg.egg.type() == MISSILE), "Invalid egg source");
            Encounter group = new Encounter();
            if (row[1] > 0) {
                group.nextShot = now + row[1] / 1000.0;
            }
            for (int i = 2; i < row.length; i++) {
                ObjectEntry item = save.object(row[i]);
                SaveGame.require(item != null && item.currentChunk != null && item.npc == null
                        && item.egg == null && !item.fixed && !item.temporary, "Invalid temporary item");
                item.temporary = true;
                group.items.add(item);
            }
            active.put(egg, group);
        }
        // Older saves marked weather eggs hatched without tracking them for unload.
        // Rebuild the local cache so Ambrosia's short sparkle trigger can fire again.
        for (ObjectEntry egg : objects) {
            if (egg == null || egg.egg == null || egg.egg.type() != WEATHER || egg.currentChunk == null) {
                continue;
            }
            if (!inCache(egg, avatar)) {
                clearHatched(egg);
                active.remove(egg);
                scripts.world.weather.discardDistantSparkles(egg);
            } else if ((egg.egg.typeWord & HATCHED) != 0) {
                active.computeIfAbsent(egg, ignored -> new Encounter());
            }
        }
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
