package ultima7;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import ultima7.GameData.EggData;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import static ultima7.ActorMotion.x;
import static ultima7.ActorMotion.y;

final class MonsterSpawner {

    static final int FIRST_ID = 0x4000;
    private final WorldCollision map;
    private final UsecodeWorld world;
    private final Map<ObjectEntry, List<ObjectEntry>> encounters = new IdentityHashMap<>();
    private final List<ObjectEntry> independent = new ArrayList<>();
    private final Random random = new Random();

    MonsterSpawner(WorldCollision map, UsecodeWorld world, List<ObjectEntry> objects) {
        this.map = map;
        this.world = world;
        for (ObjectEntry o : objects) {
            if (o.npc != null && o.npc.spawnEgg != null) {
                encounters.computeIfAbsent(o.npc.spawnEgg, k -> new ArrayList<>()).add(o);
            } else if (o.npc != null && o.npc.generated()) {
                independent.add(o);
            } else if (o.egg != null && o.egg.type() == 1 && (o.egg.typeWord & EggActivation.HATCHED) != 0
                    && creature(o.egg)) {
                encounters.computeIfAbsent(o, k -> new ArrayList<>());
            }
        }
    }

    boolean creature(EggData data) {
        ShapeRecord shape = map.record(data.data2 & 1023);
        return shape != null && shape.isNpc() && shape.monster != null && shape.frames.length > 0;
    }

    static int alignment(EggData egg, MonsterData info) {
        int alignment = egg.data1 & 3;
        return alignment == 0 ? info.alignment : alignment;
    }

    static NpcLoader.Npc actor(int id, int shape, int frame, int tx, int ty, int lift,
            ObjectEntry egg, MonsterData info) {
        int alignment = egg == null ? info.alignment : alignment(egg.egg, info);
        String name = Shapes.SHAPE_NAMES.getOrDefault(shape, "Creature").replace('_', ' ').toLowerCase(Locale.ROOT);
        NpcLoader.Npc npc = new NpcLoader.Npc(id, name, tx, ty, lift, shape, frame, true, false,
                alignment << 3, egg == null ? NpcSimulation.COMBAT : egg.egg.data1 >>> 8);
        npc.spawnEgg = egg;
        return npc;
    }

    boolean attempted(ObjectEntry egg) {
        return encounters.containsKey(egg);
    }

    boolean hatch(ObjectEntry egg, boolean success) {
        List<ObjectEntry> group = encounters.computeIfAbsent(egg, k -> new ArrayList<>());
        if (!success || !group.isEmpty()) {
            return !group.isEmpty();
        }
        int count = (egg.egg.data1 & 255) >> 2;
        if (count > 1) {
            count = 1 + random.nextInt(count);
        }
        int shape = egg.egg.data2 & 1023;
        int frame = egg.egg.data2 >>> 10;
        MonsterData info = map.record(shape).monster;
        for (int i = 0; i < count; i++) {
            ObjectEntry entry = new ObjectEntry();
            entry.shapeIndex = shape;
            entry.npc = actor(world.nextCreatureId(), shape, frame, x(egg), y(egg), egg.tz, egg, info);
            ActorMotion motion = new ActorMotion(map, entry);
            if (!motion.frame(frame) && !motion.frame(0)) {
                break;
            }
            if (!place(egg, entry, motion, 5)) {
                break;
            }
            info.initialize(entry.npc, random);
            world.equipCreature(entry, info, random);
            group.add(entry);
            world.registerCreature(entry);
        }
        return !group.isEmpty();
    }

