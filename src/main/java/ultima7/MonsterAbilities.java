package ultima7;

import java.util.Random;
import ultima7.GameData.ObjectEntry;
import ultima7.GameData.ShapeRecord;
import static ultima7.ActorMotion.x;
import static ultima7.ActorMotion.y;

final class MonsterAbilities {

    private static final int TELEPORT = 1, INVISIBLE = 2, SUMMON = 4;

    static int abilities(int shape) {
        switch (shape) {
            case 154:
            case 445:
            case 446:
            case 354:
            case 519:
                return TELEPORT | INVISIBLE | SUMMON;
            case 299:
            case 317:
                return TELEPORT | INVISIBLE;
            case 382:
            case 534:
                return TELEPORT;
            case 504:
            case 511:
                return INVISIBLE;
            default:
                return 0;
        }
    }

    static void readySpell(ObjectEntry actor, Inventory inventory, Random random) {
        ObjectEntry current = null, best = null;
        int score = -1;
        for (ObjectEntry item : actor.contents) {
            ShapeRecord w = inventory.record(item);
            if (w == null) {
                continue;
            }
            if (item.inventorySlot == Equipment.Slot.HAND.id) {
                if (!w.readySpell) {
                    return;
                }
                current = item;
            }
            if (!w.readySpell || w.damage < 0 || w.ammo == -2 && item.quality <= 0) {
                continue;
            }
            int rating;
            if (random != null) {
                rating = random.nextInt(10000);
            } else if (w.weaponUsecode == 0x689) {
                rating = 30000;
            } else if (w.explodes) {
                rating = 29000;
            } else {
                int p = w.weaponPowers;
                rating = w.damage + w.weaponRange + 20 * Integer.bitCount(p & 17)
                        + 15 * ((p >> 1) & 1) + ((p >> 2) & 1) + 10 * ((p >> 3) & 1) + (p >> 7);
            }
            if (rating > score) {
                score = rating;
                best = item;
            }
        }
        if (current != null) {
            current.inventorySlot = -1;
        }
        if (best != null) {
            best.inventorySlot = Equipment.Slot.HAND.id;
        }
    }

    static boolean act(UsecodeWorld world, WorldCollision map, ObjectEntry actor, ObjectEntry target,
            boolean fleeing, Random random) {
        int powers = abilities(actor.shapeIndex);
        if (powers == 0 || world.isParty(actor) || actor == world.actor(-356)) {
            return false;
        }
        int skill = world.combatStats(actor).intelligence;
        int distance = CombatAI.distance(actor, target);
        if ((powers & TELEPORT) != 0 && world.health(target) > 0 && random.nextInt(45) < skill) {
            int reach = world.combatStats(target, distance).reach;
            if ((fleeing || distance <= reach && (world.combatStats(actor, distance).reach > reach || random.nextBoolean())
                    || random.nextInt(3) == 0 && random.nextInt(60) < skill)
                    && teleport(world, map, actor, target, skill, fleeing, random)) {
                return true;
            }
        }
        if (fleeing) {
            return false;
        }
        if ((powers & INVISIBLE) != 0 && (world.objectFlags(actor) & 1) == 0 && random.nextInt(375) < skill) {
            world.setFlag(actor, StatusEffects.INVISIBLE, true);
            world.playSound(44);
            return true;
        }
        return (powers & SUMMON) != 0 && random.nextInt(600) < skill && map.canSeeActor(actor, target, distance)
                && summon(world, actor, target, random);
    }

    private static boolean teleport(UsecodeWorld world, WorldCollision map, ObjectEntry actor,
            ObjectEntry target, int skill, boolean fleeing, Random random) {
        ObjectEntry center = fleeing ? actor : world.actor(-356);
        if (center == null || center.currentChunk == null) {
            return false;
        }
        ActorMotion motion = new ActorMotion(map, actor);
        int ox = x(actor), oy = y(actor), oz = actor.tz;
        int rx = fleeing ? 8 : 17, ry = fleeing ? 4 : 8;
        for (int i = 0; i < 4; i++) {
            int tx = x(center) + random.nextInt(2 * rx + 1) - rx;
            int ty = y(center) + random.nextInt(2 * ry + 1) - ry;
            if (tx < 0 || ty < 0 || tx == ox && ty == oy) {
                continue;
            }
            int distance = Math.max(Math.abs(tx - x(target)), Math.abs(ty - y(target)));
            if (distance == 0 || fleeing && distance <= CombatAI.distance(actor, target)) {
                continue;
            }
            int lift = motion.footprintLift(tx, ty, center.tz, actor.frameIndex, null);
            if (lift < 0 || !fleeing && !map.canSeeActorFrom(actor, target, distance, tx, ty, lift)) {
                continue;
            }
            if (!map.canSeeActor(actor, target, CombatAI.distance(actor, target)) || !motion.move(tx, ty, lift)) {
                continue;
            }
            world.temporaryEffect(895, 0, ox, oy, oz, 10 + skill + random.nextInt(skill + 1));
            world.playSound(43);
            return true;
        }
        return false;
    }

    private static final int[] TYPES = {528, 514, 532, 337, 501, 505, 504, 530, 517, 661};
    private static final int[] COUNTS = {4, 4, 2, 1, 1, 1, 1, 4, 8, 3};
    private static final int[] ODDS = {50, 65, 69, 73, 77, 81, 85, 89, 95, 100};

    private static boolean summon(UsecodeWorld world, ObjectEntry actor, ObjectEntry target, Random random) {
        int roll = random.nextInt(100), index = 0;
        while (roll >= ODDS[index]) {
            index++;
        }
        int count = COUNTS[index], shape = TYPES[index];
        if (count > 1) {
            count += (random.nextBoolean() ? count : -count) / 2;
        }
        int side = world.combatAlignment(actor);
        if (side == CombatAI.NEUTRAL) {
            side = CombatAI.CHAOTIC;
        }
        int placed = 0;
        while (placed < count && world.spawnNear(target, shape, side, false) != null) {
            placed++;
        }
        if (placed == 0) {
            return false;
        }
        world.playSound(shape == 528 ? 60 : 67);
        return true;
    }
}