    ObjectEntry spawnNear(ObjectEntry center, int shape, int side, boolean split) {
        ShapeRecord record = map.record(shape);
        if (record == null || !record.isNpc() || record.monster == null || record.frames == null) {
            return null;
        }
        MonsterData info = record.monster;
        ObjectEntry entry = new ObjectEntry();
        entry.shapeIndex = shape;
        entry.npc = actor(world.nextCreatureId(), shape, 0, x(center), y(center), center.tz, null, info);
        ActorMotion motion = new ActorMotion(map, entry);
        int size = Math.max(record.get3dXtiles(0), record.get3dYtiles(0));
        if (!motion.frame(0) || !place(center, entry, motion, split ? size : 5)) {
            return null;
        }
        if (split) {
            int[] stats = world.actorProperties(center);
            System.arraycopy(stats, 0, entry.npc.properties, 0, stats.length);
            entry.npc.attackMode = center.npc.attackMode;
            // Copy intrinsic weapons without duplicating the original's physical loot.
            Inventory inventory = world.inventoryFor(entry);
            for (ObjectEntry item : center.contents) {
                ShapeRecord weapon = map.record(item.shapeIndex);
                if (weapon != null && weapon.readySpell) {
                    inventory.addLoot(entry, 1, item.shapeIndex, item.quality, item.frameIndex);
                }
            }
            MonsterAbilities.readySpell(entry, inventory, null);
        } else {
            info.initialize(entry.npc, random);
            world.equipCreature(entry, info, random);
        }
        independent.add(entry);
        world.registerCreature(entry);
        world.setCreatureSide(entry, side);
        return entry;
    }

    private boolean place(ObjectEntry egg, ObjectEntry entry, ActorMotion motion, int limit) {
        for (int radius = 0; radius <= limit; radius++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dx = -radius; dx <= radius; dx++) {
                    if (Math.max(Math.abs(dx), Math.abs(dy)) != radius) {
                        continue;
                    }
                    int tx = x(egg) + dx, ty = y(egg) + dy;
                    int lift = motion.footprintLift(tx, ty, egg.tz, entry.frameIndex, null);
                    if (lift < 0) {
                        continue;
                    }
                    // Fish and some flying shapes have zero height or are non-solid.
                    // They still need separate starting positions within the group.
                    boolean occupied = false;
                    for (ObjectEntry other : map.chunkAt(tx / 16, ty / 16).objects) {
                        if (other.npc != null && !other.defeated && x(other) == tx && y(other) == ty && other.tz == lift) {
                            occupied = true;
                            break;
                        }
                    }
                    if (entry.npc.spawnEgg == null && !map.canSeeActorFrom(entry, egg, limit, tx, ty, lift)) {
                        continue;
                    }
                    if (!occupied && motion.move(tx, ty, lift)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    void forget(ObjectEntry creature) {
        independent.removeIf(other -> other == creature);
        List<ObjectEntry> group = encounters.get(creature.npc.spawnEgg);
        if (group != null) {
            group.removeIf(o -> o == creature);
        }
    }

    void unloadDistant(ObjectEntry avatar) {
        for (int i = independent.size() - 1; i >= 0; i--) {
            ObjectEntry creature = independent.get(i);
            if (!world.isParty(creature) && !near(avatar, creature)) {
                world.despawn(creature);
            }
        }
        Iterator<Map.Entry<ObjectEntry, List<ObjectEntry>>> it = encounters.entrySet().iterator();
        while (it.hasNext()) {
            var encounter = it.next();
            ObjectEntry egg = encounter.getKey();
            if (Math.abs(x(avatar) / 16 - x(egg) / 16) <= 2 && Math.abs(y(avatar) / 16 - y(egg) / 16) <= 2) {
                continue;
            }
            List<ObjectEntry> group = encounter.getValue();
            // A spent one-shot egg cannot replace survivors discarded on travel.
            if ((egg.egg.typeWord & EggActivation.ONCE) != 0 && !group.isEmpty()) {
                continue;
            }
            for (int i = group.size() - 1; i >= 0; i--) {
                ObjectEntry creature = group.get(i);
                if (!world.isParty(creature) && !near(avatar, creature)) {
                    world.despawn(creature);
                }
            }
            if (!group.isEmpty()) {
                continue;
            }
            EggData data = egg.egg;
            if ((data.typeWord & EggActivation.ONCE) == 0) {
                egg.egg = new EggData(data.typeWord & ~EggActivation.HATCHED, data.probability, data.data1, data.data2);
            }
            it.remove();
        }
    }

    private static boolean near(ObjectEntry avatar, ObjectEntry item) {
        return Math.max(Math.abs(x(avatar) - x(item)), Math.abs(y(avatar) - y(item))) <= NpcSimulation.INACTIVE_RADIUS;
    }
}
